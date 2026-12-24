@file:androidx.media3.common.util.UnstableApi

package at.bernhardberger.tvhplayer.playback

import android.os.Handler
import androidx.media3.common.C
import androidx.media3.exoplayer.ForwardingRenderer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RenderersFactory
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.metadata.MetadataOutput
import androidx.media3.exoplayer.text.TextOutput
import androidx.media3.exoplayer.video.VideoRendererEventListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val MICROS_PER_MILLI = 1_000L

/** One correction shared by the player's video renderers and the playback options panel. */
class PlaybackAudioSync {
    private val offset = MutableStateFlow(0)
    val millis = offset.asStateFlow()

    internal fun apply(millis: Int) {
        offset.value = millis
    }

    fun wrap(factory: RenderersFactory): RenderersFactory = object : RenderersFactory {
        override fun createRenderers(
            handler: Handler, video: VideoRendererEventListener, audio: AudioRendererEventListener,
            text: TextOutput, metadata: MetadataOutput,
        ): Array<Renderer> = factory.createRenderers(handler, video, audio, text, metadata).also { renderers ->
            for (index in renderers.indices) renderers[index] = wrapRenderer(renderers[index])
        }

        override fun createSecondaryRenderer(
            renderer: Renderer, handler: Handler, video: VideoRendererEventListener, audio: AudioRendererEventListener,
            text: TextOutput, metadata: MetadataOutput,
        ): Renderer? = factory.createSecondaryRenderer(
            (renderer as? TimedVideo)?.original ?: renderer, handler, video, audio, text, metadata,
        )?.let(::wrapRenderer)
    }

    internal fun wrapRenderer(renderer: Renderer): Renderer =
        if (renderer.trackType == C.TRACK_TYPE_VIDEO) TimedVideo(renderer) else renderer

    private inner class TimedVideo(val original: Renderer) : ForwardingRenderer(original) {
        override fun handleMessage(messageType: Int, message: Any?) {
            // MediaCodecVideoRenderer casts the recipient to its concrete type.
            val recipient = if (messageType == Renderer.MSG_TRANSFER_RESOURCES && message is TimedVideo) {
                message.original
            } else message
            super.handleMessage(messageType, recipient)
        }

        override fun render(positionUs: Long, elapsedRealtimeUs: Long) {
            // Media3 subtracts elapsed time from the frame's remaining time after speed
            // scaling. Advance the picture for positive offsets, leaving the audio clock
            // (including passthrough) and the position used for keyframe skips untouched.
            val leadUs = offset.value * MICROS_PER_MILLI
            super.render(positionUs, elapsedRealtimeUs - leadUs)
        }

        override fun getDurationToProgressUs(positionUs: Long, elapsedRealtimeUs: Long): Long {
            // Media3 rebases predicted wakeups to the unadjusted loop start. Use its
            // normal render cadence during correction to avoid undoing the offset.
            return if (offset.value != 0 && state == Renderer.STATE_STARTED) {
                Renderer.DEFAULT_DURATION_TO_PROGRESS_US
            } else super.getDurationToProgressUs(positionUs, elapsedRealtimeUs)
        }
    }
}
