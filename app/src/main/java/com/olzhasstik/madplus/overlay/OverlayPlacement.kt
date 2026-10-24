package com.olzhasstik.madplus.overlay

import kotlin.math.roundToInt


internal object OverlayPlacement {
    data class Position(val x: Int, val y: Int)

    fun resolve(
        screenWidth: Int,
        screenHeight: Int,
        width: Int,
        height: Int,
        savedX: Float,
        savedY: Float,
        defaultX: Float? = null,
        defaultY: Float = 0.06f,
    ): Position {
        val landscapeWidth = maxOf(screenWidth, screenHeight).coerceAtLeast(1)
        val landscapeHeight = minOf(screenWidth, screenHeight).coerceAtLeast(1)
        val x = savedX.takeIf { it.isFinite() && it >= 0f } ?: defaultX
            ?: ((landscapeWidth - width) / 2f / landscapeWidth).coerceAtLeast(0f)
        val y = savedY.takeIf { it.isFinite() && it >= 0f } ?: defaultY
        return Position(
            (x * landscapeWidth).roundToInt().coerceIn(0, (landscapeWidth - width).coerceAtLeast(0)),
            (y * landscapeHeight).roundToInt().coerceIn(0, (landscapeHeight - height).coerceAtLeast(0)),
        )
    }

    fun normalize(position: Position, screenWidth: Int, screenHeight: Int): Pair<Float, Float> =
        (position.x.toFloat() / maxOf(screenWidth, screenHeight).coerceAtLeast(1)).coerceIn(0f, 1f) to
            (position.y.toFloat() / minOf(screenWidth, screenHeight).coerceAtLeast(1)).coerceIn(0f, 1f)
}
