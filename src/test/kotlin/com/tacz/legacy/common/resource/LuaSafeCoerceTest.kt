package com.tacz.legacy.common.resource

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.luaj.vm2.Globals
import org.luaj.vm2.LuaValue
import org.luaj.vm2.compiler.LuaC
import org.luaj.vm2.lib.PackageLib
import org.luaj.vm2.lib.StringLib
import org.luaj.vm2.lib.TableLib
import org.luaj.vm2.lib.jse.JseBaseLib
import org.luaj.vm2.lib.jse.JseMathLib

/**
 * S9 F02 回归（安全记录 2026-11-12）：Java 对象桥不得暴露反射入口，域方法保持可用。
 *
 * 实验只断言能力可达性与正常方法语义，不调用任何文件/网络/进程接口。
 */
class LuaSafeCoerceTest {

    /** 模拟游戏 API 对象：公有域方法 + 返回嵌套对象（检验递归包装）。 */
    @Suppress("unused")
    class DemoApi {
        fun getAnswer(): Int = 42
        fun getName(): String = "tacz"
        fun getSelf(): DemoApi = this
        fun add(a: Int, b: Int): Int = a + b
        fun listValues(): List<String> = listOf("a", "b")
    }

    private fun scriptGlobals(api: Any?): Globals {
        val g = Globals()
        g.load(JseBaseLib())
        g.load(PackageLib())
        g.load(TableLib())
        g.load(StringLib())
        g.load(JseMathLib())
        LuaC.install(g)
        LuaSandbox.hardenRequireToPreload(g)
        g.set("api", LuaSafeCoerce.coerce(api))
        return g
    }

    /** F02 核心：getClass 不暴露——反射链第一步即断。 */
    @Test
    fun `getClass 不可达`() {
        val g = scriptGlobals(DemoApi())
        assertTrue(g.load("return api.getClass").call().isnil())
        assertTrue(g.load("return api['getClass']").call().isnil())
    }

    /** Object 层其余方法同样不暴露。 */
    @Test
    fun `Object 层方法全部不可达`() {
        val g = scriptGlobals(DemoApi())
        for (m in listOf("hashCode", "equals", "toString", "wait", "notify", "notifyAll")) {
            val v = g.load("return api.$m").call()
            assertTrue("$m 泄露了：$v", v.isnil())
        }
    }

    /** 域方法照常可用（兼容性）。 */
    @Test
    fun `域方法与参数正常`() {
        val g = scriptGlobals(DemoApi())
        assertEquals(42, g.load("return api:getAnswer()").call().toint())
        assertEquals("tacz", g.load("return api:getName()").call().tojstring())
        assertEquals(7, g.load("return api:add(3, 4)").call().toint())
    }

    /** 返回值递归包装：嵌套对象拿到的仍是 SafeUserdata，getClass 依然 nil。 */
    @Test
    fun `返回对象递归包装无反射入口`() {
        val g = scriptGlobals(DemoApi())
        // 注意 getClass 是取值不是调用（带括号会变成 call nil）。
        assertTrue(g.load("return api:getSelf().getClass").call().isnil())
        assertEquals(42, g.load("return api:getSelf():getAnswer()").call().toint())
    }

    /** 集合转 Lua 表：元素直通为 Lua 值，长度/内容正确。 */
    @Test
    fun `List 转Lua表元素直通`() {
        val g = scriptGlobals(DemoApi())
        val len = g.load("local t = api:listValues(); return #t").call().toint()
        assertEquals(2, len)
        assertEquals("a", g.load("local t = api:listValues(); return t[1]").call().tojstring())
        assertEquals("b", g.load("local t = api:listValues(); return t[2]").call().tojstring())
    }

    /** 原生类型直通（String/Number/Boolean/null），无 userdata 面。 */
    @Test
    fun `原生值直通`() {
        assertTrue(LuaSafeCoerce.coerce("x").isstring())
        assertTrue(LuaSafeCoerce.coerce(3).isnumber())
        assertTrue(LuaSafeCoerce.coerce(true).isboolean())
        assertTrue(LuaSafeCoerce.coerce(null).isnil())
        assertTrue(LuaSafeCoerce.coerce(LuaValue.valueOf(1)).isnumber())
    }

