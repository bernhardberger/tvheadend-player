package at.bernhardberger.tvhplayer.ui.player

import androidx.compose.ui.res.stringResource
import at.bernhardberger.tvhplayer.playback.AppPlaybackState

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import at.bernhardberger.tvhplayer.R as AppR
import at.bernhardberger.tvhplayer.presentation.R
import at.bernhardberger.tvhplayer.core.AppErrorAction
import at.bernhardberger.tvhplayer.core.AppErrorCondition
import at.bernhardberger.tvhplayer.core.LivePlayerAlert
import at.bernhardberger.tvhplayer.core.PlaybackRetryCommand
import at.bernhardberger.tvhplayer.ui.TvOverlayBoxAlpha
import at.bernhardberger.tvhplayer.ui.common.AppErrorText
import at.bernhardberger.tvhplayer.ui.common.formatRecordingDate
import at.bernhardberger.tvhplayer.ui.components.TvRecoveryAction
import at.bernhardberger.tvhplayer.ui.components.TvRecoveryOverlay
import kotlinx.coroutines.delay
import kotlin.time.Instant

/**
 * The channel message: the alert's icon, the title, then why and what helps as one paragraph. A
 * failure of this device's player adds the player's own error ([deviceFaultDetail]) as a faint
 * line, followed by the raw failure rows while Stats are on ([statsFailure]). Any other condition
 * carries the Stats rows ([statsRows]), read only while the message shows. It has no action and
 * nothing focusable, so every key keeps its usual meaning. Its exit
 * keeps what it showed while the failure clears.
 */
@Composable
internal fun PlayerChannelMessage(
    visible: Boolean,
    condition: AppErrorCondition?,
    modifier: Modifier = Modifier,
    deviceFaultDetail: String? = null,
    statsFailure: AppPlaybackState.Failed? = null,
    statsRows: @Composable () -> List<String> = { emptyList() },
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(PlayerMotion.MediumMs, easing = PlayerMotion.Standard)),
        exit = fadeOut(tween(PlayerMotion.ShortMs, easing = PlayerMotion.StandardAccelerate)),
        modifier = modifier.semanticsWhileShown(visible),
        label = PlayerChannelMessageTag,
    ) {
        val current = condition?.takeIf { visible }
        val currentDetail = failureFootnote(
            deviceFaultDetail.takeIf { current == AppErrorCondition.CHANNEL_PLAYBACK_FAILED },
            statsFailure.takeIf { current != null },
            if (current != null && statsFailure == null) statsRows() else emptyList(),
        )
        val (shown, detail) = rememberLastShown(current?.let { it to currentDetail }) ?: return@AnimatedVisibility
        val text = rememberAppErrorText()
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .widthIn(max = 600.dp)
                .background(Color.Black.copy(alpha = TvOverlayBoxAlpha), MaterialTheme.shapes.large)
                .padding(24.dp)
                .testTag(PlayerChannelMessageTag),
        ) {
            Icon(
                painter = painterResource(AppR.drawable.ic_error_outlined),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(bottom = 16.dp).size(40.dp),
            )
            Text(
                text = text.title(shown),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            Text(
                text = text.paragraph(shown),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 8.dp),
            )
            if (detail != null) {
                Text(
                    text = detail,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 16.dp).testTag(PlayerChannelMessageDetailTag),
                )
            }
        }
    }
}

internal const val PlayerChannelMessageTag = "player-channel-unavailable"
internal const val PlayerChannelMessageDetailTag = "player-channel-unavailable-detail"

/**
 * The live and recording player's full-screen alert for [alert]. Its buttons are the alert's, in
 * order, the first focused; Retry runs the alert's [PlaybackRetryCommand]. While playback retries by
 * itself it shows the countdown to the next attempt and only Close. A recording this device's player
 * failed on (306/307) adds the display-only error ([deviceFaultDetail]) as a faint line. The exit keeps
 * what it showed.
 */
