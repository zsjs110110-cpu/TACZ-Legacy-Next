package com.tacz.legacy.client.input

import com.tacz.legacy.api.entity.IGunOperator
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.common.config.LegacyConfigManager
import com.tacz.legacy.util.math.Easing
import net.minecraft.client.entity.EntityPlayerSP
import kotlin.math.atan
import kotlin.math.tan

internal object LegacyAimSensitivity {
    @JvmStatic
    public fun multiplierFor(player: EntityPlayerSP, baseFov: Float): Float {
        val stack = player.heldItemMainhand
        val gun = IGun.getIGunOrNull(stack) ?: return 1f
        val progress = IGunOperator.fromLivingEntity(player).getSynAimingProgress().toDouble()
        if (progress <= 0.0) return 1f
        val config = LegacyConfigManager.client
        return multiplier(baseFov.toDouble(), gun.getAimingZoom(stack).toDouble(), progress,
            config.screenDistanceCoefficient, config.zoomSensitivityBaseMultiplier).toFloat()
    }

    internal fun multiplier(
        baseFov: Double,
        zoom: Double,
        aimingProgress: Double,
        screenDistanceCoefficient: Double,
        baseMultiplier: Double,
    ): Double {
        if (!baseFov.isFinite() || baseFov <= 0.0 || baseFov >= 180.0 ||
            !zoom.isFinite() || !aimingProgress.isFinite() ||
            !screenDistanceCoefficient.isFinite() || screenDistanceCoefficient < 0.0 ||
            !baseMultiplier.isFinite() || baseMultiplier < 0.0) return 1.0
        val progress = aimingProgress.coerceIn(0.0, 1.0)
        if (progress == 0.0) return 1.0
        val magnification = 1.0 + (zoom.coerceAtLeast(1.0) - 1.0) * Easing.easeInExpo(progress)
        val screenOffset = tan(Math.toRadians(baseFov * 0.5)) * screenDistanceCoefficient
        // At screen center the angular ratio has the inverse-magnification limit.
        val ratio = if (screenOffset == 0.0) 1.0 / magnification
            else atan(screenOffset / magnification) / atan(screenOffset)
        return ratio * (1.0 + (baseMultiplier - 1.0) * progress)
    }
}
