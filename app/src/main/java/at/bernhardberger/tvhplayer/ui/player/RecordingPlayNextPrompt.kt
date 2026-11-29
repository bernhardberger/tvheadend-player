package at.bernhardberger.tvhplayer.ui.player

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.text.style.TextOverflow
import androidx.tv.material3.Text
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import at.bernhardberger.tvhplayer.presentation.R
import at.bernhardberger.tvhplayer.core.RecordingEndKind
import at.bernhardberger.tvhplayer.core.formatPlaybackDuration
import at.bernhardberger.tvhplayer.core.RecordingEndOffer

@Composable
internal fun recordingPlayNextLabel(offer: RecordingEndOffer.Recording): String =
    if (offer.kind == RecordingEndKind.CHAIN_PART) {
        stringResource(R.string.recording_continue_with, offer.entry.title.orEmpty())
    } else stringResource(R.string.recording_play_next_episode)

@Composable
internal fun RecordingPlayNextPrompt(
    offer: RecordingEndOffer.Recording?,
    shown: Boolean,
    currentTitle: String,
    remainingMs: () -> Long,
    bannerShown: Boolean,
    bannerSkipBottomInset: () -> Int,
    onPlay: () -> Unit,
    modifier: Modifier = Modifier,
) {
    RecordingCornerPrompt(offer, shown, modifier, bannerShown, bannerSkipBottomInset, protectCorner = true,
        identity = { it.entry.id to it.kind }) { item, visible, _, focusModifier ->
        Column(horizontalAlignment = Alignment.End) {
            RecordingPlayNextCaption(item.kind == RecordingEndKind.CHAIN_PART, currentTitle, remainingMs)
            RecordingPlayNextButton(recordingPlayNextLabel(item), item.entry.id to item.kind, visible, onPlay,
                focusModifier.testTag("recording-play-next-prompt"))
        }
    }
}

@Composable
private fun RecordingPlayNextCaption(chain: Boolean, title: String, remainingMs: () -> Long) {
    val remainingTime by rememberUpdatedState(remainingMs)
    val seconds by remember {
        derivedStateOf { (remainingTime().coerceIn(0, 30_000L) + 999) / 1_000 }
    }
    val remaining = formatPlaybackDuration(seconds * 1_000)
    Text(
        if (chain) stringResource(R.string.recording_title_ends_in, title, remaining)
        else stringResource(R.string.recording_episode_ends_in, remaining),
        modifier = Modifier.widthIn(max = 290.dp).testTag("recording-play-next-caption"),
        color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis,
        style = MaterialTheme.typography.bodySmall.copy(shadow = androidx.compose.ui.graphics.Shadow(
            color = Color.Black, offset = Offset(0f, 1f), blurRadius = 4f,
        )),
    )
    Spacer(Modifier.size(4.dp))
}

@Composable
private fun RecordingPlayNextButton(
    label: String,
    identity: Any?,
    visible: Boolean,
    onPlay: () -> Unit,
    modifier: Modifier,
) {
    Button(
        onClick = { if (visible) onPlay() },
        modifier = modifier.heightIn(min = 40.dp).widthIn(max = 290.dp)
            .recordingPromptActivation(identity, visible),
        contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
    ) {
        Icon(painterResource(at.bernhardberger.tvhplayer.R.drawable.ic_skip_next), null, Modifier.size(20.dp))
        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun RecordingPlayNextReserve(label: String, onReserve: (Dp) -> Unit) {
    RecordingPromptReserve(Modifier, onReserve) {
        RecordingPlayNextButton(label, null, false, {},
            Modifier.focusProperties { canFocus = false }.clearAndSetSemantics {})
    }
}
