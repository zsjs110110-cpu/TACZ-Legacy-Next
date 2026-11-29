package com.tacz.legacy.client.animation.statemachine

import com.tacz.legacy.api.client.animation.AnimationController
import com.tacz.legacy.api.client.animation.AnimationListenerSupplier
import com.tacz.legacy.api.client.animation.statemachine.LuaStateMachineFactory
import com.tacz.legacy.api.vmlib.LuaAnimationConstant
import com.tacz.legacy.api.vmlib.LuaGunAnimationConstant
import com.tacz.legacy.api.vmlib.LuaLibrary
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Test
import org.luaj.vm2.Globals
import org.luaj.vm2.LuaTable
import org.luaj.vm2.LuaValue
import org.luaj.vm2.compiler.LuaC
import org.luaj.vm2.lib.Bit32Lib
import org.luaj.vm2.lib.PackageLib
import org.luaj.vm2.lib.TableLib
import org.luaj.vm2.lib.jse.CoerceJavaToLua
import org.luaj.vm2.lib.jse.JseBaseLib
import org.luaj.vm2.lib.jse.JseMathLib

class GunAnimationStateContextLuaExposureTest {
    private val luaLibraries: List<LuaLibrary> = listOf(LuaAnimationConstant(), LuaGunAnimationConstant())

    @Test
    fun `default state machine context methods are exposed to lua`() {
        val scriptText = readScriptText(DEFAULT_STATE_MACHINE_PATH)

        val methods = Regex("context:(\\w+)\\(")
            .findAll(scriptText)
            .map { it.groupValues[1] }
            .toSortedSet()

        val luaContext = CoerceJavaToLua.coerce(GunAnimationStateContext())

        methods.forEach { methodName ->
            assertFalse(
                "Lua context method '$methodName' is missing from GunAnimationStateContext exposure",
                luaContext.get(methodName).isnil(),
            )
        }
    }

    @Test
    fun `default state machine shoot transition invokes popShellFrom`() {
        val context = RecordingGunAnimationStateContext()
        val stateMachine = createStateMachine(loadScriptTable(DEFAULT_STATE_MACHINE_PATH))

        stateMachine.setContext(context)
        stateMachine.initialize()
        stateMachine.trigger(GunAnimationConstant.INPUT_DRAW)
        stateMachine.trigger(GunAnimationConstant.INPUT_SHOOT)

        assertEquals(listOf(0), context.poppedShellIndices)
    }

    @Test
    fun `fn evolys shoot transition invokes popShellFrom`() {
        // 1.2.0 包的 fn_evolys 状态机 require tacz_default_state_machine_v2；同时预载 v1/v2 以兼容两种写法。
        val defaultScript = loadScriptTable(DEFAULT_STATE_MACHINE_PATH)
        val v2Script = loadScriptTable(V2_STATE_MACHINE_PATH)
        val context = RecordingGunAnimationStateContext()
        val stateMachine = createStateMachine(
            loadScriptTable(
                FN_EVOLYS_STATE_MACHINE_PATH,
                preloadModules = mapOf(
                    "tacz_default_state_machine" to defaultScript,
                    "tacz_default_state_machine_v2" to v2Script,
                ),
            ),
        )

        stateMachine.setContext(context)
        stateMachine.initialize()
        stateMachine.trigger(GunAnimationConstant.INPUT_DRAW)
        stateMachine.trigger(GunAnimationConstant.INPUT_SHOOT)

        assertEquals(listOf(0), context.poppedShellIndices)
    }

    // ---- S3：v2 状态机与蓄力 API ----

    @Test
    fun `v2 state machine context methods are exposed to lua`() {
        val scriptText = readScriptText(V2_STATE_MACHINE_PATH)

        val methods = Regex("context:(\\w+)\\(")
            .findAll(scriptText)
            .map { it.groupValues[1] }
            .toSortedSet()

        val luaContext = CoerceJavaToLua.coerce(GunAnimationStateContext())

        assertFalse("v2 脚本没有引用任何 context 方法，测试自身失效", methods.isEmpty())
        methods.forEach { methodName ->
            assertFalse(
                "Lua context method '$methodName' is missing from GunAnimationStateContext exposure",
                luaContext.get(methodName).isnil(),
            )
        }
    }

    @Test
    fun `charge api is exposed to lua context`() {
        val luaContext = CoerceJavaToLua.coerce(GunAnimationStateContext())
        listOf("getChargeProgress", "getMaxCharge", "getChargeThreshold", "isCharging").forEach { methodName ->
            assertFalse(
                "Lua context method '$methodName' is missing from GunAnimationStateContext exposure",
                luaContext.get(methodName).isnil(),
            )
        }
    }

    @Test
    fun `charging breaks out of inspect state via INPUT_INSPECT_BREAK_OUT in v1`() {
        assertEquals(listOf(true, false), crossHairHidesOf(DEFAULT_STATE_MACHINE_PATH, charging = true))
    }

    @Test
    fun `charging breaks out of inspect state via INPUT_INSPECT_BREAK_OUT in v2`() {
        assertEquals(listOf(true, false), crossHairHidesOf(V2_STATE_MACHINE_PATH, charging = true))
    }

    @Test
    fun `not charging keeps inspect state in v1`() {
        assertEquals(listOf(true), crossHairHidesOf(DEFAULT_STATE_MACHINE_PATH, charging = false))
    }

