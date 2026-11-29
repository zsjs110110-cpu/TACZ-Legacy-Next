package com.tacz.legacy.common.resource

import org.luaj.vm2.LuaError
import org.luaj.vm2.LuaTable
import org.luaj.vm2.LuaUserdata
import org.luaj.vm2.LuaValue
import org.luaj.vm2.Varargs
import org.luaj.vm2.lib.VarArgFunction
import org.luaj.vm2.lib.jse.CoerceLuaToJava
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * Lua Java 对象安全包装（S9 安全修复，安全记录 2026-11-12 F02；API-05 契约修正）。
 *
 * 背景：此前各脚本回调用 [org.luaj.vm2.lib.jse.CoerceJavaToLua.coerce] 把
 * 完整 Java 上下文对象（api / context / this）交给 Lua——LuaJ 默认对象桥暴露
 * 对象的全部公有方法**含 `getClass`**，脚本可沿 `obj:getClass():forName(...)`
 * 反射链取得任意 JVM 类（Runtime.exec 等），脚本权限边界失效。
 *
 * 修复：本包装按以下规则替代默认 coerce——
 * 1. 原生 Lua 值 / String / Number / Boolean → 直接 Lua 值（无对象面）；
 * 2. List / Map → 转 Lua 表，元素/值递归包装；
 * 3. 其它任意对象 → [SafeUserdata]：方法访问走白名单查找——
 *    暴露**该类及其非 Object 父类声明的全部公有方法**（`Class#getMethods`，含 public
 *    static，与 LuaJ 默认桥的可达范围一致；这一点与旧注释“仅自身声明”不符，API-05 修正），
 *    过滤 [java.lang.Object] 全部方法与 [FORBIDDEN_METHODS] 名单以及 synthetic/bridge
 *    方法，查不到返回 nil。
 * 4. 同名重载不再按名折叠：保留全部候选，调用时按**实参个数**（含 varargs）筛选，
 *    先按 Lua 值类型与形参类型做兼容性预检（LuaJ 的 CoerceLuaToJava 会把 userdata
 *    静默转成 0/false，不能单独用于重载选择），再逐个尝试转换，取第一个兼容的候选；
 *    都失败抛带方法名/参数个数的 [LuaError]（API-05）。
 *
 * 效果：`obj:getClass()` 为 nil（反射入口断链）；`obj:getWorld()`（若 API 有）
 * 暴露的仍是游戏语义方法而非 JVM 逃逸面；嵌套对象同规则逐层收窄。
 *
 * 兼容性：继承的公有域方法照常可达（与旧实现实际行为一致，只修正文档口径）；
 * 受影响的只有 Object 方法、synthetic 方法与反射入口。
 * 未覆盖：两个重载形参类型都能接受同一实参时，仍按反射返回顺序取第一个（与 LuaJ
 * 默认桥的“首个可调用”策略同类）；调用方不应依赖该歧义顺序。
 */
internal object LuaSafeCoerce {

    /** Object 层方法一律不暴露（getClass 是 F02 的反射根入口；其余无游戏语义）。 */
    private val FORBIDDEN_METHODS = setOf(
        "getClass", "hashCode", "equals", "toString", "wait", "notify", "notifyAll",
    )

    /** 每类缓存一次可暴露的方法表（name → 重载列表），线程封闭构造后只读。 */
    private val methodCache = HashMap<Class<*>, Map<String, List<Method>>>()

    /** 等价 CoerceJavaToLua.coerce 的对外入口，但对象走 [SafeUserdata]。Java 侧以静态方式调用。 */
    @JvmStatic
    @Synchronized
    fun coerce(value: Any?): LuaValue = when (value) {
        null -> LuaValue.NIL
        is LuaValue -> value
        is String -> LuaValue.valueOf(value)
        is Boolean -> LuaValue.valueOf(value)
        is Int -> LuaValue.valueOf(value)
        is Long -> LuaValue.valueOf(value.toDouble())
        is Float -> LuaValue.valueOf(value.toDouble())
        is Double -> LuaValue.valueOf(value)
        is List<*> -> {
            val t = LuaTable()
            value.forEachIndexed { i, e -> t.set(i + 1, coerce(e)) }
            t
        }
        is Map<*, *> -> {
            val t = LuaTable()
            value.forEach { (k, v) -> t.set(coerce(k), coerce(v)) }
            t
        }
        else -> SafeUserdata(value)
    }

    /**
     * 白名单 userdata：仅暴露宿主类公有方法（非 Object），返回值递归包装。
     *
     * LuaJ 的 userdata 不走 metatable __index 分派——方法访问直接落在
     * [LuaUserdata] 子类的 get()（参照 LuaJ 自带 JavaInstance 的实现路径），
     * 所以这里必须 override get 而不是挂 __index。
     */
    internal class SafeUserdata(private val obj: Any) : LuaUserdata(obj) {

        override fun get(key: LuaValue): LuaValue {
            val name = key.optjstring(null) ?: return LuaValue.NIL
            val overloads = exposedMethods(obj.javaClass)[name] ?: return LuaValue.NIL
            val host = obj
            return object : VarArgFunction() {
                override fun invoke(args: Varargs): Varargs = invokeWhitelisted(name, overloads, args, host)
            }
        }
    }

