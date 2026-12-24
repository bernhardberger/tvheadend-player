@file:androidx.media3.common.util.UnstableApi

package at.bernhardberger.tvhplayer.playback

import android.app.Application
import androidx.media3.common.C
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.video.VideoFrameReleaseControl
import androidx.media3.test.utils.FakeClock
import androidx.test.core.app.ApplicationProvider
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PlaybackAudioSyncTest {
    private val sync = PlaybackAudioSync()
    private var renderRealtime = 0L
    private var resetTime = 0L
    private var message: Any? = null

    private fun renderer(type: Int) = Proxy.newProxyInstance(
        Renderer::class.java.classLoader, arrayOf(Renderer::class.java),
    ) { _, method, args ->
        when (method.name) {
            "toString" -> "renderer($type)"
            "getTrackType" -> type
            "getState" -> Renderer.STATE_STARTED
            "handleMessage" -> message = args!![1]
            "render" -> {
                assertEquals(2_000_000L, args!![0])
                renderRealtime = args[1] as Long
            }
            "getDurationToProgressUs" -> 900_000L
            "resetPosition" -> resetTime = args!![0] as Long
            else -> error("Unexpected renderer call: ${method.name}")
        }
    } as Renderer

    @Test fun onlyResourceTransferUnwrapsTheSecondaryVideoRendererEvenAtZero() {
        val video = sync.wrapRenderer(renderer(C.TRACK_TYPE_VIDEO))
        val secondary = renderer(C.TRACK_TYPE_VIDEO)
        val wrappedSecondary = sync.wrapRenderer(secondary)
        video.handleMessage(Renderer.MSG_TRANSFER_RESOURCES, wrappedSecondary)
        assertSame(secondary, message)
        video.handleMessage(Renderer.MSG_SET_VIDEO_OUTPUT, wrappedSecondary)
        assertSame(wrappedSecondary, message)
    }

    @Test fun onlyVideoSchedulingMovesAndResetRestoresTheOriginalClock() {
        val video = sync.wrapRenderer(renderer(C.TRACK_TYPE_VIDEO))
        val audio = renderer(C.TRACK_TYPE_AUDIO)
        assertSame(audio, sync.wrapRenderer(audio))
        val clock = FakeClock(false)
        val evaluator = Proxy.newProxyInstance(
            javaClass.classLoader, arrayOf(VideoFrameReleaseControl.FrameTimingEvaluator::class.java),
        ) { _, _, _ -> false } as VideoFrameReleaseControl.FrameTimingEvaluator
        val release = VideoFrameReleaseControl(ApplicationProvider.getApplicationContext(), evaluator, 0)
        release.setClock(clock)
        release.setPlaybackSpeed(2f)
        release.onStarted()
        val now = clock.elapsedRealtime() * 1_000
        val frame = VideoFrameReleaseControl.FrameReleaseInfo()
        // A frame 100 ms ahead at 2x is due in 50 ms, before a wall-clock correction.
        for ((offset, expected) in listOf(0 to 50_000L, -25 to 75_000L, 1000 to -950_000L, 0 to 50_000L)) {
            sync.apply(offset)
            video.resetPosition(2_000_000, true)
            assertEquals(2_000_000L, resetTime)
            video.render(2_000_000, now)
            release.getFrameReleaseAction(2_100_000, 2_000_000, renderRealtime, 0, false, false, C.TIME_UNSET, 0, frame)
            assertEquals(expected, frame.earlyUs)
            val wake = video.getDurationToProgressUs(2_000_000, now)
            assertEquals(if (offset == 0) 900_000L else Renderer.DEFAULT_DURATION_TO_PROGRESS_US, wake)
        }
        release.onStopped()
    }
}
