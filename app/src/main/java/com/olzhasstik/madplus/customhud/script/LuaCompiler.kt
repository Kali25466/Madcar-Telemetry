package com.olzhasstik.madplus.customhud.script

import java.util.Locale

/**
 * Turns a block program into Lua source. Only this compiler ever produces Lua that the HUD runs, so
 * a shared HUD can carry nothing but blocks: whatever Lua exists on a phone was written here.
 *
 * Runtime helpers the generated code relies on (installed by [HudScriptEngine]):
 * N(x) number, S(x) text, __set/__get HUD block properties, __tick loop budget, __clamp, __map,
 * __rand, __rgb, __mix, and the table T with the live telemetry.
 */
object LuaCompiler {

    class Output(val source: String, val lines: Int)

    fun compile(program: HudProgram, blockIds: Set<String>): Output = Gen(blockIds).compile(program)

    private class Gen(val ids: Set<String>) {

    fun compile(program: HudProgram): Output {
        val sb = StringBuilder()
        val starts = ArrayList<String>()
        val frames = ArrayList<String>()
        program.scripts.forEachIndexed { index, script ->
            val name = "__s${index + 1}"
            sb.append("function ").append(name).append("()\n")
            val k = index + 1
            val spec = script.spec
            val guard: String? = when (script.type) {
                "on_event" -> "__event($k, " + quote(script.fields["event"] ?: "gear changes") + ")"
                "on_cond" -> "__edge($k, " + inputExpr(script, spec!!.inputs.first { it.key == "cond" }) + ")"
                "every_n" -> "__timer($k, " + inputExpr(script, spec!!.inputs.first { it.key == "s" }) + ")"
                "after_n" -> "__once($k, " + inputExpr(script, spec!!.inputs.first { it.key == "s" }) + ")"
                else -> null
            }
            if (guard != null) sb.append("if ").append(guard).append(" then\n")
            body(script.bodies["body"], ids, sb)
            if (guard != null) sb.append("end\n")
            sb.append("end\n")
            if (script.type == "on_start") starts += name else frames += name
        }
        sb.append("__start = function() ").append(starts.joinToString(" ") { "$it()" }).append(" end\n")
        sb.append("__frame = function() ").append(frames.joinToString(" ") { "$it()" }).append(" end\n")
        val source = sb.toString()
        return Output(source, source.count { it == '\n' })
    }

    private fun body(list: List<ProgNode>?, ids: Set<String>, sb: StringBuilder) {
        if (list == null) return
        for (node in list) statement(node, ids, sb)
    }

