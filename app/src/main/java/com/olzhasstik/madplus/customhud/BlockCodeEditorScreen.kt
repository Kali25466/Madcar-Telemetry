package com.olzhasstik.madplus.customhud

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.olzhasstik.madplus.customhud.script.BlockSpec
import com.olzhasstik.madplus.customhud.script.Cat
import com.olzhasstik.madplus.customhud.script.FieldDef
import com.olzhasstik.madplus.customhud.script.FieldKind
import com.olzhasstik.madplus.customhud.script.HudProgram
import com.olzhasstik.madplus.customhud.script.InputDef
import com.olzhasstik.madplus.customhud.script.ProgLimits
import com.olzhasstik.madplus.customhud.script.ProgNode
import com.olzhasstik.madplus.customhud.script.Shape
import com.olzhasstik.madplus.customhud.script.Specs
import com.olzhasstik.madplus.hub.theme.HubBackground
import com.olzhasstik.madplus.hub.theme.HubBorder
import com.olzhasstik.madplus.hub.theme.HubGreen
import com.olzhasstik.madplus.hub.theme.HubSurface
import com.olzhasstik.madplus.hub.theme.HubTextPrimary
import com.olzhasstik.madplus.hub.theme.HubTextSecondary
import com.olzhasstik.madplus.hub.theme.HubTextTertiary
import org.json.JSONArray

private sealed class Target {
    class Body(val list: SnapshotStateList<ProgNode>) : Target()
    class Input(val node: ProgNode, val key: String) : Target()
}

private class Ctx(
    val layout: HudLayout,
    val target: Target?,
    val select: (Target?) -> Unit,
    val variables: List<String>,
    val askText: (title: String, initial: String, color: Boolean, onOk: (String) -> Unit) -> Unit,
    val drag: DragCtl,
) {
    fun blockName(id: String): String {
        val i = layout.blocks.indexOfFirst { it.id == id }
        return if (i < 0) "(pick a block)" else "${layout.blocks[i].type.label} ${i + 1}"
    }
}

private const val MAX_SCRIPTS = 12

/** What is being dragged: a brick from the palette (node == null) or one already placed. */
private class DragItem(val spec: BlockSpec, val node: ProgNode?, val take: () -> Unit = {})

private class DropZone(val rect: Rect, val owner: Any?, val accepts: (DragItem) -> Boolean, val drop: (ProgNode) -> Unit)

private const val WORKSPACE_KEY = "workspace"
private const val PALETTE_KEY = "palette"

/** Drag and drop state shared by the palette, the workspace and the floating copy under the finger. */
private class DragCtl {
    var item by mutableStateOf<DragItem?>(null)
    var pos by mutableStateOf(Offset.Zero)
    val zones = HashMap<Any, DropZone>()
    var firstBlock: String? = null
    var limitOk: () -> Boolean = { true }
    var toast: (String) -> Unit = {}

    fun start(i: DragItem?, at: Offset) { if (i != null) { item = i; pos = at } }
    fun cancel() { item = null }

    fun drop() {
        val it = item ?: return
        item = null
        val zone = zones.entries
            .filter { (k, z) -> z.accepts(it) && z.rect.inflate(20f).contains(pos) &&
                (it.node == null || z.owner == null || !holds(it.node, z.owner)) && k != WORKSPACE_KEY ||
                (k == WORKSPACE_KEY && z.accepts(it) && z.rect.contains(pos)) }
            .minByOrNull { (_, z) -> z.rect.width * z.rect.height }?.value ?: return
        if (it.node == null && !limitOk()) { toast("Too many blocks"); return }
        it.take()
        zone.drop(it.node ?: ProgNode.create(it.spec, firstBlock))
    }
}

private fun holds(n: ProgNode, owner: Any): Boolean {
    if (n === owner) return true
    if (n.bodies.values.any { l -> l === owner || l.any { c -> holds(c, owner) } }) return true
    return n.inputs.values.any { c -> c != null && holds(c, owner) }
}

private fun Modifier.dragSource(drag: DragCtl, make: () -> DragItem?): Modifier = composed {
    var coords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val maker by rememberUpdatedState(make)
    this.onGloballyPositioned { coords = it }.pointerInput(Unit) {
        detectDragGesturesAfterLongPress(
            onDragStart = { off -> drag.start(maker(), coords?.localToRoot(off) ?: off) },
            onDrag = { change, amount -> change.consume(); drag.pos += amount },
            onDragEnd = { drag.drop() },
            onDragCancel = { drag.cancel() },
        )
    }
}

