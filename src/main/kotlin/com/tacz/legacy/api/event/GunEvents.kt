package com.tacz.legacy.api.event

import net.minecraft.entity.Entity
import net.minecraft.entity.EntityLivingBase
import net.minecraft.item.ItemStack
import net.minecraft.util.DamageSource
import net.minecraft.util.ResourceLocation
import net.minecraftforge.fml.common.eventhandler.Cancelable
import net.minecraftforge.fml.common.eventhandler.Event
import net.minecraftforge.fml.relauncher.Side

/**
 * 扣动扳机时触发（每次扳机仅触发一次，与 [GunFireEvent] 不同）。
 * 与上游 TACZ GunShootEvent 行为保持一致。
 */
@Cancelable
public class GunShootEvent(
    public val shooter: EntityLivingBase,
    public val gunItemStack: ItemStack,
    public val logicalSide: Side,
) : Event()

/**
 * 每发子弹击发时触发（Burst 模式一次扳机可多次触发）。
 * 与上游 TACZ GunFireEvent 行为保持一致。
 */
@Cancelable
public class GunFireEvent(
    public val shooter: EntityLivingBase,
    public val gunItemStack: ItemStack,
    public val logicalSide: Side,
) : Event()

/**
 * 射击成功后触发的通知事件，不可取消（对齐上游 GunFirePostEvent）。
 * 服务端击发后发布，并通过 S2C 让客户端也发布一次 CLIENT 侧事件。
 */
public class GunFirePostEvent(
    public val shooter: EntityLivingBase,
    public val gunItemStack: ItemStack,
    public val logicalSide: Side,
) : Event()

/**
 * 换弹流程结束或被打断后触发一次，不可取消（对齐上游 GunFinishReloadEvent）。
 * 此时弹药已经结算；服务端在换弹状态退出时发布，并通过 S2C 同步给客户端。
 */
public class GunFinishReloadEvent(
    public val entity: EntityLivingBase,
    public val gunItemStack: ItemStack,
    public val logicalSide: Side,
) : Event()

/**
 * 开始换弹时触发。
 * 与上游 TACZ GunReloadEvent 行为保持一致。
 */
@Cancelable
public class GunReloadEvent(
    public val entity: EntityLivingBase,
    public val gunItemStack: ItemStack,
    public val logicalSide: Side,
) : Event()

/**
 * 近战时触发。
 * 与上游 TACZ GunMeleeEvent 行为保持一致。
 */
@Cancelable
public class GunMeleeEvent(
    public val shooter: EntityLivingBase,
    public val gunItemStack: ItemStack,
    public val logicalSide: Side,
) : Event()

/**
 * 切枪时触发。
 * 与上游 TACZ GunDrawEvent 行为保持一致。
 */
public class GunDrawEvent(
    public val entity: EntityLivingBase,
    public val previousGunItem: ItemStack,
    public val currentGunItem: ItemStack,
    public val logicalSide: Side,
) : Event()

/**
 * 枪击伤害源的两段划分（对齐上游 GunDamageSourcePart）。
 * [NON_ARMOR_PIERCING] 常规段（受护甲减免）；[ARMOR_PIERCING] 穿甲段（bypass armor）。
 */
public enum class GunDamageSourcePart {
    NON_ARMOR_PIERCING,
    ARMOR_PIERCING,
}

/**
 * 实体被枪械子弹命中时的事件（G4/EV-03 伤害契约，对齐上游 EntityHurtByGunEvent）。
 *
 * - [Pre]：伤害判定前触发，可取消（取消=本次命中无伤害/击退/点燃/爆炸/反馈事件），
 *   七个字段可改写 + 两段 DamageSource 可整体替换（客户端改源抛 UnsupportedOperationException，
 *   对齐上游——1.12 侧 DamageSource 不进客户端事件）。
 * - [Post]：伤害判定结束且目标未死亡时触发，字段 = Pre 改写后的最终值。
 *
 * 与上游的有意差异（UPSTREAM-DIFF §15）：Post/Kill 的 baseAmount 保持"爆头乘数前的基值"
 * 语义（amount getter 单次乘爆头 = 实际最终伤害）；上游 Post.baseAmount 传的是乘后值、
 * 其 getAmount() 会二次乘爆头（上游怪癖），本地不改既有消费者语义。
 */
