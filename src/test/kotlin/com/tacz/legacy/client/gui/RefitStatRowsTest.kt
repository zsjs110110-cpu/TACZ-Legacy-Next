package com.tacz.legacy.client.gui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A08 数据测试：改装台属性行的行集/顺序/锚点/方向/文本与上游
 * GunPropertyDiagrams + resource/modifier/custom 对齐（纯逻辑层，无 MC 依赖）。
 */
class RefitStatRowsTest {

    private fun snapshot(
        useInventoryAmmo: Boolean = false,
        ammoCapacityBase: Int = 30,
        ammoCapacityCurrent: Int = 30,
        sprintTime: Float = 0.4f,
        adsTime: Float = 0.35f,
        rpm: Float = 600f,
        damage: Float = 32f,
        ammoSpeed: Float = 610f,
        armorIgnorePercent: Float = 25f,
        headShotMultiplier: Float = 1.5f,
        hipfireInaccuracy: Float = 5f,
        sneakInaccuracy: Float = 3.5f,
        lieInaccuracy: Float = 2.5f,
        aimInaccuracy: Float = 0.15f,
        knockback: Float = 0.2f,
        pierce: Float = 2f,
        effectiveRange: Float = 55f,
        recoilPitch: Float = 1.2f,
        recoilYaw: Float = 0.8f,
        weight: Float = 4f,
        globalBulletSpeedModifier: Float = 1f,
    ) = RefitStatSnapshot(
        useInventoryAmmo = useInventoryAmmo,
        ammoCapacityBase = ammoCapacityBase,
        ammoCapacityCurrent = ammoCapacityCurrent,
        sprintTime = sprintTime,
        adsTime = adsTime,
        rpm = rpm,
        damage = damage,
        ammoSpeed = ammoSpeed,
        armorIgnorePercent = armorIgnorePercent,
        headShotMultiplier = headShotMultiplier,
        hipfireInaccuracy = hipfireInaccuracy,
        sneakInaccuracy = sneakInaccuracy,
        lieInaccuracy = lieInaccuracy,
        aimInaccuracy = aimInaccuracy,
        knockback = knockback,
        pierce = pierce,
        effectiveRange = effectiveRange,
        recoilPitch = recoilPitch,
        recoilYaw = recoilYaw,
        weight = weight,
        globalBulletSpeedModifier = globalBulletSpeedModifier,
    )

    private fun rows(raw: RefitStatSnapshot = snapshot(), installed: RefitStatSnapshot = raw, preview: RefitStatSnapshot? = null) =
        RefitStatRows.buildRows(raw, installed, preview)

    private fun rowByLabel(rows: List<RefitStatRow>, suffix: String): RefitStatRow =
        rows.first { it.labelKey.endsWith(".$suffix") }

    @Test
    fun `row set and order match upstream registry order`() {
        val labels = rows().map { it.labelKey.substringAfterLast('.') }
        assertEquals(
            listOf(
                "ammo_capacity", "sprint_time", "ads", "ammo_speed", "armor_ignore",
                "damage", "effective_range", "head_shot",
                "hipfire_inaccuracy", "sneak_inaccuracy", "lie_inaccuracy", "aim_inaccuracy",
                "knockback", "pierce", "pitch", "yaw", "rpm", "weight",
            ),
            labels,
        )
    }

    @Test
    fun `anchors match upstream per-modifier reference values`() {
        val rows = rows()
        assertEquals(RefitStatRows.ANCHOR_AMMO, rowByLabel(rows, "ammo_capacity").maxValue, 0.001f)
        assertEquals(0.5f, rowByLabel(rows, "sprint_time").maxValue, 0.001f)
        assertEquals(0.5f, rowByLabel(rows, "ads").maxValue, 0.001f)
        assertEquals(600f, rowByLabel(rows, "ammo_speed").maxValue, 0.001f)
        assertEquals(100f, rowByLabel(rows, "armor_ignore").maxValue, 0.001f)
        assertEquals(50f, rowByLabel(rows, "damage").maxValue, 0.001f)
        assertEquals(100f, rowByLabel(rows, "effective_range").maxValue, 0.001f)
        assertEquals(5f, rowByLabel(rows, "head_shot").maxValue, 0.001f)
        assertEquals(10f, rowByLabel(rows, "hipfire_inaccuracy").maxValue, 0.001f)
        assertEquals(1f, rowByLabel(rows, "knockback").maxValue, 0.001f)
        assertEquals(5f, rowByLabel(rows, "pierce").maxValue, 0.001f)
        assertEquals(5f, rowByLabel(rows, "pitch").maxValue, 0.001f)
        assertEquals(1200f, rowByLabel(rows, "rpm").maxValue, 0.001f)
        assertEquals(20f, rowByLabel(rows, "weight").maxValue, 0.001f)
    }

