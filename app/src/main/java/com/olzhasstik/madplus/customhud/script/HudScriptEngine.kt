package com.olzhasstik.madplus.customhud.script

import android.graphics.Color
import android.util.Log
import com.olzhasstik.madplus.customhud.CustomHudView
import com.olzhasstik.madplus.customhud.HudBlock
import com.olzhasstik.madplus.customhud.HudLayout
import com.olzhasstik.madplus.customhud.HudLimits
import com.olzhasstik.madplus.customhud.colorToHex
import com.olzhasstik.madplus.customhud.parseHexColor
import org.luaj.vm2.Globals
import org.luaj.vm2.LuaError
import org.luaj.vm2.LuaTable
import org.luaj.vm2.LuaValue
import org.luaj.vm2.Varargs
import org.luaj.vm2.compiler.LuaC
import org.luaj.vm2.lib.BaseLib
import org.luaj.vm2.lib.PackageLib
import org.luaj.vm2.lib.TableLib
import org.luaj.vm2.lib.VarArgFunction
import org.luaj.vm2.lib.jse.JseMathLib
import org.luaj.vm2.LoadState
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * Runs the Lua that [LuaCompiler] produced for one HUD. The Lua world is tiny on purpose: base,
 * table and math libraries only (no io, os, string, debug, require or load), a hard loop budget
 * and a per-frame time limit. A script can read telemetry and change HUD block properties and
 * nothing else.
 */
internal class HudScriptEngine(layout: HudLayout) {

    /** Values the script has set, per block id. The view applies them over the saved block. */
    val overrides = HashMap<String, HashMap<String, Any>>()

    /** Set when the script stopped because of an error; the HUD then shows the saved blocks. */
    var error: String? = null
        private set

    val active: Boolean get() = globals != null && error == null

    private val canvasW = layout.canvasW
    private val canvasH = layout.canvasH
    private val blocks: Map<String, HudBlock> = layout.blocks.associateBy { it.id }
    private val telemetry = LuaTable()
    private var globals: Globals? = null
    private val cur = HashMap<String, Double>()
    private val prevByHat = HashMap<Int, HashMap<String, Double>>()
    private val timers = HashMap<Int, Double>()
    private val edges = HashMap<Int, Boolean>()
    private val onceDone = HashSet<Int>()
    private val flashEnd = HashMap<String, Long>()
    private var started = false
    private var ticks = 0
    private var deadlineNs = 0L
    private val startMs = System.currentTimeMillis()

    init {
        if (!layout.program.isEmpty()) {
            try {
                val g = Globals()
                g.load(BaseLib())
                // TableLib and MathLib register themselves in package.loaded, so it has to exist while they load
                g.load(PackageLib())
                g.load(TableLib())
                g.load(JseMathLib())
                LoadState.install(g)
                LuaC.install(g)
                for (name in listOf("dofile", "loadfile", "load", "loadstring", "print", "collectgarbage", "require", "package")) {
                    g.set(name, LuaValue.NIL)
                }
                install(g)
                val source = LuaCompiler.compile(layout.program, blocks.keys).source
                g.load(source, "hud").call()
                globals = g
            } catch (e: Exception) {
                error = e.message ?: "script failed to load"
                Log.w(TAG, "load failed: $error")
            }
        }
    }

    fun run(frame: CustomHudView.Frame) {
        val g = globals ?: return
        if (error != null) return
        ticks = 0
        deadlineNs = System.nanoTime() + BUDGET_NS
        fillTelemetry(frame)
        if (flashEnd.isNotEmpty()) {
            val now = System.currentTimeMillis()
            val it = flashEnd.iterator()
            while (it.hasNext()) {
                val (id, end) = it.next()
                if (now >= end) { overrides.getOrPut(id) { HashMap() }["visible"] = false; it.remove() }
            }
        }
        try {
            if (!started) {
                started = true
                g.get("__start").call()
            }
            g.get("__frame").call()
        } catch (e: Exception) {
            error = e.message ?: "script error"
            overrides.clear()
            Log.w(TAG, "script stopped: $error")
        }
    }

    // ---- Lua side -------------------------------------------------------------------------

