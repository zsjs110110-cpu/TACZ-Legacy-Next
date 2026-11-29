package com.tacz.legacy.client.particle

import com.tacz.legacy.common.resource.TACZSilenceModifierValue

/** Pure production helpers for the built-in 1.20.1 muzzle particle contract. */
internal object RenewMuzzleSemantics {
    fun isSilenced(value: Any?): Boolean =
        (value as? TACZSilenceModifierValue)?.useSilenceSound == true

    /** JSON: math.random(-1, 1) * v.smoke_spread, in configured local axes. */
    fun vectorJitter(spread: Double, unitRandom: Double): Double =
        (2.0 * unitRandom - 1.0) * spread

    /** JSON samples solid angle uniformly, including the allowed 90..180 degree range. */
    fun coneCosine(halfAngleDegrees: Double, unitRandom: Double): Double =
        (1.0 - unitRandom * (1.0 - Math.cos(Math.toRadians(halfAngleDegrees)))).coerceIn(-1.0, 1.0)

    fun smokeEnabled(gunScale: Float, attachmentScale: Float): Boolean = gunScale * attachmentScale > 0f

    /** Java resolveShot multiplies first; JSON then applies its zero sentinel. */
    fun smokeSpeed(gunValue: Float, attachmentScale: Float): Double {
        val value = gunValue * attachmentScale
        return 6.0 * if (value == 0f) 1.0 else value.toDouble()
    }

    fun smokeCount(gunValue: Float, attachmentScale: Float): Float {
        val value = if (attachmentScale == 1f) gunValue else (if (gunValue > 0f) gunValue else 15f) * attachmentScale
        return if (value == 0f) 15f else value
    }
}