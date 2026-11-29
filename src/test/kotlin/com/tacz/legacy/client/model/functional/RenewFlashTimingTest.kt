package com.tacz.legacy.client.model.functional
import org.junit.Assert.*
import org.junit.Test
class RenewFlashTimingTest {
    @Test fun bindsOnFirstVisibleRenderAndFadesAtTwentyMs() {
        val t = RenewFlashTiming()
        assertEquals(1f, t.alpha(1000.0), 0f)
        assertEquals(1f, t.alpha(1018.0), 0f)
        assertEquals(.5f, t.alpha(1019.0), 0f)
        assertEquals(0f, t.alpha(1020.0), 0f)
    }
    @Test fun pausedClockDoesNotAgeAndRegressionDoesNotResurrect() {
        val t = RenewFlashTiming()
        assertEquals(1f, t.alpha(50.0), 0f)
        repeat(100) { assertEquals(1f, t.alpha(50.0), 0f) }
        assertEquals(0f, t.alpha(100.0), 0f)
        assertEquals(0f, t.alpha(50.0), 0f)
    }
    @Test fun rejectsNonFiniteSamplesWithoutBinding() {
        val t = RenewFlashTiming()
        assertEquals(0f, t.alpha(Double.NaN), 0f)
        assertEquals(0f, t.alpha(Double.POSITIVE_INFINITY), 0f)
        assertEquals(1f, t.alpha(0.0), 0f)
    }
    @Test fun pauseAtFadeBoundaryIgnoresDriftingTimerAndReanchorsOnResume() {
        val t = RenewFlashTiming()
        assertEquals(1f, t.alpha(100.0, false), 0f)
        assertEquals(1f, t.alpha(118.0, false), 0f)
        for (sample in doubleArrayOf(149.0, 101.0, 10000.0, 120.0)) {
            assertEquals(1f, t.alpha(sample, true), 0f)
        }
        assertEquals(1f, t.alpha(140.0, false), 0f)
        assertEquals(.5f, t.alpha(141.0, false), 0f)
        assertEquals(0f, t.alpha(142.0, false), 0f)
        assertEquals(0f, t.alpha(1.0, true), 0f)
        assertEquals(0f, t.alpha(2.0, false), 0f)
    }
    @Test fun newShotDuringPauseBindsOnlyAtFirstResumedRender() {
        val t = RenewFlashTiming()
        for (sample in doubleArrayOf(0.0, 49.0, 1.0, 5000.0)) {
            assertEquals(0f, t.alpha(sample, true), 0f)
        }
        assertEquals(1f, t.alpha(20.0, false), 0f)
        assertEquals(1f, t.alpha(38.0, false), 0f)
        assertEquals(0f, t.alpha(40.0, false), 0f)
    }
}
