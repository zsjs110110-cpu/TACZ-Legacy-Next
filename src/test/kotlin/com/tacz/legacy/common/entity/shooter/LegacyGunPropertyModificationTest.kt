package com.tacz.legacy.common.entity.shooter

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.tacz.legacy.common.resource.GunCombatData
import com.tacz.legacy.common.resource.TACZGunDataDefinition
import com.tacz.legacy.common.resource.TACZDataScriptManager
import com.tacz.legacy.common.resource.TACZRuntimeSnapshot
import net.minecraft.init.Bootstrap
import net.minecraft.util.ResourceLocation
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * B1 / A01：LegacyGunPropertyModification 动态属性链测试
 * （上游 ModernKineticGunItem.modifyProperty L316-340 等价）。
 *
 * 通过反射把带 dataScripts 的快照注入 TACZGunPackRuntimeRegistry 单例，
 * 验证：脚本改值生效、未定义属性回退、异常回退、nil 回退、类型错误回退、
 * 无脚本枪保持基线。测试结束把快照还原为 EMPTY 并清脚本缓存，不污染其他测试。
 */
class LegacyGunPropertyModificationTest {
    private val scriptId = ResourceLocation("tacz_test", "prop_mod")
    private val scriptSource = """
        return {
          ["bullet_gravity"] = function(api, id, value) return 9.9 end,
          ["bullet_life"] = function(api, id, value) return 2.5 end,
          ["knockback"] = function(api, id, value) return nil end,
          ["damage"] = function(api, id, value) error("boom") end,
          ["pierce"] = function(api, id, value) return "not a number" end,
          ["explode_enabled"] = function(api, id, value) return true end,
        }
    """.trimIndent()

    private var savedSnapshot: TACZRuntimeSnapshot? = null

    @Before
    fun setUp() {
        Bootstrap.register()
        savedSnapshot = currentRegistrySnapshot()
        installRegistrySnapshot(
            currentRegistrySnapshot().copy(
                dataScripts = mapOf(scriptId to scriptSource),
            ),
        )
        TACZDataScriptManager.reload()
    }

    @After
    fun tearDown() {
        installRegistrySnapshot(savedSnapshot ?: TACZRuntimeSnapshot.EMPTY)
        TACZDataScriptManager.reload()
    }

    private fun gunDataWithScript(): GunCombatData {
        val json = JsonParser().parse("""
        {
            "bolt": "open_bolt",
            "rpm": 600,
            "script": "tacz_test:prop_mod",
            "bullet": { "damage": 5.0, "speed": 100.0 }
        }
        """.trimIndent()).asJsonObject
        val def = TACZGunDataDefinition(
            raw = json,
            ammoId = ResourceLocation("tacz", "rifle"),
            ammoAmount = 30,
            extendedMagAmmoAmount = null,
            roundsPerMinute = 600,
            weight = 2.0f,
            aimTime = 0.3f,
            allowAttachmentTypes = emptyList(),
        )
        return GunCombatData.fromRawJson(json, def)
    }

    private fun gunDataWithoutScript(): GunCombatData {
        val json = JsonParser().parse("""
        {
            "bolt": "open_bolt",
            "rpm": 600,
            "bullet": { "damage": 5.0, "speed": 100.0 }
        }
        """.trimIndent()).asJsonObject
        val def = TACZGunDataDefinition(
            raw = json,
            ammoId = ResourceLocation("tacz", "rifle"),
            ammoAmount = 30,
            extendedMagAmmoAmount = null,
            roundsPerMinute = 600,
            weight = 2.0f,
            aimTime = 0.3f,
            allowAttachmentTypes = emptyList(),
        )
        return GunCombatData.fromRawJson(json, def)
    }

    /** 脚本不读 api 字段时，反射直接实例化即可（lateinit 字段不被触碰）。 */
    private fun bareApi(): TACZGunScriptAPI =
        TACZGunScriptAPI::class.java.getDeclaredConstructor().newInstance()

    @Test
    fun `script modifies bullet gravity and life`() {
        val api = bareApi()
        val gunData = gunDataWithScript()
        val m = LegacyGunPropertyModification
        assertEquals(9.9f, m.modifyFloat(api, gunData, m.BULLET_GRAVITY, 0.05f), 1e-4f)
        assertEquals(2.5f, m.modifyFloat(api, gunData, m.BULLET_LIFE, 10f), 1e-4f)
    }

    @Test
    fun `script modifies explode enabled boolean`() {
        val api = bareApi()
        val gunData = gunDataWithScript()
        val m = LegacyGunPropertyModification
        assertTrue(m.modifyBoolean(api, gunData, m.EXPLODE_ENABLED, false))
    }

    @Test
    fun `undefined property falls back to original`() {
        val api = bareApi()
        val gunData = gunDataWithScript()
        val m = LegacyGunPropertyModification
        assertEquals(0.75f, m.modifyFloat(api, gunData, m.BULLET_FRICTION, 0.75f), 1e-4f)
    }

    @Test
    fun `nil return falls back to original`() {
        val api = bareApi()
        val gunData = gunDataWithScript()
        val m = LegacyGunPropertyModification
        assertEquals(1.25f, m.modifyFloat(api, gunData, m.KNOCKBACK, 1.25f), 1e-4f)
    }

    @Test
    fun `script error falls back to original`() {
        val api = bareApi()
        val gunData = gunDataWithScript()
        val m = LegacyGunPropertyModification
        assertEquals(6.0f, m.modifyFloat(api, gunData, m.DAMAGE, 6.0f), 1e-4f)
    }

    @Test
    fun `wrong type return falls back to original`() {
        val api = bareApi()
        val gunData = gunDataWithScript()
        val m = LegacyGunPropertyModification
        assertEquals(2, m.modifyInt(api, gunData, m.PIERCE, 2))
    }

    @Test
    fun `gun without script keeps baseline values`() {
        val api = bareApi()
        val gunData = gunDataWithoutScript()
        val m = LegacyGunPropertyModification
        assertEquals(0.05f, m.modifyFloat(api, gunData, m.BULLET_GRAVITY, 0.05f), 1e-4f)
        assertEquals(10f, m.modifyFloat(api, gunData, m.BULLET_LIFE, 10f), 1e-4f)
        assertFalse(m.modifyBoolean(api, gunData, m.EXPLODE_ENABLED, false))
        assertEquals(2, m.modifyInt(api, gunData, m.PIERCE, 2))
    }

    // ------------------------------------------------------------------
    // 单例快照注入（反射）
    // ------------------------------------------------------------------

    private fun currentRegistrySnapshot(): TACZRuntimeSnapshot {
        val registry = Class.forName("com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry")
        val field = registry.getDeclaredField("snapshot").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        return field.get(null) as TACZRuntimeSnapshot
    }

    private fun installRegistrySnapshot(snapshot: TACZRuntimeSnapshot) {
        val registry = Class.forName("com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry")
        val field = registry.getDeclaredField("snapshot").apply { isAccessible = true }
        field.set(null, snapshot)
    }
}
