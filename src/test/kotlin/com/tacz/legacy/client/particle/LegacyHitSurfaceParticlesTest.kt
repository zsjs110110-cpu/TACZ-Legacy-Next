package com.tacz.legacy.client.particle

import com.google.gson.Gson
import com.tacz.legacy.client.resource.pojo.display.ammo.AmmoDisplay
import com.tacz.legacy.client.resource.pojo.display.ammo.HitSurfaceParticle
import com.tacz.legacy.client.resource.pojo.display.gun.GunDisplay
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/**
 * S4.5 命中表面特效配置化：pojo clamp/优先级/粒子名 1.12 等价解析/数量语义 单测。
 */
class LegacyHitSurfaceParticlesTest {
    private val gson = Gson()

    private fun particle(json: String): HitSurfaceParticle = gson.fromJson(json, HitSurfaceParticle::class.java)

    // ---- pojo clamp（对齐上游 HitSurfaceParticle getter）----

    @Test
    fun `count clamps to 0-32 and defaults to 1`() {
        assertEquals(1, particle("{}").count)
        assertEquals(32, particle("""{"count": 99}""").count)
        assertEquals(0, particle("""{"count": -5}""").count)
    }

    @Test
    fun `count_range overrides count_min and count_max`() {
        val p = particle("""{"count": 7, "count_min": 2, "count_max": 5, "count_range": [10, 12]}""")
        assertEquals(10, p.countMin)
        assertEquals(12, p.countMax)
    }

    @Test
    fun `count_min and count_max fall back to count and clamp`() {
        val p = particle("""{"count": 4, "count_min": 99, "count_max": -3}""")
        assertEquals(32, p.countMin)
        assertEquals(0, p.countMax)
        val fallback = particle("""{"count": 4}""")
        assertEquals(4, fallback.countMin)
        assertEquals(4, fallback.countMax)
    }

    @Test
    fun `life time clamps to 1-200`() {
        assertEquals(20, particle("{}").lifeTime)
        assertEquals(200, particle("""{"life_time": 999}""").lifeTime)
        assertEquals(1, particle("""{"life_time": 0}""").lifeTime)
    }

    @Test
    fun `offsets speeds and spread clamp to upstream bounds`() {
        assertEquals(0.03f, particle("{}").surfaceOffset, 1e-6f)
        assertEquals(1.0f, particle("""{"surface_offset": 5}""").surfaceOffset, 1e-6f)
        assertEquals(0.0f, particle("""{"random_offset": -1}""").randomOffset, 1e-6f)
        assertEquals(0.08f, particle("{}").normalSpeed, 1e-6f)
        assertEquals(2.0f, particle("""{"normal_speed": 9}""").normalSpeed, 1e-6f)
        assertEquals(30.0f, particle("{}").spreadAngle, 1e-6f)
        assertEquals(89.0f, particle("""{"spread_angle": 120}""").spreadAngle, 1e-6f)
    }

    // ---- randomCount（对齐上游）----

    @Test
    fun `random count swaps inverted bounds and returns min when equal`() {
        val p = particle("""{"count_min": 5, "count_max": 2}""")
        val random = Random(42L)
        repeat(50) {
            val value = LegacyHitSurfaceParticles.randomCount(random, p)
            assertTrue("应在 [2,5] 内: $value", value in 2..5)
        }
        val equal = particle("""{"count_min": 3, "count_max": 3}""")
        assertEquals(3, LegacyHitSurfaceParticles.randomCount(Random(1L), equal))
    }

    // ---- resolveParticle（1.12 等价解析）----

    @Test
    fun `block and falling dust resolve to state param particles`() {
        val block = LegacyHitSurfaceParticles.resolveParticle(particle("""{"name": "minecraft:block"}"""), 1234)
        assertTrue(block is LegacyHitSurfaceParticles.ResolvedParticle.StateParam)
        assertEquals(1234, (block as LegacyHitSurfaceParticles.ResolvedParticle.StateParam).stateId)

        val falling = LegacyHitSurfaceParticles.resolveParticle(particle("""{"name": "minecraft:falling_dust"}"""), 42)
        assertTrue(falling is LegacyHitSurfaceParticles.ResolvedParticle.StateParam)
        assertEquals(42, (falling as LegacyHitSurfaceParticles.ResolvedParticle.StateParam).stateId)
    }