    /** 与默认 coerce 的对照差异：默认桥 getClass 可达（证明本包装确实是收窄而非等价替换）。 */
    @Test
    fun `默认桥对照 getClass 可达 - F02 基线`() {
        val g = Globals()
        g.load(JseBaseLib())
        LuaC.install(g)
        val ud = org.luaj.vm2.lib.jse.CoerceJavaToLua.coerce(DemoApi())
        g.set("api", ud)
        val cls = g.load("return api:getClass()").call()
        assertTrue("F02 基线失效：默认桥 getClass 不可达（LuaJ 行为变了？）", !cls.isnil())
    }

    // =================================================================
    // API-05：Lua 桥分派契约 —— 继承方法可达、同名重载按类型/arity 分派、
    // varargs、nil 参数、方法体异常不被吞、无匹配重载报方法名。
    // =================================================================

    open class DemoBase {
        fun inherited(): String = "base"
    }

    class Left {
        fun tag(): String = "L"
    }

    class Right {
        fun tag(): String = "R"
    }

    @Suppress("unused")
    class DispatchApi : DemoBase() {
        fun choose(value: Left): String = "left"
        fun choose(value: Right): String = "right"
        fun choose(value: Int): String = "int:$value"

        fun join(prefix: String, vararg parts: String): String = prefix + parts.joinToString("")

        fun describe(value: Left?): String = if (value == null) "nil" else "left"

        fun boom(): String = throw IllegalStateException("boom")
    }

    class StaticApi {
        companion object {
            @JvmStatic
            fun make(): String = "made"
        }
    }

    private fun dispatchGlobals(api: Any): Globals {
        val g = scriptGlobals(api)
        g.set("left", LuaSafeCoerce.coerce(Left()))
        g.set("right", LuaSafeCoerce.coerce(Right()))
        return g
    }

    /** 继承自非 Object 父类的公有方法可达（旧实现如此，API-05 只修正文档口径）。 */
    @Test
    fun `继承的公有方法可达`() {
        val g = scriptGlobals(DispatchApi())
        assertEquals("base", g.load("return api:inherited()").call().tojstring())
    }

    /** 同名重载按实参 userdata 类型选择，而不是 associateBy(name) 任意保留一个。 */
    @Test
    fun `同名重载按参数类型分派`() {
        val g = dispatchGlobals(DispatchApi())
        assertEquals("left", g.load("return api:choose(left)").call().tojstring())
        assertEquals("right", g.load("return api:choose(right)").call().tojstring())
        assertEquals("int:7", g.load("return api:choose(7)").call().tojstring())
    }

    /** varargs 方法：固定参数 + 变长尾参逐项转换。 */
    @Test
    fun `varargs 方法可调用`() {
        val g = scriptGlobals(DispatchApi())
        assertEquals("xab", g.load("return api:join('x', 'a', 'b')").call().tojstring())
        assertEquals("x", g.load("return api:join('x')").call().tojstring())
    }

    /** nil 传给可空对象形参 → Java null，不判为类型错误。 */
    @Test
    fun `nil 参数传给对象形参`() {
        val g = scriptGlobals(DispatchApi())
        assertEquals("nil", g.load("return api:describe(nil)").call().tojstring())
    }

    /** 方法体自身异常必须原样抛出，不能被当成“重载不匹配”吞掉或换候选。 */
    @Test
    fun `方法体异常原样传播`() {
        val g = scriptGlobals(DispatchApi())
        val failure = org.junit.Assert.assertThrows(IllegalStateException::class.java) {
            g.load("return api:boom()").call()
        }
        assertEquals("boom", failure.message)
    }

    /** 无匹配重载：抛带方法名与实参个数的 LuaError。 */
    @Test
    fun `无匹配重载报方法名`() {
        val g = dispatchGlobals(DispatchApi())
        val failure = org.junit.Assert.assertThrows(org.luaj.vm2.LuaError::class.java) {
            g.load("return api:choose({}, {})").call()
        }
        assertTrue("错误信息缺少方法名: ${failure.message}", failure.message!!.contains("choose"))
    }

    /** public static（@JvmStatic）方法仍可达，与 LuaJ 默认桥能力面一致。 */
    @Test
    fun `静态方法可达`() {
        val g = scriptGlobals(StaticApi())
        assertEquals("made", g.load("return api:make()").call().tojstring())
    }
}