    private fun statement(n: ProgNode, ids: Set<String>, sb: StringBuilder) {
        val spec = n.spec ?: return
        fun field(key: String) = n.fields[key] ?: spec.fields.firstOrNull { it.key == key }?.default.orEmpty()
        fun input(key: String): String {
            val def = spec.inputs.first { it.key == key }
            return inputExpr(n, def)
        }
        fun blockId(): String? = field("block").takeIf { it in ids }
        when (n.type) {
            "if" -> {
                sb.append("if ").append(input("cond")).append(" then\n")
                body(n.bodies["then"], ids, sb)
                sb.append("end\n")
            }
            "if_else" -> {
                sb.append("if ").append(input("cond")).append(" then\n")
                body(n.bodies["then"], ids, sb)
                sb.append("else\n")
                body(n.bodies["else"], ids, sb)
                sb.append("end\n")
            }
            "repeat" -> {
                sb.append("for _i = 1, math.min(math.floor(").append(input("times")).append("), 200) do __tick()\n")
                body(n.bodies["body"], ids, sb)
                sb.append("end\n")
            }
            "while" -> {
                sb.append("while ").append(input("cond")).append(" do __tick()\n")
                body(n.bodies["body"], ids, sb)
                sb.append("end\n")
            }
            "for_range" -> {
                val v = "v_" + field("var")
                sb.append("for ").append(v).append(" = ").append(input("a")).append(", math.min(").append(input("b"))
                    .append(", ").append(input("a")).append(" + 200) do __tick()\n")
                body(n.bodies["body"], ids, sb)
                sb.append("end\n")
            }
            "toggle_var" -> {
                val v = "v_" + field("var")
                sb.append(v).append(" = not (").append(v).append(" == true)\n")
            }
            "smooth_var" -> {
                val v = "v_" + field("var")
                sb.append(v).append(" = N(").append(v).append(") + (").append(input("target")).append(" - N(")
                    .append(v).append(")) * __clamp(").append(input("t")).append(", 0, 1)\n")
            }
            "show" -> blockId()?.let {
                sb.append("__set(").append(quote(it)).append(", \"visible\", ")
                    .append(if (field("mode") == "hide") "false" else "true").append(")\n")
            }
            "flash" -> blockId()?.let {
                sb.append("__flash(").append(quote(it)).append(", ").append(input("s")).append(")\n")
            }
            "move_to" -> blockId()?.let {
                sb.append("__set(").append(quote(it)).append(", \"x\", ").append(input("x")).append(")\n")
                sb.append("__set(").append(quote(it)).append(", \"y\", ").append(input("y")).append(")\n")
            }
            "set_size" -> blockId()?.let {
                sb.append("__set(").append(quote(it)).append(", \"w\", ").append(input("w")).append(")\n")
                sb.append("__set(").append(quote(it)).append(", \"h\", ").append(input("h")).append(")\n")
            }
            "set_rgb" -> blockId()?.let {
                sb.append("__set(").append(quote(it)).append(", ").append(quote(field("prop"))).append(", __rgb(")
                    .append(input("r")).append(", ").append(input("g")).append(", ").append(input("b")).append("))\n")
            }
            "set_var" -> sb.append("v_").append(field("var")).append(" = ").append(input("value")).append('\n')
            "change_var" -> {
                val v = "v_" + field("var")
                sb.append(v).append(" = N(").append(v).append(") + ").append(input("by")).append('\n')
            }
            "set_prop" -> blockId()?.let {
                sb.append("__set(").append(quote(it)).append(", ").append(quote(field("prop"))).append(", ")
                    .append(input("value")).append(")\n")
            }
            "change_prop" -> blockId()?.let {
                val p = quote(field("prop"))
                sb.append("__set(").append(quote(it)).append(", ").append(p).append(", __get(")
                    .append(quote(it)).append(", ").append(p).append(") + ").append(input("by")).append(")\n")
            }
            "set_color" -> blockId()?.let {
                sb.append("__set(").append(quote(it)).append(", ").append(quote(field("prop"))).append(", ")
                    .append(input("value")).append(")\n")
            }
            "set_text" -> blockId()?.let {
                sb.append("__set(").append(quote(it)).append(", \"text\", S(").append(input("value")).append("))\n")
            }
            "set_visible" -> blockId()?.let {
                sb.append("__set(").append(quote(it)).append(", \"visible\", ").append(input("value")).append(")\n")
            }
        }
    }

    private fun inputExpr(parent: ProgNode, def: InputDef): String {
        val child = parent.inputs[def.key]
        if (child != null && child.spec != null) {
            val code = expression(child, ids)
            val shape = child.spec!!.shape
            return when {
                def.type == Shape.NUM && shape != Shape.NUM -> "N($code)"
                def.type == Shape.TEXT && shape != Shape.TEXT -> "S($code)"
                else -> code
            }
        }
        val raw = parent.literals[def.key] ?: def.default
        return when (def.type) {
            Shape.BOOL -> "false"
            Shape.NUM -> number(raw.toDoubleOrNull() ?: 0.0)
            Shape.TEXT -> quote(raw)
            else -> raw.toDoubleOrNull()?.let { number(it) } ?: quote(raw)
        }
    }

