package com.olzhasstik.madplus.customhud

import com.olzhasstik.madplus.customhud.script.HudProgram
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.UUID

/**
 * Which overlay a custom layout takes the place of. Every category is built with the same blocks;
 * the category only decides which overlay slot the layout is shown in.
 */
enum class HudCategory(val key: String, val label: String) {
    HUD("hud", "HUD"),
    LAP_TIMER("lap_timer", "Lap timer"),
    DELTA("delta", "Delta"),
    FLAGS("flags", "SC / flags");

    companion object {
        fun fromKey(key: String?): HudCategory = entries.firstOrNull { it.key == key } ?: HUD
    }
}

/** Live value a meter, needle or dial follows. */
enum class DataSource(val key: String, val label: String) {
    RPM("rpm", "RPM"),
    SPEED("speed", "Speed"),
    THROTTLE("throttle", "Throttle"),
    BRAKE("brake", "Brake");

    companion object {
        fun fromKey(key: String?): DataSource? = entries.firstOrNull { it.key == key }
    }
}

/** Every block a user can place on a custom HUD canvas. */
enum class BlockType(val key: String, val label: String, val defaultW: Float, val defaultH: Float) {
    SHIFT_LIGHT("shift_light", "Shift light", 44f, 44f),
    BAR("bar", "Meter bar", 260f, 28f),
    DIAL("dial", "Dial", 260f, 260f),
    NEEDLE("needle", "Needle", 260f, 260f),
    SPEED("speed", "Speedometer", 140f, 64f),
    GEAR("gear", "Gear", 64f, 76f),
    STEERING("steering", "Steering wheel", 96f, 96f),
    LAP_TIME("lap_time", "Lap time", 200f, 40f),
    DELTA("delta", "Delta", 140f, 50f),
    SECTOR("sector", "Sector", 120f, 40f),
    FLAG("flag", "SC / flags", 140f, 140f),
    TEXT("text", "Text", 100f, 30f),
    IMAGE("image", "Image", 100f, 100f),
    PANEL("panel", "Panel", 140f, 70f);

    companion object {
        fun fromKey(key: String?): BlockType? = entries.firstOrNull { it.key == key }
    }
}

enum class BlockShape(val key: String, val label: String) {
    RECT("rect", "Rectangle"),
    ROUND("round", "Rounded"),
    CIRCLE("circle", "Circle"),
    TRIANGLE("triangle", "Triangle"),
    DIAMOND("diamond", "Diamond"),
    PENTAGON("pentagon", "Pentagon"),
    HEXAGON("hexagon", "Hexagon"),
    OCTAGON("octagon", "Octagon"),
    TRAPEZOID("trapezoid", "Trapezoid"),
    CHEVRON("chevron", "Chevron"),
    STAR("star", "Star");

    companion object {
        fun fromKey(key: String?): BlockShape = entries.firstOrNull { it.key == key } ?: ROUND
    }
}

object HudLimits {
    const val MAX_BLOCKS = 60
    const val MAX_NAME = 40
    const val MAX_TEXT = 40
    const val MAX_DESCRIPTION = 300
    const val MIN_CANVAS = 100f
    const val MAX_CANVAS = 1600f
    const val MIN_BLOCK = 8f
    const val MAX_JSON_BYTES = 128 * 1024
    const val MAX_ASSETS = 12
}

const val DEFAULT_STEERING_IMAGE = "asset:steering"

private val ID_REGEX = Regex("^[A-Za-z0-9_-]{1,40}$")

fun newId(length: Int = 8): String =
    UUID.randomUUID().toString().replace("-", "").take(length)

fun colorToHex(color: Int): String = String.format(Locale.US, "#%08X", color)

/** Accepts #RRGGBB, #AARRGGBB (with or without #). Returns null when invalid. */
fun parseHexColor(text: String?): Int? {
    val raw = text?.trim()?.removePrefix("#") ?: return null
    if (raw.length != 6 && raw.length != 8) return null
    val value = raw.toLongOrNull(16) ?: return null
    return if (raw.length == 6) (0xFF000000L or value).toInt() else value.toInt()
}

