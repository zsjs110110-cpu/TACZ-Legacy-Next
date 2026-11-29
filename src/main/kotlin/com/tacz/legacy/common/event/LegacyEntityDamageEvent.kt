package com.tacz.legacy.common.event

import com.tacz.legacy.api.LegacyModAttributes
import net.minecraft.entity.EntityLivingBase
import net.minecraftforge.event.entity.EntityJoinWorldEvent
import net.minecraftforge.event.entity.living.LivingHurtEvent
import net.minecraftforge.fml.common.eventhandler.EventPriority
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent

/**
 * 子弹伤害 × 子弹抗性（施工图 EV-02，对齐上游 event/EntityDamageEvent）。
 *
 * 上游 1.20：`EntityDamageEvent` 监听 LivingHurtEvent @LOW，source 在 BULLETS_TAG
 * 时 amount × (1 - bullet_resistance)；属性经 EntityAttributeModificationEvent 注册到
 * 全部实体类型（CommonRegistry L41–45）。
 *
 * 1.12 平台适配：
 * - 无 damage type tag 系统 → 本侧子弹伤害源的 damageType 统一为
 *   `tacz_bullet_<namespace>_<path>`（LegacyEntities.createBulletDamageSource），按前缀判定。
 * - 无 EntityAttributeModificationEvent → EntityJoinWorldEvent 对全部 EntityLivingBase
 *   幂等注册属性实例（[com.tacz.legacy.api.LegacyModAttributes.ensureRegistered] 语义）；
 *   未注册（极早期 join 前）= getEntityAttribute null → 跳过乘法，等价上游 null 分支。
 * - LivingHurtEvent 在 1.12 由 EntityLivingBase.damageEntity 在护甲/药水减免之后触发
 *   （ForgeHooks.onLivingHurt），与上游 1.20 同为"护甲后"阶段，抗性乘法顺序一致。
 * - 两段伤害（常规/穿甲）共用 tacz_bullet_ 前缀 → 抗性对两段都生效，对齐上游双源同 tag。
 */
public object LegacyEntityDamageEvent {

    /** 1.12 子弹伤害源的 damageType 前缀（与 LegacyEntities.createBulletDamageSource 一致）。 */
    public const val BULLET_DAMAGE_TYPE_PREFIX: String = "tacz_bullet_"

    @SubscribeEvent(priority = EventPriority.LOW)
    public fun onLivingHurt(event: LivingHurtEvent) {
        if (!event.source.damageType.startsWith(BULLET_DAMAGE_TYPE_PREFIX)) {
            return
        }
        val living = event.entityLiving ?: return
        // 未注册 = 无实例 = 无抗性（对齐上游 getAttribute 返回 null 时跳过）
        val resistance = living.getEntityAttribute(LegacyModAttributes.BULLET_RESISTANCE) ?: return
        // RangedAttribute 钳制 [0,1] → 乘数 ∈ [0,1]；resistance=0 → 原伤害不变
        event.amount = event.amount * (1.0 - resistance.attributeValue).toFloat()
    }

    /**
     * 等价上游 EntityAttributeModificationEvent（全部实体类型）：生物进入世界时注册属性实例。
     * registerAttribute 幂等保护：已有实例（API 先行注册过）不再重复注册。
     */
    @SubscribeEvent
    public fun onEntityJoinWorld(event: EntityJoinWorldEvent) {
        if (event.entity is EntityLivingBase) {
            LegacyModAttributes.ensureRegistered(event.entity as EntityLivingBase)
        }
    }
}
