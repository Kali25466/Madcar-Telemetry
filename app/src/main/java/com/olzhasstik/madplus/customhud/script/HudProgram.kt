package com.olzhasstik.madplus.customhud.script

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import org.json.JSONArray
import org.json.JSONObject

/** What a block looks like in the editor and where it may plug in. */
enum class Shape { HAT, STACK, NUM, TEXT, BOOL, ANY }

enum class Cat(val label: String, val color: Long) {
    EVENTS("Events", 0xFFE5A100),
    CONTROL("Control", 0xFFE08A1E),
    VARIABLES("Variables", 0xFFE0602E),
    HUD("HUD blocks", 0xFF3E8BE0),
    MATH("Math", 0xFF3DBB6E),
    LOGIC("Logic", 0xFF2FB5B5),
    DATA("Telemetry", 0xFF9B6BE0),
    TEXT("Text", 0xFFD65DA8),
}

/** What a dropdown or text field inside a block holds. */
enum class FieldKind { OPTION, VAR, BLOCK, NUM_PROP, COLOR_PROP, NUMBER }

class FieldDef(val key: String, val kind: FieldKind, val options: List<String> = emptyList(), val default: String = "")

/** A slot that takes another block, or a typed-in value when nothing is plugged in. */
class InputDef(val key: String, val type: Shape, val default: String = "", val color: Boolean = false)

/** A block's label is plain words with {slot} markers for fields and inputs. */
class BlockSpec(
    val key: String,
    val shape: Shape,
    val cat: Cat,
    val label: String,
    val fields: List<FieldDef> = emptyList(),
    val inputs: List<InputDef> = emptyList(),
    val bodies: List<String> = emptyList(),
)

object Props {
    val NUM = listOf(
        "x", "y", "w", "h", "rotation", "skew", "opacity", "cornerRadius", "threshold", "fillSpeed", "fontSize",
        "angleStart", "angleSweep", "thickness",
    )
    val COLOR = listOf("color", "colorMid", "colorHigh", "bgColor")
    val EVENTS = listOf(
        "gear changes", "shift up", "shift down", "new lap", "new best lap", "braking starts", "braking ends",
        "full throttle starts", "full throttle ends", "redline reached", "car stops", "car starts moving",
    )
    val TELEMETRY = listOf(
        "speed", "rpm", "rpm_frac", "redline", "gear", "throttle", "brake", "steering",
        "lap_current", "lap_last", "lap_best", "delta", "time",
    )
}

object Specs {
    private val dataFields = listOf(FieldDef("src", FieldKind.OPTION, Props.TELEMETRY, "speed"))
    private val varField = FieldDef("var", FieldKind.VAR, default = "a")
    private val blockField = FieldDef("block", FieldKind.BLOCK)

