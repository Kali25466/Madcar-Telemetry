package com.olzhasstik.madplus.customhud

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FlipToBack
import androidx.compose.material.icons.filled.FlipToFront
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.olzhasstik.madplus.hub.theme.HubBorder
import com.olzhasstik.madplus.hub.theme.HubGreen
import com.olzhasstik.madplus.hub.theme.HubRed
import com.olzhasstik.madplus.hub.theme.HubSurface
import com.olzhasstik.madplus.hub.theme.HubSurfaceAlt
import com.olzhasstik.madplus.hub.theme.HubTextOnAccent
import com.olzhasstik.madplus.hub.theme.HubTextPrimary
import com.olzhasstik.madplus.hub.theme.HubTextSecondary
import com.olzhasstik.madplus.hub.theme.HubTextTertiary
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private val colorSwatches: List<Int> = listOf(
    0xFFFFFFFFL, 0xFF00FF85L, 0xFF5DE4FFL, 0xFF0D9DFDL, 0xFF8B5CF6L, 0xFFFF1F1FL,
    0xFFFF7A00L, 0xFFFFE400L, 0xFFFF3B30L, 0xFF94A6B4L, 0xFF202024L, 0xFF000000L,
).map { it.toInt() }

internal fun clampTo(value: Float, lo: Float, hi: Float): Float = max(lo, min(value, max(lo, hi)))

/** Half the width and height of the box a w x h block covers once it is rotated around its centre. */
internal fun rotatedHalfExtent(w: Float, h: Float, rotationDeg: Float): Pair<Float, Float> {
    val r = Math.toRadians(rotationDeg.toDouble())
    val c = abs(cos(r)).toFloat()
    val s = abs(sin(r)).toFloat()
    return Pair((w * c + h * s) / 2f, (w * s + h * c) / 2f)
}

/**
 * The x values for which the rotated block stays inside the canvas. A block is positioned by its
 * unrotated box, so a rotated one (a vertical meter bar, say) sticks out of that box and needs a
 * range that is shifted, not 0..canvas-w. With no rotation this is exactly 0..canvasW-w.
 */
internal fun HudBlock.xLimits(canvasW: Float): ClosedFloatingPointRange<Float> {
    val lo = rotatedHalfExtent(w, h, rotation).first - w / 2f
    return lo..max(lo, canvasW - rotatedHalfExtent(w, h, rotation).first - w / 2f)
}

internal fun HudBlock.yLimits(canvasH: Float): ClosedFloatingPointRange<Float> {
    val lo = rotatedHalfExtent(w, h, rotation).second - h / 2f
    return lo..max(lo, canvasH - rotatedHalfExtent(w, h, rotation).second - h / 2f)
}

/** Moves the block back inside the canvas if its rotated box sticks out. */
internal fun HudBlock.fitted(canvasW: Float, canvasH: Float): HudBlock {
    val xs = xLimits(canvasW)
    val ys = yLimits(canvasH)
    return copy(x = x.coerceIn(xs.start, xs.endInclusive), y = y.coerceIn(ys.start, ys.endInclusive))
}

