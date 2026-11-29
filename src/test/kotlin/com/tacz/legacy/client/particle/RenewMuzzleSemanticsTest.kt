package com.tacz.legacy.client.particle

import com.tacz.legacy.common.resource.TACZSilenceModifierValue
import com.tacz.legacy.client.resource.pojo.display.gun.SmokeDirectionData
import net.minecraft.util.math.Vec3d
import org.junit.Assert.*
import org.junit.Test

class RenewMuzzleSemanticsTest {
    @Test fun silenceRequiresTypedTrueNotJustPresence() {
        assertTrue(RenewMuzzleSemantics.isSilenced(TACZSilenceModifierValue(useSilenceSound = true)))
        assertFalse(RenewMuzzleSemantics.isSilenced(TACZSilenceModifierValue(useSilenceSound = false)))
        assertFalse(RenewMuzzleSemantics.isSilenced(null))
        assertFalse(RenewMuzzleSemantics.isSilenced(true))
        assertFalse(RenewMuzzleSemantics.isSilenced(mapOf("silence" to true)))
    }

    @Test fun vectorSpreadCoversTheFullSignedRange() {
        assertEquals(-.35, RenewMuzzleSemantics.vectorJitter(.35, 0.0), 0.0)
        assertEquals(0.0, RenewMuzzleSemantics.vectorJitter(.35, .5), 0.0)
        assertEquals(.35, RenewMuzzleSemantics.vectorJitter(.35, 1.0), 0.0)
        assertEquals(0.0, RenewMuzzleSemantics.vectorJitter(0.0, .2), 0.0)
    }

    @Test fun coneUsesUniformCosineRatherThanUniformSquaredAngle() {
        // At 90 degrees, the median solid angle has cos(theta)=.5, not cos(90*sqrt(.5)).
        assertEquals(.5, RenewMuzzleSemantics.coneCosine(90.0, .5), 1e-12)
        assertEquals(1.0, RenewMuzzleSemantics.coneCosine(0.0, 1.0), 0.0)
        assertEquals(-1.0, RenewMuzzleSemantics.coneCosine(180.0, 1.0), 1e-12)
        assertEquals(0.0, RenewMuzzleSemantics.coneCosine(180.0, .5), 1e-12)
        assertEquals(-.5, RenewMuzzleSemantics.coneCosine(120.0, 1.0), 1e-12)
        for (degrees in listOf(20.0, 90.0, 120.0, 180.0)) {
            val samples = (0 until 1000).map { RenewMuzzleSemantics.coneCosine(degrees, (it + .5) / 1000.0) }
            assertEquals((1.0 + Math.cos(Math.toRadians(degrees))) / 2.0, samples.average(), 1e-12)
        }
    }

    @Test fun productionConeAllowsTheRearHemisphere() {
        val config = SmokeDirectionData.Config(arrayOf(floatArrayOf(0f, 0f, -1f)), 180f, true)
        val look = Vec3d(0.0, 0.0, 1.0)
        var forward = false
        var rear = false
        repeat(256) {
            val sample = LegacyMuzzleParticles.smokeDirection(config, look)
            assertEquals(1.0, sample.length(), 1e-6)
            forward = forward || sample.dotProduct(look) > .25
            rear = rear || sample.dotProduct(look) < -.25
        }
        assertTrue("full-sphere sampling must not be clamped to 90 degrees", forward && rear)
    }
}