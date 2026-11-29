package com.tacz.legacy.common.entity.shooter

import com.tacz.legacy.api.entity.IGunOperator
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.common.resource.GunCombatData
import com.tacz.legacy.common.resource.TACZGunPropertyResolver
import net.minecraft.entity.EntityLivingBase
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.entity.player.EntityPlayerMP
import net.minecraft.item.ItemStack
import net.minecraft.network.play.server.SPacketEntityVelocity

/**
 * 射击后的物理推进。对齐上游 ModernKineticGunScriptAPI.applyRecoilPush：
 * - 仅 Player 且非乘客；
 * - 趴下判定用本侧 [ShooterDataHolder.isCrawling]（1.12 无 Pose，A 类平台适配）；
 * - 方向 = directionFromRotation(pitch, yaw) 取反后乘强度，直接叠加到玩家 motion；
 * - ServerPlayer 额外下发 SPacketEntityVelocity（1.12 等价 ClientboundSetEntityMotionPacket）。
 */
internal object TACZRecoilPush {
    internal fun apply(
        shooter: EntityLivingBase,
        gunItem: ItemStack,
        iGun: IGun,
        gunData: GunCombatData,
        bulletAmount: Int,
        pitch: Float,
        yaw: Float,
    ) {
        if (shooter.world.isRemote) {
            return
        }
        val player = shooter as? EntityPlayer ?: return
        if (player.isRiding) {
            return
        }
        val recoilPush = TACZGunPropertyResolver.resolveRecoilPush(gunItem, iGun, gunData) ?: return
        val crawling = IGunOperator.fromLivingEntity(shooter).getDataHolder().isCrawling
        val onGround = player.onGround || crawling
        val strength = recoilPush.getFinalStrength(onGround, player.isSneaking, crawling, bulletAmount)
        if (strength <= 0.0) {
            return
        }

        val pitchRad = Math.toRadians(pitch.toDouble())
        val yawRad = Math.toRadians(yaw.toDouble())
        // Vec3.directionFromRotation(pitch, yaw) 的 1.12 等价展开，再 scale(-strength)。
        val dirX = -Math.sin(yawRad) * Math.cos(pitchRad)
        val dirY = -Math.sin(pitchRad)
        val dirZ = Math.cos(yawRad) * Math.cos(pitchRad)
        player.motionX += dirX * -strength
        player.motionY += dirY * -strength
        player.motionZ += dirZ * -strength

        if (player is EntityPlayerMP) {
            player.connection.sendPacket(SPacketEntityVelocity(player))
        }
    }
}
