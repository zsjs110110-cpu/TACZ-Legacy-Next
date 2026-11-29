package com.tacz.legacy.common.entity.shooter

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 施工图 S1 / 比对 D-W5④：趴下判定语义对齐上游 1.2.0 canCrawl()。
 * 重点锁住"未持枪玩家默认允许趴下"——改前本侧在此返回 false（语义反向）。
 */
public class S1CrawlDecisionTest {

    private fun decide(
        enabled: Boolean = true,
        withoutGun: Boolean = true,
        isPlayer: Boolean = true,
        invalidState: Boolean = false,
        invalidMovement: Boolean = false,
        incompatiblePose: Boolean = false,
        heldCanCrawl: Boolean? = null,
    ): Boolean = LivingEntityCrawl.crawlDecision(
        enabled, withoutGun, isPlayer, invalidState, invalidMovement, incompatiblePose, heldCanCrawl,
    )

    @Test
    public fun emptyHandedPlayerMayCrawlByDefault() {
        assertTrue("上游 EnableCrawlWithoutGun 默认 true：空手玩家应能趴下", decide())
    }

    @Test
    public fun configCanDisableCrawlWithoutGun() {
        assertFalse(decide(withoutGun = false))
        assertTrue("持枪且 can_crawl=true 不受该键影响", decide(withoutGun = false, heldCanCrawl = true))
    }

    @Test
    public fun nonPlayerWithoutGunCannotCrawl() {
        assertFalse(decide(isPlayer = false))
    }

    @Test
    public fun gunCanCrawlStillGates() {
        assertFalse(decide(heldCanCrawl = false))
        assertTrue(decide(heldCanCrawl = true))
    }

    @Test
    public fun masterSwitchAndExclusionsGate() {
        assertFalse(decide(enabled = false))
        assertFalse(decide(invalidState = true))
        assertFalse(decide(invalidMovement = true))
        assertFalse(decide(incompatiblePose = true))
        assertFalse("排除条件对持枪分支同样生效", decide(heldCanCrawl = true, invalidMovement = true))
    }
}
