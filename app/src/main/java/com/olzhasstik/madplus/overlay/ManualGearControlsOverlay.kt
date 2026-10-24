package com.olzhasstik.madplus.overlay

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.WindowManager
import android.widget.Button
import com.olzhasstik.madplus.MadPlusVpnService
import kotlin.math.roundToInt

internal class ManualGearControlsOverlay(
    context: Context,
    private val onUpshift: () -> Unit,
    private val onDownshift: () -> Unit,
) {
    private val appContext = context.applicationContext
    private val windowManager = appContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val preferences = appContext.getSharedPreferences(
        MadPlusVpnService.PREFS_NAME,
        Context.MODE_PRIVATE,
    )
    private var editing = false
    private val upshift = GearButtonWindow(
        "+", "Upshift", onUpshift,
        MadPlusVpnService.PREF_MANUAL_GEAR_UP_X,
        MadPlusVpnService.PREF_MANUAL_GEAR_UP_Y,
        DEFAULT_X, DEFAULT_UP_Y,
    )
    private val downshift = GearButtonWindow(
        "−", "Downshift", onDownshift,
        MadPlusVpnService.PREF_MANUAL_GEAR_DOWN_X,
        MadPlusVpnService.PREF_MANUAL_GEAR_DOWN_Y,
        DEFAULT_X, DEFAULT_DOWN_Y,
    )

    fun show() {
        if (!Settings.canDrawOverlays(appContext)) return
        migrateLegacyPosition()
        try {
            upshift.show()
            downshift.show()
            setEditing(editing)
        } catch (error: Exception) {
            hide()
            throw error
        }
    }

    fun setEditing(value: Boolean) {
        editing = value
        upshift.setEditing(value)
        downshift.setEditing(value)
    }

    fun refresh() {
        upshift.refresh()
        downshift.refresh()
    }

    fun hide() {
        try {
            upshift.hide()
        } catch (error: Exception) {
            android.util.Log.e(TAG, "Unable to hide manual upshift button", error)
        }
        try {
            downshift.hide()
        } catch (error: Exception) {
            android.util.Log.e(TAG, "Unable to hide manual downshift button", error)
        }
    }

    private fun migrateLegacyPosition() {
        if (preferences.contains(MadPlusVpnService.PREF_MANUAL_GEAR_UP_X)) return
        val oldX = preferences.all[MadPlusVpnService.PREF_MANUAL_GEAR_LEGACY_X] as? Int ?: return
        val oldY = preferences.all[MadPlusVpnService.PREF_MANUAL_GEAR_LEGACY_Y] as? Int ?: return
        val (screenWidth, screenHeight) = screenSize()
        val buttonSize = dp(BASE_BUTTON_DP)
        val oldGroupWidth = dp(66)
        val oldGroupHeight = dp(150)
        val left = (screenWidth - oldX - oldGroupWidth)
            .coerceIn(0, (screenWidth - buttonSize).coerceAtLeast(0))
        val top = (screenHeight - oldY - oldGroupHeight)
            .coerceIn(0, (screenHeight - buttonSize).coerceAtLeast(0))
        val maxX = (screenWidth - buttonSize).coerceAtLeast(1)
        val maxY = (screenHeight - buttonSize).coerceAtLeast(1)
        preferences.edit()
            .putFloat(MadPlusVpnService.PREF_MANUAL_GEAR_UP_X, left.toFloat() / maxX)
            .putFloat(MadPlusVpnService.PREF_MANUAL_GEAR_UP_Y, top.toFloat() / maxY)
            .putFloat(MadPlusVpnService.PREF_MANUAL_GEAR_DOWN_X, left.toFloat() / maxX)
            .putFloat(
                MadPlusVpnService.PREF_MANUAL_GEAR_DOWN_Y,
                (top + dp(72)).coerceAtMost(maxY).toFloat() / maxY,
            )
            .apply()
    }

    private fun screenSize(): Pair<Int, Int> {
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        windowManager.defaultDisplay.getRealMetrics(metrics)
        return metrics.widthPixels.coerceAtLeast(1) to metrics.heightPixels.coerceAtLeast(1)
    }

    private inner class GearButtonWindow(
        label: String,
        description: String,
        onClick: () -> Unit,
        private val xKey: String,
        private val yKey: String,
        private val defaultX: Float,
        private val defaultY: Float,
    ) {
        private var attached = false
        private var dragStartX = 0f
        private var dragStartY = 0f
        private var dragOriginX = 0
        private var dragOriginY = 0

        private val button = Button(appContext).apply {
            text = label
            contentDescription = description
            textSize = 28f
            isAllCaps = false
            setTextColor(0xFFFFFFFF.toInt())
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xDD13A86B.toInt())
                setStroke(dp(1), 0xFFB8FFD6.toInt())
            }
            setOnClickListener { if (!editing) onClick() }
            setOnTouchListener { _, event ->
                if (!editing) return@setOnTouchListener false
                scaleDetector.onTouchEvent(event)
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        dragStartX = event.rawX
                        dragStartY = event.rawY
                        dragOriginX = params.x
                        dragOriginY = params.y
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (!scaleDetector.isInProgress && event.pointerCount == 1) {
                            val (width, height) = screenSize()
                            params.x = (dragOriginX + event.rawX - dragStartX).roundToInt()
                                .coerceIn(0, (width - params.width).coerceAtLeast(0))
                            params.y = (dragOriginY + event.rawY - dragStartY).roundToInt()
                                .coerceIn(0, (height - params.height).coerceAtLeast(0))
                            savePosition(width, height)
                            updateWindow()
                        }
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        savePosition()
                        true
                    }
                    else -> true
                }
            }
        }

        private val params = WindowManager.LayoutParams(
            dp(BASE_BUTTON_DP),
            dp(BASE_BUTTON_DP),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
        }

        private val scaleDetector = ScaleGestureDetector(
            appContext,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    if (!editing || !detector.scaleFactor.isFinite()) return false
                    val scale = preferences.getFloat(MadPlusVpnService.PREF_MANUAL_GEAR_SCALE, 1f)
                        .takeIf { it.isFinite() }?.coerceIn(MIN_SCALE, MAX_SCALE) ?: 1f
                    preferences.edit()
                        .putFloat(
                            MadPlusVpnService.PREF_MANUAL_GEAR_SCALE,
                            (scale * detector.scaleFactor).coerceIn(MIN_SCALE, MAX_SCALE),
                        )
                        .apply()
                    this@ManualGearControlsOverlay.refresh()
                    return true
                }
            },
        )

        fun show() {
            if (attached) return
            refresh()
            windowManager.addView(button, params)
            attached = true
        }

        fun setEditing(value: Boolean) {
            button.isClickable = !value
            params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
            if (attached) updateWindow()
        }

        fun refresh() {
            val scale = preferences.getFloat(MadPlusVpnService.PREF_MANUAL_GEAR_SCALE, 1f)
                .takeIf { it.isFinite() }?.coerceIn(MIN_SCALE, MAX_SCALE) ?: 1f
            val size = dp(BASE_BUTTON_DP * scale).coerceAtLeast(1)
            params.width = size
            params.height = size
            params.alpha = preferences.getFloat(MadPlusVpnService.PREF_MANUAL_GEAR_OPACITY, DEFAULT_OPACITY)
                .takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: DEFAULT_OPACITY
            button.textSize = 28f * scale
            val (width, height) = screenSize()
            val maxX = (width - size).coerceAtLeast(0)
            val maxY = (height - size).coerceAtLeast(0)
            params.x = readFraction(xKey, defaultX).times(maxX).roundToInt()
            params.y = readFraction(yKey, defaultY).times(maxY).roundToInt()
            updateWindow()
        }

        fun hide() {
            if (!attached) return
            try {
                windowManager.removeView(button)
            } finally {
                attached = false
            }
        }

        private fun readFraction(key: String, default: Float): Float =
            preferences.getFloat(key, default).takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: default

        private fun savePosition(width: Int? = null, height: Int? = null) {
            val (screenWidth, screenHeight) = if (width != null && height != null) width to height else screenSize()
            val maxX = (screenWidth - params.width).coerceAtLeast(1)
            val maxY = (screenHeight - params.height).coerceAtLeast(1)
            preferences.edit()
                .putFloat(xKey, params.x.toFloat() / maxX)
                .putFloat(yKey, params.y.toFloat() / maxY)
                .apply()
        }

        private fun updateWindow() {
            if (attached) windowManager.updateViewLayout(button, params)
        }
    }

    private fun dp(value: Int): Int = (value * appContext.resources.displayMetrics.density).roundToInt()
    private fun dp(value: Float): Int = (value * appContext.resources.displayMetrics.density).roundToInt()

    private companion object {
        const val TAG = "ManualGearControls"
        const val BASE_BUTTON_DP = 58
        const val MIN_SCALE = 0.45f
        const val MAX_SCALE = 2f
        const val DEFAULT_OPACITY = 0.85f
        const val DEFAULT_X = 0.88f
        const val DEFAULT_UP_Y = 0.62f
        const val DEFAULT_DOWN_Y = 0.79f
    }
}