    @Test
    fun `dust resolves to redstone color with default or configured color`() {
        val default = LegacyHitSurfaceParticles.resolveParticle(particle("""{"name": "minecraft:dust"}"""), 0)
        assertTrue(default is LegacyHitSurfaceParticles.ResolvedParticle.RedstoneColor)
        val dc = default as LegacyHitSurfaceParticles.ResolvedParticle.RedstoneColor
        assertArrayEquals(floatArrayOf(1.0f, 0.35f, 0.1f), floatArrayOf(dc.r, dc.g, dc.b), 1e-6f)

        val colored = LegacyHitSurfaceParticles.resolveParticle(particle("""{"name": "minecraft:dust", "color": "#336699"}"""), 0)
        val cc = colored as LegacyHitSurfaceParticles.ResolvedParticle.RedstoneColor
        assertEquals(0x33 / 255f, cc.r, 1e-4f)
        assertEquals(0x66 / 255f, cc.g, 1e-4f)
        assertEquals(0x99 / 255f, cc.b, 1e-4f)
    }

    @Test
    fun `argument form item and unknown names resolve to null`() {
        // A02 后 dust 参数形式有桥接（见 dust argument form 测试），未知带参名仍 null
        assertNull(LegacyHitSurfaceParticles.resolveParticle(particle("""{"name": "minecraft:smoke 1 2 3"}"""), 0))
        assertNull(LegacyHitSurfaceParticles.resolveParticle(particle("""{"name": "minecraft:item"}"""), 0))
        assertNull(LegacyHitSurfaceParticles.resolveParticle(particle("""{"name": "tacz:not_a_particle"}"""), 0))
        assertNull(LegacyHitSurfaceParticles.resolveParticle(particle("""{}"""), 0))
    }

    // ---- A02：dust 参数形式桥接（parseDustArgumentForm）----

    @Test
    fun `dust argument form parses rgb with optional size`() {
        val three = LegacyHitSurfaceParticles.resolveParticle(particle("""{"name": "minecraft:dust 1 0.35 0.1"}"""), 0)
        assertTrue(three is LegacyHitSurfaceParticles.ResolvedParticle.RedstoneColor)
        val c3 = three as LegacyHitSurfaceParticles.ResolvedParticle.RedstoneColor
        assertEquals(1.0f, c3.r, 1e-6f)
        assertEquals(0.35f, c3.g, 1e-6f)
        assertEquals(0.1f, c3.b, 1e-6f)

        val four = LegacyHitSurfaceParticles.resolveParticle(particle("""{"name": "minecraft:dust 0.2 0.4 0.6 2.5"}"""), 0)
        val c4 = four as LegacyHitSurfaceParticles.ResolvedParticle.RedstoneColor
        assertEquals(0.2f, c4.r, 1e-6f)
        assertEquals(0.4f, c4.g, 1e-6f)
        assertEquals(0.6f, c4.b, 1e-6f)
    }

    @Test
    fun `dust color transition argument form takes from color`() {
        val seven = LegacyHitSurfaceParticles.resolveParticle(particle("""{"name": "minecraft:dust_color_transition 0.9 0.5 0.1 0.2 0.1 0.05 1.0"}"""), 0)
        val c7 = seven as LegacyHitSurfaceParticles.ResolvedParticle.RedstoneColor
        assertEquals(0.9f, c7.r, 1e-6f)
        assertEquals(0.5f, c7.g, 1e-6f)
        assertEquals(0.1f, c7.b, 1e-6f)

        val six = LegacyHitSurfaceParticles.resolveParticle(particle("""{"name": "minecraft:dust_color_transition 0 1 0.5 1 0 0"}"""), 0)
        val c6 = six as LegacyHitSurfaceParticles.ResolvedParticle.RedstoneColor
        assertEquals(0.0f, c6.r, 1e-6f)
        assertEquals(1.0f, c6.g, 1e-6f)
        assertEquals(0.5f, c6.b, 1e-6f)
    }

