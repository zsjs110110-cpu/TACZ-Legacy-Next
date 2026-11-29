package com.tacz.legacy.common.entity.shooter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** DATA-05：重量移速修正只在 WeightSpeedMultiplier > 0 时施加（上游 LivingEntitySpeedModifier L38-48）。 */
class LivingEntitySpeedModifierTest {

    @Test
    fun `non positive factor does not touch weight modifier`() {
        assertNull(LivingEntitySpeedModifier.weightSpeedAmount(10.0, 0.0))
        assertNull(LivingEntitySpeedModifier.weightSpeedAmount(10.0, -1.0))
        assertNull(LivingEntitySpeedModifier.weightSpeedAmount(10.0, Double.NaN))
    }

    @Test
    fun `positive factor applies negative amount proportional to weight`() {
        assertEquals(-0.15, LivingEntitySpeedModifier.weightSpeedAmount(10.0, 0.015)!!, 1.0e-9)
        assertEquals(-1.5, LivingEntitySpeedModifier.weightSpeedAmount(10.0, 0.15)!!, 1.0e-9)
        assertEquals(0.0, LivingEntitySpeedModifier.weightSpeedAmount(0.0, 0.015)!!, 1.0e-9)
    }
}
