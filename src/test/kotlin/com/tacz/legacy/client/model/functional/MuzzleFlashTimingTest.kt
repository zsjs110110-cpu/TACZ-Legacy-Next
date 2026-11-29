package com.tacz.legacy.client.model.functional
import org.junit.Assert.*
import org.junit.Test
class MuzzleFlashTimingTest {
    @Test fun rejectsUninitializedFutureAndOtherEpoch() {
        assertEquals(-1L, MuzzleFlashTiming.age(-1, 1, 0, 1))
        assertEquals(-1L, MuzzleFlashTiming.age(100, 1, 0, 1))
        assertEquals(-1L, MuzzleFlashTiming.age(0, 1, 0, 2))
    }
    @Test fun boundaryAndZeroTimestamp() {
        assertEquals(0L, MuzzleFlashTiming.age(0, 1, 0, 1))
        assertEquals(50L, MuzzleFlashTiming.age(0, 1, 50, 1))
        assertEquals(-1L, MuzzleFlashTiming.age(0, 1, 51, 1))
    }
    @Test fun scaleRampAndInvalidInput() {
        assertEquals(0f, MuzzleFlashTiming.scale(0, 2f), 0f)
        assertEquals(0.4f, MuzzleFlashTiming.scale(10, 2f), 0.00001f)
        assertEquals(1f, MuzzleFlashTiming.scale(25, 2f), 0f)
        assertEquals(1f, MuzzleFlashTiming.scale(50, 2f), 0f)
        for (age in longArrayOf(-1, 51)) assertEquals(0f, MuzzleFlashTiming.scale(age, 2f), 0f)
        for (v in floatArrayOf(-1f, Float.NaN, Float.POSITIVE_INFINITY)) assertEquals(0f, MuzzleFlashTiming.scale(25, v), 0f)
    }
}