    private fun install(g: Globals) {
        g.set("T", telemetry)
        g.set("N", fn { LuaValue.valueOf(num(it.arg1())) })
        g.set("S", fn { LuaValue.valueOf(text(it.arg1())) })
        g.set("__tick", fn { tick(); LuaValue.NIL })
        g.set("__set", fn { setProp(it.arg(1), it.arg(2), it.arg(3)); LuaValue.NIL })
        g.set("__get", fn { LuaValue.valueOf(getProp(it.arg(1).tojstring(), it.arg(2).tojstring())) })
        g.set("__clamp", fn {
            val lo = num(it.arg(2)); val hi = num(it.arg(3))
            LuaValue.valueOf(max(min(lo, hi), min(max(lo, hi), num(it.arg(1)))))
        })
        g.set("__map", fn {
            val v = num(it.arg(1)); val a = num(it.arg(2)); val b = num(it.arg(3))
            val c = num(it.arg(4)); val d = num(it.arg(5))
            LuaValue.valueOf(if (b == a) c else c + (v - a) / (b - a) * (d - c))
        })
        g.set("__rand", fn {
            val a = num(it.arg(1)); val b = num(it.arg(2))
            LuaValue.valueOf(a + Math.random() * (b - a))
        })
        g.set("__timer", fn {
            val id = it.arg(1).toint(); val secs = max(0.05, num(it.arg(2))); val now = cur["time"] ?: 0.0
            val last = timers[id]
            if (last == null) { timers[id] = now; LuaValue.FALSE }
            else if (now - last >= secs) { timers[id] = now; LuaValue.TRUE }
            else LuaValue.FALSE
        })
        g.set("__once", fn {
            val id = it.arg(1).toint()
            if (id !in onceDone && (cur["time"] ?: 0.0) >= num(it.arg(2))) { onceDone += id; LuaValue.TRUE } else LuaValue.FALSE
        })
        g.set("__edge", fn {
            val id = it.arg(1).toint(); val now = it.arg(2).toboolean(); val before = edges[id] ?: false
            edges[id] = now
            LuaValue.valueOf(now && !before)
        })
        g.set("__event", fn { LuaValue.valueOf(event(it.arg(1).toint(), it.arg(2).tojstring())) })
        g.set("__flash", fn {
            val id = it.arg(1).tojstring()
            if (id in blocks) {
                overrides.getOrPut(id) { HashMap() }["visible"] = true
                flashEnd[id] = System.currentTimeMillis() + (num(it.arg(2)).coerceIn(0.05, 60.0) * 1000).toLong()
            }
            LuaValue.NIL
        })
        g.set("__sign", fn { val v = num(it.arg(1)); LuaValue.valueOf(if (v > 0) 1.0 else if (v < 0) -1.0 else 0.0) })
        g.set("__pow", fn {
            val r = Math.pow(num(it.arg(1)), num(it.arg(2)).coerceIn(-20.0, 20.0))
            LuaValue.valueOf(if (r.isFinite()) r.coerceIn(-1e9, 1e9) else 0.0)
        })
        g.set("__roundto", fn {
            val d = num(it.arg(2)).toInt().coerceIn(0, 6)
            val m = Math.pow(10.0, d.toDouble())
            LuaValue.valueOf(Math.floor(num(it.arg(1)) * m + 0.5) / m)
        })
        g.set("__ite", fn { if (it.arg(1).toboolean()) it.arg(2) else it.arg(3) })
        g.set("__wave", fn {
            val p = max(0.05, num(it.arg(2)))
            val ph = ((System.currentTimeMillis() - startMs) / 1000.0 / p).let { x -> x - Math.floor(x) }
            LuaValue.valueOf(when (it.arg(1).tojstring()) {
                "triangle" -> if (ph < 0.5) ph * 2 else 2 - ph * 2
                "saw" -> ph
                else -> (Math.sin(ph * 2 * Math.PI) + 1) / 2
            })
        })
        g.set("__laptime", fn {
            val s = num(it.arg(1)).coerceAtLeast(0.0)
            val ms = Math.round(s * 1000).toInt()
            LuaValue.valueOf(String.format(Locale.US, "%d:%02d.%03d", ms / 60000, ms / 1000 % 60, ms % 1000))
        })
        g.set("__hsv", fn {
            val hsv = floatArrayOf(
                (((num(it.arg(1)) % 360.0) + 360.0) % 360.0).toFloat(),
                num(it.arg(2)).toFloat().coerceIn(0f, 1f), num(it.arg(3)).toFloat().coerceIn(0f, 1f),
            )
            LuaValue.valueOf(colorToHex(Color.HSVToColor(hsv)))
        })
        g.set("__rgb", fn {
            fun ch(v: LuaValue) = num(v).toInt().coerceIn(0, 255)
            LuaValue.valueOf(String.format(Locale.US, "#%02X%02X%02X", ch(it.arg(1)), ch(it.arg(2)), ch(it.arg(3))))
        })
        g.set("__mix", fn {
            val a = parseHexColor(it.arg(1).tojstring()) ?: 0xFFFFFFFF.toInt()
            val b = parseHexColor(it.arg(2).tojstring()) ?: 0xFFFFFFFF.toInt()
            val t = num(it.arg(3)).toFloat().coerceIn(0f, 1f)
            fun mix(x: Int, y: Int) = (x + (y - x) * t).toInt().coerceIn(0, 255)
            LuaValue.valueOf(colorToHex(Color.argb(
                mix(Color.alpha(a), Color.alpha(b)), mix(Color.red(a), Color.red(b)),
                mix(Color.green(a), Color.green(b)), mix(Color.blue(a), Color.blue(b)),
            )))
        })
    }