    private fun expression(n: ProgNode, ids: Set<String>): String {
        val spec = n.spec ?: return "0"
        fun field(key: String) = n.fields[key] ?: spec.fields.firstOrNull { it.key == key }?.default.orEmpty()
        fun input(key: String) = inputExpr(n, spec.inputs.first { it.key == key })
        return when (n.type) {
            "var_get" -> "v_" + field("var")
            "telemetry" -> "T." + field("src")
            "math_op" -> "(" + input("a") + " " + field("op") + " " + input("b") + ")"
            "math_fn" -> {
                val a = input("a")
                when (field("fn")) {
                    "round" -> "math.floor($a + 0.5)"
                    "sin" -> "math.sin(math.rad($a))"
                    "cos" -> "math.cos(math.rad($a))"
                    "tan" -> "math.tan(math.rad($a))"
                    "log" -> "math.log(math.max($a, 0.000001))"
                    "sign" -> "__sign($a)"
                    "negate" -> "(-($a))"
                    "square" -> "(($a) * ($a))"
                    else -> "math." + field("fn") + "($a)"
                }
            }
            "math_minmax" -> "math." + field("fn") + "(" + input("a") + ", " + input("b") + ")"
            "math_pow" -> "__pow(" + input("a") + ", " + input("b") + ")"
            "round_to" -> "__roundto(" + input("a") + ", " + input("d") + ")"
            "lerp" -> "(" + input("a") + " + (" + input("b") + " - " + input("a") + ") * " + input("t") + ")"
            "wave" -> "__wave(" + quote(field("kind")) + ", " + input("p") + ")"
            "between" -> "(N(" + input("v") + ") >= " + input("lo") + " and N(" + input("v") + ") <= " + input("hi") + ")"
            "blink" -> "(__wave(\"saw\", " + input("p") + ") < 0.5)"
            "if_value" -> "__ite(" + input("cond") + ", " + input("a") + ", " + input("b") + ")"
            "join3" -> "(S(" + input("a") + ") .. S(" + input("b") + ") .. S(" + input("c") + "))"
            "lap_time" -> "__laptime(" + input("a") + ")"
            "text_const" -> input("a")
            "color_hsv" -> "__hsv(" + input("h") + ", " + input("s") + ", " + input("v") + ")"
            "color_ramp" -> "__mix(\"#00FF85\", \"#FF1F1F\", " + input("t") + ")"
            "clamp" -> "__clamp(" + input("v") + ", " + input("lo") + ", " + input("hi") + ")"
            "map" -> "__map(" + listOf("v", "a", "b", "c", "d").joinToString(", ") { input(it) } + ")"
            "random" -> "__rand(" + input("a") + ", " + input("b") + ")"
            "compare" -> {
                val op = field("op")
                when (op) {
                    "=" -> "(" + input("a") + " == " + input("b") + ")"
                    "!=" -> "(" + input("a") + " ~= " + input("b") + ")"
                    else -> "(N(" + input("a") + ") " + op + " N(" + input("b") + "))"
                }
            }
            "logic" -> "(" + input("a") + " " + field("op") + " " + input("b") + ")"
            "not" -> "(not " + input("a") + ")"
            "bool_const" -> field("value")
            "join" -> "(S(" + input("a") + ") .. S(" + input("b") + "))"
            "color_rgb" -> "__rgb(" + input("r") + ", " + input("g") + ", " + input("b") + ")"
            "color_mix" -> "__mix(" + input("a") + ", " + input("b") + ", " + input("t") + ")"
            "get_prop" -> {
                val id = field("block")
                if (id in ids) "__get(" + quote(id) + ", " + quote(field("prop")) + ")" else "0"
            }
            else -> "0"
        }
    }

    }

    private fun number(v: Double): String {
        if (!v.isFinite()) return "0"
        return if (v == Math.rint(v) && Math.abs(v) < 1e9) v.toLong().toString()
        else String.format(Locale.US, "%.6f", v)
    }

    /** A Lua string literal with every byte outside plain ASCII written as a decimal escape. */
    private fun quote(s: String): String {
        val out = StringBuilder("\"")
        for (b in s.toByteArray(Charsets.UTF_8)) {
            val c = b.toInt() and 0xFF
            if (c in 32..126 && c != '"'.code && c != '\\'.code) out.append(c.toChar())
            else out.append('\\').append(String.format(Locale.US, "%03d", c))
        }
        return out.append('"').toString()
    }
}