@Composable
internal fun CanvasProperties(
    layout: HudLayout,
    onCategory: (HudCategory) -> Unit,
    onDescription: (String) -> Unit,
    onSize: (Float, Float) -> Unit,
    onBgColor: (Int) -> Unit,
    onBgOpacity: (Float) -> Unit,
    onPickImage: () -> Unit,
    onClearImage: () -> Unit,
) {
    Text("CANVAS", color = HubTextTertiary, fontSize = 10.sp, fontWeight = FontWeight.Bold)
    Text(
        "Tap an element to edit it. Drag to move, use the corner square to resize. " +
            "Add elements from the bar on the left.",
        color = HubTextSecondary,
        fontSize = 11.sp,
    )
    Text("Replaces this overlay", color = HubTextSecondary, fontSize = 11.sp)
    DropdownField(
        options = HudCategory.entries.map { it.label },
        selected = layout.category.ordinal,
        onSelect = { onCategory(HudCategory.entries[it]) },
    )
    OutlinedTextField(
        value = layout.description,
        onValueChange = { onDescription(it.take(HudLimits.MAX_DESCRIPTION)) },
        label = { Text("Description") },
        minLines = 2,
        maxLines = 4,
        modifier = Modifier.fillMaxWidth(),
    )
    PropSlider(
        label = "Canvas width",
        value = layout.canvasW,
        valueText = layout.canvasW.roundToInt().toString(),
        range = 200f..HudLimits.MAX_CANVAS,
    ) { onSize(it, layout.canvasH) }
    PropSlider(
        label = "Canvas height",
        value = layout.canvasH,
        valueText = layout.canvasH.roundToInt().toString(),
        range = 100f..900f,
    ) { onSize(layout.canvasW, it) }
    ColorField("Background color", layout.bgColor, onBgColor)
    PropSlider(
        label = "Background opacity",
        value = layout.bgOpacity,
        valueText = "${(layout.bgOpacity * 100).roundToInt()}%",
        range = 0f..1f,
        onChange = onBgOpacity,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedButton(
            onClick = onPickImage,
            colors = ButtonDefaults.outlinedButtonColors(contentColor = HubTextPrimary),
            modifier = Modifier.weight(1f),
        ) { Text("Background image", fontSize = 11.sp, maxLines = 1) }
        if (layout.bgImageRef != null) {
            TextButton(onClick = onClearImage) { Text("Clear", color = HubRed, fontSize = 12.sp) }
        }
    }
}

