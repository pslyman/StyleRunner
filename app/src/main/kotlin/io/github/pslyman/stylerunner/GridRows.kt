package io.github.pslyman.stylerunner

import kotlin.math.floor
import kotlin.math.roundToInt

internal class GridRows(
    viewportHeight: Int,
    nominalPitch: Int,
    private val gap: Int,
    fitViewport: Boolean,
    layoutRows: Int,
) {
    private val extent = viewportHeight + gap
    private val approximateCount = extent.toDouble() / nominalPitch
    private val roundedCount = approximateCount.roundToInt()
    // Keep the saved row count when those rows can fill the viewport with a modest stretch.
    private val fittedCount = if (layoutRows >= 2 && layoutRows < roundedCount &&
        approximateCount <= layoutRows * 1.20
    ) layoutRows else roundedCount
    private val fitted = fitViewport && fittedCount >= 2 && extent / fittedCount > gap
    private val pitch = if (fitted) extent.toDouble() / fittedCount else nominalPitch.toDouble()

    val rowsThatFit = if (fitted) fittedCount else extent / nominalPitch

    fun top(row: Int): Int = (row * pitch).roundToInt()

    fun height(row: Int, count: Int): Int = if (count == 0) 0 else top(row + count) - top(row) - gap

    fun nearestRowOffset(delta: Float): Int = (delta / pitch).roundToInt()

    fun rowAt(position: Float): Int {
        val guess = floor(position / pitch).toInt()
        // Respect the same rounded pixel edges used to place tiles.
        return when {
            position < top(guess) -> guess - 1
            position >= top(guess + 1) -> guess + 1
            else -> guess
        }
    }
}
