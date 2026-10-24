package com.olzhasstik.madplus.account

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory

enum class FlagHudAsset(val fileName: String?) {
    NONE(null),
    DEPLOYED("sc_deployed.png"),
    ENDING("sc_ending.png"),
    CONTROL("prepare_to_resume_racing.png"),
    FORMATION_LAP("formation_lap.png"),
    VSC_DEPLOYED("vsc_deployed.png"),
    VSC_ENDING("vsc_ending.png"),
    RETURN_TO_RACING_SPEED("return_to_racing_speed.png"),
    GREEN("green_flag.png"),
    RED("red_flag.png"),
}

fun FlagHudAsset.loadBitmap(context: Context): Bitmap? {
    val name = fileName ?: return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.assets.open("hazards/$name").use { BitmapFactory.decodeStream(it, null, bounds) }

    val sampleSize = calculateSampleSize(
        bounds.outWidth,
        MAX_DECODE_WIDTH,
    )
    return context.assets.open("hazards/$name").use { stream ->
        BitmapFactory.decodeStream(
            stream,
            null,
            BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inScaled = false
                inPreferredConfig = Bitmap.Config.ARGB_8888
            },
        )
    }
}

private fun calculateSampleSize(width: Int, maxWidth: Int): Int {
    var sampleSize = 1
    while (width / (sampleSize * 2) >= maxWidth) {
        sampleSize *= 2
    }
    return sampleSize
}

private const val MAX_DECODE_WIDTH = 1_000

fun FlagState.asset(): FlagHudAsset = when (this) {
    FlagState.NONE -> FlagHudAsset.NONE
    FlagState.DEPLOYED -> FlagHudAsset.DEPLOYED
    FlagState.ENDING -> FlagHudAsset.ENDING
    FlagState.CONTROL -> FlagHudAsset.CONTROL
    FlagState.GREEN -> FlagHudAsset.GREEN
    FlagState.RED -> FlagHudAsset.RED
}
