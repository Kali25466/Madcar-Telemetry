package com.olzhasstik.madplus.overlay

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.DisplayMetrics
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import com.olzhasstik.madplus.hub.state.MadPlusState
import com.olzhasstik.madplus.MadPlusVpnService
import kotlin.math.roundToInt


internal class OverlayWindow(
    context: Context,
    private val root: FrameLayout,
    private val content: FrameLayout,
    private val designWidth: Int,
    private val designHeight: Int,
    private val baseScale: Float,
    private val keys: Keys,
    editMode: Boolean,
    private val defaultX: Float? = null,
    private val defaultY: Float = 0.06f,
    private val minScale: Float = 0.45f,
    private val maxScale: Float = 2f,
    private val defaultOpacity: Float = 0.85f,
) {
    companion object {
        private const val TAG = "OverlayWindow"
        private val openWindows = LinkedHashSet<OverlayWindow>()
    }

    data class Keys(val x: String, val y: String, val scale: String, val opacity: String)

    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val prefs = context.getSharedPreferences(MadPlusVpnService.PREFS_NAME, Context.MODE_PRIVATE)
    private var opacity = 0.85f
    private var attached = false
    private var dirtyPosition = false
    private var gestureActive = false
    private var gestureScaled = false
    var editing: Boolean = editMode
        private set

    private val density = context.resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val tuneButton = TuneButtonView(context).apply {
        visibility = View.GONE
        setOnClickListener { MadPlusState.overlayTuneRequest++ }
    }

    private val params = WindowManager.LayoutParams(
        designWidth, designHeight, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        0, PixelFormat.TRANSLUCENT,
    ).apply {
        
        gravity = Gravity.TOP or Gravity.LEFT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            setFitInsetsTypes(0)
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }

    init {
        root.addView(
            tuneButton,
            FrameLayout.LayoutParams((34 * density).roundToInt(), (34 * density).roundToInt(), Gravity.TOP or Gravity.END)
                .apply { setMargins(0, (2 * density).roundToInt(), (2 * density).roundToInt(), 0) },
        )
        val scaleDetector = ScaleGestureDetector(context,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    if (!editing || !detector.scaleFactor.isFinite()) return false
                    tuneButton.visibility = View.GONE
                    gestureScaled = true
                    savePosition(force = true)
                    val next = (readScale() * detector.scaleFactor).coerceIn(minScale, maxScale)
                    prefs.edit().putFloat(keys.scale, next).apply()
                    refresh()
                    dirtyPosition = true
                    return true
                }
            },
        )
        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        var downX = 0f
        var downY = 0f
        var moved = false
        fun anchor(x: Float, y: Float) {
            startX = params.x
            startY = params.y
            touchX = x
            touchY = y
        }
        root.setOnTouchListener { _, event ->
            if (!editing) return@setOnTouchListener false
            scaleDetector.onTouchEvent(event)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    gestureActive = true
                    downX = event.rawX; downY = event.rawY; moved = false; gestureScaled = false
                    anchor(event.rawX, event.rawY)
                }
                MotionEvent.ACTION_POINTER_UP -> {
                    
                    
                    val index = if (event.actionIndex == 0) 1 else 0
                    if (index < event.pointerCount) {
                        anchor(event.getX(index) + event.rawX - event.x,
                            event.getY(index) + event.rawY - event.y)
                    }
                }
                MotionEvent.ACTION_MOVE -> if (gestureActive && !scaleDetector.isInProgress && event.pointerCount == 1) {
                    if (!moved && Math.hypot((event.rawX - downX).toDouble(), (event.rawY - downY).toDouble()) > touchSlop) {
                        moved = true
                        tuneButton.visibility = View.GONE
                    }
                    if (!moved) return@setOnTouchListener true
                    val (sw, sh) = screenSize()
                    params.x = (startX + event.rawX - touchX).roundToInt()
                        .coerceIn(0, (sw - params.width).coerceAtLeast(0))
                    params.y = (startY + event.rawY - touchY).roundToInt()
                        .coerceIn(0, (sh - params.height).coerceAtLeast(0))
                    dirtyPosition = true
                    updateWindow()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (event.actionMasked == MotionEvent.ACTION_UP && !moved && !gestureScaled) {
                        // yerinden oynatmadan tek dokunus: ayar dugmesini goster/gizle
                        tuneButton.visibility = if (tuneButton.visibility == View.VISIBLE) View.GONE else View.VISIBLE
                    }
                    savePosition()
                    gestureActive = false
                }
            }
            true
        }
    }

    fun show() {
        refresh()
        wm.addView(root, params)
        attached = true
        openWindows.add(this)
        updateWindow()
    }

    val isAttached: Boolean
        get() = attached

    fun setEditing(value: Boolean) {
        if (editing == value) return
        if (editing) savePosition(force = true)
        editing = value
        gestureActive = false
        if (!value) tuneButton.visibility = View.GONE
        refresh()
    }

    fun refresh() {
        val effective = baseScale * readScale()
        content.pivotX = 0f
        content.pivotY = 0f
        content.scaleX = effective
        content.scaleY = effective
        params.width = (designWidth * effective).roundToInt().coerceAtLeast(1)
        params.height = (designHeight * effective).roundToInt().coerceAtLeast(1)
        
        
        params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            (if (editing) 0 else WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
        val (sw, sh) = screenSize()
        val position = OverlayPlacement.resolve(sw, sh, params.width, params.height,
            prefs.getFloat(keys.x, -1f), prefs.getFloat(keys.y, -1f), defaultX, defaultY)
        params.x = position.x
        params.y = position.y
        opacity = (prefs.getFloat(keys.opacity, defaultOpacity).takeIf { it.isFinite() } ?: defaultOpacity)
            .coerceIn(0f, 1f)
        
        
        root.alpha = 1f
        root.background = if (editing) GradientDrawable().apply {
            setColor(0x2200E676)
            setStroke(3, 0xFF00E676.toInt())
            cornerRadius = 10f
        } else null
        updateWindow()
    }

    fun onConfigurationChanged() {
        
        
        dirtyPosition = false
        gestureActive = false
        refresh()
    }

    fun close() {
        if (editing) savePosition()
        root.setOnTouchListener(null)
        if (attached) runCatching { wm.removeView(root) }
        attached = false
        openWindows.remove(this)
        openWindows.firstOrNull()?.updateWindow()
    }

    private fun readScale(): Float = (prefs.getFloat(keys.scale, 1f)
        .takeIf { it.isFinite() } ?: 1f).coerceIn(minScale, maxScale)

    private fun savePosition(force: Boolean = false) {
        if (!force && !dirtyPosition) return
        val (sw, sh) = screenSize()
        
        if (sw < sh) return
        val (x, y) = OverlayPlacement.normalize(OverlayPlacement.Position(params.x, params.y), sw, sh)
        prefs.edit().putFloat(keys.x, x).putFloat(keys.y, y).apply()
        dirtyPosition = false
    }

    private fun screenSize(): Pair<Int, Int> {
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(metrics)
        return maxOf(metrics.widthPixels, metrics.heightPixels).coerceAtLeast(1) to
            minOf(metrics.widthPixels, metrics.heightPixels).coerceAtLeast(1)
    }

    private fun updateWindow() {
        val windows = openWindows.toMutableList()
        if (this !in windows) windows += this
        for (window in windows) {
            window.params.alpha = window.opacity
            if (!window.attached) continue
            try {
                window.wm.updateViewLayout(window.root, window.params)
            } catch (error: WindowManager.BadTokenException) {
                Log.w(TAG, "Overlay window is no longer valid", error)
                window.attached = false
                openWindows.remove(window)
            } catch (error: IllegalArgumentException) {
                Log.w(TAG, "Overlay window update rejected", error)
                window.attached = false
                openWindows.remove(window)
            }
        }
    }
}


/** Yerlestirme modunda overlay'in sag ustunde cikan kucuk ayar dugmesi (uc cubuk + yuvarlak tutamac). */
private class TuneButtonView(context: Context) : View(context) {
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xF00B0F12.toInt() }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF00E676.toInt(); style = Paint.Style.STROKE }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE8EEF2.toInt(); strokeCap = Paint.Cap.ROUND }
    private val knob = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF00E676.toInt() }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val r = minOf(w, h) / 2f
        ring.strokeWidth = r * 0.09f
        canvas.drawCircle(w / 2f, h / 2f, r - ring.strokeWidth, bg)
        canvas.drawCircle(w / 2f, h / 2f, r - ring.strokeWidth, ring)
        line.strokeWidth = r * 0.10f
        val x0 = w * 0.28f; val x1 = w * 0.72f
        val ys = floatArrayOf(h * 0.34f, h * 0.5f, h * 0.66f)
        val ks = floatArrayOf(0.34f, 0.64f, 0.45f)
        for (i in 0..2) {
            canvas.drawLine(x0, ys[i], x1, ys[i], line)
            canvas.drawCircle(x0 + (x1 - x0) * ks[i], ys[i], r * 0.13f, knob)
        }
    }
}