    @Test
    fun `dust argument form rejects invalid inputs`() {
        assertNull(LegacyHitSurfaceParticles.parseDustArgumentForm("minecraft:dust 1 2"))           // 参数不足
        assertNull(LegacyHitSurfaceParticles.parseDustArgumentForm("minecraft:dust 1 0.5 0.2 1 9")) // 参数过多
        assertNull(LegacyHitSurfaceParticles.parseDustArgumentForm("minecraft:dust 1.5 0 0"))      // 越界（>1）
        assertNull(LegacyHitSurfaceParticles.parseDustArgumentForm("minecraft:dust -0.1 0 0"))     // 越界（<0）
        assertNull(LegacyHitSurfaceParticles.parseDustArgumentForm("minecraft:dust red green blue")) // 非数字
        assertNull(LegacyHitSurfaceParticles.parseDustArgumentForm("minecraft:smoke 1 0 0"))       // 非 dust 系
        assertNull(LegacyHitSurfaceParticles.parseDustArgumentForm("minecraft:dust_color_transition 0.5 0.5 0.5")) // 6 色形式参数不足
        assertNull(LegacyHitSurfaceParticles.parseDustArgumentForm("minecraft:item 1 2 3"))        // item 不支持
    }

    @Test
    fun `vanilla particle names resolve via enum lookup`() {
        val smoke = LegacyHitSurfaceParticles.resolveParticle(particle("""{"name": "minecraft:smoke"}"""), 0)
        assertTrue(smoke is LegacyHitSurfaceParticles.ResolvedParticle.Simple)
        val cloud = LegacyHitSurfaceParticles.resolveParticle(particle("""{"name": "cloud"}"""), 0)
        assertTrue(cloud is LegacyHitSurfaceParticles.ResolvedParticle.Simple)
    }

    // ---- colorOrDefault ----

    @Test
    fun `color or default parses hex and falls back on blank or invalid`() {
        val parsed = LegacyHitSurfaceParticles.colorOrDefault("#336699")
        assertArrayEquals(floatArrayOf(0x33 / 255f, 0x66 / 255f, 0x99 / 255f), parsed, 1e-4f)
        assertArrayEquals(LegacyHitSurfaceParticles.DEFAULT_DUST_COLOR, LegacyHitSurfaceParticles.colorOrDefault(null), 1e-6f)
        assertArrayEquals(LegacyHitSurfaceParticles.DEFAULT_DUST_COLOR, LegacyHitSurfaceParticles.colorOrDefault("  "), 1e-6f)
        assertArrayEquals(LegacyHitSurfaceParticles.DEFAULT_DUST_COLOR, LegacyHitSurfaceParticles.colorOrDefault("not-a-color"), 1e-6f)
    }

    // ---- 三级优先级（对齐上游 getDisplayParticles / enable_bullet_hole）----

    private fun gunDisplayWithAmmo(json: String): GunDisplay = gson.fromJson("""{"ammo": $json}""", GunDisplay::class.java)

    private fun ammoDisplay(json: String): AmmoDisplay = gson.fromJson(json, AmmoDisplay::class.java)

    @Test
    fun `bullet hole priority gun ammo overrides ammo display then default true`() {
        assertTrue(LegacyHitSurfaceParticles.resolveBulletHoleEnabled(null, null))
        assertFalse(LegacyHitSurfaceParticles.resolveBulletHoleEnabled(null, ammoDisplay("""{"enable_bullet_hole": false}""")))
        assertFalse(LegacyHitSurfaceParticles.resolveBulletHoleEnabled(gunDisplayWithAmmo("""{"enable_bullet_hole": false}"""), ammoDisplay("""{"enable_bullet_hole": true}""")))
        assertTrue(LegacyHitSurfaceParticles.resolveBulletHoleEnabled(gunDisplayWithAmmo("""{"enable_bullet_hole": true}"""), null))
        // gun ammo 段存在但未配置 -> 回落 ammo display
        assertFalse(LegacyHitSurfaceParticles.resolveBulletHoleEnabled(gunDisplayWithAmmo("""{}"""), ammoDisplay("""{"enable_bullet_hole": false}""")))
    }

    @Test
    fun `hit surface particles priority gun ammo overrides ammo display`() {
        assertNull(LegacyHitSurfaceParticles.resolveHitSurfaceParticles(null, null))
        assertNull(LegacyHitSurfaceParticles.resolveHitSurfaceParticles(gunDisplayWithAmmo("""{}"""), ammoDisplay("""{}""")))

        val ammoOnly = LegacyHitSurfaceParticles.resolveHitSurfaceParticles(null, ammoDisplay("""{"hit_surface_particles": [{"name": "minecraft:dust"}]}"""))
        assertNotNull(ammoOnly)
        assertEquals(1, ammoOnly!!.size)

        val gunOverride = LegacyHitSurfaceParticles.resolveHitSurfaceParticles(
            gunDisplayWithAmmo("""{"hit_surface_particles": [{"name": "minecraft:dust"}, {"name": "minecraft:smoke"}]}"""),
            ammoDisplay("""{"hit_surface_particles": [{"name": "minecraft:lava"}]}"""),
        )
        assertEquals(2, gunOverride!!.size)
    }

