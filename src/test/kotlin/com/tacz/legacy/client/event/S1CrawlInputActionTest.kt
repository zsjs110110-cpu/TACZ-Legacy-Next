package com.tacz.legacy.client.event

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 复核 §11 回归锁：趴下输入判定必须镜像上游 CrawlKey.onCrawlInput。
 * 重点锁住"不允许趴下但按住键"时**不得每 tick 产生动作**（旧写法在此每 tick 发一次 C2S）。
 */
public class S1CrawlInputActionTest {

    private fun act(
        hold: Boolean = true,
        keyDown: Boolean = false,
        presses: Int = 0,
        crawling: Boolean = false,
        allowed: Boolean = true,
    ): CrawlInputAction = crawlInputAction(hold, keyDown, presses, crawling, allowed)

    @Test
    public fun holdModeOnlyActsOnStateChange() {
        assertEquals(CrawlInputAction.TOGGLE, act(keyDown = true, crawling = false))
        assertEquals(CrawlInputAction.NONE, act(keyDown = true, crawling = true))
        assertEquals(CrawlInputAction.TOGGLE, act(keyDown = false, crawling = true))
        assertEquals(CrawlInputAction.NONE, act(keyDown = false, crawling = false))
    }

    @Test
    public fun notAllowedNeverSpamsWhileHolding() {
        assertEquals("不允许+按住+没趴着：必须 NONE（旧缺陷是每 tick 发包）",
            CrawlInputAction.NONE, act(keyDown = true, crawling = false, allowed = false))
        assertEquals("不允许+按住+正趴着：站起一次",
            CrawlInputAction.STAND, act(keyDown = true, crawling = true, allowed = false))
        assertEquals("站起之后下一 tick 必须 NONE",
            CrawlInputAction.NONE, act(keyDown = true, crawling = false, allowed = false))
    }

    @Test
    public fun toggleModeActsOnPressEdgesOnly() {
        assertEquals(CrawlInputAction.TOGGLE, act(hold = false, presses = 1, crawling = false))
        assertEquals(CrawlInputAction.NONE, act(hold = false, presses = 0, crawling = false))
        assertEquals("不允许时切换模式按键也不动作",
            CrawlInputAction.NONE, act(hold = false, presses = 1, allowed = false))
    }
}