public open class EntityHurtByGunEvent(
    public val bullet: Entity?,
    public open val hurtEntity: Entity?,
    public open val attacker: EntityLivingBase?,
    public open val gunId: ResourceLocation,
    public val gunDisplayId: ResourceLocation,
    public open val baseAmount: Float,
    public open val isHeadShot: Boolean,
    public open val headShotMultiplier: Float,
    public val logicalSide: Side,
    public open val nonApPartDamageSource: DamageSource? = null,
    public open val apPartDamageSource: DamageSource? = null,
) : Event() {
    public val amount: Float
        get() = if (isHeadShot) baseAmount * headShotMultiplier else baseAmount

    /**
     * 伤害判定前的可取消事件。所有改写动作在事件发布返回 true（未取消）后生效，
     * 与上游 EntityKineticBullet.onHitEntity 语义一致。
     */
    @Cancelable
    public class Pre(
        bullet: Entity?,
        hurtEntity: Entity?,
        attacker: EntityLivingBase?,
        gunId: ResourceLocation,
        gunDisplayId: ResourceLocation,
        baseAmount: Float,
        isHeadShot: Boolean,
        headShotMultiplier: Float,
        logicalSide: Side,
        nonApPartDamageSource: DamageSource?,
        apPartDamageSource: DamageSource?,
    ) : EntityHurtByGunEvent(
        bullet = bullet,
        hurtEntity = hurtEntity,
        attacker = attacker,
        gunId = gunId,
        gunDisplayId = gunDisplayId,
        baseAmount = baseAmount,
        isHeadShot = isHeadShot,
        headShotMultiplier = headShotMultiplier,
        logicalSide = logicalSide,
        nonApPartDamageSource = nonApPartDamageSource,
        apPartDamageSource = apPartDamageSource,
    ) {
        private var _hurtEntity: Entity? = hurtEntity
        private var _attacker: EntityLivingBase? = attacker
        private var _gunId: ResourceLocation = gunId
        private var _baseAmount: Float = baseAmount
        private var _isHeadShot: Boolean = isHeadShot
        private var _headShotMultiplier: Float = headShotMultiplier
        private var _nonApSource: DamageSource? = nonApPartDamageSource
        private var _apSource: DamageSource? = apPartDamageSource

        public override var hurtEntity: Entity?
            get() = _hurtEntity
            set(value) {
                _hurtEntity = value
            }

        public override var attacker: EntityLivingBase?
            get() = _attacker
            set(value) {
                _attacker = value
            }

        public override var gunId: ResourceLocation
            get() = _gunId
            set(value) {
                _gunId = value
            }

        public override var baseAmount: Float
            get() = _baseAmount
            set(value) {
                _baseAmount = value
            }

        public override var isHeadShot: Boolean
            get() = _isHeadShot
            set(value) {
                _isHeadShot = value
            }

        public override var headShotMultiplier: Float
            get() = _headShotMultiplier
            set(value) {
                _headShotMultiplier = value
            }

        public override var nonApPartDamageSource: DamageSource?
            get() = _nonApSource
            set(value) {
                _nonApSource = value
            }

        public override var apPartDamageSource: DamageSource?
            get() = _apSource
            set(value) {
                _apSource = value
            }

        /** 按段替换 DamageSource；客户端侧无 DamageSource 概念，对齐上游直接抛异常。 */
        public fun setDamageSource(part: GunDamageSourcePart, value: DamageSource?) {
            if (logicalSide.isClient) {
                throw UnsupportedOperationException("DamageSource about gun hit is not available on client side!")
            }
            when (part) {
                GunDamageSourcePart.ARMOR_PIERCING -> apPartDamageSource = value
                GunDamageSourcePart.NON_ARMOR_PIERCING -> nonApPartDamageSource = value
            }
        }
    }

    public class Post(
        bullet: Entity?,
        hurtEntity: Entity?,
        attacker: EntityLivingBase?,
        gunId: ResourceLocation,
        gunDisplayId: ResourceLocation,
        baseAmount: Float,
        isHeadShot: Boolean,
        headShotMultiplier: Float,
        logicalSide: Side,
        nonApPartDamageSource: DamageSource? = null,
        apPartDamageSource: DamageSource? = null,
    ) : EntityHurtByGunEvent(
        bullet = bullet,
        hurtEntity = hurtEntity,
        attacker = attacker,
        gunId = gunId,
        gunDisplayId = gunDisplayId,
        baseAmount = baseAmount,
        isHeadShot = isHeadShot,
        headShotMultiplier = headShotMultiplier,
        logicalSide = logicalSide,
        nonApPartDamageSource = nonApPartDamageSource,
        apPartDamageSource = apPartDamageSource,
    )
}

/**
 * 实体被枪械子弹击杀时触发。
 */
public class EntityKillByGunEvent(
    public val bullet: Entity?,
    public val killedEntity: EntityLivingBase?,
    public val attacker: EntityLivingBase?,
    public val gunId: ResourceLocation,
    public val gunDisplayId: ResourceLocation,
    public val baseDamage: Float,
    public val isHeadShot: Boolean,
    public val headShotMultiplier: Float,
    public val logicalSide: Side,
    public val nonApPartDamageSource: DamageSource? = null,
    public val apPartDamageSource: DamageSource? = null,
) : Event() {
    public val amount: Float
        get() = if (isHeadShot) baseDamage * headShotMultiplier else baseDamage
}

/**
 * 生物切换枪械开火模式时触发的事件（对齐上游 GunFireSelectEvent）。
 * 取消 → 不切换模式、不发 ServerMessageGunFireSelect。
 */
@Cancelable
public class GunFireSelectEvent(
    public val shooter: EntityLivingBase,
    public val gunItemStack: ItemStack,
    public val logicalSide: Side,
) : Event()
