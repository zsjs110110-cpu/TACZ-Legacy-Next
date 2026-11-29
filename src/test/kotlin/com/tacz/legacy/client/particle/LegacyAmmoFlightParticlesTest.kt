package com.tacz.legacy.client.particle

import com.google.gson.Gson
import com.tacz.legacy.client.resource.pojo.display.ammo.AmmoDisplay
import com.tacz.legacy.client.resource.pojo.display.gun.GunDisplay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * CL16 飞行弹药粒子：配置优先级（gun ammo.particle > ammo particle）与名字解析。
 */
class LegacyAmmoFlightParticlesTest {
    private val gson = Gson()

    private fun gunDisplay(json: String): GunDisplay = gson.fromJson(json, GunDisplay::class.java)

    private fun ammoDisplay(json: String): AmmoDisplay = gson.fromJson(json, AmmoDisplay::class.java)

    @Test
    fun `gun ammo particle overrides ammo display particle`() {
        val gun = gunDisplay("""{"ammo": {"particle": {"name": "minecraft:flame", "count": 2}}}""")
        val ammo = ammoDisplay("""{"particle": {"name": "minecraft:smoke", "count": 5}}""")
        val resolved = LegacyAmmoFlightParticles.resolveFlightParticle(gun, ammo)
        assertEquals("minecraft:flame", resolved!!.name)
        assertEquals(2, resolved.count)

        // gun ammo 段存在但无 particle -> 回落 ammo display
        val gunNoParticle = gunDisplay("""{"ammo": {}}""")
        assertEquals("minecraft:smoke", LegacyAmmoFlightParticles.resolveFlightParticle(gunNoParticle, ammo)!!.name)

        assertNull(LegacyAmmoFlightParticles.resolveFlightParticle(null, null))
        assertNull(LegacyAmmoFlightParticles.resolveFlightParticle(gunDisplay("{}"), ammoDisplay("{}")))
    }

    @Test
    fun `flight particle name resolves through shared 1_12 mapping`() {
        val flame = LegacyHitSurfaceParticles.resolveParticleName("minecraft:flame", null, 0)
        assertTrue(flame is LegacyHitSurfaceParticles.ResolvedParticle.Simple)
        assertEquals(
            net.minecraft.util.EnumParticleTypes.FLAME,
            (flame as LegacyHitSurfaceParticles.ResolvedParticle.Simple).type,
        )

        val block = LegacyHitSurfaceParticles.resolveParticleName("minecraft:block", null, 123)
        assertTrue(block is LegacyHitSurfaceParticles.ResolvedParticle.StateParam)
        assertEquals(123, (block as LegacyHitSurfaceParticles.ResolvedParticle.StateParam).stateId)

        assertNull(LegacyHitSurfaceParticles.resolveParticleName("  ", null, 0))
        assertNull(LegacyHitSurfaceParticles.resolveParticleName("minecraft:item", null, 0))

        // 1.20 -> 1.12 名称别名（内置换弹 40mm "smoke" / RPG "campfire_signal_smoke"）
        val smoke = LegacyHitSurfaceParticles.resolveParticleName("minecraft:smoke", null, 0)
        assertEquals(
            net.minecraft.util.EnumParticleTypes.SMOKE_NORMAL,
            (smoke as LegacyHitSurfaceParticles.ResolvedParticle.Simple).type,
        )
        val campfire = LegacyHitSurfaceParticles.resolveParticleName("minecraft:campfire_signal_smoke", null, 0)
        assertEquals(
            net.minecraft.util.EnumParticleTypes.SMOKE_LARGE,
            (campfire as LegacyHitSurfaceParticles.ResolvedParticle.Simple).type,
        )
        assertNull(LegacyHitSurfaceParticles.resolveParticleName("minecraft:mycelium", null, 0))
    }
}