@Composable
internal fun BlockProperties(
    block: HudBlock,
    canvasW: Float,
    canvasH: Float,
    onChange: ((HudBlock) -> HudBlock) -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
    onFront: () -> Unit,
    onBack: () -> Unit,
    onPickImage: () -> Unit,
    onPickFont: () -> Unit,
    onRepeat: (Int) -> Unit,
) {
    val type = block.type
    val shapeTypes = setOf(
        BlockType.SHIFT_LIGHT, BlockType.BAR, BlockType.PANEL, BlockType.SECTOR,
        BlockType.IMAGE, BlockType.STEERING,
    )
    val fontTypes = setOf(
        BlockType.SPEED, BlockType.GEAR, BlockType.LAP_TIME, BlockType.DELTA,
        BlockType.SECTOR, BlockType.TEXT, BlockType.DIAL,
    )

    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            type.label.uppercase(),
            color = HubTextTertiary,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onBack, modifier = Modifier.size(32.dp)) {
            Icon(Icons.Filled.FlipToBack, contentDescription = "Send backward", tint = HubTextPrimary)
        }
        IconButton(onClick = onFront, modifier = Modifier.size(32.dp)) {
            Icon(Icons.Filled.FlipToFront, contentDescription = "Bring forward", tint = HubTextPrimary)
        }
        IconButton(onClick = onDuplicate, modifier = Modifier.size(32.dp)) {
            Icon(Icons.Filled.ContentCopy, contentDescription = "Duplicate", tint = HubTextPrimary)
        }
        IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
            Icon(Icons.Filled.Delete, contentDescription = "Delete", tint = HubRed)
        }
    }

    // ---- placement and size (all blocks)
    PropSlider("X", block.x, block.x.roundToInt().toString(), block.xLimits(canvasW).let { it.start..max(it.start + 1f, it.endInclusive) }) { v ->
        onChange { it.copy(x = v) }
    }
    PropSlider("Y", block.y, block.y.roundToInt().toString(), block.yLimits(canvasH).let { it.start..max(it.start + 1f, it.endInclusive) }) { v ->
        onChange { it.copy(y = v) }
    }
    PropSlider("Width", block.w, block.w.roundToInt().toString(), HudLimits.MIN_BLOCK..canvasW) { v ->
        onChange { it.copy(w = v).fitted(canvasW, canvasH) }
    }
    PropSlider("Height", block.h, block.h.roundToInt().toString(), HudLimits.MIN_BLOCK..canvasH) { v ->
        onChange { it.copy(h = v).fitted(canvasW, canvasH) }
    }
    PropSlider("Rotation", block.rotation, "${block.rotation.roundToInt()}°", -180f..180f) { v ->
        onChange { it.copy(rotation = v).fitted(canvasW, canvasH) }
    }
    PropSlider("Slant", block.skew, "${block.skew.roundToInt()}°", -45f..45f) { v ->
        onChange { it.copy(skew = v) }
    }
    PropSlider("Opacity", block.opacity, "${(block.opacity * 100).roundToInt()}%", 0f..1f) { v ->
        onChange { it.copy(opacity = v) }
    }

    if (type in shapeTypes) {
        Text("Shape", color = HubTextSecondary, fontSize = 11.sp)
        DropdownField(
            options = BlockShape.entries.map { it.label },
            selected = block.shape.ordinal,
            onSelect = { index -> onChange { it.copy(shape = BlockShape.entries[index]) } },
        )
        if (block.shape == BlockShape.ROUND) {
            PropSlider("Corner roundness", block.cornerRadius, block.cornerRadius.roundToInt().toString(), 0f..100f) { v ->
                onChange { it.copy(cornerRadius = v) }
            }
        }
    }

    when (type) {
        BlockType.SHIFT_LIGHT -> {
            ColorField("Lit color", block.color) { c -> onChange { it.copy(color = c) } }
            ColorField("Off color", block.bgColor) { c -> onChange { it.copy(bgColor = c) } }
            PropSlider(
                "Lights up at",
                block.threshold,
                "${(block.threshold * 100).roundToInt()}% RPM",
                0f..1f,
            ) { v -> onChange { it.copy(threshold = v) } }
            PropSlider(
                "Fade in",
                block.fade,
                if (block.fade <= 0.001f) "hard" else "${(block.fade * 100).roundToInt()}%",
                0f..0.5f,
            ) { v -> onChange { it.copy(fade = v) } }
            PropSlider(
                "Response",
                block.fillSpeed,
                if (block.fillSpeed >= 0.98f) "instant" else "${(block.fillSpeed * 100).roundToInt()}%",
                0.02f..1f,
            ) { v -> onChange { it.copy(fillSpeed = v) } }
            SwitchRow("Flash at limiter", block.flash) { v -> onChange { it.copy(flash = v) } }
            Text("Make a row from this light", color = HubTextSecondary, fontSize = 11.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(4, 6, 9).forEach { count ->
                    OutlinedButton(
                        onClick = { onRepeat(count) },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = HubTextPrimary),
                        modifier = Modifier.weight(1f),
                    ) { Text("+$count", fontSize = 12.sp) }
                }
            }
        }
        BlockType.BAR -> {
            SourceFields(block, onChange, withMax = true)
            Text("Shape of the bar", color = HubTextSecondary, fontSize = 11.sp)
            ChoiceRow(listOf("Straight", "Arc"), if (block.mode == 1) 1 else 0) { index ->
                onChange {
                    if (index == 1) {
                        // An arc lives in the circle that fits the block, so make the block square.
                        val side = min(max(it.w, it.h), min(canvasW, canvasH))
                        it.copy(mode = 1, w = side, h = side, thickness = max(it.thickness, 0.1f))
                            .fitted(canvasW, canvasH)
                    } else {
                        it.copy(mode = 0)
                    }
                }
            }
            if (block.mode == 1) {
                Text("Fills", color = HubTextSecondary, fontSize = 11.sp)
                ChoiceRow(listOf("Clockwise", "Counter-clockwise"), if (block.direction == 1 || block.direction == 3) 1 else 0) { index ->
                    onChange { it.copy(direction = index) }
                }
                PropSlider("Start angle", block.angleStart, "${block.angleStart.roundToInt()}°", -360f..360f) { v ->
                    onChange { it.copy(angleStart = v) }
                }
                PropSlider("Sweep", block.angleSweep, "${block.angleSweep.roundToInt()}°", 20f..360f) { v ->
                    onChange { it.copy(angleSweep = v) }
                }
                PropSlider("Thickness", block.thickness, "${(block.thickness * 100).roundToInt()}%", 0.02f..0.5f) { v ->
                    onChange { it.copy(thickness = v) }
                }
            } else {
                Text("Fills towards", color = HubTextSecondary, fontSize = 11.sp)
                ChoiceRow(listOf("→", "←", "↑", "↓"), block.direction) { index -> onChange { it.copy(direction = index) } }
            }
            ColorField("Fill color", block.color) { c -> onChange { it.copy(color = c) } }
            ColorField("Track color", block.bgColor) { c -> onChange { it.copy(bgColor = c) } }
            SwitchRow("Color ramp (mid / high)", block.ramp) { v -> onChange { it.copy(ramp = v) } }
            if (block.ramp) {
                ColorField("Mid color", block.colorMid) { c -> onChange { it.copy(colorMid = c) } }
                ColorField("High color", block.colorHigh) { c -> onChange { it.copy(colorHigh = c) } }
            }
            PropSlider(
                "Segments",
                block.segments.toFloat(),
                if (block.segments < 2) "smooth" else block.segments.toString(),
                0f..40f,
            ) { v -> onChange { it.copy(segments = v.roundToInt()) } }
            PropSlider(
                "Fill speed",
                block.fillSpeed,
                if (block.fillSpeed >= 0.98f) "instant" else "${(block.fillSpeed * 100).roundToInt()}%",
                0.02f..1f,
            ) { v -> onChange { it.copy(fillSpeed = v) } }
        }
        BlockType.DIAL -> {
            SourceFields(block, onChange, withMax = true)
            ColorField("Tick / number color", block.color) { c -> onChange { it.copy(color = c) } }
            Text("Labels", color = HubTextSecondary, fontSize = 11.sp)
            ChoiceRow(listOf("Numbers", "None", "Ring"), block.mode) { index -> onChange { it.copy(mode = index) } }
            PropSlider("Major ticks", block.ticks.toFloat(), block.ticks.toString(), 2f..24f) { v ->
                onChange { it.copy(ticks = v.roundToInt()) }
            }
            PropSlider("Small ticks between", block.minorTicks.toFloat(), block.minorTicks.toString(), 0f..9f) { v ->
                onChange { it.copy(minorTicks = v.roundToInt()) }
            }
            PropSlider("Start angle", block.angleStart, "${block.angleStart.roundToInt()}°", -360f..360f) { v ->
                onChange { it.copy(angleStart = v) }
            }
            PropSlider("Sweep", block.angleSweep, "${block.angleSweep.roundToInt()}°", 20f..360f) { v ->
                onChange { it.copy(angleSweep = v) }
            }
            PropSlider("Tick thickness", block.thickness, "${(block.thickness * 1000).roundToInt()}", 0.004f..0.05f) { v ->
                onChange { it.copy(thickness = v) }
            }
            if (block.source == DataSource.RPM) {
                ColorField("Red zone color", block.colorHigh) { c -> onChange { it.copy(colorHigh = c) } }
                PropSlider(
                    "Red zone starts",
                    block.threshold,
                    if (block.threshold <= 0.01f) "off" else "${(block.threshold * 100).roundToInt()}%",
                    0f..1f,
                ) { v -> onChange { it.copy(threshold = v) } }
            }
        }
        BlockType.NEEDLE -> {
            SourceFields(block, onChange, withMax = true)
            Text("Style", color = HubTextSecondary, fontSize = 11.sp)
            ChoiceRow(listOf("Line", "Blade", "Arrow"), block.mode) { index -> onChange { it.copy(mode = index) } }
            ColorField("Needle color", block.color) { c -> onChange { it.copy(color = c) } }
            ColorField("Hub color", block.colorMid) { c -> onChange { it.copy(colorMid = c) } }
            PropSlider("Thickness", block.thickness, "${(block.thickness * 1000).roundToInt()}", 0.004f..0.08f) { v ->
                onChange { it.copy(thickness = v) }
            }
            PropSlider("Start angle", block.angleStart, "${block.angleStart.roundToInt()}°", -360f..360f) { v ->
                onChange { it.copy(angleStart = v) }
            }
            PropSlider("Sweep", block.angleSweep, "${block.angleSweep.roundToInt()}°", 20f..360f) { v ->
                onChange { it.copy(angleSweep = v) }
            }
            PropSlider(
                "Needle speed",
                block.fillSpeed,
                if (block.fillSpeed >= 0.98f) "instant" else "${(block.fillSpeed * 100).roundToInt()}%",
                0.02f..1f,
            ) { v -> onChange { it.copy(fillSpeed = v) } }
        }
        BlockType.PANEL ->
            ColorField("Fill color", block.color) { c -> onChange { it.copy(color = c) } }
        BlockType.DELTA -> {
            ColorField("Faster color", block.color) { c -> onChange { it.copy(color = c) } }
            ColorField("Slower color", block.colorHigh) { c -> onChange { it.copy(colorHigh = c) } }
        }
        BlockType.SPEED, BlockType.GEAR, BlockType.LAP_TIME, BlockType.TEXT ->
            ColorField("Text color", block.color) { c -> onChange { it.copy(color = c) } }
        BlockType.SECTOR -> {
            Text("Sector", color = HubTextSecondary, fontSize = 11.sp)
            ChoiceRow(listOf("S1", "S2", "S3"), block.mode) { index -> onChange { it.copy(mode = index) } }
            ColorField("Text color", block.color) { c -> onChange { it.copy(color = c) } }
            ColorField("Track color", block.bgColor) { c -> onChange { it.copy(bgColor = c) } }
        }
        BlockType.STEERING ->
            ColorField("Plate color", block.bgColor) { c -> onChange { it.copy(bgColor = c) } }
        else -> Unit
    }

    if (type == BlockType.LAP_TIME) {
        Text("Shows", color = HubTextSecondary, fontSize = 11.sp)
        ChoiceRow(listOf("Current", "Last", "Best"), block.mode) { index -> onChange { it.copy(mode = index) } }
    }
    if (type == BlockType.TEXT) {
        OutlinedTextField(
            value = block.text,
            onValueChange = { value -> onChange { it.copy(text = value.take(HudLimits.MAX_TEXT)) } },
            singleLine = true,
            label = { Text("Text") },
            modifier = Modifier.fillMaxWidth(),
        )
        Text("Align", color = HubTextSecondary, fontSize = 11.sp)
        ChoiceRow(listOf("Left", "Center", "Right"), block.mode) { index -> onChange { it.copy(mode = index) } }
    }
    if (type in fontTypes) {
        Text("Font", color = HubTextSecondary, fontSize = 11.sp)
        FontSelector(block.fontRef, onSelect = { ref -> onChange { it.copy(fontRef = ref) } }, onImport = onPickFont)
        PropSlider(
            "Font size",
            block.fontSize,
            if (block.fontSize <= 0f) "auto" else block.fontSize.roundToInt().toString(),
            0f..200f,
        ) { v -> onChange { it.copy(fontSize = v) } }
    }
    if (type == BlockType.IMAGE || type == BlockType.STEERING) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(
                onClick = onPickImage,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = HubTextPrimary),
                modifier = Modifier.weight(1f),
            ) { Text(if (type == BlockType.STEERING) "Wheel image" else "Choose image", fontSize = 11.sp, maxLines = 1) }
            if (block.imageRef != null && block.imageRef != DEFAULT_STEERING_IMAGE) {
                TextButton(onClick = {
                    onChange { it.copy(imageRef = if (type == BlockType.STEERING) DEFAULT_STEERING_IMAGE else null) }
                }) { Text(if (type == BlockType.STEERING) "Reset" else "Clear", color = HubRed, fontSize = 12.sp) }
            }
        }
        Text("PNG, JPG or WebP up to 512 KB.", color = HubTextTertiary, fontSize = 10.sp)
    }
}