@Composable
internal fun LivePlayerAlertOverlay(
    visible: Boolean,
    alert: LivePlayerAlert?,
    onRetry: (PlaybackRetryCommand) -> Unit,
    onConnectionSettings: (() -> Unit)?,
    onClose: () -> Unit,
    deviceFaultDetail: String? = null,
    statsFailure: AppPlaybackState.Failed? = null,
) {
    val current = alert.takeIf { visible }
    val currentDetail = deviceFaultDetail.takeIf {
        when ((current as? LivePlayerAlert.Error)?.error?.condition) {
            AppErrorCondition.RECORDING_PLAYBACK_FAILED, AppErrorCondition.RECORDING_FILE_UNREADABLE -> true
            else -> false
        }
    }
    val detail = failureFootnote(currentDetail, statsFailure.takeIf { current is LivePlayerAlert.Error })
    val last = rememberLastShown(current?.let { it to detail })
    val shown = last?.first
    val text = rememberAppErrorText()
    // The current alert's attempt, hidden or not, so hiding the alert does not restart its countdown.
    val seconds = rememberReconnectSeconds(alert as? LivePlayerAlert.Recovering, visible)
    val condition = (shown as? LivePlayerAlert.Error)?.error?.condition
    val actions = when (shown) {
        is LivePlayerAlert.Error -> shown.error.actions
        is LivePlayerAlert.Recovering -> listOf(AppErrorAction.CLOSE)
        null -> emptyList()
    }
    // One overlay for every alert, so a change between them does not fade it in again.
    TvRecoveryOverlay(
        visible = visible && shown != null,
        message = when {
            condition != null -> text.title(condition)
            shown is LivePlayerAlert.Recovering -> text.reconnecting(null)
            else -> ""
        },
        status = seconds?.takeIf { shown is LivePlayerAlert.Recovering }?.let(text::nextAttempt),
        detail = condition?.let { text.paragraph(it, (shown as? LivePlayerAlert.Error)?.startsAt?.let(::alertStart)) },
        icon = painterResource(AppR.drawable.ic_error_outlined).takeIf { condition != null },
        // Whatever retries by itself shows the ring; the error icon is for alerts that need the viewer.
        busy = shown is LivePlayerAlert.Recovering || condition == AppErrorCondition.RECONNECTING,
        footnote = last?.second,
        actions = actions.filter { it != AppErrorAction.CONNECTION_SETTINGS || onConnectionSettings != null }.map { action ->
            TvRecoveryAction(text.label(action)) {
                when (action) {
                    AppErrorAction.RETRY -> (shown as? LivePlayerAlert.Error)?.let { onRetry(it.retry) }
                    AppErrorAction.CONNECTION_SETTINGS -> onConnectionSettings?.invoke()
                    AppErrorAction.CLOSE -> onClose()
                }
            }
        },
    )
}

/**
 * The faint detail line: the player's own error first, then the Stats failure rows on their own
 * lines, without the error code row when the detail already names that code, then [statsRows].
 */
@Composable
private fun failureFootnote(
    detail: String?,
    statsFailure: AppPlaybackState.Failed?,
    statsRows: List<String> = emptyList(),
): String? {
    // Only the error code can repeat the detail, and only as a whole code token.
    val detailTokens = detail?.split(Regex("[^A-Za-z0-9_]+"))?.filter { it.isNotEmpty() }?.toSet().orEmpty()
    val rows = statsFailure?.let(::failureStatRows).orEmpty()
        .filterNot { (label, value) ->
            label == R.string.stats_error_code && value.removePrefix("ERROR_CODE_") in detailTokens
        }
        .map { (label, value) -> "${stringResource(label)}: $value" }
    return (listOfNotNull(detail) + rows + statsRows).joinToString("\n").ifEmpty { null }
}

/** Whole seconds left of [remainingMillis], rounded up; null once the attempt is due. */
internal fun reconnectCountdownSeconds(remainingMillis: Long): Int? =
    if (remainingMillis <= 0L) null else ((remainingMillis + 999L) / 1_000L).toInt()

/**
 * The seconds left until [recovering]'s next attempt. Its deadline is fixed on the first frame that
 * sees the attempt; while hidden the value stands still, and shown again it reads that deadline.
 */
@Composable
private fun rememberReconnectSeconds(recovering: LivePlayerAlert.Recovering?, visible: Boolean): Int? {
    var deadline by remember(recovering) { mutableLongStateOf(NoDeadline) }
    var seconds by remember(recovering) {
        mutableIntStateOf(recovering?.let { reconnectCountdownSeconds(it.retryDelayMillis) } ?: 0)
    }
    LaunchedEffect(recovering) {
        if (recovering != null) deadline = withFrameMillis { it } + recovering.retryDelayMillis
    }
    LaunchedEffect(deadline, visible) {
        if (deadline == NoDeadline || !visible) return@LaunchedEffect
        while (true) {
            val remaining = deadline - withFrameMillis { it }
            seconds = reconnectCountdownSeconds(remaining) ?: 0
            if (remaining <= 0L) break
            delay((remaining % 1_000L).takeIf { it > 0L } ?: 1_000L)
        }
    }
    return seconds.takeIf { it > 0 }
}

private const val NoDeadline = Long.MIN_VALUE

@Composable
private fun rememberAppErrorText(): AppErrorText {
    val context = LocalContext.current
    return remember(context) { AppErrorText(context) }
}

/** A scheduled recording's start as the Recordings screen writes it, with the day and the app's clock. */
private fun alertStart(start: Instant): String = formatRecordingDate(start.epochSeconds)
