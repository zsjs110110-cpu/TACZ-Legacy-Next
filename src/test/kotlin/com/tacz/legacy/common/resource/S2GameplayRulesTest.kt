package com.tacz.legacy.common.resource

import com.google.gson.JsonParser
import com.tacz.legacy.common.entity.LegacyAmmoRules
import com.tacz.legacy.common.entity.shooter.LivingEntityAim
import com.tacz.legacy.common.event.LegacyGunSoundAngerHandler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 施工图 S2 的纯逻辑回归：
 * - S2.1 枪声仇恨门禁与半径缩放；
 * - S2.2 canUnloadAmmo 判定；
 * - S2.3 recoil_push 四态 / clamp / per_projectile；
 * - S2.4 空中腰射档位 / 穿队友 / 忽略列表 / 方块硬度阈值；
 * - S2.5 force_aim_exit 判定。
 */
class S2GameplayRulesTest {

    // ---- S2.1 枪声仇恨 ----

    @Test
    fun `gun sound anger skips silencer and invalid shooters`() {
        assertTrue(LegacyGunSoundAngerHandler.shouldSkipGunSoundAnger(true, true, true, true, false, false, false, false))
        assertTrue(LegacyGunSoundAngerHandler.shouldSkipGunSoundAnger(false, false, true, true, false, false, false, false))
        assertTrue(LegacyGunSoundAngerHandler.shouldSkipGunSoundAnger(false, true, false, true, false, false, false, false))
        assertTrue(LegacyGunSoundAngerHandler.shouldSkipGunSoundAnger(false, true, true, false, false, false, false, false))
        assertTrue(LegacyGunSoundAngerHandler.shouldSkipGunSoundAnger(false, true, true, true, true, false, false, false))
        assertTrue(LegacyGunSoundAngerHandler.shouldSkipGunSoundAnger(false, true, true, true, false, true, false, false))
        assertTrue(LegacyGunSoundAngerHandler.shouldSkipGunSoundAnger(false, true, true, true, false, false, true, false))
        assertTrue(LegacyGunSoundAngerHandler.shouldSkipGunSoundAnger(false, true, true, true, false, false, false, true))
        assertFalse(LegacyGunSoundAngerHandler.shouldSkipGunSoundAnger(false, true, true, true, false, false, false, false))
    }

    @Test
    fun `gun sound anger radius scales by fire multiplier and caps`() {
        assertEquals(36, LegacyGunSoundAngerHandler.getCappedRadius(24, 1.5f, 64))
        assertEquals(64, LegacyGunSoundAngerHandler.getCappedRadius(64, 2.0f, 64))
        assertEquals(10, LegacyGunSoundAngerHandler.getCappedRadius(24, 1.5f, 10))
        assertEquals(0, LegacyGunSoundAngerHandler.getCappedRadius(0, 1.5f, 64))
        assertEquals(0, LegacyGunSoundAngerHandler.getCappedRadius(24, 0f, 64))
        assertEquals(0, LegacyGunSoundAngerHandler.getCappedRadius(-5, 1.5f, 64))
    }

    // ---- S2.2 卸弹判定 ----

    @Test
    fun `can unload ammo mirrors upstream conditions`() {
        assertTrue(GunCombatData.canUnloadAmmo(false, "magazine", false, false, false))
        assertTrue(GunCombatData.canUnloadAmmo(false, "magazine", true, true, false))
        assertTrue(GunCombatData.canUnloadAmmo(false, "magazine", true, false, true))
        assertFalse(GunCombatData.canUnloadAmmo(true, "magazine", false, true, true))
        assertFalse(GunCombatData.canUnloadAmmo(false, "fuel", false, true, true))
        assertFalse(GunCombatData.canUnloadAmmo(false, "FUEL", false, true, true))
        assertFalse(GunCombatData.canUnloadAmmo(false, "inventory", false, true, true))
        assertFalse(GunCombatData.canUnloadAmmo(false, "magazine", true, false, false))
    }

    // ---- S2.3 后坐力推进 ----

    @Test
    fun `recoil push clamps strengths to upstream range`() {
        val data = GunRecoilPushData(groundStrength = 9.0, airStrength = -1.0)
        assertEquals(4.0, data.getGroundStrength(), 0.0001)
        assertEquals(0.0, data.getAirStrength(), 0.0001)
    }

    @Test
    fun `recoil push falls back to ground for sneak and crawl`() {
        val data = GunRecoilPushData(groundStrength = 0.25)
        assertEquals(0.25, data.getSneakStrength(), 0.0001)
        assertEquals(0.25, data.getCrawlStrength(), 0.0001)
        assertEquals(0.25, data.getFinalStrength(onGround = true, sneaking = true, crawling = false, bulletAmount = 1), 0.0001)
        assertEquals(0.25, data.getFinalStrength(onGround = true, sneaking = false, crawling = true, bulletAmount = 1), 0.0001)
    }

