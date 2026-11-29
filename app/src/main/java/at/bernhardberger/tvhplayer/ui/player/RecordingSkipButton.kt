package at.bernhardberger.tvhplayer.ui.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.Text
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Icon
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.Layout
import at.bernhardberger.tvhplayer.presentation.R
import at.bernhardberger.tvhplayer.core.RecordingMarkKind
import at.bernhardberger.tvhplayer.playback.RecordingSkipAction
import at.bernhardberger.tvhplayer.ui.TvGridGutter

/** Total time the Skip prompt can be shown, excluding time behind other layers. */
internal const val SKIP_PROMPT_MS = 10_000L

/**
 * The offer can take focus once playback is presented and seekable, independently of the Banner.
 */
internal fun recordingSkipPromptShown(offered: Boolean, playing: Boolean, canSeek: Boolean, presented: Boolean): Boolean =
    offered && playing && canSeek && presented

internal val RecordingSkipActivationKeys = setOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter)

internal const val SKIP_FOCUS_OVERHANG = (SKIP_FOCUS_ALLOWANCE - 1f) / 2f

internal fun recordingSkipRemainingSweep(elapsedFraction: Float): Float =
    360f * (1f - elapsedFraction.coerceIn(0f, 1f))

/**
 * The recording Skip button, with its remaining time in a countdown ring.
 * A one-off: [PlayerActionRow] holds the
 * row's icon-only actions, and no shared component draws a labelled button over the video.
 */
@Composable
private fun RecordingSkipButton(
    onSkip: () -> Unit,
    action: RecordingSkipAction?,
    visible: Boolean,
    elapsed: () -> Float,
    modifier: Modifier = Modifier,
) {
    Button(
        onClick = onSkip,
        modifier = modifier.heightIn(min = 40.dp).semantics { role = Role.Button }
            .recordingPromptActivation(action, visible),
        contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
    ) {
        SkipCountdown(LocalContentColor.current, elapsed)
        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
        val label = if (action?.mark?.kind == RecordingMarkKind.PROGRAM_START) {
            R.string.skip_to_program_start
        } else R.string.skip_ad_break
        Text(stringResource(label), maxLines = 1, softWrap = false)
    }
}

@Composable
internal fun Modifier.recordingPromptActivation(identity: Any?, visible: Boolean): Modifier {
    // A key-up can only activate the same visible offer that received key-down.
    val pressed = remember(identity, visible) { mutableSetOf<Key>() }
    return onPreviewKeyEvent { event ->
            if (event.key !in RecordingSkipActivationKeys) return@onPreviewKeyEvent false
            if (!visible) return@onPreviewKeyEvent true
            when (event.type) {
                KeyEventType.KeyDown -> {
                    if (event.nativeKeyEvent.repeatCount == 0) pressed.add(event.key)
                    event.key !in pressed
                }
                KeyEventType.KeyUp -> !pressed.remove(event.key)
                else -> false
            }
    }
}

@Composable
internal fun SkipCountdown(
    color: Color,
    elapsed: () -> Float,
) {
    Box(Modifier.size(20.dp).testTag("recording-skip-countdown").drawBehind {
        val stroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
        val inset = stroke.width / 2f
        drawCircle(color.copy(alpha = color.alpha * .2f), radius = size.minDimension / 2f - inset, style = stroke)
        val sweep = recordingSkipRemainingSweep(elapsed())
        // The end stays at twelve; the leading edge drains clockwise from twelve.
        if (sweep > 0f) drawArc(
            color, startAngle = 270f - sweep, sweepAngle = sweep, useCenter = false,
            topLeft = Offset(inset, inset), size = Size(size.width - stroke.width, size.height - stroke.width), style = stroke,
        )
    }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(13.dp * (8.5f / 12.5f), 8.5.dp).drawBehind {
            val triangleWidth = 9.5.dp.toPx() * (8.5f / 12.5f)
            val gap = 1.dp.toPx() * (8.5f / 12.5f)
            val barWidth = 2.5.dp.toPx() * (8.5f / 12.5f)
            val triangleArea = triangleWidth * size.height / 2f
            val barArea = barWidth * size.height
            // Centre the combined ink, using the triangle's centroid (one third of its
            // width), not the centre of its bounding box.
            val inkCentre = (triangleArea * triangleWidth / 3f +
                barArea * (triangleWidth + gap + barWidth / 2f)) / (triangleArea + barArea)
            val opticalOffset = size.width / 2f - inkCentre
            val triangle = Path().apply {
                moveTo(opticalOffset, 0f)
                lineTo(opticalOffset + triangleWidth, size.height / 2f)
                lineTo(opticalOffset, size.height)
                close()
            }
            drawPath(triangle, color)
            drawRect(color, topLeft = Offset(opticalOffset + triangleWidth + gap, 0f), size = Size(barWidth, size.height))
        })
    }
}

/**
 * The Skip prompt over the video while [shown]: it takes focus when it appears and
 * announces itself. A hidden offer that is still current resumes with the remaining time;
 * after [SKIP_PROMPT_MS] of shown time, [onTimeout] withdraws the offer.
 */
@Composable
internal fun RecordingSkipPrompt(
    prompt: RecordingSkipAction?,
    shown: Boolean,
    onSkip: (RecordingSkipAction) -> Unit,
    onTimeout: (RecordingSkipAction) -> Unit,
    modifier: Modifier = Modifier,
    bannerShown: Boolean = false,
    bannerSkipBottomInset: () -> Int = { 0 },
) {
    RecordingCornerPrompt(prompt, shown, modifier, bannerShown, bannerSkipBottomInset, onTimeout) {
        presentation, visible, elapsed, buttonModifier ->
        RecordingSkipButton(
            onSkip = { prompt?.takeIf { visible }?.let(onSkip) },
            action = presentation,
            visible = visible,
            elapsed = elapsed,
            modifier = buttonModifier.testTag("recording-skip-prompt"),
        )
    }
}

/** Measure the same pill before it can take focus, without placing a second button. */
@Composable
internal fun RecordingSkipReserve(action: RecordingSkipAction, modifier: Modifier = Modifier, onReserve: (Dp) -> Unit) {
    RecordingPromptReserve(modifier, onReserve) {
        RecordingSkipButton({}, action, false, { 0f },
            Modifier.focusProperties { canFocus = false }.clearAndSetSemantics {})
    }
}

@Composable
internal fun RecordingPromptReserve(modifier: Modifier, onReserve: (Dp) -> Unit, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    Layout(
        content = content,
        modifier = modifier,
    ) { children, constraints ->
        val width = children.single().measure(constraints).width
        onReserve(with(density) { (width * (1f + SKIP_FOCUS_OVERHANG)).toDp() } + TvGridGutter)
        layout(0, 0) {}
    }
}
