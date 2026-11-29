package com.tacz.legacy.common.entity.shooter

import com.tacz.legacy.api.entity.IGunOperator
import com.tacz.legacy.common.item.LegacyGunAmmoUnload
import net.minecraft.entity.EntityLivingBase
import net.minecraft.entity.player.EntityPlayer
import com.tacz.legacy.common.resource.LuaSafeCoerce

/**
 * 服务端主动卸弹。对齐上游 1.2.0 `entity/shooter/LivingEntityUnload`：
 * 只有操作者完全空闲（未换弹/拉栓/切枪/射击冷却/近战/瞄准/冲刺）时才允许；
 * 枪械声明了 unload_ammo 脚本时交给脚本，否则按默认逻辑清空弹匣与膛内。
 */
public class LivingEntityUnload(
    private val shooter: EntityLivingBase,
    private val data: ShooterDataHolder,
    private val draw: LivingEntityDrawGun,
    private val shoot: LivingEntityShoot,
    private val melee: LivingEntityMelee,
) {
    public fun unloadAmmo() {
        if (shooter.world.isRemote || !shooter.isEntityAlive ||
            (shooter is EntityPlayer && shooter.isSpectator)
        ) {
            return
        }
        val held = data.heldGun() ?: return
        if (data.reloadStateType.isReloading() || data.isBolting || data.meleePrepTickCount >= 0) {
            return
        }
        if (draw.getDrawCoolDown() != 0L || shoot.getShootCoolDown() != 0L || melee.getMeleeCoolDown() != 0L) {
            return
        }
        if (data.isAiming || data.aimingProgress > 0f || data.sprintTimeS > 0f || shooter.isSprinting) {
            return
        }
        val stack = shooter.heldItemMainhand
        if (stack.isEmpty || stack !== held.stack) {
            return
        }
        if (held.iGun.useInventoryAmmo(stack)) {
            return
        }
        val unloadFunc = GunScriptHooks.find(held.gunData, "unload_ammo")
        if (!held.gunData.canUnloadAmmo(unloadFunc != null)) {
            return
        }
        if (unloadFunc != null) {
            val api = TACZGunScriptAPI.create(shooter, data, stack)
            GunScriptHooks.run(held.gunData, "unload_ammo", {}) {
                unloadFunc.call(LuaSafeCoerce.coerce(api))
            }
        } else {
            LegacyGunAmmoUnload.unloadAmmo(
                shooter = shooter,
                stack = stack,
                iGun = held.iGun,
                gunData = held.gunData,
                unloadBarrel = true,
                amount = -1,
            )
        }
    }
}
