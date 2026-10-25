package com.olzhasstik.madplus.overlay

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.PixelFormat
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.ImageView
import com.olzhasstik.madplus.MadPlusVpnService
import com.olzhasstik.madplus.hub.state.MadPlusState
import kotlin.math.hypot
import kotlin.math.roundToInt

internal class BoostButtonOverlay(
    context: Context,
    private val onActiveChanged: (Boolean) -> Unit,
) {
    private val appContext = context.applicationContext
    private val boostOffIcon = loadIcon("boost/boost_off.png")
    private val boostActiveIcon = loadIcon("boost/boost_active.png")
    private val wm = appContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val prefs = appContext.getSharedPreferences(MadPlusVpnService.PREFS_NAME, Context.MODE_PRIVATE)
    private val density = appContext.resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(appContext).scaledTouchSlop
    private val baseSizePx = dp(76f)
    private var sizePx = baseSizePx
    private var attached = false
    private var editing = false
    private var boostActive = false
    private var dragging = false
    private var scaled = false
    private var downX = 0f
    private var downY = 0f
    private var startX = 0
    private var startY = 0
    private val params = WindowManager.LayoutParams(
        baseSizePx,
        baseSizePx,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_SPLIT_TOUCH or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.LEFT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            setFitInsetsTypes(0)
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }
    private val button = ImageView(appContext)
    private val scaleDetector = ScaleGestureDetector(
        appContext,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                if (!editing || !detector.scaleFactor.isFinite()) return false
                scaled = true
                val nextScale = (readScale() * detector.scaleFactor).coerceIn(0.45f, 2f)
                prefs.edit().putFloat(MadPlusVpnService.PREF_BOOST_SCALE, nextScale).apply()
                refresh()
                return true
            }
        },
    )

    init {
        button.apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "Tap to toggle boost"
            setImageDrawable(boostOffIcon)
            setOnTouchListener { _, event ->
                scaleDetector.onTouchEvent(event)
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        dragging = false
                        scaled = false
                        downX = event.rawX
                        downY = event.rawY
                        startX = params.x
                        startY = params.y
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (editing && !scaleDetector.isInProgress && !dragging &&
                            hypot((event.rawX - downX).toDouble(), (event.rawY - downY).toDouble()) > touchSlop
                        ) {
                            dragging = true
                        }
                        if (editing && dragging && !scaleDetector.isInProgress) {
                            val (screenWidth, screenHeight) = screenSize()
                            params.x = (startX + event.rawX - downX).roundToInt()
                                .coerceIn(0, (screenWidth - sizePx).coerceAtLeast(0))
                            params.y = (startY + event.rawY - downY).roundToInt()
                                .coerceIn(0, (screenHeight - sizePx).coerceAtLeast(0))
                            if (attached) wm.updateViewLayout(button, params)
                        }
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        if (dragging) {
                            savePosition()
                        } else if (event.actionMasked == MotionEvent.ACTION_UP) {
                            if (editing && !scaled) {
                                MadPlusState.overlayTuneRequest += 1
                            } else if (!editing) {
                                this@BoostButtonOverlay.setBoostActive(!boostActive)
                            }
                        }
                        dragging = false
                        true
                    }
                    else -> true
                }
            }
        }
    }
    fun show(editMode: Boolean = false) {
        if (attached) return
        editing = editMode
        if (editing) setBoostActive(false)
        refreshSettings()
        restorePosition()
        wm.addView(button, params)
        attached = true
    }

    fun close() {
        setBoostActive(false)
        if (attached) runCatching { wm.removeView(button) }
        attached = false
    }

    fun onConfigurationChanged() {
        if (!attached) return
        refreshSettings()
        restorePosition()
        wm.updateViewLayout(button, params)
    }

    fun setEditing(value: Boolean) {
        if (editing == value) return
        editing = value
        dragging = false
        if (editing) setBoostActive(false)
        refresh()
    }

    fun refresh() {
        refreshSettings()
        if (!attached) return
        restorePosition()
        wm.updateViewLayout(button, params)
    }

    private fun setBoostActive(value: Boolean) {
        if (boostActive == value) return
        boostActive = value
        button.contentDescription = if (value) "Boost is on; tap to turn it off"
            else "Boost is off; tap to turn it on"
        button.setImageDrawable(if (value) boostActiveIcon else boostOffIcon)
        onActiveChanged(value)
    }

    private fun loadIcon(path: String): BitmapDrawable =
        appContext.assets.open(path).use { stream ->
            val bitmap = BitmapFactory.decodeStream(stream)
                ?: error("Could not decode boost button asset: $path")
            BitmapDrawable(appContext.resources, bitmap)
        }

    private fun restorePosition() {
        val (screenWidth, screenHeight) = screenSize()
        val maxX = (screenWidth - sizePx).coerceAtLeast(0)
        val maxY = (screenHeight - sizePx).coerceAtLeast(0)
        val savedX = prefs.getFloat(MadPlusVpnService.PREF_BOOST_X, -1f)
        val savedY = prefs.getFloat(MadPlusVpnService.PREF_BOOST_Y, -1f)
        params.x = if (savedX in 0f..1f) (savedX * maxX).roundToInt()
            else (maxX - dp(18f)).coerceAtLeast(0)
        params.y = if (savedY in 0f..1f) (savedY * maxY).roundToInt()
            else (maxY - dp(72f)).coerceAtLeast(0)
    }

    private fun savePosition() {
        val (screenWidth, screenHeight) = screenSize()
        val maxX = (screenWidth - sizePx).coerceAtLeast(1)
        val maxY = (screenHeight - sizePx).coerceAtLeast(1)
        prefs.edit()
            .putFloat(MadPlusVpnService.PREF_BOOST_X, params.x.toFloat() / maxX)
            .putFloat(MadPlusVpnService.PREF_BOOST_Y, params.y.toFloat() / maxY)
            .apply()
    }

    private fun refreshSettings() {
        sizePx = (baseSizePx * readScale()).roundToInt().coerceAtLeast(1)
        params.width = sizePx
        params.height = sizePx
        button.alpha = readOpacity()
    }

    private fun readScale(): Float =
        (prefs.getFloat(MadPlusVpnService.PREF_BOOST_SCALE, 1f).takeIf { it.isFinite() } ?: 1f)
            .coerceIn(0.45f, 2f)

    private fun readOpacity(): Float =
        (prefs.getFloat(MadPlusVpnService.PREF_BOOST_OPACITY, 0.85f).takeIf { it.isFinite() } ?: 0.85f)
            .coerceIn(0f, 1f)

    private fun screenSize(): Pair<Int, Int> {
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(metrics)
        return metrics.widthPixels.coerceAtLeast(1) to metrics.heightPixels.coerceAtLeast(1)
    }

    private fun dp(value: Float): Int = (value * density).roundToInt().coerceAtLeast(1)
}
