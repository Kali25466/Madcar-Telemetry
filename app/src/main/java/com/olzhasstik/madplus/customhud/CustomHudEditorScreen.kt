package com.olzhasstik.madplus.customhud

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.olzhasstik.madplus.account.FlagState
import com.olzhasstik.madplus.hub.telemetry.LapTracker
import com.olzhasstik.madplus.hub.theme.HubBackground
import com.olzhasstik.madplus.hub.theme.HubBorder
import com.olzhasstik.madplus.hub.theme.HubGreen
import com.olzhasstik.madplus.hub.theme.HubRed
import com.olzhasstik.madplus.hub.theme.HubSurface
import com.olzhasstik.madplus.hub.theme.HubSurfaceAlt
import com.olzhasstik.madplus.hub.theme.HubTextOnAccent
import com.olzhasstik.madplus.hub.theme.HubTextPrimary
import com.olzhasstik.madplus.hub.theme.HubTextSecondary
import com.olzhasstik.madplus.hub.theme.HubTextTertiary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

private const val CANVAS_ID = "__canvas__"

private enum class DragMode { NONE, MOVE, RESIZE }

/**
 * Landscape HUD editor: element bar on the left, a grid canvas in the middle that renders the
 * exact same view the overlay uses, and a property panel on the right.
 */
