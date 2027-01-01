package pl.foxsoftware.batterywatch.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp

/** One motion language for the whole app. All specs follow the system "animator duration scale". */
object Motion {
    /** Values that settle: progress bars, gauges, counters. */
    fun <T> settle() = spring<T>(dampingRatio = 0.9f, stiffness = Spring.StiffnessLow)

    /** Direct response to a finger: press and selection. */
    fun <T> touch() = spring<T>(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium)

    const val ENTER_MS = 320
    const val EXIT_MS = 90
    const val STAGGER_MS = 45
    const val MAX_STAGGER_STEPS = 5
    const val DRAW_MS = 700
}

/** Hands out the entrance order of cards within one page. */
private class Stagger {
    private var next = 0
    fun take() = next++.coerceAtMost(Motion.MAX_STAGGER_STEPS)
}

private val LocalStagger = compositionLocalOf<Stagger?> { null }

/**
 * Directional page switch: the new page slides in from the side of its tab while the old one fades out quickly.
 * Each page keeps its saveable state (scroll position, filters) while another one is shown.
 */
@Composable
fun <T : Any> MotionPages(
    page: T,
    index: (T) -> Int,
    modifier: Modifier = Modifier,
    content: @Composable (T) -> Unit,
) {
    val saved = rememberSaveableStateHolder()
    AnimatedContent(
        targetState = page,
        modifier = modifier,
        transitionSpec = {
            val dir = if (index(targetState) > index(initialState)) 1 else -1
            val slide = spring(stiffness = Spring.StiffnessMediumLow, visibilityThreshold = IntOffset(1, 1))
            (fadeIn(tween(Motion.ENTER_MS, delayMillis = Motion.EXIT_MS / 2)) + slideInHorizontally(slide) { dir * it / 10 }) togetherWith
                (fadeOut(tween(Motion.EXIT_MS)) + slideOutHorizontally(slide) { -dir * it / 10 })
        },
        label = "pages",
    ) { current ->
        saved.SaveableStateProvider(current) {
            CompositionLocalProvider(LocalStagger provides remember { Stagger() }) { content(current) }
        }
    }
}

/** Fade-and-rise on first appearance, one step later than the card above. Animates only the draw layer. */
fun Modifier.enterStaggered(): Modifier = composed {
    val stagger = LocalStagger.current
    val step = remember { stagger?.take() ?: 0 }
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        progress.animateTo(1f, tween(Motion.ENTER_MS, step * Motion.STAGGER_MS, FastOutSlowInEasing))
    }
    graphicsLayer {
        alpha = progress.value
        translationY = (1f - progress.value) * 20.dp.toPx()
    }
}

/** Clickable that also shrinks slightly while pressed. */
fun Modifier.pressClickable(onClick: () -> Unit): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.975f else 1f, Motion.touch(), label = "press")
    graphicsLayer {
        scaleX = scale
        scaleY = scale
    }.clickable(source, LocalIndication.current, onClick = onClick)
}

/** Like [animateFloatAsState], but also animates from zero the first time it is shown. */
@Composable
fun animateFromZero(target: Float): State<Float> {
    val value = remember { Animatable(0f) }
    LaunchedEffect(target) { value.animateTo(target, Motion.settle()) }
    return value.asState()
}

/** 0 → 1 once, for drawing a chart in from the left. Live data updates do not replay it. */
@Composable
fun rememberDrawIn(): State<Float> {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) { progress.animateTo(1f, tween(Motion.DRAW_MS, easing = FastOutSlowInEasing)) }
    return progress.asState()
}
