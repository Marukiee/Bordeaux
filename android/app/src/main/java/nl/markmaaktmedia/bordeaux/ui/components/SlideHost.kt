package nl.markmaaktmedia.bordeaux.ui.components

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlin.coroutines.cancellation.CancellationException

private const val SlideMillis = 350
private val Emphasized = CubicBezierEasing(0.2f, 0f, 0f, 1f)

/**
 * Opens [over] on top of [base] with the shared axis of MarkMySteps (`SlideHost` in its `SettingsForms.kt`, copied as
 * it is): in from a third away while the page under it slides the other way and shrinks. The back gesture seeks the
 * same transition, so the page follows the thumb and the one under it already shows; letting go finishes it, pulling
 * back puts it in place again. [base] stays composed the whole time, so the gallery keeps its place and its thumbnails.
 */
@Composable
fun <T : Any> SlideHost(open: T?, onClose: () -> Unit, base: @Composable () -> Unit, over: @Composable (T) -> Unit) {
    val state = remember { SeekableTransitionState(open) }
    var last by remember { mutableStateOf(open) }
    if (open != null) last = open
    val close by rememberUpdatedState(onClose)
    LaunchedEffect(open) { if (state.targetState != open) state.animateTo(open) }
    PredictiveBackHandler(enabled = open != null) { events ->
        try {
            events.collect { state.seekTo(it.progress, null) }
            state.animateTo(null)
            // Last, so the handler switching itself off cannot cut the animation short.
            close()
        } catch (e: CancellationException) {
            withContext(NonCancellable) { state.snapTo(open) }
            throw e
        }
    }
    val transition = rememberTransition(state, label = "slide")
    val eased by transition.animateFloat({ tween(SlideMillis, easing = Emphasized) }, label = "eased") { if (it != null) 1f else 0f }
    val linear by transition.animateFloat({ tween(SlideMillis, easing = LinearEasing) }, label = "linear") { if (it != null) 1f else 0f }
    val opening = transition.targetState != null
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                translationX = -size.width / 3f * eased
                val k = 1f - 0.08f * eased
                scaleX = k
                scaleY = k
            },
        ) { base() }
        val shown = transition.currentState != null || transition.targetState != null
        val item = last
        if (shown && item != null) {
            Box(
                Modifier.fillMaxSize()
                    .graphicsLayer {
                        if (opening) {
                            translationX = size.width / 3f * (1f - eased)
                            alpha = eased
                        } else {
                            // Going back the page leaves all the way, speeding up, and shrinks a little.
                            val t = 1f - linear
                            translationX = size.width * t * t * t
                            val k = 1f - 0.15f * Emphasized.transform(t)
                            scaleX = k
                            scaleY = k
                        }
                    }
                    .background(MaterialTheme.colorScheme.background)
                    // Taps meant for the page on top never reach the one under it.
                    .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } },
            ) { over(item) }
        }
    }
}