    /** True on the one step where [name] starts to hold; each hat keeps its own previous values. */
    private fun event(id: Int, name: String): Boolean {
        val p = prevByHat.getOrPut(id) { HashMap() }
        val first = p.isEmpty()
        fun c(k: String) = cur[k] ?: 0.0
        fun pv(k: String) = p[k] ?: 0.0
        val hit = !first && when (name) {
            "gear changes" -> c("gear") != pv("gear")
            "shift up" -> c("gear") > pv("gear")
            "shift down" -> c("gear") < pv("gear")
            "new lap" -> (c("lap_last") > 0 && c("lap_last") != pv("lap_last")) || c("lap_current") < pv("lap_current") - 0.5
            "new best lap" -> c("lap_best") > 0 && (pv("lap_best") <= 0 || c("lap_best") < pv("lap_best") - 0.0005)
            "braking starts" -> c("brake") > 0.1 && pv("brake") <= 0.1
            "braking ends" -> c("brake") <= 0.1 && pv("brake") > 0.1
            "full throttle starts" -> c("throttle") > 0.98 && pv("throttle") <= 0.98
            "full throttle ends" -> c("throttle") <= 0.98 && pv("throttle") > 0.98
            "redline reached" -> c("rpm_frac") >= 1.0 && pv("rpm_frac") < 1.0
            "car stops" -> c("speed") < 1.0 && pv("speed") >= 1.0
            "car starts moving" -> c("speed") >= 1.0 && pv("speed") < 1.0
            else -> false
        }
        for (k in listOf("gear", "brake", "throttle", "speed", "rpm_frac", "lap_last", "lap_best", "lap_current")) p[k] = c(k)
        return hit
    }

    private fun fn(body: (Varargs) -> LuaValue): LuaValue = object : VarArgFunction() {
        override fun invoke(args: Varargs): Varargs = body(args)
    }

    private fun tick() {
        ticks++
        if (ticks > MAX_TICKS) throw LuaError("script ran too many loop steps")
        if (ticks and 31 == 0) checkTime()
    }

    private fun checkTime() {
        if (System.nanoTime() > deadlineNs) throw LuaError("script took too long")
    }

    private fun num(v: LuaValue): Double {
        val d = when (v.type()) {
            LuaValue.TNUMBER -> v.todouble()
            LuaValue.TBOOLEAN -> if (v.toboolean()) 1.0 else 0.0
            LuaValue.TSTRING -> v.tojstring().trim().toDoubleOrNull() ?: 0.0
            else -> 0.0
        }
        return if (d.isFinite()) d else 0.0
    }

    private fun text(v: LuaValue): String = when (v.type()) {
        LuaValue.TNUMBER -> {
            val d = v.todouble()
            when {
                !d.isFinite() -> "0"
                d == Math.rint(d) && Math.abs(d) < 1e9 -> d.toLong().toString()
                else -> String.format(Locale.US, "%.2f", d).trimEnd('0').trimEnd('.')
            }
        }
        LuaValue.TBOOLEAN -> if (v.toboolean()) "true" else "false"
        LuaValue.TSTRING -> v.tojstring()
        else -> ""
    }

