package com.tacz.legacy.common.resource

import com.google.gson.JsonElement
import com.google.gson.JsonParser
import com.tacz.legacy.api.modifier.Modifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * API-03：17 个配件 modifier key 必须全部映射为 typed value，不再有 raw JsonElement 直传。
 *
 * 覆盖 registry 的 id 完整性、三个曾用 TACZRawJsonModifierReader 的 key
 * （recoil_push / silence / movement_speed），以及 explosion 的 `destroy_block` 反序列化。
 */
class AttachmentModifierTypedMappingTest {

    private val json = JsonParser().parse(
        """
        {
          "ads": {"addend": 1},
          "ammo_speed": {"addend": 2},
          "armor_ignore": {"addend": 0.1},
          "damage": {"addend": 3},
          "effective_range": {"addend": 4},
          "explosion": {"explode": true, "radius": {"addend": 1}, "damage": {"addend": 2}, "knockback": true, "destroy_block": true, "delay": {"addend": 0}},
          "head_shot": {"addend": 0.1},
          "ignite": {"entity": true, "block": true},
          "inaccuracy": {"addend": 1},
          "knockback": {"addend": 0.2},
          "pierce": {"addend": 1},
          "recoil": {"pitch": {"addend": 1}, "yaw": {"addend": 2}},
          "recoil_push": {"ground_strength": 0.5, "air_strength": 0.2, "per_projectile": true},
          "rpm": {"addend": 10},
          "silence": {"distance": {"addend": -5}, "use_silence_sound": true},
          "weight_modifier": {"addend": 0.3},
          "movement_speed": {"base": 0.1, "aim": 0.2, "reload": 0.3}
        }
        """.trimIndent(),
    ).asJsonObject

    private val modifiers = TACZAttachmentModifierRegistry.readModifiers(json.toString(), json)

    @Test
    fun `all seventeen modifier keys are registered and typed`() {
        assertEquals(17, TACZAttachmentModifierRegistry.registeredIds().size)
        assertEquals(17, modifiers.size)
        assertFalse(
            "不得再有 raw JsonElement modifier",
            modifiers.values.any { it.getValue() is JsonElement },
        )
    }

    @Test
    fun `silence movement speed and recoil push use typed values`() {
        val silence = modifiers.getValue("silence").getValue() as TACZSilenceModifierValue
        assertEquals(-5.0, silence.distance.addend, 1.0e-9)
        assertTrue(silence.useSilenceSound)

        val movement = modifiers.getValue("movement_speed").getValue() as TACZMovementSpeedModifierValue
        assertEquals(0.1f, movement.base, 1.0e-6f)
        assertEquals(0.2f, movement.aim, 1.0e-6f)
        assertEquals(0.3f, movement.reload, 1.0e-6f)

        val recoilPush = modifiers.getValue("recoil_push").getValue() as GunRecoilPushData
        assertEquals(0.5, recoilPush.getGroundStrength(), 1.0e-9)
        assertEquals(0.2, recoilPush.getAirStrength(), 1.0e-9)
        assertTrue(recoilPush.perProjectile)
    }

    @Test
    fun `structured modifiers deserialize into their typed classes`() {
        val explosion = modifiers.getValue("explosion").getValue() as TACZExplosionModifierValue
        assertTrue(explosion.explode)
        assertTrue("destroy_block 必须映射到 destroyBlock", explosion.destroyBlock)
        assertEquals(2.0, explosion.damage.addend, 1.0e-9)

        val recoil = modifiers.getValue("recoil").getValue() as TACZRecoilModifierValue
        assertEquals(1.0, recoil.pitch.addend, 1.0e-9)
        assertEquals(2.0, recoil.yaw.addend, 1.0e-9)

        val ignite = modifiers.getValue("ignite").getValue() as TACZIgniteValue
        assertTrue(ignite.igniteEntity)
        assertTrue(ignite.igniteBlock)

        val damage = modifiers.getValue("damage").getValue() as Modifier
        assertEquals(3.0, damage.addend, 1.0e-9)

        @Suppress("UNCHECKED_CAST")
        val inaccuracy = modifiers.getValue("inaccuracy").getValue() as Map<String, Modifier>
        assertEquals(1.0, inaccuracy.getValue("default").addend, 1.0e-9)
    }
}