/**
 * One element on the canvas. Fields are shared between block types; each type only reads the ones
 * that make sense for it (the editor only shows those).
 *
 *  - [mode]: LAP_TIME 0 current / 1 last / 2 best, TEXT 0 left / 1 centre / 2 right,
 *    NEEDLE 0 line / 1 blade / 2 arrow, DIAL 0 numbers / 1 no numbers / 2 ring + numbers,
 *    SECTOR 0 S1 / 1 S2 / 2 S3.
 *  - [threshold]: SHIFT_LIGHT RPM fraction (of redline) where it lights, DIAL red zone start.
 *  - [fade]: SHIFT_LIGHT soft turn-on width, so the light fades in instead of snapping on.
 *  - [skew]: horizontal slant in degrees, [rotation] turns the whole block.
 */
data class HudBlock(
    val id: String,
    val type: BlockType,
    val x: Float,
    val y: Float,
    val w: Float,
    val h: Float,
    val rotation: Float = 0f,
    val skew: Float = 0f,
    val color: Int = 0xFF00FF85L.toInt(),
    val colorMid: Int = 0xFFFFE400L.toInt(),
    val colorHigh: Int = 0xFFFF1F1FL.toInt(),
    val bgColor: Int = 0x66000000,
    val opacity: Float = 1f,
    val cornerRadius: Float = 6f,
    val shape: BlockShape = BlockShape.ROUND,
    val fillSpeed: Float = 0.6f,
    val source: DataSource = DataSource.RPM,
    val direction: Int = 0,
    val segments: Int = 0,
    val ramp: Boolean = false,
    val threshold: Float = 0f,
    val fade: Float = 0f,
    val flash: Boolean = false,
    val maxValue: Float = 0f,
    val ticks: Int = 9,
    val minorTicks: Int = 1,
    val angleStart: Float = 135f,
    val angleSweep: Float = 270f,
    val thickness: Float = 0.03f,
    val fontRef: String = CustomHudAssets.DEFAULT_FONT,
    val fontSize: Float = 0f,
    val imageRef: String? = null,
    val text: String = "",
    val mode: Int = 0,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("type", type.key)
        put("x", x.toDouble())
        put("y", y.toDouble())
        put("w", w.toDouble())
        put("h", h.toDouble())
        put("rotation", rotation.toDouble())
        put("skew", skew.toDouble())
        put("color", colorToHex(color))
        put("colorMid", colorToHex(colorMid))
        put("colorHigh", colorToHex(colorHigh))
        put("bgColor", colorToHex(bgColor))
        put("opacity", opacity.toDouble())
        put("cornerRadius", cornerRadius.toDouble())
        put("shape", shape.key)
        put("fillSpeed", fillSpeed.toDouble())
        put("source", source.key)
        put("direction", direction)
        put("segments", segments)
        put("ramp", ramp)
        put("threshold", threshold.toDouble())
        put("fade", fade.toDouble())
        put("flash", flash)
        put("maxValue", maxValue.toDouble())
        put("ticks", ticks)
        put("minorTicks", minorTicks)
        put("angleStart", angleStart.toDouble())
        put("angleSweep", angleSweep.toDouble())
        put("thickness", thickness.toDouble())
        put("font", fontRef)
        put("fontSize", fontSize.toDouble())
        if (imageRef != null) put("image", imageRef)
        if (text.isNotEmpty()) put("text", text)
        put("mode", mode)
    }

    companion object {
        fun create(type: BlockType, x: Float, y: Float): HudBlock {
            val base = HudBlock(id = newId(), type = type, x = x, y = y, w = type.defaultW, h = type.defaultH)
            return when (type) {
                BlockType.SHIFT_LIGHT -> base.copy(
                    shape = BlockShape.CIRCLE,
                    bgColor = 0xFF2A2A2EL.toInt(),
                    fillSpeed = 1f,
                    threshold = 0.6f,
                )
                BlockType.BAR -> base.copy(
                    cornerRadius = 8f,
                    bgColor = 0x88202024.toInt(),
                    ramp = true,
                )
                BlockType.DIAL -> base.copy(
                    color = 0xFFFFFFFFL.toInt(),
                    colorHigh = 0xFFFF1F1FL.toInt(),
                    threshold = 0.85f,
                    thickness = 0.012f,
                )
                BlockType.NEEDLE -> base.copy(
                    color = 0xFFFF3B30L.toInt(),
                    colorMid = 0xFF1B1C1FL.toInt(),
                    thickness = 0.02f,
                    mode = 1,
                )
                BlockType.STEERING -> base.copy(
                    shape = BlockShape.CIRCLE,
                    bgColor = 0x00000000,
                    imageRef = DEFAULT_STEERING_IMAGE,
                )
                BlockType.PANEL -> base.copy(color = 0xAA101114L.toInt(), cornerRadius = 14f)
                BlockType.DELTA -> base.copy(color = 0xFF00F477L.toInt(), colorHigh = 0xFFFF3F56L.toInt())
                BlockType.SECTOR -> base.copy(color = 0xFFFFFFFFL.toInt(), bgColor = 0x99101114L.toInt())
                BlockType.TEXT -> base.copy(text = "TEXT", color = 0xFFFFFFFFL.toInt(), mode = 1)
                BlockType.SPEED, BlockType.GEAR, BlockType.LAP_TIME ->
                    base.copy(color = 0xFFFFFFFFL.toInt())
                BlockType.IMAGE -> base.copy(shape = BlockShape.RECT)
                BlockType.FLAG -> base
            }
        }

        /** Block types from the first version of the editor, mapped onto the current ones. */
        private fun legacy(key: String): BlockType? = when (key) {
            "rpm_bar", "throttle", "brake" -> BlockType.BAR
            else -> null
        }

        /** Reads one block and clamps every field. Returns null when the type is unknown. */
        fun fromJson(o: JSONObject, canvasW: Float, canvasH: Float): HudBlock? {
            val typeKey = o.optString("type", "")
            val type = BlockType.fromKey(typeKey) ?: legacy(typeKey) ?: return null

            fun f(name: String, def: Float, lo: Float, hi: Float): Float {
                val v = o.optDouble(name, def.toDouble()).toFloat()
                return if (v.isFinite()) v.coerceIn(lo, hi) else def
            }

            fun c(name: String, def: Int): Int = parseHexColor(o.optString(name, null)) ?: def

            val defaults = create(type, 0f, 0f)
            val w = f("w", defaults.w, HudLimits.MIN_BLOCK, canvasW)
            val h = f("h", defaults.h, HudLimits.MIN_BLOCK, canvasH)
            val id = o.optString("id", "").takeIf { ID_REGEX.matches(it) } ?: newId()
            val legacySource = when (typeKey) {
                "throttle" -> DataSource.THROTTLE
                "brake" -> DataSource.BRAKE
                else -> null
            }
            // A rotated block sticks out of its own w x h box, so its x/y limits are shifted.
            val rotation = f("rotation", 0f, -360f, 360f)
            val half = rotatedHalfExtent(w, h, rotation)
            val xLo = half.first - w / 2f
            val yLo = half.second - h / 2f
            return HudBlock(
                id = id,
                type = type,
                x = f("x", 0f, xLo, maxOf(xLo, canvasW - half.first - w / 2f)),
                y = f("y", 0f, yLo, maxOf(yLo, canvasH - half.second - h / 2f)),
                w = w,
                h = h,
                rotation = rotation,
                skew = f("skew", 0f, -60f, 60f),
                color = c("color", defaults.color),
                colorMid = c("colorMid", defaults.colorMid),
                colorHigh = c("colorHigh", defaults.colorHigh),
                bgColor = c("bgColor", defaults.bgColor),
                opacity = f("opacity", 1f, 0f, 1f),
                cornerRadius = f("cornerRadius", defaults.cornerRadius, 0f, 200f),
                shape = if (o.has("shape")) BlockShape.fromKey(o.optString("shape")) else defaults.shape,
                fillSpeed = f("fillSpeed", defaults.fillSpeed, 0.02f, 1f),
                source = DataSource.fromKey(o.optString("source", null)) ?: legacySource ?: defaults.source,
                direction = o.optInt("direction", if (legacySource != null && h > w) 2 else defaults.direction)
                    .coerceIn(0, 3),
                segments = o.optInt("segments", defaults.segments).coerceIn(0, 40),
                ramp = o.optBoolean("ramp", defaults.ramp),
                threshold = f("threshold", defaults.threshold, 0f, 1f),
                fade = f("fade", defaults.fade, 0f, 0.5f),
                flash = o.optBoolean("flash", defaults.flash),
                maxValue = f("maxValue", defaults.maxValue, 0f, 1000f),
                ticks = o.optInt("ticks", defaults.ticks).coerceIn(2, 24),
                minorTicks = o.optInt("minorTicks", defaults.minorTicks).coerceIn(0, 9),
                angleStart = f("angleStart", defaults.angleStart, -360f, 360f),
                angleSweep = f("angleSweep", defaults.angleSweep, 20f, 360f),
                thickness = f("thickness", defaults.thickness, 0.004f, 0.5f),
                fontRef = CustomHudAssets.sanitizeFontRef(o.optString("font", null)),
                fontSize = f("fontSize", 0f, 0f, 300f),
                imageRef = CustomHudAssets.sanitizeImageRef(o.optString("image", null)),
                text = o.optString("text", "").take(HudLimits.MAX_TEXT),
                mode = o.optInt("mode", defaults.mode).coerceIn(0, 2),
            )
        }
    }
}