@Composable
fun CustomHudEditorScreen(
    onExit: () -> Unit,
    onUse: (HudLayout) -> Unit,
    onSaved: () -> Unit,
    onOpenCode: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var layout by remember {
        mutableStateOf(
            CustomHudStore.editingId?.let { CustomHudStore.load(context, it) }
                ?: CustomHudStore.loadActive(context)
                ?: CustomHudStore.list(context).firstOrNull()
                ?: HudLayout.blank(),
        )
    }
    var selectedId by remember { mutableStateOf<String?>(null) }
    var dirty by remember { mutableStateOf(false) }
    var simulate by remember { mutableStateOf(true) }
    var showLibrary by remember { mutableStateOf(false) }
    var showExitDialog by remember { mutableStateOf(false) }
    var savedLayouts by remember { mutableStateOf(emptyList<HudLayout>()) }
    var viewRef by remember { mutableStateOf<CustomHudView?>(null) }
    var pendingImageFor by remember { mutableStateOf<String?>(null) }
    var pendingFontFor by remember { mutableStateOf<String?>(null) }
    val undoStack = remember { mutableStateListOf<HudLayout>() }
    val frame = remember { CustomHudView.Frame() }

    fun toast(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
    }

    fun pushUndo() {
        undoStack.add(layout)
        if (undoStack.size > 40) undoStack.removeAt(0)
    }

    fun mutate(transform: (HudLayout) -> HudLayout) {
        layout = transform(layout)
        dirty = true
    }

    fun mutateBlock(id: String, transform: (HudBlock) -> HudBlock) {
        mutate { current ->
            current.copy(blocks = current.blocks.map { if (it.id == id) transform(it) else it })
        }
    }

    fun save(): Boolean {
        val ok = CustomHudStore.save(context, layout)
        if (ok) {
            dirty = false
            onSaved()
        } else {
            toast("Could not save this HUD")
        }
        return ok
    }

    fun addBlock(type: BlockType) {
        if (layout.blocks.size >= HudLimits.MAX_BLOCKS) {
            toast("A HUD can have at most ${HudLimits.MAX_BLOCKS} elements")
            return
        }
        pushUndo()
        val count = layout.blocks.size
        val w = min(type.defaultW, layout.canvasW)
        val h = min(type.defaultH, layout.canvasH)
        val x = ((layout.canvasW - w) / 2f + (count % 6) * 14f).coerceIn(0f, layout.canvasW - w)
        val y = ((layout.canvasH - h) / 2f + (count % 6) * 14f).coerceIn(0f, layout.canvasH - h)
        val block = HudBlock.create(type, x, y).copy(w = w, h = h)
        mutate { it.copy(blocks = it.blocks + block) }
        selectedId = block.id
    }

    /** Copies a shift light to the right, each one lighting a bit later than the last. */
    fun repeatLight(source: HudBlock, count: Int) {
        val room = HudLimits.MAX_BLOCKS - layout.blocks.size
        val n = min(count, room)
        if (n <= 0) {
            toast("A HUD can have at most ${HudLimits.MAX_BLOCKS} elements")
            return
        }
        pushUndo()
        val end = 0.98f
        val start = source.threshold.coerceAtMost(end - 0.02f)
        val step = source.w * 1.25f
        var x = source.x
        var y = source.y
        val copies = (1..n).map { i ->
            x += step
            if (x + source.w > layout.canvasW) {
                x = source.x
                y = (y + source.h * 1.25f).coerceAtMost(layout.canvasH - source.h)
            }
            source.copy(
                id = newId(),
                x = x,
                y = y,
                threshold = start + (end - start) * i / n,
            ).fitted(layout.canvasW, layout.canvasH)
        }
        mutate { it.copy(blocks = it.blocks + copies) }
    }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        val target = pendingImageFor
        pendingImageFor = null
        if (uri != null && target != null) {
            scope.launch {
                val result = withContext(Dispatchers.IO) { CustomHudAssets.importImage(context, uri) }
                val ref = result.getOrNull()
                if (ref == null) {
                    toast(result.exceptionOrNull()?.message ?: "Image import failed")
                } else {
                    val used = layout.assetRefs()
                    if (ref !in used && used.size >= HudLimits.MAX_ASSETS) {
                        toast("A HUD can use at most ${HudLimits.MAX_ASSETS} custom files")
                    } else {
                        pushUndo()
                        if (target == CANVAS_ID) mutate { it.copy(bgImageRef = ref) }
                        else mutateBlock(target) { it.copy(imageRef = ref) }
                    }
                }
            }
        }
    }

    val fontPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        val target = pendingFontFor
        pendingFontFor = null
        if (uri != null && target != null) {
            scope.launch {
                val result = withContext(Dispatchers.IO) { CustomHudAssets.importFont(context, uri) }
                val ref = result.getOrNull()
                if (ref == null) {
                    toast(result.exceptionOrNull()?.message ?: "Font import failed")
                } else {
                    val used = layout.assetRefs()
                    if (ref !in used && used.size >= HudLimits.MAX_ASSETS) {
                        toast("A HUD can use at most ${HudLimits.MAX_ASSETS} custom files")
                    } else {
                        pushUndo()
                        mutateBlock(target) { it.copy(fontRef = ref) }
                    }
                }
            }
        }
    }

    BackHandler {
        if (dirty) showExitDialog = true else onExit()
    }

    LaunchedEffect(simulate) {
        val start = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val t = if (simulate) (now - start) / 1_000_000_000f else 4.2f
            fillPreviewFrame(frame, t)
            viewRef?.update(frame)
        }
    }

    LaunchedEffect(showLibrary) {
        if (showLibrary) savedLayouts = withContext(Dispatchers.IO) { CustomHudStore.list(context) }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(HubBackground),
    ) {
        // Top bar
        Row(
            Modifier
                .fillMaxWidth()
                .height(48.dp)
                .background(HubSurface)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { if (dirty) showExitDialog = true else onExit() }) {
                Icon(Icons.Filled.ArrowBack, contentDescription = "Back", tint = HubTextPrimary)
            }
            BasicTextField(
                value = layout.name,
                onValueChange = { value -> mutate { it.copy(name = value.take(HudLimits.MAX_NAME)) } },
                singleLine = true,
                textStyle = TextStyle(
                    color = HubTextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                cursorBrush = SolidColor(HubGreen),
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 8.dp),
            )
            Text(layout.category.label, color = HubTextTertiary, fontSize = 11.sp)
            IconButton(
                onClick = {
                    if (undoStack.isNotEmpty()) {
                        layout = undoStack.removeAt(undoStack.size - 1)
                        dirty = true
                        if (layout.blocks.none { it.id == selectedId }) selectedId = null
                    }
                },
                enabled = undoStack.isNotEmpty(),
            ) {
                Icon(
                    Icons.Filled.Undo,
                    contentDescription = "Undo",
                    tint = if (undoStack.isNotEmpty()) HubTextPrimary else HubTextTertiary,
                )
            }
            IconButton(onClick = { simulate = !simulate }) {
                Icon(
                    if (simulate) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = "Toggle live preview",
                    tint = HubGreen,
                )
            }
            IconButton(onClick = {
                if (save()) {
                    CustomHudStore.editingId = layout.id
                    onOpenCode()
                }
            }) {
                Icon(Icons.Filled.Code, contentDescription = "Block code", tint = HubGreen)
            }
            IconButton(onClick = { showLibrary = true }) {
                Icon(Icons.Filled.FolderOpen, contentDescription = "My HUDs", tint = HubTextPrimary)
            }
            IconButton(onClick = { if (save()) toast("Saved") }) {
                Icon(Icons.Filled.Save, contentDescription = "Save", tint = if (dirty) HubGreen else HubTextPrimary)
            }
            Button(
                onClick = {
                    if (save()) {
                        CustomHudStore.setActive(context, layout)
                        onUse(layout)
                        toast("Using this ${layout.category.label} layout")
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = HubGreen, contentColor = HubTextOnAccent),
                modifier = Modifier.padding(horizontal = 4.dp),
            ) {
                Text("Use", fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
        }

        Row(
            Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            // Element bar
            Column(
                Modifier
                    .width(128.dp)
                    .fillMaxHeight()
                    .background(HubSurface)
                    .verticalScroll(rememberScrollState())
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text("ELEMENTS", color = HubTextTertiary, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                BlockType.entries.forEach { type ->
                    SidebarButton(type.label) { addBlock(type) }
                }
                Spacer(Modifier.height(4.dp))
                HorizontalDivider(color = HubBorder)
                Spacer(Modifier.height(4.dp))
                SidebarButton("Canvas") { selectedId = null }
            }

            // Canvas
            BoxWithConstraints(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(8.dp),
                contentAlignment = Alignment.Center,
            ) {
                val s = min(maxWidth.value / layout.canvasW, maxHeight.value / layout.canvasH)
                val density = LocalDensity.current.density
                val unitPx = rememberUpdatedState(s * density)

                Box(Modifier.size((layout.canvasW * s).dp, (layout.canvasH * s).dp)) {
                    Canvas(Modifier.fillMaxSize()) {
                        val u = size.width / layout.canvasW
                        drawRect(Color(0xFF1B1C1F))
                        var gx = 0f
                        while (gx <= layout.canvasW) {
                            val major = gx % 100f == 0f
                            drawLine(
                                if (major) Color(0xFF3A3D44) else Color(0xFF26282D),
                                Offset(gx * u, 0f),
                                Offset(gx * u, size.height),
                                strokeWidth = if (major) 1.5f else 1f,
                            )
                            gx += 20f
                        }
                        var gy = 0f
                        while (gy <= layout.canvasH) {
                            val major = gy % 100f == 0f
                            drawLine(
                                if (major) Color(0xFF3A3D44) else Color(0xFF26282D),
                                Offset(0f, gy * u),
                                Offset(size.width, gy * u),
                                strokeWidth = if (major) 1.5f else 1f,
                            )
                            gy += 20f
                        }
                        drawRect(Color(0xFF4A4E57), style = Stroke(width = 2f))
                    }

                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx -> CustomHudView(ctx, layout).also { viewRef = it } },
                        update = { view ->
                            view.setLayout(layout)
                            view.update(frame)
                        },
                    )

                    Canvas(
                        Modifier
                            .fillMaxSize()
                            .pointerInput(Unit) {
                                detectTapGestures { offset ->
                                    val ux = offset.x / unitPx.value
                                    val uy = offset.y / unitPx.value
                                    selectedId = hitBlock(layout, ux, uy)?.id
                                }
                            }
                            .pointerInput(Unit) {
                                var mode = DragMode.NONE
                                detectDragGestures(
                                    onDragStart = { offset ->
                                        val ux = offset.x / unitPx.value
                                        val uy = offset.y / unitPx.value
                                        val handle = 24.dp.toPx() / unitPx.value
                                        val selected = layout.blocks.firstOrNull { it.id == selectedId }
                                        val onHandle = selected != null && run {
                                            val (lx, ly) = toLocal(selected, ux, uy)
                                            abs(lx - selected.w / 2f) <= handle && abs(ly - selected.h / 2f) <= handle
                                        }
                                        if (onHandle) {
                                            mode = DragMode.RESIZE
                                            pushUndo()
                                        } else {
                                            val hit = hitBlock(layout, ux, uy)
                                            if (hit != null) {
                                                selectedId = hit.id
                                                mode = DragMode.MOVE
                                                pushUndo()
                                            } else {
                                                mode = DragMode.NONE
                                            }
                                        }
                                    },
                                    onDragEnd = { mode = DragMode.NONE },
                                    onDragCancel = { mode = DragMode.NONE },
                                    onDrag = { change, amount ->
                                        change.consume()
                                        val id = selectedId
                                        if (id != null && mode != DragMode.NONE) {
                                            val dx = amount.x / unitPx.value
                                            val dy = amount.y / unitPx.value
                                            val canvasW = layout.canvasW
                                            val canvasH = layout.canvasH
                                            if (mode == DragMode.MOVE) {
                                                mutateBlock(id) {
                                                    it.copy(x = it.x + dx, y = it.y + dy).fitted(canvasW, canvasH)
                                                }
                                            } else {
                                                mutateBlock(id) { b ->
                                                    // Drag in the block's own (rotated) space.
                                                    val rad = Math.toRadians(-b.rotation.toDouble())
                                                    val ldx = (dx * cos(rad) - dy * sin(rad)).toFloat()
                                                    val ldy = (dx * sin(rad) + dy * cos(rad)).toFloat()
                                                    if (b.rotation == 0f) {
                                                        b.copy(
                                                            w = clampTo(b.w + ldx, HudLimits.MIN_BLOCK, canvasW - b.x),
                                                            h = clampTo(b.h + ldy, HudLimits.MIN_BLOCK, canvasH - b.y),
                                                        )
                                                    } else {
                                                        val nw = clampTo(b.w + 2f * ldx, HudLimits.MIN_BLOCK, canvasW)
                                                        val nh = clampTo(b.h + 2f * ldy, HudLimits.MIN_BLOCK, canvasH)
                                                        val cx = b.x + b.w / 2f
                                                        val cy = b.y + b.h / 2f
                                                        b.copy(w = nw, h = nh, x = cx - nw / 2f, y = cy - nh / 2f)
                                                            .fitted(canvasW, canvasH)
                                                    }
                                                }
                                            }
                                        }
                                    },
                                )
                            },
                    ) {
                        val u = size.width / layout.canvasW
                        val selected = layout.blocks.firstOrNull { it.id == selectedId }
                        if (selected != null) {
                            val cx = (selected.x + selected.w / 2f) * u
                            val cy = (selected.y + selected.h / 2f) * u
                            withTransform({ rotate(selected.rotation, pivot = Offset(cx, cy)) }) {
                                drawRect(
                                    HubGreen,
                                    topLeft = Offset(selected.x * u, selected.y * u),
                                    size = Size(selected.w * u, selected.h * u),
                                    style = Stroke(width = 2.dp.toPx()),
                                )
                                val handle = 14.dp.toPx()
                                drawRect(
                                    HubGreen,
                                    topLeft = Offset(
                                        (selected.x + selected.w) * u - handle / 2f,
                                        (selected.y + selected.h) * u - handle / 2f,
                                    ),
                                    size = Size(handle, handle),
                                )
                            }
                        }
                    }
                }
            }

            // Properties
            Column(
                Modifier
                    .width(232.dp)
                    .fillMaxHeight()
                    .background(HubSurface)
                    .verticalScroll(rememberScrollState())
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val block = layout.blocks.firstOrNull { it.id == selectedId }
                if (block == null) {
                    CanvasProperties(
                        layout = layout,
                        onCategory = { category -> mutate { it.copy(category = category) } },
                        onDescription = { text -> mutate { it.copy(description = text) } },
                        onSize = { w, h ->
                            mutate { current ->
                                current.copy(
                                    canvasW = w,
                                    canvasH = h,
                                    blocks = current.blocks.map { b ->
                                        val bw = min(b.w, w)
                                        val bh = min(b.h, h)
                                        b.copy(w = bw, h = bh).fitted(w, h)
                                    },
                                )
                            }
                        },
                        onBgColor = { color -> mutate { it.copy(bgColor = color) } },
                        onBgOpacity = { value -> mutate { it.copy(bgOpacity = value) } },
                        onPickImage = {
                            pendingImageFor = CANVAS_ID
                            imagePicker.launch("image/*")
                        },
                        onClearImage = { mutate { it.copy(bgImageRef = null) } },
                    )
                } else {
                    BlockProperties(
                        block = block,
                        canvasW = layout.canvasW,
                        canvasH = layout.canvasH,
                        onChange = { transform -> mutateBlock(block.id, transform) },
                        onDuplicate = {
                            if (layout.blocks.size < HudLimits.MAX_BLOCKS) {
                                pushUndo()
                                val copy = block.copy(id = newId(), x = block.x + 16f, y = block.y + 16f)
                                    .fitted(layout.canvasW, layout.canvasH)
                                mutate { it.copy(blocks = it.blocks + copy) }
                                selectedId = copy.id
                            }
                        },
                        onDelete = {
                            pushUndo()
                            mutate { current -> current.copy(blocks = current.blocks.filter { it.id != block.id }) }
                            selectedId = null
                        },
                        onFront = {
                            pushUndo()
                            mutate { current ->
                                current.copy(blocks = current.blocks.filter { it.id != block.id } + block)
                            }
                        },
                        onBack = {
                            pushUndo()
                            mutate { current ->
                                current.copy(blocks = listOf(block) + current.blocks.filter { it.id != block.id })
                            }
                        },
                        onPickImage = {
                            pendingImageFor = block.id
                            imagePicker.launch("image/*")
                        },
                        onPickFont = {
                            pendingFontFor = block.id
                            fontPicker.launch("*/*")
                        },
                        onRepeat = { count -> repeatLight(block, count) },
                    )
                }
            }
        }
    }

    if (showExitDialog) {
        AlertDialog(
            onDismissRequest = { showExitDialog = false },
            containerColor = HubSurface,
            title = { Text("Unsaved changes", color = HubTextPrimary) },
            text = { Text("Save this HUD before leaving?", color = HubTextSecondary) },
            confirmButton = {
                TextButton(onClick = {
                    showExitDialog = false
                    if (save()) onExit()
                }) { Text("Save", color = HubGreen) }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        showExitDialog = false
                        onExit()
                    }) { Text("Discard", color = HubRed) }
                    TextButton(onClick = { showExitDialog = false }) { Text("Cancel", color = HubTextSecondary) }
                }
            },
        )
    }

    if (showLibrary) {
        AlertDialog(
            onDismissRequest = { showLibrary = false },
            containerColor = HubSurface,
            title = { Text("My HUDs", color = HubTextPrimary) },
            text = {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (savedLayouts.isEmpty()) {
                        Text("No saved HUDs yet.", color = HubTextSecondary, fontSize = 13.sp)
                    }
                    savedLayouts.forEach { saved ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(HubSurfaceAlt)
                                .clickable {
                                    if (dirty) save()
                                    layout = saved
                                    selectedId = null
                                    undoStack.clear()
                                    dirty = false
                                    showLibrary = false
                                }
                                .padding(start = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(saved.name, color = HubTextPrimary, fontSize = 14.sp, maxLines = 1)
                                Text(saved.category.label, color = HubTextTertiary, fontSize = 11.sp)
                            }
                            IconButton(onClick = {
                                CustomHudStore.delete(context, saved.id)
                                savedLayouts = CustomHudStore.list(context)
                                onSaved()
                            }) {
                                Icon(Icons.Filled.Delete, contentDescription = "Delete", tint = HubRed)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (dirty) save()
                    layout = HudLayout.blank(category = layout.category)
                    selectedId = null
                    undoStack.clear()
                    dirty = true
                    showLibrary = false
                }) { Text("New blank", color = HubGreen) }
            },
            dismissButton = {
                TextButton(onClick = { showLibrary = false }) { Text("Close", color = HubTextSecondary) }
            },
        )
    }
}