    val all: List<BlockSpec> = listOf(
        BlockSpec("on_start", Shape.HAT, Cat.EVENTS, "when HUD loads", bodies = listOf("body")),
        BlockSpec("every_frame", Shape.HAT, Cat.EVENTS, "every frame", bodies = listOf("body")),
        BlockSpec("on_event", Shape.HAT, Cat.EVENTS, "when {event}",
            listOf(FieldDef("event", FieldKind.OPTION, Props.EVENTS, "gear changes")), bodies = listOf("body")),
        BlockSpec("on_cond", Shape.HAT, Cat.EVENTS, "when {cond} becomes true",
            inputs = listOf(InputDef("cond", Shape.BOOL)), bodies = listOf("body")),
        BlockSpec("every_n", Shape.HAT, Cat.EVENTS, "every {s} seconds",
            inputs = listOf(InputDef("s", Shape.NUM, "1")), bodies = listOf("body")),
        BlockSpec("after_n", Shape.HAT, Cat.EVENTS, "{s} seconds after loading, once",
            inputs = listOf(InputDef("s", Shape.NUM, "3")), bodies = listOf("body")),

        BlockSpec("if", Shape.STACK, Cat.CONTROL, "if {cond}", inputs = listOf(InputDef("cond", Shape.BOOL)),
            bodies = listOf("then")),
        BlockSpec("if_else", Shape.STACK, Cat.CONTROL, "if {cond}", inputs = listOf(InputDef("cond", Shape.BOOL)),
            bodies = listOf("then", "else")),
        BlockSpec("repeat", Shape.STACK, Cat.CONTROL, "repeat {times} times",
            inputs = listOf(InputDef("times", Shape.NUM, "3")), bodies = listOf("body")),
        BlockSpec("while", Shape.STACK, Cat.CONTROL, "repeat while {cond}",
            inputs = listOf(InputDef("cond", Shape.BOOL)), bodies = listOf("body")),

        BlockSpec("for_range", Shape.STACK, Cat.CONTROL, "count {var} from {a} to {b}", listOf(varField),
            listOf(InputDef("a", Shape.NUM, "1"), InputDef("b", Shape.NUM, "5")), bodies = listOf("body")),
        BlockSpec("if_value", Shape.ANY, Cat.CONTROL, "if {cond} then {a} else {b}", inputs = listOf(
            InputDef("cond", Shape.BOOL), InputDef("a", Shape.ANY, "1"), InputDef("b", Shape.ANY, "0"))),

        BlockSpec("set_var", Shape.STACK, Cat.VARIABLES, "set {var} to {value}", listOf(varField),
            listOf(InputDef("value", Shape.ANY, "0"))),
        BlockSpec("change_var", Shape.STACK, Cat.VARIABLES, "change {var} by {by}", listOf(varField),
            listOf(InputDef("by", Shape.NUM, "1"))),
        BlockSpec("toggle_var", Shape.STACK, Cat.VARIABLES, "flip {var} (true/false)", listOf(varField)),
        BlockSpec("smooth_var", Shape.STACK, Cat.VARIABLES, "ease {var} towards {target} by {t}", listOf(varField),
            listOf(InputDef("target", Shape.NUM, "1"), InputDef("t", Shape.NUM, "0.1"))),
        BlockSpec("var_get", Shape.ANY, Cat.VARIABLES, "{var}", listOf(varField)),

        BlockSpec("set_prop", Shape.STACK, Cat.HUD, "set {block} {prop} to {value}",
            listOf(blockField, FieldDef("prop", FieldKind.NUM_PROP, Props.NUM, "opacity")),
            listOf(InputDef("value", Shape.NUM, "1"))),
        BlockSpec("change_prop", Shape.STACK, Cat.HUD, "change {block} {prop} by {by}",
            listOf(blockField, FieldDef("prop", FieldKind.NUM_PROP, Props.NUM, "x")),
            listOf(InputDef("by", Shape.NUM, "1"))),
        BlockSpec("set_color", Shape.STACK, Cat.HUD, "set {block} {prop} to {value}",
            listOf(blockField, FieldDef("prop", FieldKind.COLOR_PROP, Props.COLOR, "color")),
            listOf(InputDef("value", Shape.TEXT, "#FF1F1F", color = true))),
        BlockSpec("set_text", Shape.STACK, Cat.HUD, "set {block} text to {value}", listOf(blockField),
            listOf(InputDef("value", Shape.ANY, "hello"))),
        BlockSpec("set_visible", Shape.STACK, Cat.HUD, "set {block} visible to {value}", listOf(blockField),
            listOf(InputDef("value", Shape.BOOL))),
        BlockSpec("show", Shape.STACK, Cat.HUD, "{mode} {block}",
            listOf(FieldDef("mode", FieldKind.OPTION, listOf("show", "hide"), "show"), blockField)),
        BlockSpec("flash", Shape.STACK, Cat.HUD, "show {block} for {s} seconds, then hide", listOf(blockField),
            listOf(InputDef("s", Shape.NUM, "1"))),
        BlockSpec("move_to", Shape.STACK, Cat.HUD, "move {block} to x {x} y {y}", listOf(blockField),
            listOf(InputDef("x", Shape.NUM, "0"), InputDef("y", Shape.NUM, "0"))),
        BlockSpec("set_size", Shape.STACK, Cat.HUD, "resize {block} to {w} by {h}", listOf(blockField),
            listOf(InputDef("w", Shape.NUM, "100"), InputDef("h", Shape.NUM, "30"))),
        BlockSpec("set_rgb", Shape.STACK, Cat.HUD, "set {block} {prop} to rgb {r} {g} {b}",
            listOf(blockField, FieldDef("prop", FieldKind.COLOR_PROP, Props.COLOR, "color")),
            listOf(InputDef("r", Shape.NUM, "255"), InputDef("g", Shape.NUM, "255"), InputDef("b", Shape.NUM, "255"))),
        BlockSpec("get_prop", Shape.NUM, Cat.HUD, "{block} {prop}",
            listOf(blockField, FieldDef("prop", FieldKind.NUM_PROP, Props.NUM, "x"))),
        BlockSpec("color_rgb", Shape.TEXT, Cat.HUD, "rgb {r} {g} {b}", inputs = listOf(
            InputDef("r", Shape.NUM, "255"), InputDef("g", Shape.NUM, "0"), InputDef("b", Shape.NUM, "0"))),
        BlockSpec("color_hsv", Shape.TEXT, Cat.HUD, "hue {h} sat {s} bright {v}", inputs = listOf(
            InputDef("h", Shape.NUM, "0"), InputDef("s", Shape.NUM, "1"), InputDef("v", Shape.NUM, "1"))),
        BlockSpec("color_ramp", Shape.TEXT, Cat.HUD, "green to red by {t}", inputs = listOf(
            InputDef("t", Shape.NUM, "0.5"))),
        BlockSpec("color_mix", Shape.TEXT, Cat.HUD, "mix {a} to {b} by {t}", inputs = listOf(
            InputDef("a", Shape.TEXT, "#00FF85", color = true), InputDef("b", Shape.TEXT, "#FF1F1F", color = true),
            InputDef("t", Shape.NUM, "0.5"))),

        BlockSpec("math_op", Shape.NUM, Cat.MATH, "{a} {op} {b}",
            listOf(FieldDef("op", FieldKind.OPTION, listOf("+", "-", "*", "/", "%"), "+")),
            listOf(InputDef("a", Shape.NUM, "0"), InputDef("b", Shape.NUM, "0"))),
        BlockSpec("math_fn", Shape.NUM, Cat.MATH, "{fn} of {a}",
            listOf(FieldDef("fn", FieldKind.OPTION, listOf("abs", "floor", "ceil", "round", "sqrt", "sin", "cos", "tan", "exp", "log", "sign", "negate", "square"), "abs")),
            listOf(InputDef("a", Shape.NUM, "0"))),
        BlockSpec("math_minmax", Shape.NUM, Cat.MATH, "{fn} of {a} and {b}",
            listOf(FieldDef("fn", FieldKind.OPTION, listOf("min", "max"), "min")),
            listOf(InputDef("a", Shape.NUM, "0"), InputDef("b", Shape.NUM, "0"))),
        BlockSpec("math_pow", Shape.NUM, Cat.MATH, "{a} to the power {b}", inputs = listOf(
            InputDef("a", Shape.NUM, "2"), InputDef("b", Shape.NUM, "2"))),
        BlockSpec("round_to", Shape.NUM, Cat.MATH, "round {a} to {d} decimals", inputs = listOf(
            InputDef("a", Shape.NUM, "0"), InputDef("d", Shape.NUM, "1"))),
        BlockSpec("lerp", Shape.NUM, Cat.MATH, "blend {a} to {b} by {t}", inputs = listOf(
            InputDef("a", Shape.NUM, "0"), InputDef("b", Shape.NUM, "100"), InputDef("t", Shape.NUM, "0.5"))),
        BlockSpec("wave", Shape.NUM, Cat.MATH, "{kind} wave every {p} s (0 to 1)",
            listOf(FieldDef("kind", FieldKind.OPTION, listOf("sine", "triangle", "saw"), "sine")),
            listOf(InputDef("p", Shape.NUM, "1"))),
        BlockSpec("clamp", Shape.NUM, Cat.MATH, "clamp {v} between {lo} and {hi}", inputs = listOf(
            InputDef("v", Shape.NUM, "0"), InputDef("lo", Shape.NUM, "0"), InputDef("hi", Shape.NUM, "1"))),
        BlockSpec("map", Shape.NUM, Cat.MATH, "map {v} from {a} .. {b} to {c} .. {d}", inputs = listOf(
            InputDef("v", Shape.NUM, "0"), InputDef("a", Shape.NUM, "0"), InputDef("b", Shape.NUM, "1"),
            InputDef("c", Shape.NUM, "0"), InputDef("d", Shape.NUM, "100"))),
        BlockSpec("random", Shape.NUM, Cat.MATH, "random {a} to {b}", inputs = listOf(
            InputDef("a", Shape.NUM, "0"), InputDef("b", Shape.NUM, "1"))),

        BlockSpec("compare", Shape.BOOL, Cat.LOGIC, "{a} {op} {b}",
            listOf(FieldDef("op", FieldKind.OPTION, listOf("<", ">", "=", "<=", ">=", "!="), ">")),
            listOf(InputDef("a", Shape.ANY, "0"), InputDef("b", Shape.ANY, "0"))),
        BlockSpec("logic", Shape.BOOL, Cat.LOGIC, "{a} {op} {b}",
            listOf(FieldDef("op", FieldKind.OPTION, listOf("and", "or"), "and")),
            listOf(InputDef("a", Shape.BOOL), InputDef("b", Shape.BOOL))),
        BlockSpec("not", Shape.BOOL, Cat.LOGIC, "not {a}", inputs = listOf(InputDef("a", Shape.BOOL))),
        BlockSpec("between", Shape.BOOL, Cat.LOGIC, "{v} between {lo} and {hi}", inputs = listOf(
            InputDef("v", Shape.NUM, "0"), InputDef("lo", Shape.NUM, "0"), InputDef("hi", Shape.NUM, "1"))),
        BlockSpec("blink", Shape.BOOL, Cat.LOGIC, "blink every {p} s", inputs = listOf(InputDef("p", Shape.NUM, "0.5"))),
        BlockSpec("bool_const", Shape.BOOL, Cat.LOGIC, "{value}",
            listOf(FieldDef("value", FieldKind.OPTION, listOf("true", "false"), "true"))),

        BlockSpec("telemetry", Shape.NUM, Cat.DATA, "{src}", dataFields),

        BlockSpec("join", Shape.TEXT, Cat.TEXT, "join {a} {b}", inputs = listOf(
            InputDef("a", Shape.ANY, "RPM "), InputDef("b", Shape.ANY, "0"))),
        BlockSpec("join3", Shape.TEXT, Cat.TEXT, "join {a} {b} {c}", inputs = listOf(
            InputDef("a", Shape.ANY, "Gear "), InputDef("b", Shape.ANY, "0"), InputDef("c", Shape.ANY, ""))),
        BlockSpec("lap_time", Shape.TEXT, Cat.TEXT, "{a} as lap time", inputs = listOf(InputDef("a", Shape.NUM, "0"))),
        BlockSpec("text_const", Shape.TEXT, Cat.TEXT, "text {a}", inputs = listOf(InputDef("a", Shape.TEXT, "hello"))),
    )

