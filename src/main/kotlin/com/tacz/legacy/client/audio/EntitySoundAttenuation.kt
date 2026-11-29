package com.tacz.legacy.client.audio

/** Entity (non-relative) source gain, matched to upstream GunSoundInstance.
 * Relative/local sources keep their existing unsquared gain path.
 * Keep the engine's volume and minimum-distance clamps.
 */
internal object EntitySoundAttenuation {
    fun gain(volume: Float, distance: Float, maxDistance: Float): Float {
        val linear = 1f - kotlin.math.min(1f, distance / kotlin.math.max(1f, maxDistance))
        val attenuated = volume.coerceIn(0f, 1f) * linear
        return attenuated * attenuated
    }
}