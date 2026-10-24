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
import android.widget.LinearLayout
import android.widget.TextView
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
    private val density = appContext.resources.displayMetrics.density
    private var attached = false
    private var editing = false
    private var dragStartX = 0f
    private var dragStartY = 0f
    private var dragOriginX = 0
    private var dragOriginY = 0
    private lateinit var dragHandle: TextView
    private lateinit var upButton: Button
    private lateinit var downButton: Button

    private val controlsDelegate = lazy(LazyThreadSafetyMode.NONE) {
        LinearLayout(appContext).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(4), dp(4), dp(4))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(38).toFloat()
                setColor(0x660B0F12)
            }
            dragHandle = TextView(appContext).apply {
                text = "MOVE"
                textSize = 9f
                gravity = Gravity.CENTER
                setTextColor(0xCCFFFFFF.toInt())
                contentDescription = "Drag or pinch to resize manual gear controls"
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
                                val (screenWidth, screenHeight) = screenSize()
                                params.x = (dragOriginX + event.rawX - dragStartX).roundToInt()
                                    .coerceIn(0, (screenWidth - params.width).coerceAtLeast(0))
                                params.y = (dragOriginY + event.rawY - dragStartY).roundToInt()
                                    .coerceIn(0, (screenHeight - params.height).coerceAtLeast(0))
                                savePosition(screenWidth, screenHeight)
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
            addView(dragHandle, LinearLayout.LayoutParams(dp(58), dp(16)))
            upButton = gearButton("+", "Upshift", onUpshift)
            addView(upButton)
            downButton = gearButton("-", "Downshift", onDownshift)
            addView(
                downButton,
                LinearLayout.LayoutParams(dp(58), dp(58)).apply { topMargin = dp(6) },
            )
        }
    }
    private val controls: LinearLayout by controlsDelegate

    private val params = WindowManager.LayoutParams(
        dp(66),
        dp(150),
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
                    .coerceIn(MIN_SCALE, MAX_SCALE)
                preferences.edit()
                    .putFloat(
                        MadPlusVpnService.PREF_MANUAL_GEAR_SCALE,
                        (scale * detector.scaleFactor).coerceIn(MIN_SCALE, MAX_SCALE),
                    )
                    .apply()
                refresh()
                return true
            }
        },
    )

    fun show() {
        if (attached || !Settings.canDrawOverlays(appContext)) return
        refresh()
        windowManager.addView(controls, params)
        attached = true
    }

    fun setEditing(value: Boolean) {
        editing = value
        if (this::dragHandle.isInitialized) {
            dragHandle.visibility = if (value) View.VISIBLE else View.GONE
        }
        refresh()
    }

    fun refresh() {
        if (!controlsDelegate.isInitialized()) return
        val scale = preferences.getFloat(MadPlusVpnService.PREF_MANUAL_GEAR_SCALE, 1f)
            .takeIf { it.isFinite() }?.coerceIn(MIN_SCALE, MAX_SCALE) ?: 1f
        params.width = (dp(BASE_WIDTH_DP) * scale).roundToInt().coerceAtLeast(1)
        params.height = (dp(BASE_HEIGHT_DP) * scale).roundToInt().coerceAtLeast(1)
        params.alpha = preferences.getFloat(MadPlusVpnService.PREF_MANUAL_GEAR_OPACITY, DEFAULT_OPACITY)
            .takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: DEFAULT_OPACITY
        controls.setPadding(dp(4 * scale), dp(4 * scale), dp(4 * scale), dp(4 * scale))
        (controls.background as? GradientDrawable)?.cornerRadius = dp(38 * scale).toFloat()
        dragHandle.textSize = 9f * scale
        dragHandle.layoutParams = LinearLayout.LayoutParams(dp(58 * scale), dp(16 * scale))
        upButton.textSize = 28f * scale
        downButton.textSize = 28f * scale
        upButton.layoutParams = LinearLayout.LayoutParams(dp(58 * scale), dp(58 * scale))
        downButton.layoutParams = LinearLayout.LayoutParams(dp(58 * scale), dp(58 * scale)).apply {
            topMargin = dp(6 * scale)
        }
        if (this::dragHandle.isInitialized) {
            dragHandle.visibility = if (editing) View.VISIBLE else View.GONE
        }
        val (screenWidth, screenHeight) = screenSize()
        val maxX = (screenWidth - params.width).coerceAtLeast(0)
        val maxY = (screenHeight - params.height).coerceAtLeast(0)
        params.x = positionFraction(
            MadPlusVpnService.PREF_MANUAL_GEAR_X,
            LEGACY_POS_X,
            maxX,
            DEFAULT_X,
        ).times(maxX).roundToInt()
        params.y = positionFraction(
            MadPlusVpnService.PREF_MANUAL_GEAR_Y,
            LEGACY_POS_Y,
            maxY,
            DEFAULT_Y,
        ).times(maxY).roundToInt()
        updateWindow()
    }

    fun hide() {
        if (!attached) return
        windowManager.removeView(controls)
        attached = false
    }

    private fun savePosition(width: Int? = null, height: Int? = null) {
        val (screenWidth, screenHeight) = if (width != null && height != null) {
            width to height
        } else {
            screenSize()
        }
        val maxX = (screenWidth - params.width).coerceAtLeast(1)
        val maxY = (screenHeight - params.height).coerceAtLeast(1)
        preferences.edit()
            .putFloat(MadPlusVpnService.PREF_MANUAL_GEAR_X, params.x.toFloat() / maxX)
            .putFloat(MadPlusVpnService.PREF_MANUAL_GEAR_Y, params.y.toFloat() / maxY)
            .apply()
    }

    private fun screenSize(): Pair<Int, Int> {
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        windowManager.defaultDisplay.getRealMetrics(metrics)
        return metrics.widthPixels.coerceAtLeast(1) to metrics.heightPixels.coerceAtLeast(1)
    }

    private fun positionFraction(key: String, legacyKey: String, max: Int, default: Float): Float {
        val stored = preferences.all[key] as? Float
        if (stored != null && stored.isFinite()) return stored.coerceIn(0f, 1f)
        val legacyOffset = preferences.all[legacyKey] as? Int ?: return default
        val migrated = ((max - legacyOffset).coerceIn(0, max).toFloat() / max.coerceAtLeast(1))
            .coerceIn(0f, 1f)
        preferences.edit().putFloat(key, migrated).apply()
        return migrated
    }

    private fun updateWindow() {
        if (attached) windowManager.updateViewLayout(controls, params)
    }

    private fun gearButton(label: String, description: String, onClick: () -> Unit): Button =
        Button(appContext).apply {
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
            layoutParams = LinearLayout.LayoutParams(dp(58), dp(58))
        }

    private fun dp(value: Int): Int = (value * density).roundToInt()
    private fun dp(value: Float): Int = (value * density).roundToInt()

    private companion object {
        const val BASE_WIDTH_DP = 66
        const val BASE_HEIGHT_DP = 150
        const val MIN_SCALE = 0.45f
        const val MAX_SCALE = 2f
        const val DEFAULT_OPACITY = 0.85f
        const val DEFAULT_X = 0.86f
        const val DEFAULT_Y = 0.68f
        const val LEGACY_POS_X = "manual_gear_controls_pos_x"
        const val LEGACY_POS_Y = "manual_gear_controls_pos_y"
    }
}