private fun Modifier.dropZone(
    drag: DragCtl,
    key: Any,
    owner: Any?,
    accepts: (DragItem) -> Boolean,
    drop: (ProgNode) -> Unit,
): Modifier = composed {
    DisposableEffect(key) { onDispose { drag.zones.remove(key) } }
    val acceptsNow by rememberUpdatedState(accepts)
    val dropNow by rememberUpdatedState(drop)
    this.onGloballyPositioned { c ->
        drag.zones[key] = DropZone(c.boundsInRoot(), owner, { acceptsNow(it) }, { dropNow(it) })
    }
}

private fun countNodes(n: ProgNode): Int =
    1 + n.inputs.values.sumOf { it?.let(::countNodes) ?: 0 } +
        n.bodies.values.sumOf { l -> l.sumOf(::countNodes) }

private fun collectVars(n: ProgNode, out: MutableSet<String>) {
    if (n.spec?.fields?.any { it.kind == FieldKind.VAR } == true) n.fields["var"]?.let { out += it }
    n.inputs.values.forEach { c -> if (c != null) collectVars(c, out) }
    n.bodies.values.forEach { l -> l.forEach { collectVars(it, out) } }
}

/** A coloured bar down the left edge, the arm of a C-shaped block. */
private fun Modifier.stripe(color: Color, width: androidx.compose.ui.unit.Dp): Modifier = drawBehind {
    drawRect(color, size = androidx.compose.ui.geometry.Size(width.toPx(), size.height))
}

private fun brickColor(cat: Cat) = Color(cat.color or 0xFF000000L)

