package com.tacz.legacy.client.gui

import java.util.Locale

/**
 * A08（对齐上游 GunPropertyDiagrams 与 resource/modifier/custom 下各 Modifier 的 getPropertyDiagramsData）：
 * 改装台属性行的纯逻辑层——行集/顺序/锚点/方向/文本格式与上游逐项对齐。
 *
 * 上游结构：fire_mode + ammo_capacity（INV 分支 / 白条+配件加成绿色延伸）+ sprint_time 为固定行，
 * 其余行由 AttachmentPropertyManager 注册序（ads→ammo_speed→armor_ignore→damage→effective_range→
 * head_shot→inaccuracy[stand/sneak/lie/aim]→knockback→pierce→recoil[pitch/yaw]→rpm→weight）逐项贡献。
 * 本侧把行构造收进 [RefitStatRows.buildRows]，无 MC 类型依赖以便数据测试；
 * 绘制消费端 = GunRefitScreen.drawStatRow。
 *
 * 基准语义（对齐上游 draw 的 defaultLength/modifierLength）：白条=枪 data 原始值（无配件），
 * 彩条端点=已装配件态（无悬停时）或悬停候选项态；差值文本带 §a/§c 色码（原版字体渲染）。
 */

/** 一次属性取数的状态快照（raw/installed/candidate 各构一份）。 */
internal data class RefitStatSnapshot(
    val useInventoryAmmo: Boolean,
    /** 枪 data 弹容（不含扩容配件）。 */
    val ammoCapacityBase: Int,
    /** 含扩容配件/独占覆盖的弹容。 */
    val ammoCapacityCurrent: Int,
    val sprintTime: Float,
    val adsTime: Float,
    val rpm: Float,
    val damage: Float,
    val ammoSpeed: Float,
    /** 0..100 显示口径（上游为 0..1 分数 clamp）。 */
    val armorIgnorePercent: Float,
    val headShotMultiplier: Float,
    val hipfireInaccuracy: Float,
    val sneakInaccuracy: Float,
    val lieInaccuracy: Float,
    /** 开镜散布原值（0..1 分数，上游 InaccuracyType.AIM 同单位）；行内换算为精度 (1-x)。 */
    val aimInaccuracy: Float,
    val knockback: Float,
    val pierce: Float,
    val effectiveRange: Float,
    val recoilPitch: Float,
    val recoilYaw: Float,
    val weight: Float,
    val globalBulletSpeedModifier: Float,
)

/**
 * 单行：base=白条（原始枪 data），current=彩条端点；valueText=成品文本（含 § 色码）。
 * invRow=背包直读行（满条+INV 文本，无差值）；ammoRow=弹容行（绿色加成延伸）。
 */
internal data class RefitStatRow(
    val labelKey: String,
    val base: Float,
    val current: Float,
    val maxValue: Float,
    val lowerIsBetter: Boolean,
    val valueText: String,
    val invRow: Boolean = false,
    val ammoRow: Boolean = false,
)

internal object RefitStatRows {

    // ---- 上游锚点（各 custom Modifier#getPropertyDiagramsData 的 reference 值）----

    const val ANCHOR_AMMO: Float = 100f
    const val ANCHOR_SPRINT: Float = 0.5f
    const val ANCHOR_ADS: Float = 0.5f
    const val ANCHOR_RPM: Float = 1200f
    const val ANCHOR_DAMAGE: Float = 50f
    const val ANCHOR_ARMOR_IGNORE: Float = 100f
    const val ANCHOR_HEAD_SHOT: Float = 5f
    const val ANCHOR_INACCURACY: Float = 10f
    const val ANCHOR_KNOCKBACK: Float = 1f
    const val ANCHOR_PIERCE: Float = 5f
    const val ANCHOR_RECOIL: Float = 5f
    const val ANCHOR_WEIGHT: Float = 20f
    const val ANCHOR_EFFECTIVE_RANGE: Float = 100f
    const val AMMO_SPEED_MAX_BASE: Float = 600f

