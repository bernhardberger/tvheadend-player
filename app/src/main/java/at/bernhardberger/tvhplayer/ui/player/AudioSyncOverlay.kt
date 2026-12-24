package at.bernhardberger.tvhplayer.ui.player

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.dialog
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Text
import at.bernhardberger.tvhplayer.presentation.R
import at.bernhardberger.tvhplayer.settings.AUDIO_SYNC_LIMIT_MILLIS as Limit
import at.bernhardberger.tvhplayer.settings.AUDIO_SYNC_STEP_MILLIS as Step
import at.bernhardberger.tvhplayer.ui.TvOverlayTimelineBarHeight
import at.bernhardberger.tvhplayer.ui.TvSurfaceColors
import kotlin.math.roundToInt

@Composable
internal fun audioSyncLabel(millis: Int): String = when {
    millis < 0 -> stringResource(R.string.audio_sync_earlier, -millis)
    millis > 0 -> stringResource(R.string.audio_sync_later, millis)
    else -> stringResource(R.string.audio_sync_default)
}

/**
 * Replaces the options scrim so the viewer can watch the speaker while listening.
 * Every step applies and saves at once, so OK and Back both only close the slider.
 */
@Composable
internal fun AudioSyncOverlay(millis: Int, current: () -> Int, onChange: (Int) -> Unit, onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    val title = stringResource(R.string.audio_sync)
    val value = audioSyncLabel(millis)
    LaunchedEffect(Unit) { focus.requestFocus() }
    BoxWithConstraints(
        Modifier.fillMaxSize().padding(PlaybackPanelEdgeInset).focusGroup(),
        contentAlignment = Alignment.TopEnd,
    ) {
        AudioSyncCard(title, value, maxWidth) { sliderModifier ->
            AudioSyncSlider(
                millis, current, title, value,
                sliderModifier.containedFocus(focus, listOf(focus), 0),
                onSet = {
                    val next = it.coerceIn(-Limit, Limit)
                    if (next != current()) onChange(next)
                },
                onClose = onClose,
            )
        }
    }
}

@Composable
private fun AudioSyncCard(title: String, value: String, safeWidth: Dp, slider: @Composable (Modifier) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val lineBox = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)
    val titleStyle = typography.labelMedium.copy(lineHeight = 16.sp, lineHeightStyle = lineBox)
    val valueStyle = typography.titleMedium.copy(
        lineHeight = 24.sp, lineHeightStyle = lineBox, fontFeatureSettings = "tnum",
    )
    val measurer = rememberTextMeasurer()
    val earlier = audioSyncLabel(-Limit)
    val later = audioSyncLabel(Limit)
    val sidePadding = 20.dp
    val gap = 20.dp
    val sliderWidth = 180.dp
    val columnWidth = with(LocalDensity.current) {
        val available = safeWidth.roundToPx() - 2 * sidePadding.roundToPx() - gap.roundToPx() - sliderWidth.roundToPx()
        maxOf(
            116.dp,
            measurer.measure(title, titleStyle, maxLines = 1).size.width.toDp(),
            measurer.measure(earlier, valueStyle, maxLines = 1).size.width.toDp(),
            measurer.measure(later, valueStyle, maxLines = 1).size.width.toDp(),
        ).coerceAtMost(available.coerceAtLeast(0).toDp())
    }
    Surface(
        modifier = Modifier
            .testTag("audio-sync-overlay")
            .semantics {
                dialog()
                paneTitle = title
            },
        shape = MaterialTheme.shapes.large,
        colors = SurfaceDefaults.colors(containerColor = TvSurfaceColors.container, contentColor = colors.onSurface),
    ) {
        Row(
            Modifier.padding(horizontal = sidePadding, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.width(columnWidth)) {
                Text(
                    title, Modifier.semantics { hideFromAccessibility() },
                    style = titleStyle, color = colors.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    value, Modifier.semantics { hideFromAccessibility() },
                    style = valueStyle, color = colors.onSurface, maxLines = 1, softWrap = false,
                )
            }
            slider(Modifier.width(sliderWidth).height(40.dp))
        }
    }
}

@Composable
private fun AudioSyncSlider(
    millis: Int,
    // Read per event: repeats can arrive faster than recomposition.
    current: () -> Int,
    title: String,
    value: String,
    modifier: Modifier,
    onSet: (Int) -> Unit,
    onClose: () -> Unit,
) {
    var held by remember { mutableStateOf<Key?>(null) }
    val ink = MaterialTheme.colorScheme.onSurface
    // Physical Left always moves the thumb and the sound earlier, including in RTL.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Surface(
            onClick = onClose,
            colors = ClickableSurfaceDefaults.colors(
                containerColor = Color.Transparent,
                focusedContainerColor = Color.Transparent,
                pressedContainerColor = Color.Transparent,
            ),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1f, pressedScale = 1f),
            modifier = modifier
                .testTag("audio-sync-slider")
                .onPreviewKeyEvent { event ->
                    val key = event.key
                    if (key != Key.DirectionLeft && key != Key.DirectionRight) return@onPreviewKeyEvent false
                    if (event.type == KeyEventType.KeyDown) {
                        // Holding Right to open this page must not start adjusting it.
                        if (event.nativeKeyEvent.repeatCount == 0) held = key
                        if (held == key) {
                            val next = current() + if (key == Key.DirectionLeft) -Step else Step
                            onSet(next)
                            // Holding stops at zero, the way back to no adjustment.
                            if (next == 0) held = null
                        }
                    } else held = null
                    true
                }
                .semantics {
                    contentDescription = title
                    stateDescription = value
                    progressBarRangeInfo = ProgressBarRangeInfo(
                        millis.toFloat(), -Limit.toFloat()..Limit.toFloat(), 2 * Limit / Step - 1,
                    )
                    setProgress { target ->
                        val next = (target.coerceIn(-Limit.toFloat(), Limit.toFloat()) / Step).roundToInt() * Step
                        val changed = next != current()
                        if (changed) onSet(next)
                        changed
                    }
                }
                .drawBehind {
                    // Draw outside the clickable surface's clip so the thumb can overhang the track.
                    drawAudioSyncTrack(millis, ink)
                },
        ) {}
    }
}

private fun DrawScope.drawAudioSyncTrack(millis: Int, ink: Color) {
    val x = center.x + millis.toFloat() / Limit * center.x
    val thumb = Offset(x, center.y)
    val trackHeight = TvOverlayTimelineBarHeight.toPx()
    drawRoundRect(
        ink.copy(alpha = 0.4f),
        topLeft = Offset(0f, center.y - trackHeight / 2),
        size = Size(size.width, trackHeight),
        cornerRadius = CornerRadius(trackHeight / 2),
    )
    drawLine(ink, center, thumb, trackHeight)
    val tickHalfHeight = 6.dp.toPx()
    drawLine(
        ink, Offset(center.x, center.y - tickHalfHeight),
        Offset(center.x, center.y + tickHalfHeight), 2.dp.toPx(),
    )
    drawCircle(ink, 7.dp.toPx(), thumb)
}
