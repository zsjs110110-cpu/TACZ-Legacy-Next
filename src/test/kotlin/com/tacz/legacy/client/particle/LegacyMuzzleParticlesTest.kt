package com.tacz.legacy.client.particle

import com.google.gson.JsonArray
import com.google.gson.JsonParser
import com.tacz.legacy.client.resource.pojo.display.gun.MuzzleFlash
import com.tacz.legacy.client.resource.pojo.display.gun.SmokeDirectionData
import net.minecraft.util.math.Vec3d
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * S4.4：枪口焰/烟 pojo 与方向解析单测（上游 SmokeDirectionData/MuzzleFlash 逐字段语义）。
 */
class LegacyMuzzleParticlesTest {

    private fun parse(element: String) = com.google.gson.JsonParser().parse(element)

    // ---------- A03：动画粒子 effect id 白名单规范 ----------

    @Test
    fun `animation effect id normalizes namespace and case`() {
        assertEquals("tacz:muzzle_flash", LegacyMuzzleParticles.normalizeAnimationEffectId("tacz:muzzle_flash"))
        assertEquals("tacz:muzzle_flash_smoke", LegacyMuzzleParticles.normalizeAnimationEffectId("TACZ:Muzzle_Flash_Smoke"))
        // 缺 namespace 时补 tacz:
        assertEquals("tacz:muzzle_flash", LegacyMuzzleParticles.normalizeAnimationEffectId("muzzle_flash"))
        assertEquals("tacz:muzzle_flash_smoke", LegacyMuzzleParticles.normalizeAnimationEffectId("  muzzle_flash_smoke  "))
        // 空串不补 namespace（走不支持分支）
        assertEquals("", LegacyMuzzleParticles.normalizeAnimationEffectId("   "))
        // 其他 namespace 保持原样（不会被误当内置定义）
        assertEquals("zz_pack:custom_smoke", LegacyMuzzleParticles.normalizeAnimationEffectId("zz_pack:custom_smoke"))
    }

    // ---------- SmokeDirectionData.parseDirections ----------

    @Test
    fun `single direction normalizes to one entry`() {
        val dirs = SmokeDirectionData.parseDirections(parse("[0, 0, -1]"))
        assertNotNull(dirs)
        assertEquals(1, dirs!!.size)
        assertFloatArray(floatArrayOf(0f, 0f, -1f), dirs[0])
    }

    @Test
    fun `multiple directions normalize each vector`() {
        val dirs = SmokeDirectionData.parseDirections(parse("[[0, 2.0, 0], [0, 0, -0.5]]"))
        assertNotNull(dirs)
        assertEquals(2, dirs!!.size)
        assertFloatArray(floatArrayOf(0f, 1f, 0f), dirs[0])
        assertFloatArray(floatArrayOf(0f, 0f, -1f), dirs[1])
    }

    @Test
    fun `directions cap at max four`() {
        val json = JsonArray().apply {
            repeat(5) { add(parse("[0, 0, -1]") as com.google.gson.JsonElement) }
        }
        val dirs = SmokeDirectionData.parseDirections(json)
        assertNotNull(dirs)
        assertEquals(SmokeDirectionData.MAX_DIRECTIONS, dirs!!.size)
    }

    @Test
    fun `invalid directions return null wholesale`() {
        assertNull(SmokeDirectionData.parseDirections(null))
        assertNull(SmokeDirectionData.parseDirections(parse("[]")))
        assertNull(SmokeDirectionData.parseDirections(parse("[0, 0]")))
        assertNull(SmokeDirectionData.parseDirections(parse("[0, 0, 0]")))
        assertNull(SmokeDirectionData.parseDirections(parse("[1, 2]")))
        assertNull(SmokeDirectionData.parseDirections(parse("[\"a\", 0, -1]")))
        assertNull(SmokeDirectionData.parseDirections(parse("[[0, 1, 0], [0, 0, 0]]")))
    }

    // ---------- SmokeDirectionData.parseSpread / parseSpreadAngle ----------

    @Test
    fun `spread falls back to default when missing or invalid`() {
        assertEquals(SmokeDirectionData.DEFAULT_SPREAD, SmokeDirectionData.parseSpread(null), 0f)
        assertEquals(SmokeDirectionData.DEFAULT_SPREAD, SmokeDirectionData.parseSpread(-0.1f), 0f)
        assertEquals(SmokeDirectionData.DEFAULT_SPREAD, SmokeDirectionData.parseSpread(Float.NaN), 0f)
        assertEquals(0.5f, SmokeDirectionData.parseSpread(0.5f), 0f)
        assertEquals(0f, SmokeDirectionData.parseSpread(0f), 0f)
    }