    /** effective_range 无距离曲线时的占位基准（上游 Integer.MAX_VALUE，展示层收敛）。 */
    const val EFFECTIVE_RANGE_UNSET: Float = 1.0E9f
    private const val EFFECTIVE_RANGE_DISPLAY_CAP: Float = 999f

    /** 行集/顺序/文本与上游对齐；preview=null 时 current 取 installed（显示已装配件加成）。 */
    fun buildRows(raw: RefitStatSnapshot, installed: RefitStatSnapshot, preview: RefitStatSnapshot?): List<RefitStatRow> {
        return listOf(
            ammoRow(raw, installed, preview),
            fixedRow(
                "gui.tacz.gun_refit.property_diagrams.sprint_time",
                raw.sprintTime, installed.sprintTime, preview?.sprintTime,
                ANCHOR_SPRINT, lowerIsBetter = true,
                format = RowFormats("%.2fs", "%.2fs §a(%.2f)", "%.2fs §c(+%.2f)"),
            ),
            barRow(
                "gui.tacz.gun_refit.property_diagrams.ads",
                raw.adsTime, installed.adsTime, preview?.adsTime,
                ANCHOR_ADS, lowerIsBetter = true,
                format = RowFormats("%.2fs", "%.2fs §a(%.2f)", "%.2fs §c(+%.2f)"),
            ),
            barRow(
                "gui.tacz.gun_refit.property_diagrams.ammo_speed",
                raw.ammoSpeed, installed.ammoSpeed, preview?.ammoSpeed,
                ammoSpeedMax(installed), lowerIsBetter = false,
                format = RowFormats("%.0fm/s", "%.0fm/s §a(+%.0f)", "%.0fm/s §c(%.0f)"),
            ),
            barRow(
                "gui.tacz.gun_refit.property_diagrams.armor_ignore",
                raw.armorIgnorePercent, installed.armorIgnorePercent, preview?.armorIgnorePercent,
                ANCHOR_ARMOR_IGNORE, lowerIsBetter = false,
                format = RowFormats("%.1f%%", "%.1f%% §a(+%.1f%%)", "%.1f%% §c(%.1f%%)"),
            ),
            barRow(
                "gui.tacz.gun_refit.property_diagrams.damage",
                raw.damage, installed.damage, preview?.damage,
                ANCHOR_DAMAGE, lowerIsBetter = false,
                format = RowFormats("%.2f", "%.2f §a(+%.2f)", "%.2f §c(%.2f)"),
            ),
            barRow(
                "gui.tacz.gun_refit.property_diagrams.effective_range",
                displayRange(raw.effectiveRange), displayRange(installed.effectiveRange), preview?.effectiveRange?.let(::displayRange),
                ANCHOR_EFFECTIVE_RANGE, lowerIsBetter = false,
                format = RowFormats("%.1fm", "%.1fm §a(+%.1f)", "%.1fm §c(%.1f)"),
            ),
            barRow(
                "gui.tacz.gun_refit.property_diagrams.head_shot",
                raw.headShotMultiplier, installed.headShotMultiplier, preview?.headShotMultiplier,
                ANCHOR_HEAD_SHOT, lowerIsBetter = false,
                format = RowFormats("x%.2f", "x%.2f §a(+%.2f)", "x%.2f §c(%.2f)"),
            ),
            barRow(
                "gui.tacz.gun_refit.property_diagrams.hipfire_inaccuracy",
                raw.hipfireInaccuracy, installed.hipfireInaccuracy, preview?.hipfireInaccuracy,
                ANCHOR_INACCURACY, lowerIsBetter = true,
                format = RowFormats("%.2f", "%.2f §a(%.2f)", "%.2f §c(+%.2f)"),
            ),
            barRow(
                "gui.tacz.gun_refit.property_diagrams.sneak_inaccuracy",
                raw.sneakInaccuracy, installed.sneakInaccuracy, preview?.sneakInaccuracy,
                ANCHOR_INACCURACY, lowerIsBetter = true,
                format = RowFormats("%.2f", "%.2f §a(%.2f)", "%.2f §c(+%.2f)"),
            ),
            barRow(
                "gui.tacz.gun_refit.property_diagrams.lie_inaccuracy",
                raw.lieInaccuracy, installed.lieInaccuracy, preview?.lieInaccuracy,
                ANCHOR_INACCURACY, lowerIsBetter = true,
                format = RowFormats("%.2f", "%.2f §a(%.2f)", "%.2f §c(+%.2f)"),
            ),
            aimRow(raw.aimInaccuracy, installed.aimInaccuracy, preview?.aimInaccuracy),
            barRow(
                "gui.tacz.gun_refit.property_diagrams.knockback",
                raw.knockback, installed.knockback, preview?.knockback,
                ANCHOR_KNOCKBACK, lowerIsBetter = false,
                format = RowFormats("%.2f", "%.2f §a(+%.2f)", "%.2f §c(%.2f)"),
            ),
            barRow(
                "gui.tacz.gun_refit.property_diagrams.pierce",
                raw.pierce, installed.pierce, preview?.pierce,
                ANCHOR_PIERCE, lowerIsBetter = false,
                format = RowFormats("%.0f", "%.0f §a(+%.0f)", "%.0f §c(%.0f)"),
            ),
            barRow(
                "gui.tacz.gun_refit.property_diagrams.pitch",
                raw.recoilPitch, installed.recoilPitch, preview?.recoilPitch,
                ANCHOR_RECOIL, lowerIsBetter = true,
                format = RowFormats("%.2f", "%.2f §a(%.2f)", "%.2f §c(+%.2f)"),
            ),
            barRow(
                "gui.tacz.gun_refit.property_diagrams.yaw",
                raw.recoilYaw, installed.recoilYaw, preview?.recoilYaw,
                ANCHOR_RECOIL, lowerIsBetter = true,
                format = RowFormats("%.2f", "%.2f §a(%.2f)", "%.2f §c(+%.2f)"),
            ),
            barRow(
                "gui.tacz.gun_refit.property_diagrams.rpm",
                raw.rpm, installed.rpm, preview?.rpm,
                ANCHOR_RPM, lowerIsBetter = false,
                format = RowFormats("%.0frpm", "%.0frpm §a(+%.0f)", "%.0frpm §c(%.0f)"),
            ),
            barRow(
                "gui.tacz.gun_refit.property_diagrams.weight",
                raw.weight, installed.weight, preview?.weight,
                ANCHOR_WEIGHT, lowerIsBetter = true,
                format = RowFormats("%.2fkg", "%.2fkg §a(%.2f)", "%.2fkg §c(+%.2f)"),
            ),
        )
    }

