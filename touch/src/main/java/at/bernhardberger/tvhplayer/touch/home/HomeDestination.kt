package at.bernhardberger.tvhplayer.touch.home

import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.window.core.layout.WindowSizeClass
import at.bernhardberger.tvheadend.sdk.core.RetainedMetadataAuthority
import at.bernhardberger.tvheadend.sdk.core.SessionObservation
import at.bernhardberger.tvhplayer.core.ConnectionUiState
import at.bernhardberger.tvhplayer.core.browseAppError
import at.bernhardberger.tvhplayer.touch.recordings.RecordingClock
import at.bernhardberger.tvhplayer.touch.recordings.RecordingsTexts
import at.bernhardberger.tvhplayer.touch.recordings.recordingsTexts
import at.bernhardberger.tvhplayer.touch.ui.Destination
import at.bernhardberger.tvhplayer.touch.ui.LocalArtworkModels
import at.bernhardberger.tvhplayer.touch.ui.LocalSelectDestination
import at.bernhardberger.tvhplayer.ui.common.formatClock
import at.bernhardberger.tvhplayer.viewmodels.AppConnectionViewModel
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/**
 * Home inside the shared frame: [model]'s sections as rows of cards. A card plays through the same
 * callbacks the other destinations use; the "All …" links switch to Recordings.
 */
@Composable
internal fun HomeDestination(
    model: HomeModel?,
    connection: AppConnectionViewModel,
    onWatch: ((String) -> Unit)?,
    onPlayRecording: ((String, Boolean) -> Unit)?,
    onOpenSettings: () -> Unit,
    onOpenConnections: () -> Unit,
    onSignIn: (() -> Unit)?,
) {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val artwork = LocalArtworkModels.current
    val presentation by connection.uiState.collectAsStateWithLifecycle()
    val select = LocalSelectDestination.current
    val phone = !currentWindowAdaptiveInfoV2().windowSizeClass
        .isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND)
    // Without a model (a new session's scope is still on its way) the page stays, without cards.
    val rows = remember(model, context, locale, artwork, phone) {
        model ?: return@remember emptyList()
        val clock = RecordingClock(Instant.ofEpochSecond(model.nowSec), ZoneId.systemDefault(), locale) {
            formatClock(it, locale)
        }
        homeRows(model, HomeCardContext(clock, homeTexts(context, locale, model.observation), artwork), phone)
    }
    // Kept across recompositions, so the minute's new rows don't hand the page new actions.
    val actions = remember(onWatch, onPlayRecording, onOpenSettings, onOpenConnections, onSignIn, select) {
        // Home's one way into Recordings: the links without an entry, Upcoming and New recordings with theirs.
        // Recordings can't open on a view or an entry on this base yet, so it opens as it is.
        val onOpenRecording: (view: HomeShowAll, entryId: String?) -> Unit = { _, _ ->
            select?.invoke(Destination.Recordings)
        }
        HomeActions(
            onTap = { tap ->
                when (tap) {
                    is HomeTap.Watch -> onWatch?.invoke(tap.channelId)
                    // A tap resumes, as the details page's Watch does; never from the start.
                    is HomeTap.Resume -> onPlayRecording?.invoke(tap.entryId, false)
                    is HomeTap.Open -> onOpenRecording(tap.view, tap.entryId)
                }
            },
            onShowAll = { onOpenRecording(it, null) },
            onOpenSettings = onOpenSettings,
            onRetry = { connection.reconnectNow() },
            onOpenConnections = onOpenConnections,
            onSignIn = onSignIn,
        )
    }
    val standIn = if (rows.isEmpty()) homeStandIn(model?.observation, presentation.connection) else null
    HomeScreen(HomeState(rows, standIn), actions)
}

/**
 * What stands in for Home's rows while it has none, decided as the Channels and Recordings lists
 * decide theirs: sign-in needed, then the connection's failure in the catalog's words, then the first
 * load while the connection still works towards the recordings or, once ready, while the SDK still
 * synchronizes the first recordings list; otherwise Home's own empty message. Without a model yet
 * ([observation] null) a ready connection shows nothing: the new session's scope comes at once.
 */
internal fun homeStandIn(observation: SessionObservation?, connection: ConnectionUiState): HomeStandIn? {
    val failure = connection.browseAppError()
    return when {
        connection == ConnectionUiState.CredentialUnavailable -> HomeStandIn.SignInNeeded
        failure != null -> HomeStandIn.Failed(failure)
        observation?.dvrSnapshotForDisplay != null -> HomeStandIn.Empty
        connection != ConnectionUiState.Ready -> HomeStandIn.Loading
        observation == null -> null
        observation.dvrSnapshotAuthority == RetainedMetadataAuthority.SYNCHRONIZING_WITHOUT_RETAINED_DATA ->
            HomeStandIn.Loading
        else -> HomeStandIn.Empty
    }
}

/** The Recordings list's texts without the details page's facts, which Home's cards never show. */
private fun homeTexts(context: android.content.Context, locale: Locale, observation: SessionObservation) =
    recordingsTexts(context, locale, observation).let {
        RecordingsTexts(
            it.noChannel, it.noGenre, it.recordingNow, it.genre, it.episode, it.section, it.size,
            facts = { _, _ -> emptyList() }, tomorrow = it.tomorrow,
        )
    }