@Composable
private fun SourceFields(block: HudBlock, onChange: ((HudBlock) -> HudBlock) -> Unit, withMax: Boolean) {
    Text("Follows", color = HubTextSecondary, fontSize = 11.sp)
    DropdownField(
        options = DataSource.entries.map { it.label },
        selected = block.source.ordinal,
        onSelect = { index -> onChange { it.copy(source = DataSource.entries[index]) } },
    )
    if (withMax && (block.source == DataSource.RPM || block.source == DataSource.SPEED)) {
        val isRpm = block.source == DataSource.RPM
        PropSlider(
            if (isRpm) "Full scale (x1000 RPM)" else "Full scale (km/h)",
            block.maxValue,
            if (block.maxValue <= 0f) "auto" else block.maxValue.roundToInt().toString(),
            0f..(if (isRpm) 20f else 500f),
        ) { v -> onChange { it.copy(maxValue = v) } }
    }
}

@Composable
internal fun PropSlider(
    label: String,
    value: Float,
    valueText: String,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
) {
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = HubTextSecondary, fontSize = 11.sp)
            Text(valueText, color = HubGreen, fontSize = 11.sp)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range,
            modifier = Modifier.height(28.dp),
            colors = SliderDefaults.colors(
                thumbColor = HubGreen,
                activeTrackColor = HubGreen,
                inactiveTrackColor = HubSurfaceAlt,
            ),
        )
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = HubTextSecondary, fontSize = 11.sp, modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedTrackColor = HubGreen, checkedThumbColor = HubTextOnAccent),
        )
    }
}

