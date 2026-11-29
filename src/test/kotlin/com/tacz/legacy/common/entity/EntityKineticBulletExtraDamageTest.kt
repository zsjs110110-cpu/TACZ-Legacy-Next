package com.tacz.legacy.common.entity

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * DATA-04：extra_damage 基值与 fire_mode 差值聚合。
 *
 * 对齐上游 `ArmorIgnoreModifier` / `HeadShotModifier` 的 initCache
 * （`TACZ-1.2.0-forge-mc1.20.1`）：
 * - 基值 = extra_damage 字段（无 extra_damage 段时 headshot = 0）；
 * - 基值与 fire_mode 差值分别乘全局 base multiplier；
 * - armor_ignore 最终钳 0..1，headshot 只设下限 0。
 */
class EntityKineticBulletExtraDamageTest {

    @Test
    fun `extra damage base multiplies global multiplier`() {
        assertEquals(0.4f, EntityKineticBullet.resolveExtraDamageBase(0.2f, 2.0f, 0f, 1f), 0.0001f)
        assertEquals(2.0f, EntityKineticBullet.resolveExtraDamageBase(1.0f, 2.0f, 0f, Float.MAX_VALUE), 0.0001f)
    }

    @Test
    fun `missing extra damage headshot base is zero`() {
        assertEquals(
            0.0f,
            EntityKineticBullet.resolveExtraDamageBase(null, 1.0f, 0f, Float.MAX_VALUE),
            0.0001f,
        )
    }

    @Test
    fun `extra damage base clamps to range`() {
        assertEquals(1.0f, EntityKineticBullet.resolveExtraDamageBase(0.8f, 2.0f, 0f, 1f), 0.0001f)
        assertEquals(0.0f, EntityKineticBullet.resolveExtraDamageBase(-1.0f, 2.0f, 0f, 1f), 0.0001f)
    }

    @Test
    fun `fire mode delta is multiplied by global multiplier before adding`() {
        // armor_ignore：base 0.4（0.2×2）+ delta 0.1×2 = 0.6
        assertEquals(
            0.6f,
            EntityKineticBullet.resolveFireModeAdjustedBase(0.4f, 0.1f, 2.0f, 0f, 1f),
            0.0001f,
        )
        // headshot：base 1.0 + 0.5×2 = 2.0
        assertEquals(
            2.0f,
            EntityKineticBullet.resolveFireModeAdjustedBase(1.0f, 0.5f, 2.0f, 0f, Float.MAX_VALUE),
            0.0001f,
        )
    }

    @Test
    fun `fire mode delta result is clamped`() {
        assertEquals(
            1.0f,
            EntityKineticBullet.resolveFireModeAdjustedBase(0.9f, 0.5f, 2.0f, 0f, 1f),
            0.0001f,
        )
        assertEquals(
            0.0f,
            EntityKineticBullet.resolveFireModeAdjustedBase(0.1f, -0.5f, 2.0f, 0f, 1f),
            0.0001f,
        )
    }
}
