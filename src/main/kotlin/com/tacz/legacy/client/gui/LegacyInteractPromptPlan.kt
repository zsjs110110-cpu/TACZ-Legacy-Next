package com.tacz.legacy.client.gui

/**
 * GUI07：交互键提示分支树（上游 InteractKeyTextOverlay.renderBlockText/renderEntityText
 * 的纯逻辑抽取）。MC 依赖由调用方收集为布尔事实，本对象只做分支矩阵，
 * 保证与上游分支顺序一致并可单测回归：
 *
 * 1. 展示柜专用分支最优先（不看白名单）：持枪+未锁+槽位有效+(柜格被占|可放置主手物) 才提示；
 * 2. 弹药库分支：持枪时提示"拾取弹药"副标题；
 * 3. 白名单块分支：持枪→交互键；否则持有过滤物（枪/配件/弹药）→使用键；开启按手持过滤时带副标题。
 */
public object LegacyInteractPromptPlan {
    public enum class Action {
        NONE,
        SHOW_INTERACT_KEY,
        SHOW_USE_KEY,
    }

    public const val SUBTITLE_AMMO_STORAGE_PICKUP: String = "gui.tacz.interact_key.text.ammo_storage_pickup"
    public const val SUBTITLE_GUN_SMITH_TABLE_FILTER: String = "gui.tacz.interact_key.text.gun_smith_table_filter"

    /** 块目标的事实集（调用方从 world/hit 收集；展示柜分支的其余字段填否）。 */
    public data class BlockFacts(
        public val isDisplayCase: Boolean,
        public val displayCaseRenderable: Boolean,
        public val isAmmoStorage: Boolean,
        public val canInteractBlock: Boolean,
        public val mainHandHoldGun: Boolean,
        public val mainHandIsFilterItem: Boolean,
        public val willFilterByHand: Boolean,
    ) {
        public companion object {
            public val NONE: BlockFacts = BlockFacts(false, false, false, false, false, false, false)
        }
    }

    /** 展示柜子分支的可渲染条件（上游 renderDisplayCaseText 82–95）。 */
    public fun displayCaseRenderable(
        mainHandHoldGun: Boolean,
        locked: Boolean,
        slotValid: Boolean,
        occupied: Boolean,
        canPlaceHeld: Boolean,
    ): Boolean = mainHandHoldGun && !locked && slotValid && (occupied || canPlaceHeld)

    /** 上游 renderBlockText 58–80 的分支顺序与副标题映射。 */
    public fun decideBlock(facts: BlockFacts): Pair<Action, String?> {
        if (facts.isDisplayCase) {
            return if (facts.displayCaseRenderable) {
                Action.SHOW_INTERACT_KEY to null
            } else {
                Action.NONE to null
            }
        }
        if (facts.isAmmoStorage && facts.mainHandHoldGun) {
            return Action.SHOW_INTERACT_KEY to SUBTITLE_AMMO_STORAGE_PICKUP
        }
        if (facts.canInteractBlock) {
            if (facts.mainHandHoldGun) {
                return Action.SHOW_INTERACT_KEY to if (facts.willFilterByHand) SUBTITLE_GUN_SMITH_TABLE_FILTER else null
            }
            if (facts.mainHandIsFilterItem) {
                return Action.SHOW_USE_KEY to if (facts.willFilterByHand) SUBTITLE_GUN_SMITH_TABLE_FILTER else null
            }
        }
        return Action.NONE to null
    }

    /** 上游 renderEntityText 97–105：持枪且白名单实体才提示。 */
    public fun decideEntity(mainHandHoldGun: Boolean, canInteractEntity: Boolean): Pair<Action, String?> =
        if (mainHandHoldGun && canInteractEntity) Action.SHOW_INTERACT_KEY to null else Action.NONE to null
}