@Composable
internal fun ChoiceRow(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .border(1.dp, HubBorder, RoundedCornerShape(8.dp)),
    ) {
        options.forEachIndexed { index, label ->
            Box(
                Modifier
                    .weight(1f)
                    .background(if (index == selected) HubGreen else HubSurfaceAlt)
                    .clickable { onSelect(index) }
                    .padding(vertical = 7.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    color = if (index == selected) HubTextOnAccent else HubTextPrimary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
internal fun DropdownField(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(
            onClick = { expanded = true },
            colors = ButtonDefaults.outlinedButtonColors(contentColor = HubTextPrimary),
            modifier = Modifier.fillMaxWidth(),
        ) { Text(options.getOrElse(selected) { "" }, fontSize = 12.sp, maxLines = 1) }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEachIndexed { index, label ->
                DropdownMenuItem(
                    text = { Text(label) },
                    onClick = {
                        onSelect(index)
                        expanded = false
                    },
                )
            }
        }
    }
}

@Composable
internal fun ColorField(label: String, color: Int, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { open = true },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = HubTextSecondary, fontSize = 11.sp, modifier = Modifier.weight(1f))
        Box(
            Modifier
                .size(26.dp)
                .clip(CircleShape)
                .background(Color(color))
                .border(1.dp, HubBorder, CircleShape),
        )
    }
    if (open) {
        ColorPickerDialog(initial = color, onDismiss = { open = false }, onPick = onPick)
    }
}