    /**
     * S3.5：跑一遍 draw→inspect→update 流程，返回全程的 setShouldHideCrossHair 记录。
     * v1/v2 脚本中只有检视 entry（true）/exit（false）会调用 setShouldHideCrossHair，
     * 因此 [true, false] 表示检视被 INPUT_INSPECT_BREAK_OUT 打断退出，[true] 表示仍在检视。
     */
    private fun crossHairHidesOf(resourcePath: String, charging: Boolean): List<Boolean> {
        val context = ChargingRecordingGunAnimationStateContext(charging)
        val stateMachine = createStateMachine(loadScriptTable(resourcePath))

        stateMachine.setContext(context)
        stateMachine.initialize()
        stateMachine.trigger(GunAnimationConstant.INPUT_DRAW)
        assertEquals("draw 不隐藏准星，进入检视前不应有记录", emptyList<Boolean>(), context.crossHairHides)

        stateMachine.trigger(GunAnimationConstant.INPUT_INSPECT)
        assertEquals("INPUT_INSPECT 后应处于检视态（隐藏准星）", listOf(true), context.crossHairHides)

        stateMachine.update()
        return context.crossHairHides
    }

    /**
     * S3.5：在 [RecordingGunAnimationStateContext] 基础上固定蓄力标志并记录准星隐藏序列——
     * 检视 entry/exit 是 lua 里唯一成对的 setShouldHideCrossHair(true/false) 调用点。
     */
    private class ChargingRecordingGunAnimationStateContext(
        private val charging: Boolean,
    ) : RecordingGunAnimationStateContext() {
        val crossHairHides: MutableList<Boolean> = mutableListOf()

        override fun isCharging(): Boolean = charging

        override fun setShouldHideCrossHair(shouldHideCrossHair: Boolean) {
            crossHairHides += shouldHideCrossHair
            super.setShouldHideCrossHair(shouldHideCrossHair)
        }
    }

    private fun createStateMachine(scriptTable: LuaTable) =
        LuaStateMachineFactory<GunAnimationStateContext>()
            .setController(AnimationController(emptyList(), AnimationListenerSupplier { _, _ -> null }))
            .setLuaScripts(scriptTable)
            .build()

    private fun loadScriptTable(
        resourcePath: String,
        preloadModules: Map<String, LuaTable> = emptyMap(),
    ): LuaTable {
        val globals = createSecureGlobals()
        luaLibraries.forEach { it.install(globals) }
        val preload = globals.get("package").get("preload")
        if (preload is LuaTable) {
            preloadModules.forEach { (moduleName, moduleTable) ->
                preload.set(moduleName, object : org.luaj.vm2.lib.ZeroArgFunction() {
                    override fun call(): LuaValue = moduleTable
                })
            }
        }
        val chunk = globals.load(readScriptText(resourcePath), resourcePath)
        val result = chunk.call().checktable()
        luaLibraries.forEach { it.install(result) }
        return result
    }

    private fun createSecureGlobals(): Globals {
        val globals = Globals()
        globals.load(JseBaseLib())
        globals.load(PackageLib())
        globals.load(Bit32Lib())
        globals.load(TableLib())
        globals.load(org.luaj.vm2.lib.StringLib())
        globals.load(JseMathLib())
        LuaC.install(globals)
        return globals
    }

    private fun readScriptText(resourcePath: String): String =
        javaClass.classLoader
            .getResourceAsStream(resourcePath)
            ?.bufferedReader()
            ?.use { it.readText() }
            ?: error("$resourcePath not found on test classpath")

    private open class RecordingGunAnimationStateContext : GunAnimationStateContext() {
        val poppedShellIndices: MutableList<Int> = mutableListOf()

        /** 检视动画视为"仍在播放"，屏蔽 INPUT_INSPECT_RETREAT 自动退出，只留下蓄力分支生效。 */
        override fun isStopped(track: Int): Boolean = false

        override fun hasBulletInBarrel(): Boolean = true

        override fun isOverHeat(): Boolean = false

        override fun getShootInterval(): Long = 50L

        override fun getAmmoCount(): Int = 30

        override fun getMaxAmmoCount(): Int = 30

        override fun hasAmmoToConsume(): Boolean = true

        override fun getMagExtentLevel(): Int = 0

        override fun getFireMode(): Int = 0

        override fun getAimingProgress(): Float = 0f

        override fun isAiming(): Boolean = false

        override fun getShootCoolDown(): Long = 0L

        override fun getReloadStateType(): Int = 0

        override fun isInputUp(): Boolean = false

        override fun isInputDown(): Boolean = false

        override fun isInputLeft(): Boolean = false

        override fun isInputRight(): Boolean = false

        override fun isInputJumping(): Boolean = false

        override fun isCrawl(): Boolean = false

        override fun isOnGround(): Boolean = true

        override fun isCrouching(): Boolean = false

        override fun shouldSlide(): Boolean = false

        override fun anchorWalkDist() = Unit

        override fun getWalkDist(): Float = 0f

        override fun popShellFrom(index: Int) {
            poppedShellIndices += index
        }
    }

    companion object {
        private const val DEFAULT_STATE_MACHINE_PATH =
            "assets/tacz/custom/tacz_default_gun/assets/tacz/scripts/default_state_machine.lua"
        private const val FN_EVOLYS_STATE_MACHINE_PATH =
            "assets/tacz/custom/tacz_default_gun/assets/tacz/scripts/fn_evolys_state_machine.lua"
        private const val V2_STATE_MACHINE_PATH =
            "assets/tacz/custom/tacz_default_gun/assets/tacz/scripts/default_state_machine_v2.lua"
    }
}