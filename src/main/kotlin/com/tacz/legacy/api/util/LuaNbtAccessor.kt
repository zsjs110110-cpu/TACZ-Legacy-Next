package com.tacz.legacy.api.util

import net.minecraft.item.ItemStack
import net.minecraft.nbt.NBTTagCompound

/**
 * 简单的 NBT 包装，供 Lua 脚本受限访问当前枪械物品的 NBT 数据。
 *
 * 对齐上游 `com.tacz.guns.api.util.LuaNbtAccessor`（1.2.0）：只暴露基本类型读写与子
 * compound，不提供数组/列表等复杂类型。原始 [NBTTagCompound] 是 private 字段，
 * 不直接进入脚本能力面（API-04：不能暴露原始实体/NBT/反射；上游 `nbt()` 的原始
 * 返回面在此收窄——宿主不需要它，脚本更不应拿到）。
 *
 * 与原版的差异（安全/健壮性，均不扩大能力）：
 * - [from] 遇到无 tag 物品时创建并挂载空 compound，保证脚本写入可持久化，避免原版
 *   `new LuaNbtAccessor(null)` 后首次访问即 NPE。
 */
public class LuaNbtAccessor(private val tag: NBTTagCompound) {

    public fun contains(key: String): Boolean = tag.hasKey(key)

    public fun contains(key: String, type: Int): Boolean = tag.hasKey(key, type)

    public fun newCompoundTag(): LuaNbtAccessor = LuaNbtAccessor(NBTTagCompound())

    public fun getInt(key: String): Int = tag.getInteger(key)

    public fun getDouble(key: String): Double = tag.getDouble(key)

    public fun getFloat(key: String): Float = tag.getFloat(key)

    public fun getLong(key: String): Long = tag.getLong(key)

    public fun getString(key: String): String = tag.getString(key)

    /** 保留上游签名（显式传入 compound）；语义即 [NBTTagCompound.getBoolean]。 */
    public fun getBoolean(nbt: NBTTagCompound, key: String): Boolean = nbt.getBoolean(key)

    public fun getCompound(key: String): LuaNbtAccessor? {
        if (!tag.hasKey(key, TYPE_COMPOUND)) {
            return null
        }
        return LuaNbtAccessor(tag.getCompoundTag(key))
    }

    public fun putInt(key: String, value: Int) {
        tag.setInteger(key, value)
    }

    public fun putDouble(key: String, value: Double) {
        tag.setDouble(key, value)
    }

    public fun putFloat(key: String, value: Float) {
        tag.setFloat(key, value)
    }

    public fun putLong(key: String, value: Long) {
        tag.setLong(key, value)
    }

    public fun putString(key: String, value: String) {
        tag.setString(key, value)
    }

    public fun putBoolean(key: String, value: Boolean) {
        tag.setBoolean(key, value)
    }

    /**
     * 向当前 compound 写入一个新的子 compound。
     * 脚本侧用 [newCompoundTag] 创建空包装后填充。
     */
    public fun putCompound(key: String, value: LuaNbtAccessor?) {
        if (value != null) {
            tag.setTag(key, value.tag)
        }
    }

    public companion object {
        // 1.12 NBTTagCompound.TAG_COMPOUND
        private const val TYPE_COMPOUND: Int = 10

        @JvmStatic
        public fun from(stack: ItemStack): LuaNbtAccessor {
            val existing = stack.tagCompound
            if (existing != null) {
                return LuaNbtAccessor(existing)
            }
            val created = NBTTagCompound()
            stack.tagCompound = created
            return LuaNbtAccessor(created)
        }

        @JvmStatic
        public fun from(nbt: NBTTagCompound): LuaNbtAccessor = LuaNbtAccessor(nbt)
    }
}
