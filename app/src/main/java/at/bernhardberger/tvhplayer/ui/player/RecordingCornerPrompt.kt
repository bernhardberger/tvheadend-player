package at.bernhardberger.tvhplayer.ui.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.SideEffect
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.ui.semantics.role
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import at.bernhardberger.tvhplayer.ui.TvGridVerticalMargin
import kotlin.math.roundToInt

internal const val SKIP_FOCUS_ALLOWANCE = 1.1f

@Composable
internal fun <T : Any> RecordingCornerPrompt(
    prompt: T?,
    shown: Boolean,
    modifier: Modifier = Modifier,
    bannerShown: Boolean = false,
    bannerSkipBottomInset: () -> Int = { 0 },
    onTimeout: ((T) -> Unit)? = null,
    protectCorner: Boolean = false,
    identity: (T) -> Any = { it },
    content: @Composable (T, Boolean, () -> Float, Modifier) -> Unit,
) {
    var departing by remember { mutableStateOf(prompt) }
    SideEffect { if (prompt != null) departing = prompt }
    // Clearing the offer must not replace the presentation still leaving the screen.
    val presentation = prompt ?: departing
    val promptKey = prompt?.let(identity)
    val timerKey = presentation?.let(identity)
    val visible = prompt != null && shown
    val elapsed = rememberCornerPromptElapsed(timerKey, visible, prompt, onTimeout)
    var buttonSize by remember { mutableStateOf(IntSize.Zero) }
    val bannerLift = rememberSkipBannerLift(visible, bannerShown, bannerSkipBottomInset) { buttonSize.height }
    val visibility = remember { MutableTransitionState(false) }
    SideEffect { visibility.targetState = visible }
    LaunchedEffect(promptKey, visibility.isIdle, visibility.currentState) {
        if (prompt == null && visibility.isIdle && !visibility.currentState) departing = null
    }
    val rise = with(LocalDensity.current) { PlayerMotion.ChromeOffset.roundToPx() }
    AnimatedVisibility(
        visibleState = visibility,
        enter = EnterTransition.None,
        exit = ExitTransition.None,
        // Keep the corner anchor at the button's size while the visibility layer has enough
        // room for native focus growth and the entry's downward offset.
        modifier = modifier.layout { measurable, constraints ->
            val child = measurable.measure(constraints)
            val width = ((child.width - 2) / SKIP_FOCUS_ALLOWANCE).roundToInt()
            val height = ((child.height - 2 - rise) / SKIP_FOCUS_ALLOWANCE).roundToInt()
            layout(width, height) {
                child.placeRelative(-(child.width - width) / 2, -(child.height - rise - height) / 2)
            }
        },
    ) {
        RecordingCornerPromptContent(visible, protectCorner, bannerShown, bannerLift, rise,
            { buttonSize.width }, { buttonSize = it }) { buttonModifier ->
            presentation?.let { content(it, visible, elapsed, buttonModifier) }
        }
    }
}

@Composable
private fun <T : Any> rememberCornerPromptElapsed(
    timerKey: Any?, visible: Boolean, prompt: T?, onTimeout: ((T) -> Unit)?,
): () -> Float {
    var elapsedMs by remember(timerKey) { mutableLongStateOf(0L) }
    val timeout by rememberUpdatedState(onTimeout)
    val latestPrompt by rememberUpdatedState(prompt)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val lifecycleState by lifecycle.currentStateAsState()
    LaunchedEffect(timerKey, visible, lifecycleState) {
        if (timeout == null || !visible || !lifecycleState.isAtLeast(Lifecycle.State.RESUMED)) return@LaunchedEffect
        // Frame time, so the prompt's time does not follow the animator duration scale.
        val start = withFrameMillis { it } - elapsedMs
        if (elapsedMs >= SKIP_PROMPT_MS) return@LaunchedEffect
        while (elapsedMs < SKIP_PROMPT_MS) {
            val frame = withFrameMillis { it }
            if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@LaunchedEffect
            elapsedMs = frame - start
        }
        latestPrompt?.let { timeout?.invoke(it) }
    }
    return { elapsedMs / SKIP_PROMPT_MS.toFloat() }
}

@Composable
private fun AnimatedVisibilityScope.RecordingCornerPromptContent(
    visible: Boolean, protectCorner: Boolean, bannerShown: Boolean, bannerLift: () -> Float, rise: Int,
    buttonWidth: () -> Int, onSize: (IntSize) -> Unit, content: @Composable (Modifier) -> Unit,
) {
    val enter = tween<Float>(PlayerMotion.MediumMs, easing = PlayerMotion.EmphasizedDecelerate)
    val exit = tween<Float>(PlayerMotion.ShortMs, easing = PlayerMotion.EmphasizedAccelerate)
    val opacity = animateShown(enter, exit, "skip prompt opacity")
    val travel = animateSkipPromptRise(enter, exit, rise)
    val focus = remember { FocusRequester() }
    LaunchedEffect(visible) {
        if (visible) {
            withFrameNanos { }
            focus.requestFocus()
        }
    }
    // The two extra pixels leave one antialiasing pixel per edge; the rise fits below it.
    Box((if (visible) Modifier else Modifier.clearAndSetSemantics {}).then(
        if (protectCorner) Modifier.drawBehind {
            drawPlayNextCornerScrim(opacity.value, travel.value - bannerLift(), bannerShown,
                buttonWidth() * SKIP_FOCUS_ALLOWANCE)
        } else Modifier
    )
        .graphicsLayer {
            alpha = opacity.value
            translationY = travel.value.roundToInt() - bannerLift()
        }
        .layout { measurable, constraints ->
            val child = measurable.measure(constraints)
            val width = (child.width * SKIP_FOCUS_ALLOWANCE).roundToInt() + 2
            val height = (child.height * SKIP_FOCUS_ALLOWANCE).roundToInt() + 2 + rise
            layout(width, height) { child.placeRelative((width - child.width) / 2, (height - rise - child.height) / 2) }
        },
    ) {
        content(
                Modifier.onSizeChanged(onSize)
                .focusRequester(focus)
                .focusProperties { canFocus = visible }
                .semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}

@Composable
private fun rememberSkipBannerLift(
    visible: Boolean,
    bannerShown: Boolean,
    bottomInset: () -> Int,
    buttonHeight: () -> Int,
): () -> Float {
    val target = if (bannerShown) 1f else 0f
    val lift = remember { Animatable(target) }
    var wasVisible by remember { mutableStateOf(false) }
    val cornerInset = with(LocalDensity.current) { TvGridVerticalMargin.toPx() }
    LaunchedEffect(visible, target) {
        if (visible) {
            if (wasVisible) lift.animateTo(target,
                tween(PlayerMotion.MediumMs, easing = PlayerMotion.EmphasizedDecelerate))
            else lift.snapTo(target)
        }
        wasVisible = visible
    }
    return {
        val fraction = if (visible && !wasVisible) target else lift.value
        val inset = bottomInset()
        if (inset > 0) fraction * (inset - cornerInset + buttonHeight() * SKIP_FOCUS_OVERHANG) else 0f
    }
}

@Composable
private fun AnimatedVisibilityScope.animateSkipPromptRise(
    enter: TweenSpec<Float>,
    exit: TweenSpec<Float>,
    rise: Int,
) = transition.animateFloat(
    transitionSpec = { if (targetState == EnterExitState.Visible) enter else exit },
    label = "skip prompt rise",
) { if (it == EnterExitState.PreEnter) rise.toFloat() else 0f }
