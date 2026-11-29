package com.tacz.legacy.client.gui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * GUI07：交互键提示分支树回归（上游 InteractKeyTextOverlay.renderBlockText 58–80 /
 * renderDisplayCaseText 82–95 / renderEntityText 97–105 的分支矩阵）。
 */
class LegacyInteractPromptPlanTest {

    private fun facts(
        isDisplayCase: Boolean = false,
        displayCaseRenderable: Boolean = false,
        isAmmoStorage: Boolean = false,
        canInteractBlock: Boolean = false,
        mainHandHoldGun: Boolean = false,
        mainHandIsFilterItem: Boolean = false,
        willFilterByHand: Boolean = false,
    ): LegacyInteractPromptPlan.BlockFacts = LegacyInteractPromptPlan.BlockFacts(
        isDisplayCase,
        displayCaseRenderable,
        isAmmoStorage,
        canInteractBlock,
        mainHandHoldGun,
        mainHandIsFilterItem,
        willFilterByHand,
    )

    // ---- 展示柜专用分支（不看白名单，最优先） ----

    @Test
    fun `display case renderable shows interact key without subtitle`() {
        val plan = LegacyInteractPromptPlan.decideBlock(facts(isDisplayCase = true, displayCaseRenderable = true))
        assertEquals(LegacyInteractPromptPlan.Action.SHOW_INTERACT_KEY, plan.first)
        assertNull(plan.second)
    }

    @Test
    fun `display case not holding gun or locked or invalid slot shows nothing`() {
        // 上游：!mainHandHoldGun || LOCKED → return
        assertFalse(
            LegacyInteractPromptPlan.displayCaseRenderable(
                mainHandHoldGun = false,
                locked = false,
                slotValid = true,
                occupied = true,
                canPlaceHeld = true,
            ),
        )
        assertFalse(
            LegacyInteractPromptPlan.displayCaseRenderable(
                mainHandHoldGun = true,
                locked = true,
                slotValid = true,
                occupied = true,
                canPlaceHeld = true,
            ),
        )
        assertFalse(
            LegacyInteractPromptPlan.displayCaseRenderable(
                mainHandHoldGun = true,
                locked = false,
                slotValid = false,
                occupied = true,
                canPlaceHeld = true,
            ),
        )
    }

    @Test
    fun `display case renders when slot occupied even without placeable hand item`() {
        // 柜格被占（可取/可旋转）→ 提示
        assertTrue(
            LegacyInteractPromptPlan.displayCaseRenderable(
                mainHandHoldGun = true,
                locked = false,
                slotValid = true,
                occupied = true,
                canPlaceHeld = false,
            ),
        )
        // 空柜 + 主手可放置物 → 提示
        assertTrue(
            LegacyInteractPromptPlan.displayCaseRenderable(
                mainHandHoldGun = true,
                locked = false,
                slotValid = true,
                occupied = false,
                canPlaceHeld = true,
            ),
        )
        // 空柜 + 主手不可放置 → 不提示（上游 occupied || canPlaceHeld）
        assertFalse(
            LegacyInteractPromptPlan.displayCaseRenderable(
                mainHandHoldGun = true,
                locked = false,
                slotValid = true,
                occupied = false,
                canPlaceHeld = false,
            ),
        )
    }

    @Test
    fun `display case branch short-circuits whitelist branch`() {
        // 展示柜不可渲染时即使块也在白名单也不走到白名单分支（上游顺序）
        val plan = LegacyInteractPromptPlan.decideBlock(
            facts(isDisplayCase = true, displayCaseRenderable = false, canInteractBlock = true, mainHandHoldGun = true),
        )
        assertEquals(LegacyInteractPromptPlan.Action.NONE, plan.first)
    }

    // ---- 弹药库分支 ----

    @Test
    fun `ammo storage with gun shows pickup subtitle`() {
        val plan = LegacyInteractPromptPlan.decideBlock(facts(isAmmoStorage = true, mainHandHoldGun = true))
        assertEquals(LegacyInteractPromptPlan.Action.SHOW_INTERACT_KEY, plan.first)
        assertEquals(LegacyInteractPromptPlan.SUBTITLE_AMMO_STORAGE_PICKUP, plan.second)
    }

    @Test
    fun `ammo storage without gun falls through to whitelist branch`() {
        // 不持枪 → 弹药库分支不放行；不在白名单 → NONE（上游同语义）
        val plan = LegacyInteractPromptPlan.decideBlock(facts(isAmmoStorage = true, mainHandHoldGun = false))
        assertEquals(LegacyInteractPromptPlan.Action.NONE, plan.first)
    }

    // ---- 白名单块分支（枪桌等） ----

    @Test
    fun `whitelist block with gun shows interact key and filter subtitle only when willFilter`() {
        val filtered = LegacyInteractPromptPlan.decideBlock(
            facts(canInteractBlock = true, mainHandHoldGun = true, mainHandIsFilterItem = true, willFilterByHand = true),
        )
        assertEquals(LegacyInteractPromptPlan.Action.SHOW_INTERACT_KEY, filtered.first)
        assertEquals(LegacyInteractPromptPlan.SUBTITLE_GUN_SMITH_TABLE_FILTER, filtered.second)

        val unfiltered = LegacyInteractPromptPlan.decideBlock(
            facts(canInteractBlock = true, mainHandHoldGun = true, mainHandIsFilterItem = true, willFilterByHand = false),
        )
        assertEquals(LegacyInteractPromptPlan.Action.SHOW_INTERACT_KEY, unfiltered.first)
        assertNull(unfiltered.second)
    }

    @Test
    fun `whitelist block without gun but holding filter item shows use key`() {
        // 上游 76-78：不持枪但主手是过滤物 → 使用键 + 过滤副标题
        val plan = LegacyInteractPromptPlan.decideBlock(
            facts(canInteractBlock = true, mainHandHoldGun = false, mainHandIsFilterItem = true, willFilterByHand = true),
        )
        assertEquals(LegacyInteractPromptPlan.Action.SHOW_USE_KEY, plan.first)
        assertEquals(LegacyInteractPromptPlan.SUBTITLE_GUN_SMITH_TABLE_FILTER, plan.second)
    }

    @Test
    fun `whitelist block without gun and without filter item shows nothing`() {
        val plan = LegacyInteractPromptPlan.decideBlock(facts(canInteractBlock = true))
        assertEquals(LegacyInteractPromptPlan.Action.NONE, plan.first)
    }

    @Test
    fun `plain block shows nothing`() {
        assertEquals(
            LegacyInteractPromptPlan.Action.NONE,
            LegacyInteractPromptPlan.decideBlock(facts()).first,
        )
    }

    // ---- 实体分支 ----

    @Test
    fun `entity shows interact key only when holding gun`() {
        assertEquals(
            LegacyInteractPromptPlan.Action.SHOW_INTERACT_KEY,
            LegacyInteractPromptPlan.decideEntity(mainHandHoldGun = true, canInteractEntity = true).first,
        )
        assertEquals(
            LegacyInteractPromptPlan.Action.NONE,
            LegacyInteractPromptPlan.decideEntity(mainHandHoldGun = false, canInteractEntity = true).first,
        )
        assertEquals(
            LegacyInteractPromptPlan.Action.NONE,
            LegacyInteractPromptPlan.decideEntity(mainHandHoldGun = true, canInteractEntity = false).first,
        )
    }
}