    private val byKey = all.associateBy { it.key }
    fun of(key: String?): BlockSpec? = byKey[key]

    /** True when a block of [shape] may sit in a slot that wants [slot]. */
    fun fits(slot: Shape, shape: Shape): Boolean = when (slot) {
        Shape.ANY -> shape == Shape.NUM || shape == Shape.TEXT || shape == Shape.BOOL || shape == Shape.ANY
        Shape.NUM -> shape == Shape.NUM || shape == Shape.ANY
        Shape.TEXT -> shape == Shape.TEXT || shape == Shape.ANY || shape == Shape.NUM
        Shape.BOOL -> shape == Shape.BOOL
        else -> false
    }
}

/** One placed block. The maps are observable so the editor redraws when they change. */
class ProgNode(val type: String) {
    val fields = mutableStateMapOf<String, String>()
    val literals = mutableStateMapOf<String, String>()
    val inputs = mutableStateMapOf<String, ProgNode?>()
    val bodies = mutableStateMapOf<String, androidx.compose.runtime.snapshots.SnapshotStateList<ProgNode>>()

    val spec: BlockSpec? get() = Specs.of(type)

    /** A fresh block with every default filled in. */
    companion object {
        fun create(spec: BlockSpec, defaultBlock: String? = null): ProgNode {
            val node = ProgNode(spec.key)
            for (f in spec.fields) {
                node.fields[f.key] = when (f.kind) {
                    FieldKind.BLOCK -> defaultBlock ?: ""
                    else -> f.default
                }
            }
            for (i in spec.inputs) if (i.type != Shape.BOOL) node.literals[i.key] = i.default
            for (b in spec.bodies) node.bodies[b] = mutableStateListOf()
            return node
        }
    }