data class HudLayout(
    val id: String,
    val name: String,
    val author: String = "",
    val description: String = "",
    val category: HudCategory = HudCategory.HUD,
    val canvasW: Float = 800f,
    val canvasH: Float = 450f,
    val bgColor: Int = 0x00000000,
    val bgImageRef: String? = null,
    val bgOpacity: Float = 1f,
    val blocks: List<HudBlock> = emptyList(),
    val program: HudProgram = HudProgram.EMPTY,
) {
    /** Custom image/font files this layout needs (used when publishing a HUD). */
    fun assetRefs(): Set<String> {
        val refs = LinkedHashSet<String>()
        bgImageRef?.let { refs += it }
        for (b in blocks) {
            b.imageRef?.takeIf { it != DEFAULT_STEERING_IMAGE }?.let { refs += it }
            if (!b.fontRef.startsWith("builtin:")) refs += b.fontRef
        }
        return refs
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("schema", 2)
        put("id", id)
        put("name", name)
        put("author", author)
        put("description", description)
        put("category", category.key)
        put("canvasW", canvasW.toDouble())
        put("canvasH", canvasH.toDouble())
        put("bgColor", colorToHex(bgColor))
        if (bgImageRef != null) put("bgImage", bgImageRef)
        put("bgOpacity", bgOpacity.toDouble())
        put("blocks", JSONArray().also { array -> blocks.forEach { array.put(it.toJson()) } })
        if (!program.isEmpty()) put("program", program.toJson())
    }

    companion object {
        fun blank(name: String = "My HUD", category: HudCategory = HudCategory.HUD): HudLayout =
            HudLayout(id = newId(16), name = name, category = category)

        /** Parses and sanitizes untrusted JSON. Returns null when it is unusable. */
        fun fromJson(text: String): HudLayout? {
            if (text.length > HudLimits.MAX_JSON_BYTES) return null
            return try {
                val o = JSONObject(text)
                val canvasW = o.optDouble("canvasW", 800.0).toFloat()
                    .takeIf { it.isFinite() }?.coerceIn(HudLimits.MIN_CANVAS, HudLimits.MAX_CANVAS) ?: 800f
                val canvasH = o.optDouble("canvasH", 450.0).toFloat()
                    .takeIf { it.isFinite() }?.coerceIn(HudLimits.MIN_CANVAS, HudLimits.MAX_CANVAS) ?: 450f
                val array = o.optJSONArray("blocks") ?: JSONArray()
                val blocks = ArrayList<HudBlock>()
                for (i in 0 until minOf(array.length(), HudLimits.MAX_BLOCKS)) {
                    val item = array.optJSONObject(i) ?: continue
                    HudBlock.fromJson(item, canvasW, canvasH)?.let { blocks += it }
                }
                val id = o.optString("id", "").takeIf { ID_REGEX.matches(it) } ?: newId(16)
                HudLayout(
                    id = id,
                    name = o.optString("name", "My HUD").take(HudLimits.MAX_NAME).ifBlank { "My HUD" },
                    author = o.optString("author", "").take(HudLimits.MAX_NAME),
                    description = o.optString("description", "").take(HudLimits.MAX_DESCRIPTION),
                    category = HudCategory.fromKey(o.optString("category", null)),
                    canvasW = canvasW,
                    canvasH = canvasH,
                    bgColor = parseHexColor(o.optString("bgColor", null)) ?: 0x00000000,
                    bgImageRef = CustomHudAssets.sanitizeImageRef(o.optString("bgImage", null)),
                    bgOpacity = o.optDouble("bgOpacity", 1.0).toFloat()
                        .takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 1f,
                    blocks = blocks,
                    program = HudProgram.fromJson(o.optJSONArray("program")),
                )
            } catch (_: Exception) {
                null
            }
        }
    }
}
