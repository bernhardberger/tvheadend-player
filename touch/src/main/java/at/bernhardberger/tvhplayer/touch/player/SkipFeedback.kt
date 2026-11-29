@file:Suppress("MagicNumber", "LongParameterList")

package at.bernhardberger.tvhplayer.touch.player

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import at.bernhardberger.tvhplayer.touch.R
import kotlinx.coroutines.delay

internal const val SKIP_FEEDBACK_MS = 850L

internal data class SkipFeedback(
    val forward: Boolean,
    val seconds: Int,
    val generation: Int,
    val maxSeconds: Int = seconds,
)

internal class SkipFeedbackController(
    val feedback: SkipFeedback?,
    val dispatch: (PlayerAction) -> Unit,
)

@Composable
internal fun rememberSkipFeedback(
    state: PlayerFaceState,
    inWindow: Boolean,
    onAction: (PlayerAction) -> Unit,
): SkipFeedbackController {
    var feedback by remember(state.key) { mutableStateOf<SkipFeedback?>(null) }
    LaunchedEffect(inWindow, state.status) {
        if (inWindow || state.status != LivePlayerStatus.Playing) feedback = null
    }
    LaunchedEffect(feedback?.generation) {
        if (feedback != null) {
            delay(SKIP_FEEDBACK_MS)
            feedback = null
        }
    }
    val dispatch: (PlayerAction) -> Unit = { action ->
        when (action) {
            PlayerAction.BackTen -> if (state.canSkipBack) {
                feedback = feedback.recordSkip(forward = false, availableSeconds = state.availableSkipBackSeconds)
            }
            PlayerAction.ForwardThirty -> if (state.canSkipForward) {
                feedback = feedback.recordSkip(forward = true, availableSeconds = state.availableSkipForwardSeconds)
            }
            else -> Unit
        }
        onAction(action)
    }
    return SkipFeedbackController(feedback, dispatch)
}

internal fun SkipFeedback?.recordSkip(forward: Boolean, availableSeconds: Int): SkipFeedback? {
    val step = if (forward) 30 else 10
    val continuing = this != null && this.forward == forward
    val limit = if (continuing) maxSeconds else availableSeconds
    if (limit <= 0) return null
    val nextSeconds = ((if (continuing) seconds else 0) + step).coerceAtMost(limit)
    return if (continuing && nextSeconds == seconds) {
        this
    } else {
        SkipFeedback(
            forward = forward,
            seconds = nextSeconds,
            generation = (this?.generation ?: 0) + 1,
            maxSeconds = limit,
        )
    }
}

@Composable
internal fun skipFeedbackLabel(feedback: SkipFeedback): String = stringResource(
    if (feedback.forward) R.string.player_skip_forward_seconds else R.string.player_skip_back_seconds,
    feedback.seconds,
)

@Composable
internal fun SkipButton(
    forward: Boolean,
    enabled: Boolean,
    size: Dp,
    layout: PlayerLayout,
    feedback: SkipFeedback?,
    onClick: () -> Unit,
) {
    val active = feedback?.takeIf { it.forward == forward }
    var displayed by remember { mutableStateOf(active) }
    if (active != null) displayed = active
    val pillAlpha = playerMotion(active != null, MaterialTheme.motionScheme.defaultEffectsSpec(), "Skip pill")
    if (active == null && pillAlpha.value <= 0f) displayed = null
    val kick = remember { Animatable(0f) }
    val animateMotion = rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor != 0f
    val spatial = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    LaunchedEffect(active?.generation) {
        if (active != null && animateMotion) {
            kick.snapTo(if (forward) 30f else -30f)
            kick.animateTo(0f, spatial)
        }
    }
    val colors = IconButtonDefaults.iconButtonColors(
        contentColor = Color.White,
        disabledContentColor = Color.White.copy(alpha = 0.38f),
    )
    Box(contentAlignment = Alignment.Center) {
        IconButton(
            onClick = onClick,
            modifier = Modifier.size(size),
            enabled = enabled,
            colors = colors,
        ) {
            PlayerIcon(
                if (forward) R.drawable.player_forward_thirty else R.drawable.player_replay_ten,
                if (forward) R.string.player_forward_thirty else R.string.player_back_ten,
                Modifier.size(layout.skipIconSize).offset(y = (-1.5).dp).graphicsLayer { rotationZ = kick.value },
            )
        }
        displayed?.let { shown ->
            val label = skipFeedbackLabel(shown)
            Surface(
                Modifier.align(Alignment.BottomCenter).layout { measurable, _ ->
                    val pill = measurable.measure(Constraints())
                    layout(0, 0) { pill.place(-pill.width / 2, 6.dp.roundToPx()) }
                }.graphicsLayer { alpha = pillAlpha.value.coerceIn(0f, 1f) }
                    .then(if (active != null) Modifier.testTag("player-skip-feedback") else Modifier),
                shape = RoundedCornerShape(12.dp),
                color = DarkControl,
                contentColor = Color.White,
            ) {
                Text(
                    label,
                    Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    style = if (layout == PlayerLayout.Tablet) {
                        MaterialTheme.typography.labelLarge
                    } else {
                        MaterialTheme.typography.labelMedium
                    },
                    maxLines = 1,
                )
            }
        }
    }
}

/** Passive double-tap skip wash and cumulative seconds over the bare picture when controls are hidden. */
@Composable
internal fun BoxScope.SkipFeedbackOverlay(feedback: SkipFeedback?, layout: PlayerLayout) {
    var displayed by remember { mutableStateOf(feedback) }
    if (feedback != null) displayed = feedback
    val opacity = playerMotion(
        feedback != null,
        MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "Skip feedback",
    )
    if (feedback == null && opacity.value <= 0f) {
        displayed = null
        return
    }
    val active = displayed ?: return
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val onRight = active.forward != rtl
    val label = skipFeedbackLabel(active)
    val washColor = Color.White.copy(alpha = 0.14f)
    val tablet = layout == PlayerLayout.Tablet
    Box(
        Modifier.matchParentSize().graphicsLayer { alpha = opacity.value.coerceIn(0f, 1f) },
    ) {
        Box(
            Modifier.align(if (onRight) Alignment.CenterEnd else Alignment.CenterStart)
                .fillMaxHeight()
                .fillMaxWidth(0.5f)
                .clipToBounds()
                .then(if (feedback != null) Modifier.testTag("player-skip-feedback") else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val ovalWidth = size.width * 1.75f
                val ovalHeight = size.height * 1.24f
                val left = if (onRight) size.width * 0.05f else size.width * 0.95f - ovalWidth
                val top = (size.height - ovalHeight) / 2f
                drawOval(washColor, Offset(left, top), Size(ovalWidth, ovalHeight))
            }
            CompositionLocalProvider(LocalContentColor provides Color.White) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(if (tablet) 8.dp else 4.dp),
                ) {
                    PlayerIcon(
                        if (active.forward) R.drawable.player_forward_thirty else R.drawable.player_replay_ten,
                        if (active.forward) R.string.player_forward_thirty else R.string.player_back_ten,
                        Modifier.size(if (tablet) 32.dp else 26.dp),
                    )
                    Text(
                        label,
                        style = if (tablet) {
                            MaterialTheme.typography.titleMedium
                        } else {
                            MaterialTheme.typography.labelLarge
                        },
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