/** Full-screen block editor. The blocks are saved with the HUD and run as Lua behind the scenes. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BlockCodeEditorScreen(
    onExit: () -> Unit,
    onSaved: () -> Unit,
) {
    val context = LocalContext.current
    val id = CustomHudStore.editingId
    val base = remember { id?.let { CustomHudStore.load(context, it) } }
    if (base == null) {
        Box(Modifier.fillMaxSize().background(HubBackground), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Open a HUD in the HUD editor first.", color = HubTextSecondary)
                TextButton(onClick = onExit) { Text("Back", color = HubGreen) }
            }
        }
        return
    }

    val scripts = remember {
        mutableStateListOf<ProgNode>().also { list -> base.program.scripts.forEach { list += it.copyDeep() } }
    }
    var target by remember { mutableStateOf<Target?>(null) }
    var dirty by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf<TextDialog?>(null) }
    var viewRef by remember { mutableStateOf<CustomHudView?>(null) }
    var scriptError by remember { mutableStateOf<String?>(null) }
    val frame = remember { CustomHudView.Frame() }

    fun toast(m: String) = Toast.makeText(context, m, Toast.LENGTH_SHORT).show()

    val programJson = scripts.joinToString("|") { it.toJson().toString() }
    val previewLayout = remember(programJson) {
        base.copy(program = HudProgram.fromJson(JSONArray().also { a -> scripts.forEach { a.put(it.toJson()) } }))
    }
    LaunchedEffect(programJson) { dirty = programJson != base.program.toJson().let { p ->
        (0 until p.length()).joinToString("|") { p.getJSONObject(it).toString() }
    } }

    val variables = remember(programJson) {
        val set = LinkedHashSet<String>()
        scripts.forEach { collectVars(it, set) }
        set.toList()
    }
    val drag = remember { DragCtl() }
    drag.firstBlock = base.blocks.firstOrNull()?.id
    drag.limitOk = { scripts.sumOf(::countNodes) < ProgLimits.MAX_NODES }
    drag.toast = ::toast
    val wsScroll = rememberScrollState()
    val density = LocalDensity.current
    var overlayOrigin by remember { mutableStateOf(Offset.Zero) }
    val ctx = Ctx(base, target, { target = it }, variables, { title, initial, color, onOk ->
        dialog = TextDialog(title, initial, color, onOk)
    }, drag)

    // Scroll the workspace while a brick is held near its top or bottom edge
    val dragging = drag.item != null
    LaunchedEffect(dragging) {
        if (!dragging) return@LaunchedEffect
        val edge = with(density) { 56.dp.toPx() }
        while (true) {
            withFrameNanos { it }
            val ws = drag.zones[WORKSPACE_KEY]?.rect ?: continue
            if (drag.pos.x < ws.left || drag.pos.x > ws.right) continue
            when {
                drag.pos.y < ws.top + edge -> wsScroll.scrollBy(-14f)
                drag.pos.y > ws.bottom - edge -> wsScroll.scrollBy(14f)
            }
        }
    }

    fun save(): Boolean {
        val latest = CustomHudStore.load(context, base.id) ?: base
        val ok = CustomHudStore.save(context, latest.copy(program = HudProgram.fromJson(
            JSONArray().also { a -> scripts.forEach { a.put(it.toJson()) } })))
        if (ok) { dirty = false; onSaved() } else toast("Could not save")
        return ok
    }

    fun place(spec: BlockSpec) {
        val total = scripts.sumOf(::countNodes)
        if (total >= ProgLimits.MAX_NODES) { toast("Too many blocks"); return }
        val firstBlock = base.blocks.firstOrNull()?.id
        if (spec.shape == Shape.HAT) {
            if (scripts.size >= MAX_SCRIPTS) { toast("Too many scripts"); return }
            scripts += ProgNode.create(spec, firstBlock)
            return
        }
        when (val t = target) {
            is Target.Body -> {
                if (spec.shape != Shape.STACK) { toast("This block goes into a slot, not a stack"); return }
                t.list += ProgNode.create(spec, firstBlock)
            }
            is Target.Input -> {
                val slot = t.node.spec?.inputs?.firstOrNull { it.key == t.key }?.type ?: return
                if (!Specs.fits(slot, spec.shape)) { toast("That block does not fit this slot"); return }
                t.node.inputs[t.key] = ProgNode.create(spec, firstBlock)
                target = null
            }
            null -> toast("Tap a + or an empty slot first, then pick a block")
        }
    }

    LaunchedEffect(viewRef) {
        val v = viewRef ?: return@LaunchedEffect
        val start = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            fillDemoFrame(frame, (now - start) / 1_000_000_000f)
            v.update(frame)
            scriptError = v.scriptError
        }
    }

    Box(Modifier.fillMaxSize().onGloballyPositioned { overlayOrigin = it.positionInRoot() }) {
    Column(Modifier.fillMaxSize().background(HubBackground)) {
        Row(
            Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { save(); onExit() }) {
                Icon(Icons.Filled.ArrowBack, contentDescription = "Back", tint = HubTextPrimary)
            }
            Column(Modifier.weight(1f).padding(horizontal = 6.dp)) {
                Text("Block code", color = HubTextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                Text(base.name, color = HubTextTertiary, fontSize = 11.sp, maxLines = 1)
            }
            IconButton(onClick = { if (save()) toast("Saved") }) {
                Icon(Icons.Filled.Save, contentDescription = "Save", tint = if (dirty) HubGreen else HubTextPrimary)
            }
        }
        HorizontalDivider(color = HubBorder)
        Row(Modifier.fillMaxSize()) {
            // Palette
            Column(
                Modifier.width(190.dp).fillMaxHeight()
                    .dropZone(drag, PALETTE_KEY, null, { it.node != null }) { }
                    .background(HubSurface)
                    .verticalScroll(rememberScrollState()).padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                for (cat in Cat.entries) {
                    Text(cat.label, color = brickColor(cat), fontSize = 11.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 6.dp))
                    for (spec in Specs.all.filter { it.cat == cat }) PaletteBrick(spec, ctx.target, drag) { place(spec) }
                }
            }
            // Workspace
            Column(
                Modifier.weight(1f).fillMaxHeight()
                    .dropZone(drag, WORKSPACE_KEY, null, { it.spec.shape == Shape.HAT }) { hat ->
                        if (scripts.size >= MAX_SCRIPTS) toast("Too many scripts") else scripts += hat
                    }
                    .verticalScroll(wsScroll)
                    .horizontalScroll(rememberScrollState()).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (scripts.isEmpty()) {
                    Text(
                        "Start with an Events block from the left. Then tap a + below it and pick blocks " +
                            "to stack, or hold a block and drag it onto a + or an empty slot. Hold a placed block to " +
                            "move it, drop it on the left list to delete it. Tap an empty slot twice to type a value.",
                        color = HubTextSecondary, fontSize = 12.sp, modifier = Modifier.width(300.dp),
                    )
                    TextButton(onClick = {
                        val first = base.blocks.firstOrNull()?.id
                        if (first == null) toast("Add an element in the HUD editor first")
                        else scripts += exampleScript(first)
                    }) { Text("Insert an example", color = HubGreen) }
                }
                scripts.forEachIndexed { index, script ->
                    ScriptView(script, ctx, onDelete = { scripts.removeAt(index) })
                }
            }
            // Preview
            Column(
                Modifier.width(210.dp).fillMaxHeight().background(HubSurface).padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Live preview", color = HubTextSecondary, fontSize = 11.sp)
                Box(
                    Modifier.fillMaxWidth().aspectRatio(base.canvasW / base.canvasH)
                        .clip(RoundedCornerShape(8.dp)).background(Color(0xFF14161A))
                        .border(1.dp, HubBorder, RoundedCornerShape(8.dp)),
                ) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctxA -> CustomHudView(ctxA, previewLayout).also { viewRef = it } },
                        update = { view -> view.setLayout(previewLayout) },
                    )
                }
                scriptError?.let {
                    Text("Stopped: $it", color = Color(0xFFFF6B6B), fontSize = 11.sp)
                } ?: Text("Demo telemetry drives the preview.", color = HubTextTertiary, fontSize = 11.sp)
            }
        }
    }
    drag.item?.let { item ->
        val color = brickColor(item.spec.cat)
        val text = item.spec.label.replace(Regex("\\{(\\w+)\\}")) { m ->
            item.spec.fields.firstOrNull { it.key == m.groupValues[1] }?.default ?: "▢"
        }
        Box(
            Modifier.offset { IntOffset((drag.pos.x - overlayOrigin.x).roundToInt() - 20, (drag.pos.y - overlayOrigin.y).roundToInt() - 40) }
                .clip(RoundedCornerShape(8.dp)).background(color.copy(alpha = 0.92f))
                .border(1.5.dp, Color.White, RoundedCornerShape(8.dp))
                .padding(horizontal = 10.dp, vertical = 7.dp),
        ) { Text(text, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
    }
    }

    dialog?.let { d ->
        var text by remember(d) { mutableStateOf(d.initial) }
        AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text(d.title) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(value = text, onValueChange = { text = it.take(ProgLimits.MAX_VALUE) },
                        singleLine = true)
                    if (d.color) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            for (hex in listOf("#00FF85", "#FFE400", "#FF1F1F", "#FFFFFF", "#3E8BE0", "#D96BFF", "#FF8A1E", "#111111")) {
                                Box(
                                    Modifier.size(30.dp).clip(RoundedCornerShape(15.dp))
                                        .background(Color(parseHexColor(hex) ?: 0))
                                        .border(1.dp, HubBorder, RoundedCornerShape(15.dp))
                                        .clickable { text = hex },
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { d.onOk(text); dialog = null }) { Text("OK") } },
            dismissButton = { TextButton(onClick = { dialog = null }) { Text("Cancel") } },
        )
    }
}

private class TextDialog(val title: String, val initial: String, val color: Boolean, val onOk: (String) -> Unit)

private fun exampleScript(blockId: String): ProgNode {
    val hat = ProgNode.create(Specs.of("every_frame")!!)
    val cond = ProgNode.create(Specs.of("compare")!!).also {
        it.fields["op"] = ">"
        it.inputs["a"] = ProgNode.create(Specs.of("telemetry")!!).also { t -> t.fields["src"] = "rpm_frac" }
        it.literals["b"] = "0.9"
    }
    val branch = ProgNode.create(Specs.of("if_else")!!, blockId)
    branch.inputs["cond"] = cond
    fun color(hex: String) = ProgNode.create(Specs.of("set_color")!!, blockId).also { it.literals["value"] = hex }
    branch.bodies["then"]!! += color("#FF1F1F")
    branch.bodies["else"]!! += color("#00FF85")
    hat.bodies["body"]!! += branch
    return hat
}

// ---- palette ---------------------------------------------------------------------------------

@Composable
private fun PaletteBrick(spec: BlockSpec, target: Target?, drag: DragCtl, onClick: () -> Unit) {
    val usable = when (target) {
        null -> spec.shape == Shape.HAT
        is Target.Body -> spec.shape == Shape.STACK || spec.shape == Shape.HAT
        is Target.Input -> {
            val slot = target.node.spec?.inputs?.firstOrNull { it.key == target.key }?.type
            spec.shape == Shape.HAT || (slot != null && Specs.fits(slot, spec.shape))
        }
    }
    val text = spec.label.replace(Regex("\\{(\\w+)\\}")) { m ->
        val k = m.groupValues[1]
        spec.fields.firstOrNull { it.key == k }?.default ?: "▢"
    }
    val round = spec.shape != Shape.STACK && spec.shape != Shape.HAT
    Box(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(if (round) 14.dp else 6.dp))
            .background(brickColor(spec.cat).copy(alpha = if (usable) 1f else 0.35f))
            .clickable(onClick = onClick)
            .dragSource(drag) { DragItem(spec, null) }
            .padding(horizontal = 9.dp, vertical = 6.dp),
    ) { Text(text, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium) }
}

// ---- workspace -------------------------------------------------------------------------------

@Composable
private fun ScriptView(script: ProgNode, ctx: Ctx, onDelete: () -> Unit) {
    val spec = script.spec ?: return
    var menu by remember { mutableStateOf(false) }
    Column {
        Box {
            Row(
                Modifier.clip(RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp, bottomEnd = 6.dp, bottomStart = 6.dp))
                    .background(brickColor(spec.cat)).clickable { menu = true }.padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                if (spec.fields.isEmpty() && spec.inputs.isEmpty()) {
                    Text(spec.label, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                } else {
                    BrickLabel(script, spec, ctx)
                }
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("Delete script") }, onClick = { menu = false; onDelete() })
            }
        }
        val list = script.bodies["body"] ?: return
        Column(Modifier.stripe(brickColor(spec.cat), 12.dp).padding(start = 18.dp, top = 4.dp, bottom = 4.dp)) {
            StackBody(list, ctx)
        }
    }
}

@Composable
private fun StackBody(list: SnapshotStateList<ProgNode>, ctx: Ctx) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        list.forEachIndexed { index, node -> StackBrick(node, list, index, ctx) }
        val selected = (ctx.target as? Target.Body)?.list === list
        Box(
            Modifier.clip(RoundedCornerShape(6.dp))
                .background(if (selected) HubGreen.copy(alpha = 0.25f) else Color(0xFF23262D))
                .border(if (selected) BorderStroke(1.5.dp, HubGreen) else BorderStroke(1.dp, HubBorder), RoundedCornerShape(6.dp))
                .clickable { ctx.select(if (selected) null else Target.Body(list)) }
                .dropZone(ctx.drag, list, list, { it.spec.shape == Shape.STACK }) { list += it }
                .padding(horizontal = 14.dp, vertical = 4.dp),
        ) { Text("+", color = if (selected) HubGreen else HubTextSecondary, fontSize = 14.sp, fontWeight = FontWeight.Bold) }
    }
}

@Composable
private fun StackBrick(node: ProgNode, list: SnapshotStateList<ProgNode>, index: Int, ctx: Ctx) {
    val spec = node.spec ?: return
    var menu by remember { mutableStateOf(false) }
    Column {
        Box {
            Box(
                Modifier.clip(RoundedCornerShape(6.dp)).background(brickColor(spec.cat))
                    .clickable { menu = true }
                    .dragSource(ctx.drag) { DragItem(spec, node) { list.remove(node) } }
                    .padding(horizontal = 9.dp, vertical = 6.dp),
            ) { BrickLabel(node, spec, ctx) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("Duplicate") }, onClick = {
                    menu = false; list.add(index + 1, node.copyDeep())
                })
                if (index > 0) DropdownMenuItem(text = { Text("Move up") }, onClick = {
                    menu = false; list.add(index - 1, list.removeAt(index))
                })
                if (index < list.size - 1) DropdownMenuItem(text = { Text("Move down") }, onClick = {
                    menu = false; list.add(index + 1, list.removeAt(index))
                })
                DropdownMenuItem(text = { Text("Delete") }, onClick = { menu = false; list.removeAt(index) })
            }
        }
        for (name in spec.bodies) {
            val body = node.bodies[name] ?: continue
            if (name == "else") {
                Box(Modifier.clip(RoundedCornerShape(4.dp)).background(brickColor(spec.cat)).padding(horizontal = 9.dp, vertical = 3.dp)) {
                    Text("else", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
            }
            Column(Modifier.stripe(brickColor(spec.cat), 10.dp).padding(start = 16.dp, top = 3.dp, bottom = 3.dp)) {
                StackBody(body, ctx)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BrickLabel(node: ProgNode, spec: BlockSpec, ctx: Ctx) {
    val re = Regex("\\{(\\w+)\\}")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        var last = 0
        for (m in re.findAll(spec.label)) {
            if (m.range.first > last) Word(spec.label.substring(last, m.range.first).trim())
            val key = m.groupValues[1]
            val field = spec.fields.firstOrNull { it.key == key }
            val input = spec.inputs.firstOrNull { it.key == key }
            when {
                field != null -> FieldChip(field, node, ctx)
                input != null -> InputSlot(node, input, ctx)
            }
            last = m.range.last + 1
        }
        if (last < spec.label.length) Word(spec.label.substring(last).trim())
    }
}

@Composable
private fun Word(text: String) {
    if (text.isEmpty()) return
    Box(Modifier.height(26.dp), contentAlignment = Alignment.Center) {
        Text(text, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun FieldChip(def: FieldDef, node: ProgNode, ctx: Ctx) {
    var open by remember { mutableStateOf(false) }
    val value = node.fields[def.key] ?: def.default
    val shown = if (def.kind == FieldKind.BLOCK) ctx.blockName(value) else value
    Box {
        Box(
            Modifier.height(26.dp).clip(RoundedCornerShape(13.dp)).background(Color.White.copy(alpha = 0.92f))
                .clickable { open = true }.padding(horizontal = 10.dp),
            contentAlignment = Alignment.Center,
        ) { Text("$shown ▾", color = Color(0xFF222222), fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            when (def.kind) {
                FieldKind.BLOCK -> {
                    if (ctx.layout.blocks.isEmpty()) {
                        DropdownMenuItem(text = { Text("No elements in this HUD") }, onClick = { open = false })
                    }
                    ctx.layout.blocks.forEach { b ->
                        DropdownMenuItem(text = { Text(ctx.blockName(b.id)) }, onClick = {
                            node.fields[def.key] = b.id; open = false
                        })
                    }
                }
                FieldKind.VAR -> {
                    ctx.variables.forEach { v ->
                        DropdownMenuItem(text = { Text(v) }, onClick = { node.fields[def.key] = v; open = false })
                    }
                    DropdownMenuItem(text = { Text("New variable…") }, onClick = {
                        open = false
                        ctx.askText("Variable name", "", false) {
                            node.fields[def.key] = HudProgram.sanitizeVar(it)
                        }
                    })
                }
                else -> def.options.forEach { o ->
                    DropdownMenuItem(text = { Text(o) }, onClick = { node.fields[def.key] = o; open = false })
                }
            }
        }
    }
}

@Composable
private fun InputSlot(node: ProgNode, def: InputDef, ctx: Ctx) {
    val child = node.inputs[def.key]
    if (child != null) {
        ValueBrick(child, ctx, onClear = { node.inputs[def.key] = null })
        return
    }
    val selected = (ctx.target as? Target.Input).let { it != null && it.node === node && it.key == def.key }
    val literal = node.literals[def.key] ?: def.default
    val shape = if (def.type == Shape.BOOL) RoundedCornerShape(4.dp) else RoundedCornerShape(13.dp)
    Box(
        Modifier.height(26.dp).clip(shape)
            .background(if (selected) HubGreen.copy(alpha = 0.35f) else Color.Black.copy(alpha = 0.28f))
            .border(BorderStroke(if (selected) 1.5.dp else 1.dp, if (selected) HubGreen else Color.White.copy(alpha = 0.5f)), shape)
            .clickable {
                if (!selected) ctx.select(Target.Input(node, def.key))
                else if (def.type == Shape.BOOL) ctx.select(null)
                else ctx.askText("Value", literal, def.color) { node.literals[def.key] = it; ctx.select(null) }
            }
            .dropZone(ctx.drag, Pair(node, def.key), node, { Specs.fits(def.type, it.spec.shape) }) { node.inputs[def.key] = it }
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (def.color) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(12.dp).clip(RoundedCornerShape(6.dp)).background(Color(parseHexColor(literal) ?: 0)))
                Spacer(Modifier.width(5.dp))
                Text(literal, color = Color.White, fontSize = 12.sp)
            }
        } else {
            Text(if (def.type == Shape.BOOL) "   " else literal.ifEmpty { " " }, color = Color.White, fontSize = 12.sp)
        }
    }
}

@Composable
private fun ValueBrick(node: ProgNode, ctx: Ctx, onClear: () -> Unit) {
    val spec = node.spec ?: return
    var menu by remember { mutableStateOf(false) }
    Box {
        Box(
            Modifier.clip(RoundedCornerShape(13.dp)).background(brickColor(spec.cat))
                .border(1.dp, Color.White.copy(alpha = 0.55f), RoundedCornerShape(13.dp))
                .clickable { menu = true }
                .dragSource(ctx.drag) { DragItem(spec, node) { onClear() } }
                .padding(horizontal = 8.dp, vertical = 3.dp),
        ) { BrickLabel(node, spec, ctx) }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text("Remove") }, onClick = { menu = false; onClear() })
        }
    }
}