    /** 上游同款三元组：无差值 / 改善（§a）/ 劣化（§c）——方向语义由 lowerIsBetter 决定选支。 */
    private data class RowFormats(val plain: String, val better: String, val worse: String)

    /** 弹速条上限：600 × 全局弹速乘数（上游 AmmoConfig.GLOBAL_BULLET_SPEED_MODIFIER 同语义）。 */
    private fun ammoSpeedMax(snapshot: RefitStatSnapshot): Float =
        (AMMO_SPEED_MAX_BASE * snapshot.globalBulletSpeedModifier).coerceAtLeast(0.001f)

    private fun displayRange(value: Float): Float =
        if (value >= EFFECTIVE_RANGE_UNSET) EFFECTIVE_RANGE_DISPLAY_CAP else value

    /** 固定行（无配件 modifier 消费，理论无差值；保留方向语义防第三方扩展）。 */
    private fun fixedRow(
        labelKey: String,
        raw: Float,
        installed: Float,
        preview: Float?,
        anchor: Float,
        lowerIsBetter: Boolean,
        format: RowFormats,
    ): RefitStatRow {
        val value = preview ?: installed
        val delta = value - raw
        val valueText = if (abs(delta) < 0.0005f) {
            format(value, format.plain)
        } else {
            if (if (lowerIsBetter) delta < 0f else delta > 0f) format(value, delta, format.better) else format(value, delta, format.worse)
        }
        return RefitStatRow(labelKey, raw, value, anchor, lowerIsBetter, valueText)
    }

