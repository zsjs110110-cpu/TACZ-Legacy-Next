package com.tacz.legacy.api

import net.minecraft.entity.EntityLivingBase
import net.minecraft.entity.ai.attributes.IAttribute
import net.minecraft.entity.ai.attributes.IAttributeInstance
import net.minecraft.entity.ai.attributes.RangedAttribute

/**
 * TaCZ Legacy 自定义实体属性（对齐上游 init/ModAttributes）。
 *
 * 1.12 无 Forge 属性注册表/EntityAttributeModificationEvent：
 * - 属性实例由 [com.tacz.legacy.common.event.LegacyEntityDamageEvent] 在
 *   EntityJoinWorldEvent 时对全部 EntityLivingBase 幂等注册（等价上游"全部实体类型 add"）；
 * - 未注册实体的 [getBulletResistance] 返回 0（等价上游 getAttribute 返回 null 时跳过乘法）。
 *
 * 第三方/内置包消费方式：`LegacyModAttributes.ensureRegistered(entity)` 拿实例后
 * applyPermanentModifier 等标准 IAttributeInstance API 调整抗性（0..1）。
 */
public object LegacyModAttributes {

    /** 子弹伤害抗性：0 = 无抗性（默认），1 = 完全免疫（RangedAttribute 值域钳制 [0,1]）。
     * 1.12.2 构造签名 = (parent IAttribute, unloc name, default, min, max)；无父属性传 null。 */
    @JvmField
    public val BULLET_RESISTANCE: IAttribute =
        RangedAttribute(null, "attribute.name.tacz.bullet_resistance", 0.0, 0.0, 1.0)

    /** 取实体当前子弹抗性（未注册 = 0.0，对齐上游"getAttribute null → 跳过"）。 */
    @JvmStatic
    public fun getBulletResistance(entity: EntityLivingBase): Double =
        entity.getEntityAttribute(BULLET_RESISTANCE)?.attributeValue ?: 0.0

    /** 确保属性已注册并返回实例（幂等；已注册时返回既有实例）。 */
    @JvmStatic
    public fun ensureRegistered(entity: EntityLivingBase): IAttributeInstance =
        entity.getEntityAttribute(BULLET_RESISTANCE)
            ?: entity.getAttributeMap().registerAttribute(BULLET_RESISTANCE)
}
