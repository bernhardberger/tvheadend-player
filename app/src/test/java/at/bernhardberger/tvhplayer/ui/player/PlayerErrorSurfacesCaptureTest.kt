package at.bernhardberger.tvhplayer.ui.player

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ApplicationProvider
import at.bernhardberger.tvheadend.sdk.core.DvrEntry
import at.bernhardberger.tvheadend.sdk.core.DvrEntryId
import at.bernhardberger.tvheadend.sdk.core.DvrEntryState
import at.bernhardberger.tvheadend.sdk.core.RecordingPlaybackAdmission
import at.bernhardberger.tvheadend.sdk.core.SessionRecoveryDisposition
import at.bernhardberger.tvheadend.sdk.media3.PlaybackRecoveryReason
import at.bernhardberger.tvheadend.sdk.media3.PlaybackTargetResult
import at.bernhardberger.tvhplayer.core.AppErrorCondition
import at.bernhardberger.tvhplayer.core.LivePlayerAlert
import at.bernhardberger.tvhplayer.core.PlaybackRetryCommand
import at.bernhardberger.tvhplayer.core.deviceFaultDetail
import at.bernhardberger.tvhplayer.core.livePlayerAlert
import at.bernhardberger.tvhplayer.core.recordingPlayerAlert
import at.bernhardberger.tvhplayer.data.ConnectionFailureKind
import at.bernhardberger.tvhplayer.data.ConnectionState
import at.bernhardberger.tvhplayer.playback.AppPlaybackFailureReason
import at.bernhardberger.tvhplayer.playback.AppPlaybackState
import at.bernhardberger.tvhplayer.testutil.VisualCapture
import at.bernhardberger.tvhplayer.ui.TVHeadendPlayerTheme
import java.io.File
import org.junit.Before
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.experimental.categories.Category
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Visual evidence for the live and recording player's catalog error surfaces over the black player cover at the
 * 960×540 dp canvas, English, font scale 1.0, first button focused. Writes to
 * artifacts/player-chrome/errors (ignored).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "en-w960dp-h540dp-land-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Category(VisualCapture::class)
class PlayerErrorSurfacesCaptureTest {
    @get:Rule val compose = createComposeRule()
    private lateinit var view: View

    @Before fun television() {
        shadowOf(ApplicationProvider.getApplicationContext<Application>().packageManager)
            .setSystemFeature("android.software.leanback", true)
    }

    @Test fun liveErrors() {
        val channel = listOf(AppErrorCondition.NO_FREE_ADAPTER, AppErrorCondition.SCRAMBLED, AppErrorCondition.STREAM_STOPPED,
            AppErrorCondition.CHANNEL_PLAYBACK_FAILED)
            .map { condition -> Scene("channel-${condition.number}", channel = condition) }
        val alerts = listOf(
            Scene("alert-101-unreachable", alert = connectionAlert(ConnectionFailureKind.UNREACHABLE)),
            Scene("alert-103-login", alert = connectionAlert(
                ConnectionFailureKind.AUTHENTICATION, SessionRecoveryDisposition.PROFILE_CHANGE_REQUIRED)),
            Scene("alert-208-user-limit", alert = livePlayerAlert(ConnectionState.Connected, AppPlaybackState.Playing, AppErrorCondition.USER_LIMIT)),
            Scene("alert-110-reconnecting", alert = connectionAlert(
                ConnectionFailureKind.UNREACHABLE, SessionRecoveryDisposition.AUTOMATIC_BACKOFF)),
            Scene("alert-live-recovering", alert = LivePlayerAlert.Recovering(retryDelayMillis = 7_500L)),
        )
        capture(channel + alerts)
    }

    @Test fun simpleModeError() {
        val failure = AppPlaybackState.Failed(
            AppPlaybackFailureReason.OTHER,
            playerErrorCode = "ERROR_CODE_DECODER_INIT_FAILED", playerErrorNumber = 4001, deviceFault = true,
        )
        capture(listOf(Scene(
            "simple-mode-retry-countdown",
            alert = livePlayerAlert(ConnectionState.Connected, failure, AppErrorCondition.CHANNEL_PLAYBACK_FAILED,
                simpleMode = true),
            alertDetail = failure.deviceFaultDetail(),
            simpleMode = true,
        )))
    }

    @Test fun recordingErrors() {
        val completed = DvrEntry.create(DvrEntryId(1), state = DvrEntryState.COMPLETED)
        val readFailed = AppPlaybackState.Failed(AppPlaybackFailureReason.RECORDING_READ_FAILED)
        val deviceFailed = readFailed.copy(
            playerErrorCode = "ERROR_CODE_DECODER_INIT_FAILED", playerErrorNumber = 4001, deviceFault = true,
        )
        fun recording(state: AppPlaybackState, entry: DvrEntry?, admission: RecordingPlaybackAdmission?) =
            recordingPlayerAlert(ConnectionState.Connected, false, state, entry, admission, PlaybackRetryCommand.RESUME_RECORDING)
        capture(listOf(
            Scene("recording-301-interrupted", alert = recording(readFailed, completed, null)),
            Scene("recording-303-file-missing", alert = recording(AppPlaybackState.Idle,
                DvrEntry.create(DvrEntryId(1), state = DvrEntryState.RECORDING), RecordingPlaybackAdmission.TargetUnavailable)),
            Scene("recording-304-unavailable", alert = recording(AppPlaybackState.Idle, null, RecordingPlaybackAdmission.ObservationExpired)),
            Scene("recording-305-deferred", alert = recording(AppPlaybackState.Idle,
                DvrEntry.create(DvrEntryId(1), state = DvrEntryState.RECORDING), RecordingPlaybackAdmission.GrowingDeferred)),
            Scene("recording-306-device", alert = recording(deviceFailed, completed, null),
                alertDetail = deviceFailed.deviceFaultDetail()),
            Scene("recording-110-reconnecting", alert = recordingPlayerAlert(
                ConnectionState.Disconnected, true, AppPlaybackState.Idle, null, null, PlaybackRetryCommand.NONE)),
        ))
    }

