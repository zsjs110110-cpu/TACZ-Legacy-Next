package com.tacz.legacy.client.renderer.scope

/** Pure render-independent layout shared by the actual contour producer and CPU reference tests. */
internal class ScopeContourLayout private constructor(
    val x: Int, val y: Int, val width: Int, val height: Int,
    val mapWidth: Int, val mapHeight: Int
) {
    val pixelScaleX: Float = width.toFloat() / mapWidth
    val pixelScaleY: Float = height.toFloat() / mapHeight
    val jumps: IntArray = jumpSchedule(maxOf(mapWidth, mapHeight))

    companion object {
        const val STORAGE_SIZE = 512

        fun create(screenWidth: Int, screenHeight: Int, x: Int, y: Int, width: Int, height: Int): ScopeContourLayout? {
            if (screenWidth <= 0 || screenHeight <= 0 || x < 0 || y < 0 || width <= 0 || height <= 0 ||
                x.toLong() + width > screenWidth || y.toLong() + height > screenHeight) return null
            val longest = maxOf(width, height)
            // Integer ceil avoids Float rounding and overflow on unusually large valid inputs.
            fun scaled(value: Int): Int = if (longest <= STORAGE_SIZE) value
                else ((value.toLong() * STORAGE_SIZE + longest - 1L) / longest).toInt().coerceIn(1, STORAGE_SIZE)
            return ScopeContourLayout(x, y, width, height, scaled(width), scaled(height))
        }

        fun jumpSchedule(longestMapSide: Int): IntArray {
            require(longestMapSide in 1..STORAGE_SIZE)
            val steps = ArrayList<Int>(10)
            var step = Integer.highestOneBit(longestMapSide - 1)
            while (step > 0) { steps.add(step); step = step shr 1 }
            steps.add(1) // JFA+1, even for a one-cell map.
            return steps.toIntArray()
        }
    }
}