    @Test
    fun `ammo_speed anchor scales with global bullet speed modifier`() {
        val rows = rows(raw = snapshot(globalBulletSpeedModifier = 2f))
        assertEquals(1200f, rowByLabel(rows, "ammo_speed").maxValue, 0.001f)
    }

    @Test
    fun `inventory ammo renders full bar with INV marker and no delta`() {
        val rows = rows(raw = snapshot(useInventoryAmmo = true, ammoCapacityBase = 30, ammoCapacityCurrent = 45))
        val ammo = rowByLabel(rows, "ammo_capacity")
        assertTrue(ammo.invRow)
        assertEquals("INV", ammo.valueText)
        assertEquals(RefitStatRows.ANCHOR_AMMO, ammo.base, 0.001f)
        assertEquals(RefitStatRows.ANCHOR_AMMO, ammo.current, 0.001f)
    }

    @Test
    fun `installed ammo bonus shows green extension text`() {
        val raw = snapshot(ammoCapacityBase = 30, ammoCapacityCurrent = 30)
        val installed = snapshot(ammoCapacityBase = 30, ammoCapacityCurrent = 45)
        val ammo = rowByLabel(rows(raw, installed), "ammo_capacity")
        assertFalse(ammo.invRow)
        assertTrue(ammo.ammoRow)
        assertEquals(30f, ammo.base, 0.001f)
        assertEquals(45f, ammo.current, 0.001f)
        assertEquals("45 §a(+15)", ammo.valueText)
    }

    @Test
    fun `no ammo bonus keeps plain text`() {
        val same = snapshot(ammoCapacityBase = 30, ammoCapacityCurrent = 30)
        assertEquals("30", rowByLabel(rows(raw = same, installed = same), "ammo_capacity").valueText)
    }

    @Test
    fun `preview candidate overrides current values`() {
        val raw = snapshot(damage = 32f)
        val installed = snapshot(damage = 36f)
        val preview = snapshot(damage = 40f)
        val damage = rowByLabel(rows(raw, installed, preview), "damage")
        assertEquals(40f, damage.current, 0.001f)
        assertEquals("40.00 §a(+8.00)", damage.valueText)
    }

    @Test
    fun `aim row converts inaccuracy to accuracy percent`() {
        val rows = rows(raw = snapshot(aimInaccuracy = 0.15f), installed = snapshot(aimInaccuracy = 0.10f))
        val aim = rowByLabel(rows, "aim_inaccuracy")
        assertEquals(85f, aim.base, 0.001f)
        assertEquals(90f, aim.current, 0.001f)
        assertFalse(aim.lowerIsBetter)
        assertEquals("90.0% §a(+5.0%)", aim.valueText)
    }

    @Test
    fun `lower-is-better rows show red on increase and green on decrease`() {
        // ads 开镜时间：越短越好（%.2f 对负差值自动带负号，同上游括号内 (−x) 表现）
        val better = rowByLabel(rows(raw = snapshot(adsTime = 0.35f), installed = snapshot(adsTime = 0.30f)), "ads")
        assertEquals("0.30s §a(-0.05)", better.valueText)
        val worse = rowByLabel(rows(raw = snapshot(adsTime = 0.30f), installed = snapshot(adsTime = 0.35f)), "ads")
        assertEquals("0.35s §c(+0.05)", worse.valueText)
    }

    @Test
    fun `higher-is-better rows show green on increase and red on decrease`() {
        val better = rowByLabel(rows(raw = snapshot(damage = 30f), installed = snapshot(damage = 34f)), "damage")
        assertEquals("34.00 §a(+4.00)", better.valueText)
        val worse = rowByLabel(rows(raw = snapshot(damage = 34f), installed = snapshot(damage = 30f)), "damage")
        assertEquals("30.00 §c(-4.00)", worse.valueText)
    }

    @Test
    fun `no delta rows render plain upstream format`() {
        val same = snapshot(damage = 32f)
        assertEquals("32.00", rowByLabel(rows(raw = same, installed = same), "damage").valueText)
        assertEquals("0.40s", rowByLabel(rows(raw = same, installed = same), "sprint_time").valueText)
        assertEquals("x1.50", rowByLabel(rows(raw = same, installed = same), "head_shot").valueText)
        assertEquals("600rpm", rowByLabel(rows(raw = same, installed = same), "rpm").valueText)
        assertEquals("4.00kg", rowByLabel(rows(raw = same, installed = same), "weight").valueText)
        assertEquals("25.0%", rowByLabel(rows(raw = same, installed = same), "armor_ignore").valueText)
        assertEquals("2", rowByLabel(rows(raw = same, installed = same), "pierce").valueText)
    }

    @Test
    fun `effective range unset placeholder collapses to display cap`() {
        val rows = rows(raw = snapshot(effectiveRange = RefitStatRows.EFFECTIVE_RANGE_UNSET))
        assertEquals(999f, rowByLabel(rows, "effective_range").base, 0.001f)
    }
}