    @Test fun statsFailureFootnoteFit() {
        val failed = AppPlaybackState.Failed(AppPlaybackFailureReason.RECORDING_READ_FAILED)
        val alert = recordingPlayerAlert(
            ConnectionState.Connected, false, failed,
            DvrEntry.create(DvrEntryId(1), state = DvrEntryState.COMPLETED),
            null, PlaybackRetryCommand.RESUME_RECORDING,
        )
        capture(listOf(
            Scene("stats-recording-error-off", alert = alert),
            Scene("stats-recording-error-four-long-rows", alert = alert, statsFailure = failed.copy(
                recoveryReason = PlaybackRecoveryReason.LIVE_BUFFER_EXHAUSTED,
                playerErrorCode = "ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES",
                playerErrorClassification = "androidx.media3.exoplayer.ExoPlaybackException · MediaCodecVideoRenderer.onInputFormatChanged",
                targetResult = PlaybackTargetResult.SHUT_DOWN,
            )),
        ))
        val button = compose.onNodeWithTag("tv-recovery-primary").fetchSemanticsNode().boundsInRoot
        assertTrue("Recovery buttons bottom=${button.bottom / 2f} dp must stay above TV-safe bottom=492 dp",
            button.bottom <= 984f)
    }

    private fun capture(scenes: List<Scene>) {
        val scene = mutableStateOf(scenes.first())
        compose.setContent {
            TVHeadendPlayerTheme {
                view = LocalView.current
                // A key per scene so each starts fresh, as the player shows one surface at a time.
                key(scene.value.name) {
                    Box(Modifier.fillMaxSize().background(Color.Black)) {
                        PlayerChannelMessage(
                            visible = scene.value.channel != null,
                            condition = scene.value.channel,
                            modifier = Modifier.align(Alignment.Center),
                            deviceFaultDetail = "DECODER_INIT_FAILED (4001)",
                        )
                        LivePlayerAlertOverlay(
                            visible = scene.value.alert != null,
                            alert = scene.value.alert,
                            onRetry = {},
                            onConnectionSettings = {},
                            onClose = {},
                            deviceFaultDetail = scene.value.alertDetail,
                            statsFailure = scene.value.statsFailure,
                            simpleMode = scene.value.simpleMode,
                            simpleRetry = rememberSimpleRetry(scene.value, scene.value.simpleMode, false) { _, _ -> },
                        )
                    }
                }
            }
        }
        for (next in scenes) {
            compose.runOnIdle { scene.value = next }
            compose.waitForIdle()
            compose.mainClock.advanceTimeBy(1_000L)
            compose.waitForIdle()
            if (next.alert != null) compose.onNodeWithTag("tv-recovery-primary").assertIsFocused()
            val bitmap = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888)
            compose.runOnIdle { view.draw(Canvas(bitmap)) }
            val directory = File("../artifacts/player-chrome/errors").apply { mkdirs() }
            File(directory, "${next.name}-en-font1.0.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            if (next.alert != null) {
                val neutral = next.simpleMode || next.name.contains("110-reconnecting") || next.name == "alert-live-recovering"
                val expected = if (neutral) android.graphics.Color.rgb(225, 226, 229) else android.graphics.Color.rgb(255, 180, 171)
                val title = compose.onNodeWithTag("tv-recovery-title").fetchSemanticsNode().boundsInRoot
                assertTrue("${next.name} title uses ${if (neutral) "neutral" else "error"} colour",
                    (title.top.toInt() until title.bottom.toInt()).any { y ->
                        (title.left.toInt() until title.right.toInt()).any { x -> bitmap.getPixel(x, y) == expected }
                    })
            }
            bitmap.recycle()
        }
    }

    private class Scene(
        val name: String,
        val channel: AppErrorCondition? = null,
        val alert: LivePlayerAlert? = null,
        val alertDetail: String? = null,
        val statsFailure: AppPlaybackState.Failed? = null,
        val simpleMode: Boolean = false,
    )

    private fun connectionAlert(
        kind: ConnectionFailureKind,
        disposition: SessionRecoveryDisposition = SessionRecoveryDisposition.EXPLICIT_RETRY,
    ) = livePlayerAlert(
        ConnectionState.Error(kind, disposition),
        AppPlaybackState.Playing,
        null,
    )
}
