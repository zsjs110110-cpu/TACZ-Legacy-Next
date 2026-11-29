package com.tacz.legacy.client.particle

import org.junit.Assert.*
import org.junit.Test

class RenewSmokeTickAgeTest {
    @Test fun queueWaitAndRepeatedRenderReadsDoNotConsumeLifetime() {
        val age = RenewSmokeMath.TickAge()
        // Pending particles have not received onUpdate; elapsed global time is irrelevant.
        repeat(1000) { assertEquals(0.0, age.seconds(), 0.0) }
        age.tick(false)
        repeat(1000) { assertEquals(.05, age.seconds(), 1e-12) }
    }

    @Test fun eachActualUpdateAdvancesExactlyOneTickIncludingCatchup() {
        val age = RenewSmokeMath.TickAge()
        // Several client updates before any render must still consume lifetime.
        for (tick in 1..5) assertEquals(tick * .05, age.tick(false), 1e-12)
        assertEquals(.25, age.seconds(), 1e-12)
    }

    @Test fun pauseDoesNotAdvanceAndResumeDoesNotChargePausedTime() {
        val age = RenewSmokeMath.TickAge()
        age.tick(false)
        repeat(20) { assertEquals(.05, age.tick(true), 1e-12) }
        assertEquals(.10, age.tick(false), 1e-12)
    }

    @Test fun shortLifetimeSurvivesQueueThenExpiresOnThirdActualUpdate() {
        val age = RenewSmokeMath.TickAge()
        val lifetime = .12
        assertTrue(age.seconds() < lifetime)
        assertTrue(age.tick(false) < lifetime)
        assertTrue(age.tick(false) < lifetime)
        assertTrue(age.tick(false) >= lifetime)
    }
    @Test fun appearanceUsesPreUpdateAgeWhileLifetimeUsesPostUpdateAge() {
        val age = RenewSmokeMath.TickAge()
        assertEquals(0.0, age.seconds(), 0.0)
        assertEquals(0.0, age.appearanceSeconds(), 0.0)
        for (tick in 1..5) {
            age.tick(false)
            assertEquals(tick * .05, age.seconds(), 1e-12)
            assertEquals((tick - 1) * .05, age.appearanceSeconds(), 1e-12)
            repeat(10) { assertEquals((tick - 1) * .05, age.appearanceSeconds(), 1e-12) }
        }
        age.tick(true)
        assertEquals(.25, age.seconds(), 1e-12)
        assertEquals(.20, age.appearanceSeconds(), 1e-12)
    }
    @Test fun positionAndRotationInterpolateTickEndpointsWithoutAging() {
        val age = RenewSmokeMath.TickAge()
        assertEquals(0.0, age.interpolatedTravel(.5f), 0.0)
        assertEquals(0.0, age.interpolatedSeconds(.5f), 0.0)
        repeat(3) { age.tick(false) }
        val old = RenewSmokeMath.tickTravel(2)
        val current = RenewSmokeMath.tickTravel(3)
        assertEquals(old, age.interpolatedTravel(0f), 1e-12)
        assertEquals(current, age.interpolatedTravel(1f), 1e-12)
        assertEquals((old + current) / 2, age.interpolatedTravel(.5f), 1e-12)
        assertTrue(Math.abs(age.interpolatedTravel(.5f) - RenewSmokeMath.travel(.125)) > 1e-6)
        assertEquals(.125, age.interpolatedSeconds(.5f), 1e-12)
        assertEquals(.15, age.seconds(), 1e-12)
        assertEquals(.10, age.appearanceSeconds(), 1e-12)
        assertEquals(old, age.interpolatedTravel(-1f), 1e-12)
        assertEquals(current, age.interpolatedTravel(2f), 1e-12)
        assertEquals(.10, age.interpolatedSeconds(Float.NaN), 1e-12)
    }
    @Test fun discreteTravelMatchesDampThenMoveEulerAtEveryLifetimeTick() {
        assertEquals(0.0, RenewSmokeMath.tickTravel(0), 0.0)
        assertEquals(0.0, RenewSmokeMath.tickTravel(-1), 0.0)
        var velocity = 9.0
        var position = 0.0
        for (tick in 1..5) {
            velocity *= 1.0 - 1.5 * .05
            position += velocity * .05
            assertEquals(position, 9 * RenewSmokeMath.tickTravel(tick.toLong()), 1e-12)
            assertTrue(RenewSmokeMath.tickTravel(tick.toLong()) < RenewSmokeMath.travel(tick * .05))
        }
        assertEquals(.41625, 9 * RenewSmokeMath.tickTravel(1), 1e-12)
        assertEquals(1.7916117055664063, 9 * RenewSmokeMath.tickTravel(5), 1e-12)
    }
}