    /**
     * 冒号调用 self 在 args.arg1()：把 arg2..argN 映射到方法形参。
     * 同名重载按实参个数筛选后逐个尝试转换；方法体自身抛出的异常不触发换重载。
     */
    private fun invokeWhitelisted(name: String, overloads: List<Method>, args: Varargs, host: Any): Varargs {
        val argc = args.narg() - 1
        if (argc < 0) {
            throw LuaError("bad method call: '$name' missing self")
        }
        var lastFailure: LuaError? = null
        for (method in overloads) {
            if (!acceptsArity(method, argc)) {
                continue
            }
            val javaArgs = try {
                coerceArguments(method, args, argc)
            } catch (failure: LuaError) {
                lastFailure = failure
                continue
            }
            try {
                val target = if (Modifier.isStatic(method.modifiers)) null else host
                return coerce(method.invoke(target, *javaArgs))
            } catch (e: InvocationTargetException) {
                val cause = e.targetException
                // 不换重载：方法体异常是真实执行错误，不能被当成“类型不匹配”吞掉
                throw cause as? RuntimeException ?: cause as? Error ?: LuaError(cause)
            }
        }
        throw lastFailure
            ?: LuaError("bad method call: no overload of '$name' accepts $argc argument(s)")
    }

    private fun acceptsArity(method: Method, argc: Int): Boolean {
        val parameterCount = method.parameterTypes.size
        return if (method.isVarArgs) argc >= parameterCount - 1 else argc == parameterCount
    }

    private fun coerceArguments(method: Method, args: Varargs, argc: Int): Array<Any?> {
        val types = method.parameterTypes
        val fixedCount = if (method.isVarArgs) types.size - 1 else types.size
        val javaArgs = arrayOfNulls<Any?>(types.size)
        for (i in 0 until fixedCount) {
            javaArgs[i] = coerceOne(method, i, args.arg(i + 2), types[i])
        }
        if (method.isVarArgs) {
            val componentType = types[types.size - 1].componentType
            val varargs = java.lang.reflect.Array.newInstance(componentType, argc - fixedCount)
            for (i in fixedCount until argc) {
                java.lang.reflect.Array.set(varargs, i - fixedCount, coerceOne(method, i, args.arg(i + 2), componentType))
            }
            javaArgs[types.size - 1] = varargs
        }
        return javaArgs
    }

    /** 单个实参转换；类型不兼容抛 [LuaError] 以尝试下一个重载。 */
    private fun coerceOne(method: Method, index: Int, value: LuaValue, target: Class<*>): Any? {
        if (!isLuaCompatible(value, target)) {
            throw LuaError(
                "bad argument #${index + 1} to '${method.name}': " +
                    "${target.simpleName} expected, got ${value.typename()}",
            )
        }
        val coerced = try {
            CoerceLuaToJava.coerce(value, target)
        } catch (failure: Exception) {
            throw LuaError(
                "bad argument #${index + 1} to '${method.name}': " +
                    "${target.simpleName} expected, got ${value.typename()}",
            )
        }
        if (!target.isPrimitive && coerced != null && !target.isInstance(coerced)) {
            throw LuaError(
                "bad argument #${index + 1} to '${method.name}': " +
                    "${target.simpleName} expected, got ${value.typename()}",
            )
        }
        return coerced
    }

    /**
     * Lua 值类型与 Java 形参类型的兼容性预检。
     *
     * 必要性：LuaJ 的 [CoerceLuaToJava] 按“尽力转换”实现——userdata 传给数值形参会
     * 静默得到 0、传给布尔形参得到 false，因此不能单靠转换失败来排除重载。
     */
    private fun isLuaCompatible(value: LuaValue, target: Class<*>): Boolean {
        if (value.isnil()) {
            return !target.isPrimitive
        }
        val type = if (target.isPrimitive) boxedType(target) else target
        return when {
            LuaValue::class.java.isAssignableFrom(type) -> true
            type == Any::class.java -> true
            type.isArray -> true
            Number::class.java.isAssignableFrom(type) -> value.isnumber()
            type == Boolean::class.javaObjectType -> value.isboolean()
            CharSequence::class.java.isAssignableFrom(type) ->
                value.isstring() || value.isnumber() || value.isboolean()
            type == Character::class.javaObjectType -> value.isstring() && value.tojstring().length == 1
            type.isEnum -> value.isstring()
            else -> value.isuserdata() && type.isInstance(value.touserdata())
        }
    }

    private fun boxedType(primitive: Class<*>): Class<*> = when (primitive) {
        Int::class.javaPrimitiveType -> Int::class.javaObjectType
        Long::class.javaPrimitiveType -> Long::class.javaObjectType
        Short::class.javaPrimitiveType -> Short::class.javaObjectType
        Byte::class.javaPrimitiveType -> Byte::class.javaObjectType
        Float::class.javaPrimitiveType -> Float::class.javaObjectType
        Double::class.javaPrimitiveType -> Double::class.javaObjectType
        Boolean::class.javaPrimitiveType -> Boolean::class.javaObjectType
        Char::class.javaPrimitiveType -> Char::class.javaObjectType
        else -> primitive
    }

    /** 类的全部公有方法（过滤 Object 层、禁用名单与编译器合成方法）。 */
    @Synchronized
    private fun exposedMethods(type: Class<*>): Map<String, List<Method>> =
        methodCache.getOrPut(type) {
            type.methods
                .filter {
                    Modifier.isPublic(it.modifiers) &&
                        it.declaringClass != Object::class.java &&
                        it.name !in FORBIDDEN_METHODS &&
                        !it.isBridge &&
                        !it.isSynthetic
                }
                .onEach { m ->
                    // public 方法也可能声明在非 public 类（内部类/测试替身）里，
                    // 跨包反射调用需要可达性修正——与 CoerceJavaToLua 的行为对齐；
                    // 白名单集合本身不变（仍然只有类自身/父类的 public 方法）。
                    if (!m.isAccessible) runCatching { m.isAccessible = true }
                }
                .groupBy { it.name }
        }
}