    fun copyDeep(): ProgNode {
        val c = ProgNode(type)
        c.fields.putAll(fields)
        c.literals.putAll(literals)
        for ((k, v) in inputs) c.inputs[k] = v?.copyDeep()
        for ((k, v) in bodies) c.bodies[k] = mutableStateListOf<ProgNode>().also { l -> v.forEach { l += it.copyDeep() } }
        return c
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("t", type)
        if (fields.isNotEmpty()) put("f", JSONObject().also { o -> fields.forEach { (k, v) -> o.put(k, v) } })
        if (literals.isNotEmpty()) put("l", JSONObject().also { o -> literals.forEach { (k, v) -> o.put(k, v) } })
        val ins = inputs.filterValues { it != null }
        if (ins.isNotEmpty()) put("i", JSONObject().also { o -> ins.forEach { (k, v) -> o.put(k, v!!.toJson()) } })
        if (bodies.isNotEmpty()) put("b", JSONObject().also { o ->
            bodies.forEach { (k, list) -> o.put(k, JSONArray().also { a -> list.forEach { a.put(it.toJson()) } }) }
        })
    }
}

object ProgLimits {
    const val MAX_NODES = 600
    const val MAX_DEPTH = 14
    const val MAX_VALUE = 60
}

/** The scripts of one HUD: a list of hat blocks, each with a body of stacked blocks. */
class HudProgram(val scripts: List<ProgNode> = emptyList()) {
    fun isEmpty() = scripts.isEmpty()

