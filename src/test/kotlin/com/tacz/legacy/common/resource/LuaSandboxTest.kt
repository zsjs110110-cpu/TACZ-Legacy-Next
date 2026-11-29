package com.tacz.legacy.common.resource

import org.junit.Assert.assertFalse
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
 * S9 F01 回归（安全记录 2026-11-12）：require 不得恢复系统库，合法 preload require 保持可用。
 *
 * 复现对象：与本工程两个脚本环境同构的 globals（完整 PackageLib + dofile/loadfile 置空），
 * 实验只断言能力可达性，不调用任何文件/网络/进程接口。
 */
class LuaSandboxTest {

    private fun secureGlobals(): Globals {
        val g = Globals()
        g.load(JseBaseLib())
        g.load(PackageLib())
        g.load(TableLib())
        g.load(StringLib())
        g.load(JseMathLib())
        LuaC.install(g)
        g.set("dofile", LuaValue.NIL)
        g.set("loadfile", LuaValue.NIL)
        return g
    }

    /**
     * 修复前基线确认：未加固时 searchers 表含文件/Java 类搜索器 + searchpath 可用——
     * F01 的实际威胁面（本工程 JseBaseLib 构造下 os/io 从未直装，文档实验的
     * "require 从 package.loaded 缓存恢复"路径不存在；真实缺陷=文件搜索器可加载
     * 任意本地 .lua、Java 类搜索器可达 luaj.package.* 类、searchpath 可探测文件路径）。
     */
    @Test
    fun `未加固时搜索器含文件与Java类入口 - F01 缺陷基线`() {
        val g = secureGlobals()
        val searchers = g.get("package").get("searchers")
        val hasFileSearcher = !searchers.get(2).isnil()
        val hasJavaSearcher = !searchers.get(3).isnil()
        val hasSearchpath = !g.get("package").get("searchpath").isnil()
        assertTrue("F01 基线失效：文件搜索器不在（LuaJ 行为变了？）", hasFileSearcher)
        assertTrue("F01 基线失效：Java 类搜索器不在", hasJavaSearcher)
        assertTrue("F01 基线失效：searchpath 不可用", hasSearchpath)
    }

    /** 加固后：require("os")/("io")/("luajava") 全部报错，不再恢复。 */
    @Test
    fun `加固后 require 系统库被拒绝`() {
        val g = secureGlobals()
        LuaSandbox.hardenRequireToPreload(g)
        for (mod in listOf("os", "io", "luajava")) {
            val result = runCatching {
                g.load("return type(require('$mod'))").call().checkjstring()
            }
            assertTrue("加固后 require('$mod') 仍可达：${result.getOrNull()}",
                result.isFailure || result.getOrNull() == "nil")
        }
        // 全局 os/io/luajava 依然不存在（本来就没直装）
        assertTrue(g.get("os").isnil())
        assertTrue(g.get("io").isnil())
        assertTrue(g.get("luajava").isnil())
    }

    /** 加固后：package.preload 预注册的合法枪包脚本模块照常 require（兼容性不回退）。 */
    @Test
    fun `加固后 preload 合法 require 仍然可用`() {
        val g = secureGlobals()
        LuaSandbox.hardenRequireToPreload(g)
        // 模拟客户端/数据环境的 preload 预注册
        g.get("package").get("preload").set("tacz_demo_lib", object : org.luaj.vm2.lib.ZeroArgFunction() {
            override fun call(): LuaValue {
                val t = LuaValue.tableOf()
                t.set("answer", LuaValue.valueOf(42))
                return t
            }
        })
        val out = g.load("local m = require('tacz_demo_lib'); return m.answer").call()
        assertTrue("合法 require 失败：$out", out.toint() == 42)
    }

    /** dofile/loadfile 仍置空（既有沙盒语义保留）。 */
    @Test
    fun `dofile 与 loadfile 保持不可用`() {
        val g = secureGlobals()
        LuaSandbox.hardenRequireToPreload(g)
        assertTrue(g.get("dofile").isnil())
        assertTrue(g.get("loadfile").isnil())
    }

    /** 搜索器表只剩 preload 一项：文件/Java 类搜索器摘除。 */
    @Test
    fun `搜索器表只剩 preload 一项`() {
        val g = secureGlobals()
        LuaSandbox.hardenRequireToPreload(g)
        val searchers = g.get("package").get("searchers")
        assertTrue("searchers 表不存在（PackageLib 变更？）", !searchers.isnil())
        assertTrue("第 2 个搜索器（文件）仍存在", searchers.get(2).isnil())
        assertTrue("第 3 个搜索器（Java 类）仍存在", searchers.get(3).isnil())
        assertFalse("preload 搜索器丢了——合法 require 会挂", searchers.get(1).isnil())
        assertTrue("searchpath 未收回", g.get("package").get("searchpath").isnil())
    }
}