    @Test
    fun `recoil push air has priority and per projectile multiplies`() {
        val data = GunRecoilPushData(
            groundStrength = 0.25,
            airStrength = 1.2,
            sneakStrength = 0.1,
            crawlStrength = 0.1,
            perProjectile = true,
            projectileMultiplier = 0.35,
        )
        // 空中优先于潜行/趴下；per_projectile 对空中同样生效：1.2 * 1 * 0.35 = 0.42
        assertEquals(0.42, data.getFinalStrength(onGround = false, sneaking = true, crawling = true, bulletAmount = 1), 0.0001)
        // 0.25 * 8 * 0.35 = 0.7
        assertEquals(0.7, data.getFinalStrength(onGround = true, sneaking = false, crawling = false, bulletAmount = 8), 0.0001)
        val clamped = GunRecoilPushData(groundStrength = 1.0, perProjectile = true, projectileMultiplier = 10.0)
        assertEquals(4.0, clamped.getFinalStrength(onGround = true, sneaking = false, crawling = false, bulletAmount = 8), 0.0001)
    }

    @Test
    fun `recoil push clamps before per projectile multiplication`() {
        // 上游先取 getGroundStrength()（clamp 到 4），再乘 1 * 0.5 = 2.0；不是 5 * 0.5 = 2.5。
        val data = GunRecoilPushData(groundStrength = 5.0, perProjectile = true, projectileMultiplier = 0.5)
        assertEquals(2.0, data.getFinalStrength(onGround = true, sneaking = false, crawling = false, bulletAmount = 1), 0.0001)
    }

    @Test
    fun `recoil push negative strengths become zero`() {
        val data = GunRecoilPushData(groundStrength = -1.0, airStrength = -2.0, perProjectile = true, projectileMultiplier = 2.0)
        assertEquals(0.0, data.getFinalStrength(onGround = true, sneaking = false, crawling = false, bulletAmount = 8), 0.0001)
        assertEquals(0.0, data.getFinalStrength(onGround = false, sneaking = false, crawling = false, bulletAmount = 8), 0.0001)
        assertEquals(0.0, GunRecoilPushData(projectileMultiplier = -3.0).getProjectileMultiplier(), 0.0001)
    }

    @Test
    fun `recoil push parses json defaults`() {
        val empty = GunRecoilPushData.fromJson(JsonParser().parse("{}").asJsonObject)
        assertEquals(0.0, empty.getGroundStrength(), 0.0001)
        assertFalse(empty.perProjectile)
        val parsed = GunRecoilPushData.fromJson(
            JsonParser().parse(
                """{"ground_strength":0.02,"air_strength":0.1,"sneak_strength":0.03,
                   "crawl_strength":0.01,"per_projectile":true,"projectile_multiplier":0.35}"""
            ).asJsonObject
        )
        assertEquals(0.03, parsed.getSneakStrength(), 0.0001)
        assertEquals(0.01, parsed.getCrawlStrength(), 0.0001)
        assertTrue(parsed.perProjectile)
        assertEquals(0.35, parsed.getProjectileMultiplier(), 0.0001)
    }

    // ---- S2.4 散布 / 忽略列表 / 方块 ----

    @Test
    fun `airborne hip fire never uses aim inaccuracy`() {
        assertEquals(
            "move",
            TACZGunPropertyResolver.inaccuracyStateKey(airborne = true, moving = true, aiming = true, crawling = true, sneaking = true),
        )
        assertEquals(
            "stand",
            TACZGunPropertyResolver.inaccuracyStateKey(airborne = true, moving = false, aiming = true, crawling = true, sneaking = true),
        )
        assertEquals(
            "aim",
            TACZGunPropertyResolver.inaccuracyStateKey(airborne = false, moving = true, aiming = true, crawling = true, sneaking = true),
        )
        assertEquals(
            "lie",
            TACZGunPropertyResolver.inaccuracyStateKey(airborne = false, moving = true, aiming = false, crawling = true, sneaking = true),
        )
        assertEquals(
            "sneak",
            TACZGunPropertyResolver.inaccuracyStateKey(airborne = false, moving = true, aiming = false, crawling = false, sneaking = true),
        )
        assertEquals(
            "stand",
            TACZGunPropertyResolver.inaccuracyStateKey(airborne = false, moving = false, aiming = false, crawling = false, sneaking = false),
        )
    }

    @Test
    fun `bullet ignore list only applies when enabled`() {
        assertFalse(LegacyAmmoRules.isBulletDamageIgnored(null, true, listOf("minecraft:painting")))
        assertFalse(LegacyAmmoRules.isBulletDamageIgnored(null, false, listOf("minecraft:painting")))
    }

    @Test
    fun `block destruction requires list hit and hardness threshold`() {
        assertTrue(LegacyAmmoRules.shouldDestroyBlock(true, true, 0.3f, 1.0))
        assertTrue(LegacyAmmoRules.shouldDestroyBlock(true, true, 1.0f, 1.0))
        assertFalse(LegacyAmmoRules.shouldDestroyBlock(true, false, 0.3f, 1.0))
        assertFalse(LegacyAmmoRules.shouldDestroyBlock(false, true, 0.3f, 1.0))
        assertFalse(LegacyAmmoRules.shouldDestroyBlock(true, true, -1.0f, 1.0))
        assertFalse(LegacyAmmoRules.shouldDestroyBlock(true, true, 1.5f, 1.0))
    }

    // ---- S2.5 force aim exit ----

    @Test
    fun `force aim exit blocks by reload or bolt flags`() {
        assertTrue(LivingEntityAim.aimBlocked(true, true, false, false))
        assertTrue(LivingEntityAim.aimBlocked(false, false, true, true))
        assertFalse(LivingEntityAim.aimBlocked(true, false, true, false))
        assertFalse(LivingEntityAim.aimBlocked(false, true, false, true))
        assertFalse(LivingEntityAim.aimBlocked(false, false, false, false))
    }
}
