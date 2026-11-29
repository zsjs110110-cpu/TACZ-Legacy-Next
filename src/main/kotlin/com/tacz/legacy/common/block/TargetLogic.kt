package com.tacz.legacy.common.block

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * target / statue / target_minecart 的纯逻辑切口（不依赖 MC 类），供方块实体、渲染器与单测共用。
 * 数值口径对齐上游 TACZ 1.2.0：TargetBlock.getRedstoneStrength、TargetBlockEntity.clientTick、
 * TargetRenderer / StatueRenderer / TargetMinecartRenderer。
 */
internal object TargetLogic {
    /** 上游 TargetBlock.RESET_TIME：命中后 100 tick（5 秒）自动复位。 */
    internal const val RESET_TIME_TICKS: Int = 100

    /** 命中后倒下的最大角度（度）。 */
    internal const val MAX_FALL_DEGREES: Float = 90f

    /**
     * 红石强度：下半恒 1；上半按命中点离靶心的距离衰减，中心 15、边缘 1。
     * axisOrdinal 使用 EnumFacing.Axis 的序号：0=X、1=Y、2=Z。
     */
    internal fun redstoneStrength(
        fracX: Double,
        fracY: Double,
        fracZ: Double,
        axisOrdinal: Int,
        isUpperBlock: Boolean,
    ): Int {
        if (!isUpperBlock) {
            return 1
        }
        val x = abs(fracX - 0.5)
        val y = abs(fracY - 0.32)
        val z = abs(fracZ - 0.5)
        val distance = when (axisOrdinal) {
            1 -> max(x, z) // Y 轴
            2 -> max(x, y) // Z 轴
            else -> max(y, z) // X 轴
        }
        val percent = ((0.25 - distance) / 0.25).coerceIn(0.0, 1.0)
        return max(1, floor(15.0 * percent).toInt())
    }

    /** 客户端每 tick 的倒下/复位推进：站姿每 tick 回 18°，倒下每 tick +45° 且封顶 90°。 */
    internal fun nextRot(rot: Float, stand: Boolean): Float =
        if (stand) {
            max(rot - 18f, 0f)
        } else {
            min(rot + 45f, MAX_FALL_DEGREES)
        }

    /** target 骨骼 xRot（弧度）：上游对插值角度取负。 */
    internal fun targetUpperRadians(partialTicks: Float, previousRot: Float, rot: Float): Float {
        val interpolated = previousRot + (rot - previousRot) * partialTicks
        return Math.toRadians(-interpolated.toDouble()).toFloat()
    }

    /** target 方块朝向 → TESR 绕 Y 旋转角（度）。 */
    internal fun targetYawDegrees(horizontalIndex: Int): Float = horizontalIndex * 90f

    /** statue 方块朝向 → TESR 绕 Y 旋转角（度）：上游额外补 180°。 */
    internal fun statueYawDegrees(horizontalIndex: Int): Float = ((horizontalIndex + 2) % 4) * 90f

    /** 石像手中枪械的上下浮动偏移（格）。 */
    internal fun statueBob(nowMillis: Double): Double = sin(nowMillis / 500.0) * 0.1

    /** 靶车朝向 → 渲染器 yaw（度）。 */
    internal fun minecartYawDegrees(yaw: Float): Float = 180f - yaw
}