    @Test
    fun `hit block particle count defaults to 3 and clamps to 32`() {
        assertEquals(3, LegacyHitSurfaceParticles.resolveHitBlockParticleCount(null))
        assertEquals(3, LegacyHitSurfaceParticles.resolveHitBlockParticleCount(ammoDisplay("""{}""")))
        assertEquals(12, LegacyHitSurfaceParticles.resolveHitBlockParticleCount(ammoDisplay("""{"hit_block_particle_count": 12}""")))
        assertEquals(32, LegacyHitSurfaceParticles.resolveHitBlockParticleCount(ammoDisplay("""{"hit_block_particle_count": 999}""")))
        assertEquals(0, LegacyHitSurfaceParticles.resolveHitBlockParticleCount(ammoDisplay("""{"hit_block_particle_count": -4}""")))
    }

    // ---- AmmoDisplay / GunAmmo pojo 解析（新字段）----

    @Test
    fun `ammo display parses new hit fields`() {
        val display = ammoDisplay(
            """
            {
                "hit_surface_particles": [{"name": "minecraft:dust", "count": 2}],
                "hit_block_particle_count": 8,
                "enable_bullet_hole": false
            }
            """.trimIndent(),
        )
        assertEquals(8, display.hitBlockParticleCount)
        assertEquals(java.lang.Boolean.FALSE, display.bulletHoleEnabled)
        assertEquals(1, display.hitSurfaceParticles!!.size)
        assertEquals("minecraft:dust", display.hitSurfaceParticles!![0].name)
    }

    @Test
    fun `gun ammo parses nullable override fields`() {
        val empty = gson.fromJson("{}", com.tacz.legacy.client.resource.pojo.display.gun.GunAmmo::class.java)
        assertNull(empty.hitSurfaceParticles)
        assertNull(empty.bulletHoleEnabled)

        val full = gson.fromJson(
            """{"hit_surface_particles": [{"name": "minecraft:lava"}], "enable_bullet_hole": false}""",
            com.tacz.legacy.client.resource.pojo.display.gun.GunAmmo::class.java,
        )
        assertEquals(1, full.hitSurfaceParticles!!.size)
        assertEquals(java.lang.Boolean.FALSE, full.bulletHoleEnabled)
    }

    // ---- CL14 弹孔基色（上游 BulletHoleParticle L60-75）----

    @Test
    fun `bullet hole color defaults to white and parses hex forms`() {
        assertEquals(0xFFFFFF, LegacyHitSurfaceParticles.resolveBulletHoleColor(null, null))
        assertEquals(0xFF8888, LegacyHitSurfaceParticles.resolveBulletHoleColor(null, ammoDisplay("""{"tracer_color": "#FF8888"}""")))
        assertEquals(0xFF4732, LegacyHitSurfaceParticles.resolveBulletHoleColor(null, ammoDisplay("""{"tracer_color": "0xFF4732"}""")))
        assertEquals(0x50B060, LegacyHitSurfaceParticles.resolveBulletHoleColor(null, ammoDisplay("""{"tracer_color": "50B060"}""")))
    }

    @Test
    fun `bullet hole color gun ammo tracer overrides ammo display and invalid falls back`() {
        assertEquals(
            0x112233,
            LegacyHitSurfaceParticles.resolveBulletHoleColor(
                gunDisplayWithAmmo("""{"tracer_color": "#112233"}"""),
                ammoDisplay("""{"tracer_color": "#445566"}"""),
            ),
        )
        // gun_ammo 段存在但未配置 tracer_color -> 回落 ammo display
        assertEquals(
            0x445566,
            LegacyHitSurfaceParticles.resolveBulletHoleColor(
                gunDisplayWithAmmo("""{}"""),
                ammoDisplay("""{"tracer_color": "#445566"}"""),
            ),
        )
        assertEquals(0xFFFFFF, LegacyHitSurfaceParticles.resolveBulletHoleColor(null, ammoDisplay("""{"tracer_color": "not-a-color"}""")))
    }
}