    fun toJson(): JSONArray = JSONArray().also { a -> scripts.forEach { a.put(it.toJson()) } }

    companion object {
        val EMPTY = HudProgram()

        private val VAR_REGEX = Regex("^[a-z][a-z0-9_]{0,15}$")
        private val ID_REGEX = Regex("^[A-Za-z0-9_-]{1,40}$")

        fun sanitizeVar(raw: String?): String {
            val v = raw.orEmpty().trim().lowercase().replace(' ', '_').filter { it.isLetterOrDigit() || it == '_' }
            return if (VAR_REGEX.matches(v)) v else "a"
        }

        /**
         * Reads untrusted JSON. Anything that is not a known block, or that does not fit its slot, is
         * dropped, so what comes out can only ever be blocks this app knows how to run.
         */
        fun fromJson(array: JSONArray?): HudProgram {
            if (array == null) return EMPTY
            val counter = intArrayOf(0)
            val scripts = ArrayList<ProgNode>()
            for (i in 0 until array.length()) {
                val node = parseNode(array.optJSONObject(i), counter, 0, Shape.HAT) ?: continue
                scripts += node
            }
            return HudProgram(scripts)
        }

        private fun parseNode(o: JSONObject?, counter: IntArray, depth: Int, slot: Shape): ProgNode? {
            if (o == null || depth > ProgLimits.MAX_DEPTH || counter[0] >= ProgLimits.MAX_NODES) return null
            val spec = Specs.of(o.optString("t", null)) ?: return null
            val ok = when (slot) {
                Shape.HAT -> spec.shape == Shape.HAT
                Shape.STACK -> spec.shape == Shape.STACK
                else -> spec.shape != Shape.HAT && spec.shape != Shape.STACK && Specs.fits(slot, spec.shape)
            }
            if (!ok) return null
            counter[0]++
            val node = ProgNode.create(spec)
            val f = o.optJSONObject("f")
            for (def in spec.fields) {
                val raw = f?.optString(def.key, null)?.take(ProgLimits.MAX_VALUE) ?: continue
                node.fields[def.key] = when (def.kind) {
                    FieldKind.OPTION, FieldKind.NUM_PROP, FieldKind.COLOR_PROP ->
                        if (raw in def.options) raw else def.default
                    FieldKind.VAR -> sanitizeVar(raw)
                    FieldKind.BLOCK -> if (ID_REGEX.matches(raw)) raw else ""
                    FieldKind.NUMBER -> raw.toDoubleOrNull()?.toString() ?: def.default
                }
            }
            val l = o.optJSONObject("l")
            for (def in spec.inputs) {
                if (def.type == Shape.BOOL) continue
                val raw = l?.optString(def.key, null) ?: continue
                node.literals[def.key] = raw.take(ProgLimits.MAX_VALUE)
            }
            val ins = o.optJSONObject("i")
            for (def in spec.inputs) {
                val child = parseNode(ins?.optJSONObject(def.key), counter, depth + 1, def.type) ?: continue
                node.inputs[def.key] = child
            }
            val b = o.optJSONObject("b")
            for (name in spec.bodies) {
                val arr = b?.optJSONArray(name) ?: continue
                val list = node.bodies.getOrPut(name) { mutableStateListOf() }
                for (i in 0 until arr.length()) {
                    parseNode(arr.optJSONObject(i), counter, depth + 1, Shape.STACK)?.let { list += it }
                }
            }
            return node
        }
    }
}
