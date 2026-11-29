package com.tacz.legacy.common.foundation

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicReference

class LegacyGunClockSnapshotTest {
    @Test
    fun `snapshot remains immutable across reset and pause keeps time`() {
        LegacyGunClock.reset()
        LegacyGunClock.tickOnce(false)
        val before = LegacyGunClock.clientSnapshot()
        LegacyGunClock.tickOnce(true)
        assertEquals(before, LegacyGunClock.clientSnapshot())
        LegacyGunClock.reset()
        val after = LegacyGunClock.clientSnapshot()
        assertEquals(50L, before.timestamp)
        assertEquals(0L, after.timestamp)
        assertEquals(before.epoch + 1L, after.epoch)
    }

    @Test
    fun `snapshot handoff across epoch resolves to new clock`() {
        LegacyGunClock.reset()
        repeat(1585) { LegacyGunClock.tickOnce(false) }
        val received = LegacyGunClock.clientSnapshot()
        LegacyGunClock.reset()
        LegacyGunClock.tickOnce(false)
        val applied = LegacyGunClock.clientSnapshot()
        assertEquals(79250L, received.timestamp)
        assertEquals(50L, LegacyGunClock.resolveHandshakeBase(
            received.timestamp, received.epoch, applied.epoch, applied.timestamp))
    }

    @Test(timeout = 10000)
    fun `concurrent ticks have no lost updates`() {
        LegacyGunClock.reset()
        val start = CountDownLatch(1)
        val workers = (0 until 4).map {
            Thread {
                start.await()
                repeat(10000) { LegacyGunClock.tickOnce(false) }
            }.apply { isDaemon = true; start() }
        }
        start.countDown()
        workers.forEach { it.join() }
        assertEquals(2_000_000L, LegacyGunClock.clientSnapshot().timestamp)
    }

    @Test(timeout = 10000)
    fun `reader never pairs previous time with an even reset epoch`() {
        LegacyGunClock.reset()
        val start = CountDownLatch(1)
        val failure = AtomicReference<Throwable>()
        val writer = Thread {
            try {
                start.await()
                repeat(20000) {
                    LegacyGunClock.reset()
                    // Even epochs have exactly zero ticks throughout their lifetime.
                    if (LegacyGunClock.currentEpoch() % 2L != 0L) LegacyGunClock.tickOnce(false)
                }
            } catch (t: Throwable) { failure.compareAndSet(null, t) }
        }.apply { isDaemon = true; start() }
        start.countDown()
        try {
            repeat(40000) {
                val sample = LegacyGunClock.clientSnapshot()
                assertTrue(sample.timestamp == 0L || sample.timestamp == 50L)
                if (sample.epoch % 2L == 0L) assertEquals(0L, sample.timestamp)
            }
        } finally { writer.join() }
        failure.get()?.let { throw AssertionError("Writer failed", it) }
    }
}