    @Test
    fun `spread angle falls back when out of range`() {
        assertEquals(SmokeDirectionData.DEFAULT_SPREAD_ANGLE, SmokeDirectionData.parseSpreadAngle(null), 0f)
        assertEquals(SmokeDirectionData.DEFAULT_SPREAD_ANGLE, SmokeDirectionData.parseSpreadAngle(181f), 0f)
        assertEquals(SmokeDirectionData.DEFAULT_SPREAD_ANGLE, SmokeDirectionData.parseSpreadAngle(-1f), 0f)
        assertEquals(45f, SmokeDirectionData.parseSpreadAngle(45f), 0f)
    }

    // ---------- SmokeDirectionData.parse（角度模式）----------

    @Test
    fun `angle directions map to unit model vectors`() {
        // plane=0, out=0 → +x（右）；直角组合各分量
        val dirs = SmokeDirectionData.parseDirections(parse("[{\"plane_angle\": 0, \"out_angle\": 0}]"))
        assertNull(dirs) // parseDirections 只吃向量写法；角度写法走 parse()
        val config = SmokeDirectionData.parse(
            parse("[{\"plane_angle\": 0, \"out_angle\": 0}, {\"plane_angle\": 90, \"out_angle\": 0}, {\"plane_angle\": 0, \"out_angle\": 90}]"),
            null,
            null,
            null,
        )
        assertNotNull(config)
        assertTrue(config!!.angleMode)
        assertEquals(3, config.directions.size)
        assertFloatArray(floatArrayOf(1f, 0f, 0f), config.directions[0])
        assertFloatArray(floatArrayOf(0f, 1f, 0f), config.directions[1])
        assertFloatArray(floatArrayOf(0f, 0f, -1f), config.directions[2])
        assertEquals(SmokeDirectionData.DEFAULT_SPREAD_ANGLE, config.spread, 0f)
    }

    @Test
    fun `angle degrees out of range are rejected`() {
        assertNull(SmokeDirectionData.parse(parse("[{\"plane_angle\": 181, \"out_angle\": 0}]"), null, null, null))
        assertNull(SmokeDirectionData.parse(parse("[{\"plane_angle\": 0, \"out_angle\": 91}]"), null, null, null))
        assertNull(SmokeDirectionData.parse(parse("[{\"plane_angle\": 0}]"), null, null, null))
    }

    @Test
    fun `parse prefers angle mode and falls back to vectors`() {
        val byAngle = SmokeDirectionData.parse(parse("[{\"plane_angle\": 90, \"out_angle\": 0}]"), 30f, parse("[0, 0, -1]"), 0.2f)
        assertNotNull(byAngle)
        assertTrue(byAngle!!.angleMode)
        assertEquals(30f, byAngle.spread, 0f)
        val byVector = SmokeDirectionData.parse(null, null, parse("[0, 0, -1]"), 0.2f)
        assertNotNull(byVector)
        assertFalse(byVector!!.angleMode)
        assertEquals(0.2f, byVector.spread, 0f)
        assertNull(SmokeDirectionData.parse(null, null, null, null))
    }

    // ---------- MuzzleFlash pojo 默认值 / clamp / json 解析 ----------

    @Test
    fun `muzzle flash defaults keep legacy quad flash`() {
        val flash = MuzzleFlash()
        assertEquals(MuzzleFlash.Type.DEFAULT, flash.type)
        assertFalse(flash.isRenew)
        assertEquals(15, flash.flashLightLevel)
        assertEquals(1.0f, flash.initialSpeedScale, 0f)
        assertEquals(0f, flash.smokeParticleCount, 0f)
        assertEquals(0f, flash.smokeScale, 0f)
        assertNotNull(flash.firstPersonFlashId)
        assertNotNull(flash.firstPersonSmokeId)
        assertNotNull(flash.thirdPersonFlashId)
        assertNotNull(flash.thirdPersonSmokeId)
    }

    @Test
    fun `muzzle flash json parses renew fields`() {
        val json = """
        {
          "type": "renew",
          "flash_light_level": 20,
          "initial_speed_scale": 1.5,
          "smoke_particle_count": 6.5,
          "smoke_scale": 2.0,
          "smoke_direction": [0, 1, 0],
          "smoke_spread": 0.2
        }
        """.trimIndent()
        val flash = com.google.gson.Gson().fromJson(json, MuzzleFlash::class.java)
        assertTrue(flash.isRenew)
        assertEquals(15, flash.flashLightLevel) // clamp 0..15
        assertEquals(1.5f, flash.initialSpeedScale, 0f)
        assertEquals(6.5f, flash.smokeParticleCount, 0f)
        assertEquals(2.0f, flash.smokeScale, 0f)
        val dirs = flash.smokeDirections
        assertNotNull(dirs)
        assertFloatArray(floatArrayOf(0f, 1f, 0f), dirs!![0])
        assertEquals(0.2f, flash.smokeSpread, 0f)
    }

