package com.tacz.legacy.client.renderer.other

import net.minecraft.client.entity.EntityPlayerSP
import net.minecraft.util.math.MathHelper

/**
 * 被枪械击中时的视角晃动修正（对齐上游 `com.tacz.guns.client.renderer.other.GunHurtBobTweak`）。
 *
 * 原版受伤时长 500ms，若超过 500ms 则不是子弹造成的伤害，回退原版晃动。
 * `tweakMultiplier` 缩放晃动幅度（默认 0.05，由枪包 `hurt_bob_tweak_multiplier` 指定）。
 *
 * 与上游的差异只在接线方式：上游在 1.20 用 `GameRendererMixin` 接管 `bobView` 的 poseStack，
 * 1.12.2 的受伤晃动写死在 `EntityRenderer#hurtCameraEffect` 里。因此拆成两步：
 * 1. `EntityRendererMixin` 在 `hurtCameraEffect` 入口直接 cancel。该方法只有三个调用点：
 *    `setupCameraTransform:738`、`renderHand:813`（`renderItemInFirstPerson` 之前）、
 *    `renderHand:835`（`renderOverlays` 之后）——在入口拦截一次就覆盖了世界、手部、叠层；
 * 2. 相机朝向确定后，在 `EntityViewRenderEvent.CameraSetup` 里叠加缩放后的倾斜
 *    （见 `TACZCameraRecoilHandler#onCameraSetup`）。
 *
 * 只保留 pitch 分量（CL19 决策：按上游 X 轴点头，废弃旧版 Z 轴侧倾）。
 * 上游是 `YP(-y) XP(-z*14) YP(y)`，其中 y 来自 `LivingEntity#getHurtDir()`——
 * 1.20 用 `ClientboundHurtAnimationPacket` 把这个"受击方向"同步给客户端。1.12.2 **没有对应的同步包**：
 * `EntityLivingBase.attackedAtYaw` 只在服务端 `attackEntityFrom` 里赋值，
 * 客户端的 `handleStatusUpdate`（受伤状态包）反而会把它清成 0，
 * 所以客户端读到的永远是 0，按上游公式算出的 y 恒为 0，共轭项退化掉，
 * 剩下的就是绕相机 X 轴的点头量（-z*14），直接叠加到 CameraSetup.pitch。
 */
public object GunHurtBobTweak {
    private const val HURT_WINDOW_MS = 500L
    private const val DEFAULT_MULTIPLIER = 0.05f

    /** 网络线程写入、渲染线程读取，用 @Volatile 保证可见性。 */
    @Volatile
    private var hurtByGunTimeStamp: Long = -1L

    @Volatile
    private var lastTweakMultiplier: Float = DEFAULT_MULTIPLIER

    /**
     * 子弹命中本地玩家时调用，记录时间戳与晃动倍率。
     */
    @JvmStatic
    public fun markTimestamp(tweakMultiplier: Float) {
        hurtByGunTimeStamp = com.tacz.legacy.common.foundation.LegacyGunClock.clientNowMillis()
        lastTweakMultiplier = tweakMultiplier
    }

    /**
     * 当前这次受伤是否仍算作"被枪击中"（原版窗口 500ms）。
     *
     * 供 `EntityRendererMixin` 判断是否要抑制原版受伤晃动。
     */
    @JvmStatic
    public fun isActive(): Boolean = com.tacz.legacy.common.foundation.LegacyGunClock.clientNowMillis() - hurtByGunTimeStamp <= HURT_WINDOW_MS

    /**
     * DATA-16：持枪第一人称原版受伤倾斜倍率（上游 GunHurtBobMultiplier，默认 0.1）。
     * 非枪击受伤（摔落/近战等）走这条缩放路径；枪击受伤仍由 computePitchDegrees 接管。
     */
    @JvmStatic
    public fun vanillaTiltMultiplier(): Float {
        val value = com.tacz.legacy.common.config.LegacyConfigManager.client.gunHurtBobMultiplier
        return if (value.isFinite()) value.coerceIn(0f, 1f) else 0.1f
    }

    /**
     * 需要叠加到相机 pitch 上的角度（单位：度），null 表示不接管。
     *
     * 返回 null 的三种情况：不在"被枪击中"窗口内、受伤进度已走完（此时原版晃动
     * 同样不产生位移）、或受伤计时尚未初始化。
     *
     * 曲线与上游一致：`sin(progress^4 * PI) * multiplier * 14`，progress 按
     * `maxHurtTime` 归一化，从 1 递减到 0，峰值出现在 progress = 0.5^(1/4) ≈ 0.84。
     */
    @JvmStatic
    public fun computePitchDegrees(player: EntityPlayerSP, partialTicks: Float): Float? {
        if (!isActive()) {
            return null
        }
        if (player.hurtTime <= 0) {
            return null
        }
        var progress = player.hurtTime.toFloat() - partialTicks
        if (progress < 0f) {
            return null
        }
        val maxHurtTime = player.maxHurtTime.toFloat()
        if (maxHurtTime <= 0f) {
            return null
        }
        progress /= maxHurtTime
        val zRot = MathHelper.sin(progress * progress * progress * progress * Math.PI.toFloat())
        val multiplier = if (lastTweakMultiplier.isFinite()) lastTweakMultiplier else DEFAULT_MULTIPLIER
        return -zRot * multiplier * 14.0f
    }
}
