package com.tacz.legacy.common.entity.shooter

import com.tacz.legacy.common.resource.ChargeData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * G2（施工图 GP-A / 对齐上游 LivingEntityShoot:161-222）：充能进度校验的单元回归。
 * 上游四重校验：finite / 负值容差 / 下限（fireThreshold）/ 上限（elapsed 可达进度+4tick 容差）。
 */
class ChargeProgressReasonableTest {

    /** maxCharge=1.0 / fireThreshold=0.6 / increasePerTick=0.2 / decreaseOnFire=0 / auto */
    private val charge = ChargeData(
        chargeType = "auto",
        increasePerTick = 0.2f,
        decreasePerTick = 0.5f,
        decreaseOnFire = 0f,
        maxCharge = 1.0f,
        fireThreshold = 0.6f,
        chargeDuringCooldown = false,
    )

    private val delayCharge = charge.copy(chargeType = "delay")

    /** 无 charge 枪（chargeData=null）的上下文。 */
    private fun ctx(
        shootTimestamp: Long = -1L,
        baseTimestamp: Long = 0L,
        drawTimestamp: Long = -1L,
        nowMs: Long = 0L,
        lastChargeProgress: Float = 0f,
        hasTimedShot: Boolean = shootTimestamp != ShooterDataHolder.NO_TIMESTAMP,
    ) = LivingEntityShoot.ChargeReasonableContext(
        shootTimestamp = shootTimestamp,
        baseTimestamp = baseTimestamp,
        drawTimestamp = drawTimestamp,
        nowMs = nowMs,
        hasTimedShot = hasTimedShot,
        chargeProgressAfterLastFire = {
            LivingEntityShoot.getChargeProgressAfterLastFire(it, shootTimestamp, lastChargeProgress, hasTimedShot)
        },
    )

    @Test
    fun `non-finite progress is rejected`() {
        assertFalse(LivingEntityShoot.isChargeProgressReasonable(charge, Float.NaN, ctx()))
        assertFalse(LivingEntityShoot.isChargeProgressReasonable(charge, Float.POSITIVE_INFINITY, ctx()))
        assertFalse(LivingEntityShoot.isChargeProgressReasonable(charge, Float.NEGATIVE_INFINITY, ctx()))
    }

    @Test
    fun `gun without charge data requires progress near zero`() {
        assertTrue(LivingEntityShoot.isChargeProgressReasonable(null, 0f, ctx()))
        assertTrue(LivingEntityShoot.isChargeProgressReasonable(null, 0.0009f, ctx()))
        assertFalse(LivingEntityShoot.isChargeProgressReasonable(null, 0.01f, ctx()))
        assertFalse(LivingEntityShoot.isChargeProgressReasonable(null, -0.01f, ctx()))
    }

    @Test
    fun `negative progress beyond tolerance is rejected`() {
        assertFalse(LivingEntityShoot.isChargeProgressReasonable(charge, -0.01f, ctx()))
    }

    @Test
    fun `below fire threshold is rejected`() {
        assertFalse(LivingEntityShoot.isChargeProgressReasonable(charge, 0.5f, ctx()))
        // 容差 0.001：0.599 + 0.001 < 0.6 仍拒绝
        assertFalse(LivingEntityShoot.isChargeProgressReasonable(charge, 0.599f, ctx()))
        // 恰好达标（0.6 - 0.001 不再小于 0.6）
        assertTrue(LivingEntityShoot.isChargeProgressReasonable(charge, 0.5999f, ctx()))
    }

    @Test
    fun `progress beyond elapsed-reasonable cap is rejected`() {
        // 未射击过（shootTimestamp=-1）且未切枪（drawTimestamp=-1）：elapsed=0，上限=4tick*0.2=0.8
        // 0.85 > 0.8 + 0.001 → 拒绝
        assertFalse(LivingEntityShoot.isChargeProgressReasonable(charge, 0.85f, ctx()))
        // 0.8（等于上限）通过
        assertTrue(LivingEntityShoot.isChargeProgressReasonable(charge, 0.8f, ctx()))
    }

    @Test
    fun `elapsed time raises the reasonable cap`() {
        // 上次射击后过了 1 秒（20tick）：上限=4*0.2 + 20*0.2 = 4.8 → clamp 到 maxCharge=1.0
        val context = ctx(shootTimestamp = 0L, baseTimestamp = 0L, nowMs = 1_000L)
        assertTrue(LivingEntityShoot.isChargeProgressReasonable(charge, 1.0f, context))
    }

    @Test
    fun `delay charge type resets progress after last fire`() {
        // delay 型：上次射击后遗留进度重置为 0——上限只由 elapsed 决定
        val delayCtx = ctx(shootTimestamp = 0L, baseTimestamp = 0L, nowMs = 100L, lastChargeProgress = 1.0f)
        // elapsed=100ms=2tick，上限=(2+4)*0.2=1.2→clamp 1.0；1.0 通过
        assertTrue(LivingEntityShoot.isChargeProgressReasonable(delayCharge, 1.0f, delayCtx))
    }

    @Test
    fun `auto charge keeps residual progress after last fire`() {
        // auto 型：上次射击后遗留 max(0, 1.0-0)=1.0——即使 elapsed=0，上限=1.0+0.8→clamp 1.0
        val autoCtx = ctx(shootTimestamp = 0L, baseTimestamp = 0L, nowMs = 0L, lastChargeProgress = 1.0f)
        assertTrue(LivingEntityShoot.isChargeProgressReasonable(charge, 1.0f, autoCtx))
    }

    @Test
    fun `validateChargeProgress clamps and zeroes`() {
        // clamp 语义（对齐上游 validateChargeProgress：超上限归一到 maxCharge，不是 0）
        assertEquals(1.0f, LivingEntityShoot.validateChargeProgress(charge, 2.0f, true), 0.0001f)
        assertEquals(0.7f, LivingEntityShoot.validateChargeProgress(charge, 0.7f, true), 0.0001f)
        assertEquals(0.6f, LivingEntityShoot.validateChargeProgress(charge, 0.6f, true), 0.0001f)
        assertEquals(0.0f, LivingEntityShoot.validateChargeProgress(charge, -0.5f, true), 0.0001f)
        // 无上下文 → 0
        assertEquals(0f, LivingEntityShoot.validateChargeProgress(charge, 0.9f, false), 0.0001f)
        // 非 finite → 0
        assertEquals(0f, LivingEntityShoot.validateChargeProgress(charge, Float.NaN, true), 0.0001f)
        // 无 chargeData → 0
        assertEquals(0f, LivingEntityShoot.validateChargeProgress(null, 0.9f, true), 0.0001f)
    }

    @Test
    fun `charge elapsed treats a valid minus one timestamp as a previous shot`() {
        // rebase 后合法时间戳恰为 -1：绝对射击时刻 = base + ts = 1001 + (-1) = 1000；
        // now=1150 → elapsed=150ms=3tick，上限=(3+4)*0.2=1.4→clamp 1.0，0.9 必须通过。
        val timed = ctx(shootTimestamp = -1L, baseTimestamp = 1_001L, nowMs = 1_150L, hasTimedShot = true)
        assertTrue(LivingEntityShoot.isChargeProgressReasonable(charge, 0.9f, timed))

        // 若仍用值判断把 -1 当成“未射击”，elapsed 回退到 draw/0，上限只有 0.8，0.9 会被误拒。
        val legacy = ctx(shootTimestamp = -1L, baseTimestamp = 1_001L, nowMs = 1_150L, hasTimedShot = false)
        assertFalse(LivingEntityShoot.isChargeProgressReasonable(charge, 0.9f, legacy))
    }
}
