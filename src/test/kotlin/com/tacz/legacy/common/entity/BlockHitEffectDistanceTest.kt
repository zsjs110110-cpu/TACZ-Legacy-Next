package com.tacz.legacy.common.entity

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BlockHitEffectDistanceTest {
    @Test
    fun `range includes its boundary without the old 64 block cutoff`() {
        assertTrue(EntityKineticBullet.shouldSendBlockHitEffect(128, false, 90.0 * 90.0))
        assertTrue(EntityKineticBullet.shouldSendBlockHitEffect(128, false, 128.0 * 128.0))
        assertFalse(EntityKineticBullet.shouldSendBlockHitEffect(128, false, 129.0 * 129.0))
    }

    @Test
    fun `shooter and unlimited range bypass a finite distance`() {
        val beyondRange = 300.0 * 300.0
        assertTrue(EntityKineticBullet.shouldSendBlockHitEffect(128, true, beyondRange))
        assertTrue(EntityKineticBullet.shouldSendBlockHitEffect(0, false, beyondRange))
        assertFalse(EntityKineticBullet.shouldSendBlockHitEffect(128, false, beyondRange))
    }
}
