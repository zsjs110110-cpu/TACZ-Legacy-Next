package com.tacz.legacy.common.entity.shooter

import com.tacz.legacy.api.entity.ReloadState
import com.tacz.legacy.api.entity.ShootResult
import com.tacz.legacy.api.item.IGun
import com.tacz.legacy.api.item.gun.FireMode
import net.minecraft.item.ItemStack
import net.minecraft.nbt.NBTTagCompound
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/**
 * ShooterDataHolder 状态管理的单元回归测试。
 */
class ShooterDataHolderTest {

    private lateinit var holder: ShooterDataHolder

    @Before
    fun setUp() {
        holder = ShooterDataHolder()
    }

    @Test
    fun `initial state has expected defaults`() {
        assertEquals(-1L, holder.shootTimestamp)
        assertEquals(-1L, holder.lastShootTimestamp)
        assertEquals(0, holder.timedShotCount)
        assertEquals(-1L, holder.meleeTimestamp)
        assertEquals(-1, holder.meleePrepTickCount)
        assertEquals(-1L, holder.drawTimestamp)
        assertEquals(-1L, holder.boltTimestamp)
        assertFalse(holder.isBolting)
        assertEquals(0f, holder.aimingProgress, 0.001f)
        assertFalse(holder.isAiming)
        assertEquals(ReloadState.StateType.NOT_RELOADING, holder.reloadStateType)
        assertNull(holder.currentGunItem)
        assertEquals(0f, holder.sprintTimeS, 0.001f)
        assertEquals(-1.0, holder.knockbackStrength, 0.001)
        assertFalse(holder.isCrawling)
    }

    @Test
    fun `initialData resets all combat state`() {
        holder.shootTimestamp = 100L
        holder.lastShootTimestamp = 50L
        holder.timedShotCount = 3
        holder.isAiming = true
        holder.aimingProgress = 0.5f
        holder.reloadStateType = ReloadState.StateType.TACTICAL_RELOAD_FEEDING
        holder.isBolting = true
        holder.sprintTimeS = 0.2f

        holder.initialData()

        assertEquals(-1L, holder.shootTimestamp)
        assertEquals(-1L, holder.lastShootTimestamp)
        assertEquals(0, holder.timedShotCount)
        assertFalse(holder.isAiming)
        assertEquals(0f, holder.aimingProgress, 0.001f)
        assertEquals(ReloadState.StateType.NOT_RELOADING, holder.reloadStateType)
        assertFalse(holder.isBolting)
        assertEquals(0f, holder.sprintTimeS, 0.001f)
    }

    @Test
    fun `reload state type enum isReloading tracks correctly`() {
        assertFalse(ReloadState.StateType.NOT_RELOADING.isReloading())
        assertTrue(ReloadState.StateType.EMPTY_RELOAD_FEEDING.isReloading())
        assertTrue(ReloadState.StateType.EMPTY_RELOAD_FINISHING.isReloading())
        assertTrue(ReloadState.StateType.TACTICAL_RELOAD_FEEDING.isReloading())
        assertTrue(ReloadState.StateType.TACTICAL_RELOAD_FINISHING.isReloading())
    }

    @Test
    fun `ReloadState helper methods`() {
        val empty = ReloadState(ReloadState.StateType.EMPTY_RELOAD_FEEDING, 500L)
        assertTrue(empty.isReloading())
        assertTrue(empty.isReloadingEmpty())
        assertFalse(empty.isReloadingTactical())

        val tactical = ReloadState(ReloadState.StateType.TACTICAL_RELOAD_FINISHING, 200L)
        assertTrue(tactical.isReloading())
        assertFalse(tactical.isReloadingEmpty())
        assertTrue(tactical.isReloadingTactical())
        assertTrue(tactical.isReloadFinishing())

        val notReloading = ReloadState()
        assertFalse(notReloading.isReloading())
        assertEquals(ReloadState.NOT_RELOADING_COUNTDOWN, notReloading.getCountDown())
        // API-02：即使底层计时值残留，NOT_RELOADING 的对外倒计时也必须是 -1。
        notReloading.setCountDown(999L)
        assertEquals(-1L, notReloading.getCountDown())
        assertEquals(-1L, notReloading.getEffectiveCountDown())
        // 非 NOT_RELOADING 状态返回原始剩余时长。
        assertEquals(500L, empty.getCountDown())
        assertEquals(200L, tactical.getCountDown())
    }

    @Test
    fun `ShootResult enum values match upstream`() {
        val expected = setOf(
            "SUCCESS", "UNKNOWN_FAIL", "COOL_DOWN", "NO_AMMO", "NOT_DRAW",
            "NOT_GUN", "ID_NOT_EXIST", "NEED_BOLT", "IS_RELOADING",
            "IS_DRAWING", "IS_BOLTING", "IS_MELEE", "IS_SPRINTING",
            "NETWORK_FAIL", "FORGE_EVENT_CANCEL", "OVERHEATED",
        )
        val actual = ShootResult.entries.map { it.name }.toSet()
        assertEquals(expected, actual)
    }

    @Test
    fun `FireMode enum values and serialization names`() {
        assertEquals(4, FireMode.entries.size)
        assertNotNull(FireMode.valueOf("AUTO"))
        assertNotNull(FireMode.valueOf("SEMI"))
        assertNotNull(FireMode.valueOf("BURST"))
        assertNotNull(FireMode.valueOf("UNKNOWN"))
    }

    // 审计 §16（§15.4 根因）：握手重定 base 必须平移相对射击时间戳。

    @Test
    fun `rebase preserves absolute shot instant`() {
        holder.baseTimestamp = 10_000L
        holder.shootTimestamp = 5_000L
        holder.lastShootTimestamp = 4_000L
        holder.timedShotCount = 2

        holder.rebaseTimestamp(20_000L)

        assertEquals(20_000L, holder.baseTimestamp)
        assertEquals(15_000L, holder.baseTimestamp + holder.shootTimestamp)
        assertEquals(14_000L, holder.baseTimestamp + holder.lastShootTimestamp)
    }

    @Test
    fun `rebase keeps unset sentinels`() {
        holder.baseTimestamp = 10_000L
        holder.shootTimestamp = -1L
        holder.lastShootTimestamp = -1L

        holder.rebaseTimestamp(20_000L)

        assertEquals(-1L, holder.shootTimestamp)
        assertEquals(-1L, holder.lastShootTimestamp)
    }

    @Test
    fun `rebase keeps elapsed interval invariant`() {
        holder.baseTimestamp = 10_000L
        holder.shootTimestamp = 5_000L
        holder.lastShootTimestamp = ShooterDataHolder.NO_TIMESTAMP
        holder.timedShotCount = 1
        // 同一绝对时刻换 epoch：now 不变，elapsed = now - base - shootTs 必须不变
        val now = 17_000L
        val elapsedBefore = (now - holder.baseTimestamp) - holder.shootTimestamp
        assertEquals(2_000L, elapsedBefore)

        holder.rebaseTimestamp(20_000L)

        val elapsedAfter = (now - holder.baseTimestamp) - holder.shootTimestamp
        assertEquals(elapsedBefore, elapsedAfter)
    }
}