    @Test
    fun `muzzle flash clamps non finite values`() {
        val flash = MuzzleFlash()
        val bad = com.google.gson.Gson().fromJson(
            "{\"flash_light_level\": -3, \"initial_speed_scale\": NaN, \"smoke_particle_count\": -Infinity}",
            MuzzleFlash::class.java,
        )
        assertEquals(0, bad.flashLightLevel)
        assertEquals(1.0f, bad.initialSpeedScale, 0f)
        assertEquals(0f, bad.smokeParticleCount, 0f)
    }

    @Test
    fun `explicit null particle ids disable generation`() {
        val flash = com.google.gson.Gson().fromJson(
            "{\"type\": \"renew\", \"first_person_flash\": null, \"first_person_smoke\": null}",
            MuzzleFlash::class.java,
        )
        assertTrue(flash.isRenew)
        assertNull(flash.firstPersonFlashId)
        assertNull(flash.firstPersonSmokeId)
        assertNotNull(flash.thirdPersonFlashId)
    }

    // ---------- LegacyMuzzleParticles.smokeDirection（模型空间 → 世界空间映射）----------

    @Test
    fun `model forward maps to look direction`() {
        val config = SmokeDirectionData.Config(arrayOf(floatArrayOf(0f, 0f, -1f)), 0f, false)
        val look = Vec3d(0.0, 0.0, 1.0)
        val dir = LegacyMuzzleParticles.smokeDirection(config, look)
        assertEquals(0.0, dir.x, 1.0e-6)
        assertEquals(0.0, dir.y, 1.0e-6)
        assertEquals(1.0, dir.z, 1.0e-6)
    }

    @Test
    fun `model up stays up and model right maps against look`() {
        val up = SmokeDirectionData.Config(arrayOf(floatArrayOf(0f, 1f, 0f)), 0f, false)
        val look = Vec3d(0.0, 0.0, 1.0)
        assertEquals(0.0, LegacyMuzzleParticles.smokeDirection(up, look).x, 1.0e-6)
        assertEquals(1.0, LegacyMuzzleParticles.smokeDirection(up, look).y, 1.0e-6)

        // 面向 +z 时模型 +x（右）映射到世界 -x（玩家右手侧）
        val right = SmokeDirectionData.Config(arrayOf(floatArrayOf(1f, 0f, 0f)), 0f, false)
        val mapped = LegacyMuzzleParticles.smokeDirection(right, look)
        assertEquals(-1.0, mapped.x, 1.0e-6)
        assertEquals(0.0, mapped.y, 1.0e-6)
        assertEquals(0.0, mapped.z, 1.0e-6)
    }

    @Test
    fun `no config spawns uniform unit directions`() {
        repeat(32) {
            val dir = LegacyMuzzleParticles.smokeDirection(null, Vec3d(0.0, 0.0, 1.0))
            val length = Math.sqrt(dir.x * dir.x + dir.y * dir.y + dir.z * dir.z)
            assertEquals(1.0, length, 1.0e-4)
        }
    }

    @Test
    fun `angle mode samples stay inside configured cone`() {
        // CL10：角度模式 spread=20° → 采样方向与主方向夹角不超过 20°（数值容差 0.05°）。
        val config = SmokeDirectionData.Config(arrayOf(floatArrayOf(0f, 0f, -1f)), 20f, true)
        val look = Vec3d(0.0, 0.0, 1.0)
        repeat(256) {
            val dir = LegacyMuzzleParticles.smokeDirection(config, look)
            assertEquals(1.0, dir.length(), 1.0e-4)
            val dot = dir.dotProduct(look).coerceIn(-1.0, 1.0)
            val degrees = Math.toDegrees(Math.acos(dot))
            assertTrue("cone angle $degrees", degrees <= 20.05)
        }
    }

    @Test
    fun `vector mode spread stays bounded and normalized`() {
        val config = SmokeDirectionData.Config(arrayOf(floatArrayOf(0f, 0f, -1f)), 0.2f, false)
        val look = Vec3d(0.0, 0.0, 1.0)
        repeat(128) {
            val dir = LegacyMuzzleParticles.smokeDirection(config, look)
            assertEquals(1.0, dir.length(), 1.0e-4)
        }
    }

    private fun assertFloatArray(expected: FloatArray, actual: FloatArray) {
        assertEquals("长度", expected.size, actual.size)
        for (i in expected.indices) {
            assertEquals("分量 $i", expected[i], actual[i], 1.0e-5f)
        }
    }
}
