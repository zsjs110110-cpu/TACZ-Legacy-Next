package com.tacz.legacy.api.util

import net.minecraft.entity.EntityLivingBase
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.util.DamageSource
import net.minecraft.util.text.ITextComponent
import net.minecraft.util.text.TextComponentString
import net.minecraft.util.text.TextComponentTranslation

/**
 * 开枪实体的受限工具包装，供 Lua 脚本使用。
 *
 * 对齐上游 `com.tacz.guns.api.util.LuaEntityAccessor`（1.2.0）：只暴露发消息、
 * 读血量、通用伤害与文本组件构造；原始实体对象是 private 字段，不直接进入脚本
 * 能力面（API-04；上游 record 的 `entity()` 访问器在此收窄）。
 */
public class LuaEntityAccessor(private val entity: EntityLivingBase) {

    public fun sendSystemMessage(message: ITextComponent) {
        entity.sendMessage(message)
    }

    /** 仅玩家有 action bar；非玩家实体静默忽略（对齐上游 `instanceof Player` 判断）。 */
    public fun sendActionBar(message: ITextComponent) {
        (entity as? EntityPlayer)?.sendStatusMessage(message, true)
    }

    public fun getHealth(): Float = entity.health

    /** 通用伤害源，与上游 `damageSources().generic()` 对应。 */
    public fun hurt(amount: Float): Boolean = entity.attackEntityFrom(DamageSource.GENERIC, amount)

    public fun literal(text: String): ITextComponent = TextComponentString(text)

    public fun translatable(key: String): ITextComponent = TextComponentTranslation(key)

    public fun translatable(key: String, vararg components: ITextComponent): ITextComponent =
        TextComponentTranslation(key, *components)
}