    /** 通用条形行：文本=当前值 + §a/§c 差值（方向按 lowerIsBetter，同上游 positivelyBetter）。 */
    private fun barRow(
        labelKey: String,
        raw: Float,
        installed: Float,
        preview: Float?,
        anchor: Float,
        lowerIsBetter: Boolean,
        format: RowFormats,
    ): RefitStatRow {
        val value = preview ?: installed
        val delta = value - raw
        val valueText = if (abs(delta) < 0.0005f) {
            format(value, format.plain)
        } else {
            if (if (lowerIsBetter) delta < 0f else delta > 0f) format(value, delta, format.better) else format(value, delta, format.worse)
        }
        return RefitStatRow(labelKey, raw, value, anchor, lowerIsBetter, valueText)
    }

    private fun format(value: Float, pattern: String): String = String.format(Locale.ROOT, pattern, value)

    private fun format(value: Float, delta: Float, pattern: String): String =
        String.format(Locale.ROOT, pattern, value, delta)

    private fun abs(value: Float): Float = if (value < 0f) -value else value

    /** 弹容行：背包直读=满条+INV；否则白条到基准 + 配件加成绿色延伸 + "%d (+%d)"。 */
    private fun ammoRow(raw: RefitStatSnapshot, installed: RefitStatSnapshot, preview: RefitStatSnapshot?): RefitStatRow {
        if (raw.useInventoryAmmo) {
            return RefitStatRow(
                labelKey = "gui.tacz.gun_refit.property_diagrams.ammo_capacity",
                base = ANCHOR_AMMO,
                current = ANCHOR_AMMO,
                maxValue = ANCHOR_AMMO,
                lowerIsBetter = false,
                valueText = "INV",
                invRow = true,
                ammoRow = true,
            )
        }
        val current = preview?.ammoCapacityCurrent ?: installed.ammoCapacityCurrent
        val base = raw.ammoCapacityBase
        val bonus = current - base
        val valueText = if (bonus > 0) {
            String.format(Locale.ROOT, "%d §a(+%d)", current, bonus)
        } else {
            String.format(Locale.ROOT, "%d", current)
        }
        return RefitStatRow(
            labelKey = "gui.tacz.gun_refit.property_diagrams.ammo_capacity",
            base = base.toFloat(),
            current = current.toFloat(),
            maxValue = ANCHOR_AMMO,
            lowerIsBetter = false,
            valueText = valueText,
            ammoRow = true,
        )
    }

    /** 开镜精度行（上游 buildAim：显示 (1-散布)×100%，越高越好）。 */
    private fun aimRow(rawInaccuracy: Float, installedInaccuracy: Float, previewInaccuracy: Float?): RefitStatRow {
        val rawAccuracy = accuracy(rawInaccuracy)
        val value = accuracy(previewInaccuracy ?: installedInaccuracy)
        val delta = value - rawAccuracy
        val valueText = if (abs(delta) < 0.05f) {
            String.format(Locale.ROOT, "%.1f%%", value)
        } else {
            if (delta > 0f) {
                String.format(Locale.ROOT, "%.1f%% §a(+%.1f%%)", value, delta)
            } else {
                String.format(Locale.ROOT, "%.1f%% §c(%.1f%%)", value, delta)
            }
        }
        return RefitStatRow(
            labelKey = "gui.tacz.gun_refit.property_diagrams.aim_inaccuracy",
            base = rawAccuracy,
            current = value,
            maxValue = ANCHOR_ARMOR_IGNORE,
            lowerIsBetter = false,
            valueText = valueText,
        )
    }

    private fun accuracy(aimInaccuracy: Float): Float = ((1f - aimInaccuracy).coerceIn(0f, 1f)) * 100f
}
