package com.tacz.legacy.client.particle

import com.tacz.legacy.client.resource.TACZClientAssetManager
import com.tacz.legacy.client.resource.pojo.display.ammo.AmmoDisplay
import com.tacz.legacy.client.resource.pojo.display.ammo.AmmoParticle
import com.tacz.legacy.client.resource.pojo.display.gun.GunDisplay
import com.tacz.legacy.common.entity.EntityKineticBullet
import com.tacz.legacy.common.resource.TACZGunPackPresentation
import com.tacz.legacy.common.resource.TACZGunPackRuntimeRegistry
import net.minecraft.client.Minecraft
import net.minecraft.world.World
import net.minecraftforge.fml.relauncher.Side
import net.minecraftforge.fml.relauncher.SideOnly
import javax.annotation.Nullable

/**
 * CL16：飞行弹药粒子尾迹（上游 AmmoParticleSpawner 的 1.12.2 等价）。
 *
 * - 配置优先级：gun display 的 `ammo.particle` 非空时覆盖 ammo display 的 `particle`（对齐上游 addParticle）。
 * - count==0：在子弹当前位置生成 1 个，速度 = speed × delta（上游同构）。
 * - count>0：每 tick 生成 count 个，位置 = 子弹位置 + gaussian×delta + rand×子弹速度；
 *   速度 = gaussian×speed；距射手 ≤3 格时跳过（上游 createParticle 门控）。
 * - A02（B3）：改走 ParticleManager.spawnEffectParticle 拿粒子引用，
 *   `life_time` 经 setMaxAge 消费（上游 setLifetime 同构）。
 *
 * A 类差异（登记 UPSTREAM-DIFF）：`dust` 系在 1.12 以速度参数承载颜色，
 * 无法同时表达随机速度，尾迹按颜色生成。
 */
@SideOnly(Side.CLIENT)
internal object LegacyAmmoFlightParticles {
    private const val OWNER_NEAR_DISTANCE_SQ = 9.0

    /** 每 tick 由子弹实体客户端侧调用。 */
    internal fun tick(bullet: EntityKineticBullet) {
        val world = Minecraft.getMinecraft().world ?: return
        val ammoDisplayId = TACZGunPackPresentation.resolveAmmoDisplayId(
            TACZGunPackRuntimeRegistry.getSnapshot(),
            bullet.ammoId,
        )
        val gunDisplay = TACZClientAssetManager.getGunDisplay(bullet.gunDisplayId)
        val ammoDisplay = ammoDisplayId?.let(TACZClientAssetManager::getAmmoDisplay)
        val particle = resolveFlightParticle(gunDisplay, ammoDisplay) ?: return
        spawn(world, bullet, particle)
    }

    /** 配置优先级：gun display 的 ammo.particle 覆盖 ammo display 的 particle。 */
    @Nullable
    internal fun resolveFlightParticle(@Nullable gunDisplay: GunDisplay?, @Nullable ammoDisplay: AmmoDisplay?): AmmoParticle? {
        return gunDisplay?.gunAmmo?.particle ?: ammoDisplay?.particle
    }

    private fun spawn(world: World, bullet: EntityKineticBullet, particle: AmmoParticle) {
        val resolved = LegacyHitSurfaceParticles.resolveParticleName(particle.name, null, 0) ?: return
        val delta = particle.delta
        val speed = particle.speed
        val random = world.rand
        val count = particle.count.coerceAtLeast(0)

        if (count == 0) {
            spawnOne(
                world, resolved,
                bullet.posX, bullet.posY, bullet.posZ,
                (speed * delta.x).toDouble(),
                (speed * delta.y).toDouble(),
                (speed * delta.z).toDouble(),
                particle.lifeTime,
            )
            return
        }

        val owner = bullet.getShooterForRender()
        repeat(count) {
            val motionRandom = random.nextDouble()
            val offsetX = random.nextGaussian() * delta.x + motionRandom * bullet.motionX
            val offsetY = random.nextGaussian() * delta.y + motionRandom * bullet.motionY
            val offsetZ = random.nextGaussian() * delta.z + motionRandom * bullet.motionZ
            val posX = bullet.posX + offsetX
            val posY = bullet.posY + offsetY
            val posZ = bullet.posZ + offsetZ
            // 太贴近射手时不生成（对齐上游 createParticle 的 3 格门控）
            if (owner != null && owner.getDistanceSq(posX, posY, posZ) <= OWNER_NEAR_DISTANCE_SQ) {
                return@repeat
            }
            spawnOne(
                world, resolved, posX, posY, posZ,
                random.nextGaussian() * speed,
                random.nextGaussian() * speed,
                random.nextGaussian() * speed,
                particle.lifeTime,
            )
        }
    }

    private fun spawnOne(
        world: World,
        resolved: LegacyHitSurfaceParticles.ResolvedParticle,
        x: Double, y: Double, z: Double,
        vx: Double, vy: Double, vz: Double,
        lifeTime: Int,
    ) {
        // A02：ParticleManager.spawnEffectParticle 返回粒子引用，可消费 life_time（上游 setLifetime）
        val manager = Minecraft.getMinecraft().effectRenderer
        val result: net.minecraft.client.particle.Particle? = when (resolved) {
            is LegacyHitSurfaceParticles.ResolvedParticle.StateParam ->
                manager.spawnEffectParticle(resolved.type.particleID, x, y, z, vx, vy, vz, resolved.stateId)
            is LegacyHitSurfaceParticles.ResolvedParticle.RedstoneColor ->
                // 1.12 REDSTONE 用速度参数承载颜色（A 类差异，见类注释）
                manager.spawnEffectParticle(
                    net.minecraft.util.EnumParticleTypes.REDSTONE.particleID,
                    x, y, z,
                    resolved.r.toDouble(), resolved.g.toDouble(), resolved.b.toDouble(),
                )
            is LegacyHitSurfaceParticles.ResolvedParticle.Simple ->
                manager.spawnEffectParticle(resolved.type.particleID, x, y, z, vx, vy, vz)
        }
        if (result != null) {
            result.setMaxAge(lifeTime)
        }
    }
}
