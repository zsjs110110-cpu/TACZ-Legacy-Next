package com.tacz.legacy.common.resource

import org.luaj.vm2.Globals
import org.luaj.vm2.LuaValue

/**
 * Lua 沙盒加固（S9 安全修复，安全记录 2026-11-12 F01）。
 *
 * 背景：两个脚本环境（客户端 display 脚本 [com.tacz.legacy.client.resource.TACZClientAssetManager]、
 * 服务端数据脚本 [TACZDataScriptManager]）此前加载完整 LuaJ PackageLib 后仅置空 dofile/loadfile
 * 两个全局名——但 `require` 走的是 PackageLib 的底层搜索器表 `package.searchers`，
 * 默认含 [preload, 本地 Lua 文件, Java 类] 三个搜索器：
 * `require("os")` / `require("io")` / `require("luajava")` 可借 Java 类搜索器
 * 把系统库重新装回脚本环境（文件访问、进程执行、类绑定入口），沙盒失效。
 *
 * 修复：把搜索器表截断为仅剩第 1 个（preload 搜索器）。
 * 枪包脚本的合法 require 全部走 package.preload——
 * 客户端环境把已加载脚本表预注册进 preload（跨脚本引用），数据环境把全部脚本源码 loader
 * 预注册进 preload——截断不影响正常枪包兼容性，只堵系统库回装路径。
 *
 * 复核时不要"优化"回完整 PackageLib：一旦恢复文件/Java 类搜索器，F01 即复发。
 */
internal object LuaSandbox {

    /**
     * 把 `require` 的搜索器收窄为仅 preload。
     * 必须在 `PackageLib` 已加载、且脚本开始执行前调用（两处环境的 globals 构造尾部）。
     */
    fun hardenRequireToPreload(globals: Globals) {
        val pkg = globals.get("package")
        val oldSearchers = pkg.get("searchers")
        val searchers = LuaValue.tableOf()
        // 索引 1 是 preload 搜索器（LuaJ PackageLib 的固定次序：preload → 文件 → Java 类）。
        searchers.set(1, oldSearchers.get(1))
        pkg.set("searchers", searchers)
        // 防御：searchpath 依赖文件搜索器语义，沙盒内一并收回（找不到也不该暴露路径探测能力）。
        pkg.set("searchpath", LuaValue.NIL)
    }
}
