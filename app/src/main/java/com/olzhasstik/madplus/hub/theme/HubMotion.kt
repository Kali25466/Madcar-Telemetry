package com.olzhasstik.madplus.hub.theme

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

/*
 * Mad+ ortak hareket dili. Kisa, sade, tutarli:
 *  - Giris: 18dp asagidan yukari kayarak + belirerek, 420ms.
 *  - Liste: her eleman bir oncekinden 55ms sonra (en fazla 8 adim; uzun
 *    listelerde sondakiler bekletilmesin).
 */

private const val ENTER_MS = 420
private const val STAGGER_MS = 55
private const val MAX_STAGGER_STEPS = 8

/**
 * Eleman ilk kez ekrana geldiginde kayarak ve belirerek girer.
 * [index] listedeki sirasi; gecikme buna gore artar.
 */
fun Modifier.appearIn(index: Int = 0): Modifier = composed {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        progress.animateTo(
            1f,
            tween(
                durationMillis = ENTER_MS,
                delayMillis = index.coerceIn(0, MAX_STAGGER_STEPS) * STAGGER_MS,
                easing = FastOutSlowInEasing,
            ),
        )
    }
    val offsetPx = with(LocalDensity.current) { 18.dp.toPx() }
    graphicsLayer {
        alpha = progress.value
        translationY = (1f - progress.value) * offsetPx
    }
}

/** Ilerleme cubugu ekrana gelince 0'dan hedefe dolar. */
@Composable
fun animatedProgress(target: Float, durationMs: Int = 1000): Float {
    var started by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { started = true }
    val v by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (started) target else 0f,
        animationSpec = tween(durationMs, delayMillis = 150, easing = FastOutSlowInEasing),
        label = "progress",
    )
    return v
}

/** Sayi ekrana geldiginde 0'dan hedefe sayarak cikar (yuzdeler icin). */
@Composable
fun rememberCountUp(target: Int, durationMs: Int = 900): State<Int> {
    var started by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { started = true }
    return animateIntAsState(
        targetValue = if (started) target else 0,
        animationSpec = tween(durationMs, easing = FastOutSlowInEasing),
        label = "countUp",
    )
}