    private fun setProp(idV: LuaValue, propV: LuaValue, value: LuaValue) {
        checkTime()
        val id = idV.tojstring()
        val prop = propV.tojstring()
        if (id !in blocks) return
        val map = overrides.getOrPut(id) { HashMap() }
        when (prop) {
            in Props.NUM -> {
                val v = num(value)
                val lo: Double; val hi: Double
                when (prop) {
                    "x" -> { lo = 0.0; hi = canvasW.toDouble() }
                    "y" -> { lo = 0.0; hi = canvasH.toDouble() }
                    "w" -> { lo = HudLimits.MIN_BLOCK.toDouble(); hi = canvasW.toDouble() }
                    "h" -> { lo = HudLimits.MIN_BLOCK.toDouble(); hi = canvasH.toDouble() }
                    "rotation" -> { lo = -360.0; hi = 360.0 }
                    "skew" -> { lo = -60.0; hi = 60.0 }
                    "opacity", "threshold" -> { lo = 0.0; hi = 1.0 }
                    "cornerRadius" -> { lo = 0.0; hi = 200.0 }
                    "fillSpeed" -> { lo = 0.02; hi = 1.0 }
                    "angleStart" -> { lo = -360.0; hi = 360.0 }
                    "angleSweep" -> { lo = 20.0; hi = 360.0 }
                    "thickness" -> { lo = 0.02; hi = 0.5 }
                    else -> { lo = 0.0; hi = 300.0 }
                }
                map[prop] = v.coerceIn(lo, hi).toFloat()
            }
            in Props.COLOR -> parseHexColor(value.tojstring())?.let { map[prop] = it }
            "text" -> map[prop] = text(value).take(HudLimits.MAX_TEXT)
            "visible" -> map[prop] = when (value.type()) {
                LuaValue.TBOOLEAN -> value.toboolean()
                LuaValue.TNUMBER -> value.todouble() != 0.0
                else -> false
            }
        }
    }

    private fun getProp(id: String, prop: String): Double {
        val b = blocks[id] ?: return 0.0
        (overrides[id]?.get(prop) as? Float)?.let { return it.toDouble() }
        return when (prop) {
            "x" -> b.x; "y" -> b.y; "w" -> b.w; "h" -> b.h
            "rotation" -> b.rotation; "skew" -> b.skew; "opacity" -> b.opacity
            "cornerRadius" -> b.cornerRadius; "threshold" -> b.threshold
            "fillSpeed" -> b.fillSpeed; "fontSize" -> b.fontSize
            "angleStart" -> b.angleStart; "angleSweep" -> b.angleSweep; "thickness" -> b.thickness
            else -> 0f
        }.toDouble()
    }

    private fun fillTelemetry(f: CustomHudView.Frame) {
        fun put(key: String, v: Double) {
            val safe = if (v.isFinite()) v else 0.0
            cur[key] = safe
            telemetry.set(key, LuaValue.valueOf(safe))
        }
        put("speed", f.speed.toDouble())
        put("rpm", f.rpm.toDouble())
        put("redline", f.redline.toDouble())
        put("rpm_frac", if (f.redline > 0) (f.rpm.toDouble() / f.redline).coerceIn(0.0, 1.5) else 0.0)
        put("gear", f.gear.toDouble())
        put("throttle", f.throttle.toDouble())
        put("brake", f.brake.toDouble())
        put("steering", f.steeringDeg.toDouble())
        put("lap_current", (f.lapCurrent ?: 0f).toDouble())
        put("lap_last", (f.lapLast ?: 0f).toDouble())
        put("lap_best", (f.lapBest ?: 0f).toDouble())
        put("delta", (f.delta ?: 0f).toDouble())
        put("time", (System.currentTimeMillis() - startMs) / 1000.0)
    }

    /** The saved [block] with everything the script changed applied on top. */
    fun effective(block: HudBlock): HudBlock {
        val o = overrides[block.id] ?: return block
        fun f(key: String, def: Float) = o[key] as? Float ?: def
        fun c(key: String, def: Int) = o[key] as? Int ?: def
        return block.copy(
            x = f("x", block.x), y = f("y", block.y), w = f("w", block.w), h = f("h", block.h),
            rotation = f("rotation", block.rotation), skew = f("skew", block.skew),
            opacity = f("opacity", block.opacity), cornerRadius = f("cornerRadius", block.cornerRadius),
            threshold = f("threshold", block.threshold), fillSpeed = f("fillSpeed", block.fillSpeed),
            fontSize = f("fontSize", block.fontSize),
            angleStart = f("angleStart", block.angleStart), angleSweep = f("angleSweep", block.angleSweep),
            thickness = f("thickness", block.thickness),
            color = c("color", block.color), colorMid = c("colorMid", block.colorMid),
            colorHigh = c("colorHigh", block.colorHigh), bgColor = c("bgColor", block.bgColor),
            text = o["text"] as? String ?: block.text,
        )
    }

    fun isVisible(block: HudBlock): Boolean = overrides[block.id]?.get("visible") as? Boolean ?: true

    private companion object {
        const val TAG = "HudScriptEngine"
        const val MAX_TICKS = 4000
        const val BUDGET_NS = 8_000_000L
    }
}