@Composable
private fun ColorPickerDialog(initial: Int, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    var color by remember { mutableStateOf(initial) }
    var hex by remember { mutableStateOf(colorToHex(initial)) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = HubSurface,
        title = { Text("Color", color = HubTextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                colorSwatches.chunked(6).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { swatch ->
                            Box(
                                Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(Color(swatch))
                                    .border(1.dp, HubBorder, CircleShape)
                                    .clickable {
                                        val alpha = android.graphics.Color.alpha(color).takeIf { it > 0 } ?: 255
                                        color = (swatch and 0x00FFFFFF) or (alpha shl 24)
                                        hex = colorToHex(color)
                                    },
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = hex,
                    onValueChange = { value ->
                        hex = value
                        parseHexColor(value)?.let { color = it }
                    },
                    singleLine = true,
                    label = { Text("#AARRGGBB") },
                    modifier = Modifier.fillMaxWidth(),
                )
                PropSlider(
                    label = "Alpha",
                    value = android.graphics.Color.alpha(color) / 255f,
                    valueText = "${(android.graphics.Color.alpha(color) / 2.55f).roundToInt()}%",
                    range = 0f..1f,
                ) { alpha ->
                    val a = (alpha * 255f).roundToInt().coerceIn(0, 255)
                    color = (color and 0x00FFFFFF) or (a shl 24)
                    hex = colorToHex(color)
                }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(28.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xFF2A2A2E))
                        .padding(3.dp)
                        .background(Color(color)),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onPick(color)
                onDismiss()
            }) { Text("OK", color = HubGreen) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = HubTextSecondary) }
        },
    )
}

@Composable
internal fun FontSelector(current: String, onSelect: (String) -> Unit, onImport: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val label = CustomHudAssets.builtinFonts.firstOrNull { it.ref == current }?.label ?: "Custom font"
    Box {
        OutlinedButton(
            onClick = { expanded = true },
            colors = ButtonDefaults.outlinedButtonColors(contentColor = HubTextPrimary),
            modifier = Modifier.fillMaxWidth(),
        ) { Text(label, fontSize = 12.sp, maxLines = 1) }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            CustomHudAssets.builtinFonts.forEach { font ->
                DropdownMenuItem(
                    text = { Text(font.label) },
                    onClick = {
                        onSelect(font.ref)
                        expanded = false
                    },
                )
            }
            DropdownMenuItem(
                text = { Text("Import font (.ttf / .otf)") },
                onClick = {
                    expanded = false
                    onImport()
                },
            )
        }
    }
}