/** Point in a block's own space (origin at its centre, rotation undone). */
private fun toLocal(b: HudBlock, px: Float, py: Float): Pair<Float, Float> {
    val rad = Math.toRadians(-b.rotation.toDouble())
    val dx = px - (b.x + b.w / 2f)
    val dy = py - (b.y + b.h / 2f)
    return Pair(
        (dx * cos(rad) - dy * sin(rad)).toFloat(),
        (dx * sin(rad) + dy * cos(rad)).toFloat(),
    )
}

private fun hitBlock(layout: HudLayout, px: Float, py: Float): HudBlock? =
    layout.blocks.lastOrNull {
        val (lx, ly) = toLocal(it, px, py)
        abs(lx) <= it.w / 2f + 3f && abs(ly) <= it.h / 2f + 3f
    }

private fun fillPreviewFrame(frame: CustomHudView.Frame, t: Float) {
    val phase = (t / 3f).toInt() % 6
    val within = (t % 3f) / 3f
    frame.redline = 8000
    frame.gear = phase + 1
    frame.rpm = (8000f * (0.35f + 0.65f * within)).toInt()
    frame.speed = 50f + 38f * phase + 30f * within
    frame.throttle = if (within < 0.85f) 1f else 0.15f
    frame.brake = if (t % 12f > 10.5f) 0.8f else 0f
    frame.steeringDeg = 70f * sin(t * 0.9f)
    frame.lapCurrent = 12f + (t % 80f)
    frame.lapLast = 92.345f
    frame.lapBest = 91.802f
    frame.delta = 0.8f * sin(t * 0.5f)
    frame.lapFresh = true
    frame.flag = FlagState.DEPLOYED
    frame.sectors = listOf(
        LapTracker.Sector(1f, 26.383f, LapTracker.SectorColor.PURPLE),
        LapTracker.Sector((0.3f + within * 0.7f).coerceAtMost(1f), 16.003f, LapTracker.SectorColor.GREEN),
        LapTracker.Sector(),
    )
}

@Composable
private fun SidebarButton(label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(HubSurfaceAlt)
            .border(1.dp, HubBorder, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp),
    ) {
        Text(label, color = HubTextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}
