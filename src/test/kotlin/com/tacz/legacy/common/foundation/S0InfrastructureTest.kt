package com.tacz.legacy.common.foundation

import com.tacz.legacy.client.input.LegacyModifiedKeys
import com.tacz.legacy.common.config.SyncedConfigHolder
import com.tacz.legacy.common.network.message.event.ServerMessageSyncConfig
import io.netty.buffer.Unpooled
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 施工图 S0 基础设施单测：暂停感知时钟、修饰键边沿、配置快照默认值与协议往返。
 * 不碰 Minecraft 客户端类，纯逻辑入口直接驱动。
 */
public class S0InfrastructureTest {

    @Test
    public fun clockFreezesWhilePausedAndAdvancesOtherwise() {
        LegacyGunClock.reset()
        assertEquals(0L, LegacyGunClock.clientNowMillis())
        LegacyGunClock.tickOnce(false)
        LegacyGunClock.tickOnce(false)
        assertEquals(100L, LegacyGunClock.clientNowMillis())
        LegacyGunClock.tickOnce(true)
        LegacyGunClock.tickOnce(true)
        assertEquals("暂停期间时基不得推进", 100L, LegacyGunClock.clientNowMillis())
        LegacyGunClock.tickOnce(false)
        assertEquals(150L, LegacyGunClock.clientNowMillis())
        LegacyGunClock.reset()
        assertEquals(0L, LegacyGunClock.clientNowMillis())
    }

    @Test
    public fun clockEpochAdvancesOnReset() {
        LegacyGunClock.reset()
        val epochBefore = LegacyGunClock.currentEpoch()
        LegacyGunClock.tickOnce(false)
        assertEquals("tick 不得改变 epoch", epochBefore, LegacyGunClock.currentEpoch())
        LegacyGunClock.tickOnce(true)
        assertEquals("暂停 tick 也不得改变 epoch", epochBefore, LegacyGunClock.currentEpoch())
        LegacyGunClock.reset()
        assertEquals("reset 后 epoch 递增（跨世界/重连失效）", epochBefore + 1L, LegacyGunClock.currentEpoch())
    }

    @Test
    public fun modifiedKeysEdgeDetection() {
        LegacyModifiedKeys.register("test.unload", LegacyModifiedKeys.MOD_ALT, 0x13) // R
        assertFalse(LegacyModifiedKeys.consumePressed("test.unload"))
        LegacyModifiedKeys.sampleOnce(paused = false, alt = true, ctrl = false, shift = false, keyDown = { true })
        assertTrue(LegacyModifiedKeys.consumePressed("test.unload"))
        assertFalse("边沿只消费一次", LegacyModifiedKeys.consumePressed("test.unload"))
        LegacyModifiedKeys.sampleOnce(paused = false, alt = true, ctrl = false, shift = false, keyDown = { true })
        assertFalse("按住不放不应重复触发", LegacyModifiedKeys.consumePressed("test.unload"))
        LegacyModifiedKeys.sampleOnce(paused = false, alt = true, ctrl = false, shift = false, keyDown = { false })
        LegacyModifiedKeys.sampleOnce(paused = true, alt = true, ctrl = false, shift = false, keyDown = { true })
        assertFalse("暂停期间不采样", LegacyModifiedKeys.consumePressed("test.unload"))
        LegacyModifiedKeys.sampleOnce(paused = false, alt = false, ctrl = false, shift = false, keyDown = { true })
        assertFalse("缺修饰键不算按下", LegacyModifiedKeys.consumePressed("test.unload"))
        LegacyModifiedKeys.sampleOnce(paused = false, alt = true, ctrl = false, shift = false, keyDown = { true })
        assertTrue(LegacyModifiedKeys.consumePressed("test.unload"))
    }

    @Test
    public fun syncedConfigDefaultsMatchUpstream() {
        SyncedConfigHolder.copyFromLocalServer()
        assertTrue(SyncedConfigHolder.populated)
        assertTrue(SyncedConfigHolder.enableCrawl)
        assertTrue("上游 EnableCrawlWithoutGun 默认 true", SyncedConfigHolder.enableCrawlWithoutGun)
        assertEquals(45.0, SyncedConfigHolder.crawlMaxUpAngle, 0.0)
        assertEquals(30.0, SyncedConfigHolder.crawlMaxDownAngle, 0.0)
        assertFalse(SyncedConfigHolder.useHipFireInaccuracyWhileAirborne)
        assertTrue(SyncedConfigHolder.enableGunSoundAnger)
        assertEquals(24, SyncedConfigHolder.gunSoundNeutralMobAngerDistance)
        assertEquals(32, SyncedConfigHolder.gunSoundHostileMobAngerDistance)
        assertEquals(64, SyncedConfigHolder.maxGunSoundMobAngerDistance)
        assertFalse(SyncedConfigHolder.ignoreTeamFriendlyFire)
        assertEquals(listOf("#forge:glass", "#forge:glass_panes"), SyncedConfigHolder.destroyBlocks)
        assertEquals(1.0, SyncedConfigHolder.destroyBlockHardnessThreshold, 0.0)
        assertEquals(128, SyncedConfigHolder.bulletHitBlockEffectSendDistance)
    }

    @Test
    public fun configMessageRoundTrip() {
        val out = ServerMessageSyncConfig.fromCurrent()
        val buf = Unpooled.buffer()
        out.toBytes(buf)
        val back = ServerMessageSyncConfig()
        back.fromBytes(buf)
        assertEquals(out.formatVersion, back.formatVersion)
        assertTrue(out.bools.contentEquals(back.bools))
        assertTrue(out.doubles.contentEquals(back.doubles))
        assertTrue(out.ints.contentEquals(back.ints))
        assertEquals(out.lists.toList(), back.lists.toList())
        assertEquals(0, buf.readableBytes())
    }
}
