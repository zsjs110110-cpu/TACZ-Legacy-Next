package com.tacz.legacy.common.entity

import com.tacz.legacy.common.config.LegacyConfigManager
import net.minecraft.entity.Entity
import net.minecraft.entity.player.EntityPlayer
import net.minecraft.entity.player.EntityPlayerMP
import net.minecraft.util.math.AxisAlignedBB
import net.minecraft.util.math.MathHelper
import net.minecraft.util.math.Vec3d
import java.util.LinkedList
import java.util.WeakHashMap
import kotlin.math.max
import kotlin.math.min

/**
 * SUP-07：1.12.2 版 `HitboxHelper`（上游 `util/HitboxHelper.java`）。
 *
 * 服务端逐 tick 缓存玩家的位置/碰撞箱/速度，射击时按 owner ping 取历史碰撞箱做延迟补偿；
 * 再按站姿、速度与配置偏移量修正。缓存用弱引用键，玩家登出即清理。
 */
internal object LegacyHitboxHelper {
    private val playerPositions = WeakHashMap<EntityPlayerMP, LinkedList<Vec3d>>()
    private val playerHitboxes = WeakHashMap<EntityPlayerMP, LinkedList<AxisAlignedBB>>()
    private val playerVelocities = WeakHashMap<EntityPlayerMP, LinkedList<Vec3d>>()

    private fun saveTicks(): Int =
        MathHelper.floor(LegacyConfigManager.common.serverHitboxLatencyMaxSaveMs / 1000.0 * 20.0 + 0.5)
            .coerceAtLeast(1)

    fun onPlayerTick(player: EntityPlayerMP) {
        if (player.isSpectator) {
            clear(player)
            return
        }
        val positions = playerPositions.getOrPut(player) { LinkedList() }
        val boxes = playerHitboxes.getOrPut(player) { LinkedList() }
        val velocities = playerVelocities.getOrPut(player) { LinkedList() }
        positions.addFirst(Vec3d(player.posX, player.posY, player.posZ))
        boxes.addFirst(player.entityBoundingBox)
        velocities.addFirst(getPlayerVelocity(player))
        if (positions.size > 2) {
            positions.removeLast()
        }
        val maxSave = saveTicks()
        while (boxes.size > maxSave) {
            boxes.removeLast()
            velocities.removeLast()
        }
    }

    fun onPlayerLoggedOut(player: EntityPlayerMP) {
        clear(player)
    }

    private fun clear(player: EntityPlayerMP) {
        playerPositions.remove(player)
        playerHitboxes.remove(player)
        playerVelocities.remove(player)
    }

    private fun getPlayerVelocity(player: EntityPlayerMP): Vec3d {
        val positions = playerPositions.getOrPut(player) { LinkedList() }
        if (positions.size > 1) {
            val current = positions.first
            val previous = positions.last
            return Vec3d(current.x - previous.x, current.y - previous.y, current.z - previous.z)
        }
        return Vec3d.ZERO
    }

    private fun getBoundingBox(player: EntityPlayerMP, ping: Int): AxisAlignedBB {
        val boxes = playerHitboxes[player] ?: return player.entityBoundingBox
        if (boxes.isEmpty()) {
            return player.entityBoundingBox
        }
        return boxes[MathHelper.clamp(ping, 0, boxes.size - 1)]
    }

    private fun getVelocity(player: EntityPlayerMP, ping: Int): Vec3d {
        val velocities = playerVelocities[player] ?: return getPlayerVelocity(player)
        if (velocities.isEmpty()) {
            return getPlayerVelocity(player)
        }
        return velocities[MathHelper.clamp(ping, 0, velocities.size - 1)]
    }

    /**
     * 命中判定用碰撞箱：真实盒 + 站姿扩高 + 速度外扩 + ping 历史盒 + 配置偏移。
     */
    fun getFixedBoundingBox(entity: Entity, owner: Entity?): AxisAlignedBB {
        var box = entity.entityBoundingBox
        var velocity = Vec3d(entity.posX - entity.prevPosX, entity.posY - entity.prevPosY, entity.posZ - entity.prevPosZ)
        if (LegacyConfigManager.common.serverHitboxLatencyFix
            && entity is EntityPlayerMP && owner is EntityPlayerMP
        ) {
            val ping = MathHelper.floor(owner.ping / 1000.0 * 20.0 + 0.5)
            box = getBoundingBox(entity, ping)
            velocity = getVelocity(entity, ping)
        }
        val expandHeight = if (entity is EntityPlayer && !entity.isSneaking) 0.0625 else 0.0
        return applyHitboxOffsets(
            box,
            velocity,
            expandHeight,
            LegacyConfigManager.common.serverHitboxOffset,
            entity is EntityPlayer,
            entity.ridingEntity != null,
            entity is TargetMinecartEntity,
        )
    }

    /** 纯函数部分（便于单测）：顺序与上游 HitboxHelper#getFixedBoundingBox 一致。 */
    internal fun applyHitboxOffsets(
        base: AxisAlignedBB,
        velocity: Vec3d,
        expandHeight: Double,
        playerHitboxOffset: Double,
        isPlayer: Boolean,
        hasVehicle: Boolean,
        isTargetEntity: Boolean,
    ): AxisAlignedBB {
        var box = base.expandTowards(0.0, expandHeight, 0.0)
        box = box.expandTowards(velocity.x, velocity.y, velocity.z)
        if (isPlayer) {
            if (hasVehicle) {
                box = box.offset(
                    velocity.x * playerHitboxOffset / 2.0,
                    velocity.y * playerHitboxOffset / 2.0,
                    velocity.z * playerHitboxOffset / 2.0,
                )
            }
            box = box.offset(
                velocity.x * playerHitboxOffset,
                velocity.y * playerHitboxOffset,
                velocity.z * playerHitboxOffset,
            )
        }
        if (hasVehicle || isTargetEntity) {
            box = box.offset(velocity.x * -2.5, velocity.y * -2.5, velocity.z * -2.5)
        }
        return box.offset(velocity.x * -5.0, velocity.y * -5.0, velocity.z * -5.0)
    }

    private fun AxisAlignedBB.expandTowards(x: Double, y: Double, z: Double): AxisAlignedBB =
        AxisAlignedBB(
            minX + min(x, 0.0),
            minY + min(y, 0.0),
            minZ + min(z, 0.0),
            maxX + max(x, 0.0),
            maxY + max(y, 0.0),
            maxZ + max(z, 0.0),
        )
}
