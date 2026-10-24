package com.olzhasstik.madplus.customhud

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.olzhasstik.madplus.account.FlagState
import com.olzhasstik.madplus.hub.telemetry.LapTracker
import com.olzhasstik.madplus.hub.theme.HubBorder
import kotlin.math.min
import kotlin.math.sin

/**
 * A layout drawn exactly like the overlay draws it, on a dark grid, fed with demo telemetry.
 * Used by the marketplace pages so a HUD can be judged before it is downloaded.
 */
@Composable
internal fun HudPreviewCard(
    layout: HudLayout,
    modifier: Modifier = Modifier,
    previewHeight: Dp = 210.dp,
    animate: Boolean = true,
) {
    var viewRef by remember { mutableStateOf<CustomHudView?>(null) }
    val frame = remember { CustomHudView.Frame() }

    LaunchedEffect(layout, animate, viewRef) {
        val view = viewRef ?: return@LaunchedEffect
        if (!animate) {
            fillDemoFrame(frame, 4.2f)
            view.update(frame)
            return@LaunchedEffect
        }
        val start = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            fillDemoFrame(frame, (now - start) / 1_000_000_000f)
            view.update(frame)
        }
    }

    Box(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF17181B))
            .border(1.dp, HubBorder, RoundedCornerShape(16.dp)),
        contentAlignment = Alignment.Center,
    ) {
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .height(previewHeight)
                .padding(12.dp),
            contentAlignment = Alignment.Center,
        ) {
            val scale = min(maxWidth.value / layout.canvasW, maxHeight.value / layout.canvasH)
            Box(Modifier.size((layout.canvasW * scale).dp, (layout.canvasH * scale).dp)) {
                Canvas(Modifier.fillMaxSize()) {
                    val u = size.width / layout.canvasW
                    drawRect(Color(0xFF1E2024))
                    var gx = 0f
                    while (gx <= layout.canvasW) {
                        drawLine(Color(0xFF282A30), Offset(gx * u, 0f), Offset(gx * u, size.height), 1f)
                        gx += 40f
                    }
                    var gy = 0f
                    while (gy <= layout.canvasH) {
                        drawLine(Color(0xFF282A30), Offset(0f, gy * u), Offset(size.width, gy * u), 1f)
                        gy += 40f
                    }
                }
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx -> CustomHudView(ctx, layout).also { viewRef = it } },
                    update = { view -> view.setLayout(layout) },
                )
            }
        }
    }
}

/** Demo telemetry: a lap of gears with the engine climbing to the limiter. */
internal fun fillDemoFrame(frame: CustomHudView.Frame, t: Float) {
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
