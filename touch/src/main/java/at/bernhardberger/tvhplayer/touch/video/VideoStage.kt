@file:androidx.media3.common.util.UnstableApi

package at.bernhardberger.tvhplayer.touch.video

import android.content.res.AssetManager
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLContext
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES20
import android.opengl.GLES30
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import androidx.media3.common.C
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import at.bernhardberger.tvhplayer.settings.VideoScalingPreset
import at.bernhardberger.tvhplayer.video.ffmpeg.FfmpegVideoDecoder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

/** Touch's GL path. All EGL and texture state belongs to the GL thread. */
internal class VideoStage private constructor(
    assets: AssetManager,
    private val onWindowFailure: (Output) -> Unit,
    private val onSourcePassRefused: () -> Unit,
    private val onFirstSwap: (Output, Long, Long) -> Unit,
) {
    enum class Mode { BWDIF, WEAVE }

    data class CodecSource(val width: Int, val height: Int, val rate: Float, val mode: Mode)

    class Output(val surface: Surface)

    private data class WindowConfig(
        val surface: Surface?, val width: Int, val height: Int, val ready: Boolean,
        val preset: VideoScalingPreset, val split: Boolean,
    )

    private class Slot(val texture: Int, val framebuffer: Int) {
        var frame: Frame? = null
    }

    private class Frame(
        val slot: Slot, val epoch: Long, val ptsUs: Long, val mode: Mode, val topFirst: Boolean,
    ) {
        var previous: Slot? = null
        var following: Slot? = null
    }

    private data class CodecRelease(val timeNs: Long, val ptsUs: Long, val speed: Float, val epoch: Long)

    private val thread = HandlerThread("TouchVideoGL", Process.THREAD_PRIORITY_DISPLAY).apply { start() }
    private val gl = Handler(thread.looper)
    @Volatile private var closed = false
    private var display = EGL14.EGL_NO_DISPLAY
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var placeholder: EGLSurface = EGL14.EGL_NO_SURFACE
    private lateinit var codecTexture: SurfaceTexture
    lateinit var inputSurface: Surface
        private set
    private var externalTexture = 0
    private val planes = IntArray(3)
    private lateinit var externalImport: GlProgram
    private lateinit var planarImport: GlProgram
    private lateinit var draw: GlProgram
    private val scaler = PictureScaler(assets)
    @Volatile private var requestedWindow: WindowConfig? = null
    private var configuredWindow: WindowConfig? = null
    @Volatile private var refusedSourceSize: Pair<Int, Int>? = null

    private var codecSource: CodecSource? = null
    private var requestedCodecSource: CodecSource? = null
    @Volatile var requestedOutput: Output? = null
        private set
    private var output: Output? = null
    private var window: EGLSurface? = null
    private var windowWidth = 0
    private var windowHeight = 0
    private var windowMatchedSize = false
    private var warnedWindowSize = false
    private var windowFailures = 0
    private var terminalFailure = false
    private var reportedEpoch: Long? = null
    private var warned = false
    private var slots = emptyList<Slot>()
    private var slotIndex = 0
    private var last: Frame? = null
    private var lastPresented: Frame? = null
    private var lastField = false
    private var lastSwapTimeNs = Long.MIN_VALUE
    private var width = 0
    private var height = 0
    private var generation = 0
    private val playbackEpoch = AtomicLong()
    private val codecReleases = ArrayDeque<CodecRelease>()
    private val textureMatrix = FloatArray(16)
    private val windowSize = IntArray(2)

    private fun setUp() {
        display = GlUtil.getDefaultEglDisplay()
        context = GlUtil.createEglContext(EGL14.EGL_NO_CONTEXT, display, 3, GlUtil.EGL_CONFIG_ATTRIBUTES_RGBA_8888)
        placeholder = GlUtil.createFocusedPlaceholderEglSurface(context, display)
        externalImport = program(IMPORT_EXTERNAL).apply { setExternalTexturesRequireNearestSampling(true) }
        planarImport = program(IMPORT_PLANES)
        draw = program(DRAW)
        externalTexture = GlUtil.createExternalTexture()
        codecTexture = SurfaceTexture(externalTexture).apply {
            setOnFrameAvailableListener({ guarded { importCodecPicture() } }, gl)
        }
        inputSurface = Surface(codecTexture)
        GLES20.glGenTextures(planes.size, planes, 0)
    }

    private fun program(fragment: String) = GlProgram(VERTEX, fragment).apply {
        setBufferAttribute("aPos", GlUtil.getNormalizedCoordinateBounds(), GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE)
    }

    private fun guarded(block: () -> Unit) {
        try {
            block()
        } catch (_: GlUtil.GlException) {
            failOutput()
        } catch (_: RuntimeException) {
            failOutput()
        }
    }

    private fun failOutput() {
        terminalFailure = true
        warnOnce()
        reportWindowFailure()
    }

    private fun reportWindowFailure() {
        val target = output?.takeIf { it === requestedOutput && it.surface.isValid } ?: return
        if (windowFailures < MAX_WINDOW_FAILURES) {
            windowFailures = MAX_WINDOW_FAILURES
            warnOnce()
            onWindowFailure(target)
        }
    }

    private fun warnOnce() {
        if (!warned) {
            warned = true
            Log.w(TAG, "Could not prepare or present a video picture")
        }
    }

    /** SurfaceHolder destruction must synchronously relinquish the EGL producer. */
    fun setOutput(surface: Surface?) {
        val old = requestedOutput
        if (old?.surface === surface) return
        val next = surface?.let(::Output)
        requestedOutput = next
        if (old != null) onGl {
            try {
                destroyWindow()
            } finally {
                output = null
                generation++
            }
        }
        if (next != null) gl.post {
            if (closed || requestedOutput !== next) return@post
            output = next
            windowFailures = 0
            reportedEpoch = null
            lastSwapTimeNs = Long.MIN_VALUE
            tryWindow()
        }
    }

    private fun tryWindow() {
        if (ensureWindow() == null) return
        // A holder resize while paused does not cause the decoder to run again.
        val shown = lastPresented?.takeIf { it.slot.frame === it && it.epoch == playbackEpoch.get() }
        val picture = shown ?: last
        if (picture != null) guarded {
            present(picture, shown != null && lastField, System.nanoTime(), redraw = shown != null)
        }
    }

    fun setWindow(
        surface: Surface?, width: Int, height: Int, ready: Boolean, preset: VideoScalingPreset, split: Boolean,
    ) {
        val next = WindowConfig(surface, width, height, ready, preset, split)
        if (requestedWindow == next) return
        requestedWindow = next
        gl.post {
            if (closed || requestedWindow !== next) return@post
            guarded {
                scaler.retainFor(preset)
                configuredWindow = next
                tryWindow()
            }
        }
    }

    private fun windowConfig(target: Output): WindowConfig? {
        val config = configuredWindow ?: return null
        return config.takeIf {
            it === requestedWindow && target === requestedOutput && it.surface === target.surface &&
                it.ready && it.width > 0 && it.height > 0
        }
    }

    fun setCodecSource(source: CodecSource?) {
        if (requestedCodecSource == source) return
        requestedCodecSource = source
        gl.post {
            if (closed || codecSource == source) return@post
            val dimensionsChanged = codecSource?.width != source?.width || codecSource?.height != source?.height
            val modeChanged = codecSource?.mode != source?.mode
            codecSource = source
            if (!dimensionsChanged && !modeChanged) return@post
            clearHistory()
            if (dimensionsChanged && source != null && source.width > 0 && source.height > 0) {
                guarded { codecTexture.setDefaultBufferSize(source.width, source.height) }
            }
        }
    }

    fun resetPictures() {
        playbackEpoch.incrementAndGet()
        gl.post { clearHistory() }
    }

    fun isCurrent(target: Output, epoch: Long) = requestedOutput === target && playbackEpoch.get() == epoch

    fun currentEpoch() = playbackEpoch.get()

    /** Both this release marker and resetPictures are called on the playback thread. */
    fun expectCodecPicture(releaseTimeNs: Long, ptsUs: Long, speed: Float) {
        val epoch = playbackEpoch.get()
        gl.post {
            if (closed) return@post
            if (codecReleases.size == MAX_CODEC_RELEASES) codecReleases.removeFirst()
            codecReleases.addLast(CodecRelease(releaseTimeNs, ptsUs, speed, epoch))
        }
    }

    fun close() {
        if (closed) return
        closed = true
        requestedOutput = null
        gl.post {
            try {
                cleanUp()
            } finally {
                thread.quitSafely()
            }
        }
    }

    /** Waits only for EGL ownership changes, never for a scheduled future field. */
    private fun onGl(block: () -> Unit) {
        val done = CountDownLatch(1)
        if (gl.post {
                try {
                    guarded(block)
                } finally {
                    done.countDown()
                }
            }
        ) done.await()
    }

    private fun cleanUp() {
        if (::inputSurface.isInitialized) inputSurface.release()
        if (::codecTexture.isInitialized) codecTexture.release()
        // Destroying the context releases its programs, textures and FBOs.
        if (display != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            window?.let { EGL14.eglDestroySurface(display, it) }
            if (placeholder != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, placeholder)
            if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
            EGL14.eglTerminate(display)
        }
    }

    private fun destroyWindow() {
        val old = window ?: return
        window = null
        try {
            GlUtil.focusEglSurface(display, context, placeholder, 1, 1)
        } finally {
            EGL14.eglDestroySurface(display, old)
        }
    }

    private fun ensureWindow(): EGLSurface? {
        if (terminalFailure) {
            reportWindowFailure()
            return null
        }
        val target = output?.takeIf { it === requestedOutput && it.surface.isValid } ?: return null
        val config = windowConfig(target) ?: return null
        if (windowFailures >= MAX_WINDOW_FAILURES) return null
        window?.let {
            if (windowWidth == config.width && windowHeight == config.height) return it
            // Disconnect the old EGL producer so its already dequeued buffer cannot be redrawn.
            destroyWindow()
        }
        try {
            return GlUtil.createEglSurface(display, target.surface, C.COLOR_TRANSFER_SDR, false).also {
                window = it
                windowWidth = config.width
                windowHeight = config.height
                windowMatchedSize = false
            }
        } catch (_: GlUtil.GlException) {
            retryWindow(target)
            return null
        }
    }

    private fun retryWindow(target: Output) {
        if (target !== requestedOutput || !target.surface.isValid) return
        if (windowFailures + 1 >= MAX_WINDOW_FAILURES) {
            reportWindowFailure()
        } else {
            windowFailures++
            // Also retry when paused and no further pictures will arrive.
            gl.postDelayed({
                if (!closed && target === requestedOutput && window == null) guarded(::tryWindow)
            }, WINDOW_RETRY_MS)
        }
    }

    private fun importCodecPicture() {
        if (closed) return
        // Always release queued codec images, even if there is currently no screen.
        codecTexture.updateTexImage()
        val timestamp = codecTexture.timestamp
        // The SurfaceTexture time is the release timestamp supplied to MediaCodec, not the
        // seek position. An image already queued to the producer can survive codec flush.
        val release = codecReleases.firstOrNull { it.timeNs == timestamp } ?: return
        while (codecReleases.removeFirst() !== release) Unit
        val epoch = release.epoch
        // If Media3 snap-adjusted two releases on opposite sides of the reset to the same
        // vsync, the timestamp cannot identify either buffer. Reject both.
        if (codecReleases.any { it.timeNs == timestamp && it.epoch != epoch }) {
            codecReleases.removeAll { it.timeNs == timestamp }
            return
        }
        if (epoch != playbackEpoch.get()) return
        val source = codecSource ?: return
        val w = source.width
        val h = source.height
        val bwdif = source.mode == Mode.BWDIF
        accept(w, h, timestamp, release.ptsUs, release.speed, epoch, source.mode, topFirst = true,
            rate = source.rate * release.speed) {
            codecTexture.getTransformMatrix(textureMatrix)
            removeCropInset(textureMatrix, 0, 12, w)
            removeCropInset(textureMatrix, 5, 13, h)
            externalImport.use()
            externalImport.setSamplerTexIdUniform("uExt", externalTexture, 0)
            externalImport.setFloatsUniform("uTexMatrix", textureMatrix)
            externalImport.setFloatUniform("uHeight", h.toFloat())
            externalImport.setFloatUniform("uFields", if (bwdif) 1f else 0f)
            externalImport.bindAttributesAndUniforms()
        }
    }

    /** SurfaceTexture insets crops for bilinear filtering; sample the actual lines instead. */
    private fun removeCropInset(matrix: FloatArray, scaleIndex: Int, offsetIndex: Int, visible: Int) {
        val scale = matrix[scaleIndex]
        for (alignment in ALIGNMENTS) {
            val allocation = (visible + alignment - 1) / alignment * alignment
            for (inset in INSETS) {
                if (abs(abs(scale) - (visible - 2 * inset) / allocation) < 1e-5f) {
                    val exact = visible.toFloat() / allocation * if (scale < 0) -1 else 1
                    matrix[offsetIndex] += (scale - exact) / 2f
                    matrix[scaleIndex] = exact
                    return
                }
            }
        }
    }

    /** Takes ownership, also if no screen is attached or the stage is closing. */
    fun submitPlanes(
        picture: FfmpegVideoDecoder.Picture, timeNs: Long, speed: Float, epoch: Long, mode: Mode, rate: Float,
        formatRange: Int?,
    ) {
        if (closed || !gl.post {
                try {
                    if (!closed && epoch == playbackEpoch.get()) {
                        guarded {
                            // The decoder switch can reach GL before the app's setCodecSource(null).
                            // Drop codec history before the first planar picture, not after it.
                            if (codecSource != null) {
                                codecSource = null
                                clearHistory()
                            }
                            importPlanarPicture(picture, timeNs, speed, epoch, mode, rate, formatRange)
                        }
                    }
                } finally {
                    picture.release()
                }
            }
        ) picture.release()
    }

    private fun importPlanarPicture(
        picture: FfmpegVideoDecoder.Picture, timeNs: Long, speed: Float, epoch: Long, mode: Mode, rate: Float,
        formatRange: Int?,
    ) {
        val data = picture.yuvPlanes ?: return
        val strides = picture.yuvStrides ?: return
        val w = picture.width
        val h = picture.height
        accept(w, h, timeNs, picture.timeUs, speed, epoch, mode, picture.topFieldFirst, rate) {
            GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1)
            try {
                for (i in planes.indices) {
                    GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + i)
                    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, planes[i])
                    GLES20.glPixelStorei(GLES30.GL_UNPACK_ROW_LENGTH, strides[i])
                    GLES20.glTexSubImage2D(
                        GLES20.GL_TEXTURE_2D, 0, 0, 0, if (i == 0) w else (w + 1) / 2,
                        if (i == 0) h else (h + 1) / 2, GLES30.GL_RED, GLES20.GL_UNSIGNED_BYTE, data[i],
                    )
                }
            } finally {
                GLES20.glPixelStorei(GLES30.GL_UNPACK_ROW_LENGTH, 0)
                GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 4)
            }
            planarImport.use()
            planarImport.setSamplerTexIdUniform("uY", planes[0], 0)
            planarImport.setSamplerTexIdUniform("uU", planes[1], 1)
            planarImport.setSamplerTexIdUniform("uV", planes[2], 2)
            planarImport.setFloatUniform("uWidth", w.toFloat())
            planarImport.setFloatUniform("uHeight", h.toFloat())
            planarImport.setFloatUniform("uFields", if (picture.interlaced) 1f else 0f)
            planarImport.setFloatsUniform("uRange", planarColorRange(picture.colorRange, formatRange))
            planarImport.setFloatsUniform("uMatrix", planarColorMatrix(picture.colorspace))
            planarImport.bindAttributesAndUniforms()
        }
    }

    private inline fun accept(
        w: Int, h: Int, timeNs: Long, ptsUs: Long, speed: Float, epoch: Long,
        mode: Mode, topFirst: Boolean, rate: Float, import: () -> Unit,
    ) {
        if (terminalFailure || w <= 0 || h <= 0 || epoch != playbackEpoch.get()) return
        // The first paused picture may arrive before the holder's surface is ready. Keep
        // its texture offscreen so attaching a window doesn't require another decoded frame.
        if (output != null && (output !== requestedOutput || windowFailures >= MAX_WINDOW_FAILURES)) return
        val hasWindow = ensureWindow() != null
        if (!hasWindow && last?.epoch == epoch) return
        configure(w, h)
        val delta = last?.let { pictureIntervalNs(it.ptsUs, ptsUs, speed) }
        if (last != null && delta == null) clearHistory()
        val slot = slots[slotIndex]
        slotIndex = (slotIndex + 1) % slots.size
        val picture = Frame(slot, epoch, ptsUs, mode, topFirst)
        slot.frame = picture
        GlUtil.focusFramebufferUsingCurrentContext(slot.framebuffer, w, h)
        GLES20.glDisable(GLES20.GL_BLEND)
        import()
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GlUtil.checkGlError()
        picture.previous = last?.slot
        last?.following = slot
        last = picture
        if (!hasWindow) return

        // Allow the following picture to arrive before drawing the missing lines. At a paused
        // first frame or stream tail, the current picture substitutes for the absent neighbour.
        val interval = if (mode == Mode.BWDIF) {
            delta ?: rate.takeIf { it.isFinite() && it in 5f..125f }?.let { (1_000_000_000.0 / it).toLong() }
        } else null
        val lookahead = interval?.let { (it + 5_000_000L).coerceIn(13_000_000L, 75_000_000L) } ?: 0L
        val atNs = timeNs + lookahead
        later(picture, atNs, second = false)
        if (interval != null) {
            later(picture, atNs + interval / 2, second = true)
        }
    }

    private fun later(frame: Frame, atNs: Long, second: Boolean) {
        val expectedGeneration = generation
        val waitMs = (atNs - RELEASE_LEAD_NS - System.nanoTime()) / 1_000_000
        gl.postDelayed({
            if (!closed && generation == expectedGeneration && frame.slot.frame === frame &&
                atNs > lastSwapTimeNs &&
                (System.nanoTime() - atNs <= MAX_LATE_NS || !second && reportedEpoch != frame.epoch)
            ) guarded { present(frame, second, atNs) }
        }, maxOf(0L, waitMs))
    }

    private fun present(frame: Frame, second: Boolean, atNs: Long, redraw: Boolean = false) {
        val target = output ?: return
        if (terminalFailure || !isCurrent(target, frame.epoch)) return
        val config = windowConfig(target) ?: return
        var surface = window ?: return
        while (true) {
            check(EGL14.eglMakeCurrent(display, surface, surface, context))
            if (!EGL14.eglQuerySurface(display, surface, EGL14.EGL_WIDTH, windowSize, 0) ||
                !EGL14.eglQuerySurface(display, surface, EGL14.EGL_HEIGHT, windowSize, 1)
            ) {
                destroyWindow()
                retryWindow(target)
                return
            }
            if (windowSize[0] == config.width && windowSize[1] == config.height) {
                windowMatchedSize = true
                break
            }
            if (!windowMatchedSize) {
                // A fresh window can legitimately disagree with the holder. Keep drawing.
                if (!warnedWindowSize) {
                    warnedWindowSize = true
                    Log.w(TAG, "EGL window size differs from the holder size; using the EGL size")
                }
                break
            }
            destroyWindow()
            if (requestedWindow !== config) return
            surface = ensureWindow() ?: return
        }
        val outW = windowSize[0]
        val outH = windowSize[1]
        val scaled = scalingApplies(config.preset, width, height, outW, outH)
        val source = when {
            frame.mode == Mode.WEAVE -> frame.slot.texture
            scaled && canScaleSource(width, height) -> renderSource(frame, second)
            else -> null
        }
        if (!scaled || source == null || !scaler.draw(config.preset, source, width, height, outW, outH, config.split)) {
            GlUtil.focusFramebufferUsingCurrentContext(0, outW, outH)
            drawPicture(frame, second, source)
        }
        if (!isCurrent(target, frame.epoch) || requestedWindow !== config) return
        EGLExt.eglPresentationTimeANDROID(display, surface, atNs)
        if (!EGL14.eglSwapBuffers(display, surface)) {
            destroyWindow()
            retryWindow(target)
        } else {
            windowFailures = 0
            if (!redraw) lastSwapTimeNs = atNs
            lastPresented = frame
            lastField = second
            if (reportedEpoch != frame.epoch && isCurrent(target, frame.epoch)) {
                reportedEpoch = frame.epoch
                onFirstSwap(target, frame.epoch, SystemClock.elapsedRealtime())
            }
        }
    }

    private fun renderSource(frame: Frame, second: Boolean): Int? {
        try {
            val source = scaler.sourceTarget(width, height)
            source.focus()
            drawPicture(frame, second)
            return source.texture.id
        } catch (_: GlUtil.GlException) {
            refuseSourcePass()
        } catch (_: RuntimeException) {
            refuseSourcePass()
        }
        return null
    }

    private fun refuseSourcePass() {
        refusedSourceSize = width to height
        Log.w(TAG, "Source-size deinterlacing pass unavailable; using compositor scaling")
        // Keep drawing the baseline window pass until the source-size buffer takes effect.
        onSourcePassRefused()
    }

    fun canScaleSource(width: Int, height: Int): Boolean =
        refusedSourceSize?.let { it.first != width || it.second != height } ?: true

    private fun drawPicture(frame: Frame, second: Boolean, woven: Int? = null) {
        draw.use()
        val current = frame.slot.texture
        val previous = frame.previous?.texture ?: current
        val following = frame.following?.texture ?: current
        draw.setSamplerTexIdUniform("uPrev", previous, 0)
        draw.setSamplerTexIdUniform("uCur", woven ?: current, 1)
        draw.setSamplerTexIdUniform("uNext", following, 2)
        draw.setSamplerTexIdUniform("uPrev2", if (second) current else previous, 3)
        draw.setSamplerTexIdUniform("uNext2", if (second) following else current, 4)
        draw.setFloatUniform("uHeight", height.toFloat())
        draw.setFloatUniform("uBwdif", if (frame.mode == Mode.BWDIF && woven == null) 1f else 0f)
        draw.setFloatUniform("uKeepParity", if (frame.topFirst xor second) 0f else 1f)
        draw.bindAttributesAndUniforms()
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GlUtil.checkGlError()
    }

    private fun configure(w: Int, h: Int) {
        if (w == width && h == height) return
        clearHistory()
        slots.forEach {
            GlUtil.deleteFbo(it.framebuffer)
            GlUtil.deleteTexture(it.texture)
        }
        slots = List(5) {
            val texture = GlUtil.createTexture(w, h, false)
            Slot(texture, GlUtil.createFboForTexture(texture))
        }
        for (i in planes.indices) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, planes[i])
            GLES20.glTexImage2D(
                GLES20.GL_TEXTURE_2D, 0, GLES30.GL_R8, if (i == 0) w else (w + 1) / 2,
                if (i == 0) h else (h + 1) / 2, 0, GLES30.GL_RED, GLES20.GL_UNSIGNED_BYTE, null,
            )
        }
        width = w
        height = h
    }

    private fun clearHistory() {
        generation++
        last = null
        lastPresented = null
        lastSwapTimeNs = Long.MIN_VALUE
        slots.forEach { it.frame = null }
    }

    companion object {
        fun create(
            assets: AssetManager,
            onWindowFailure: (Output) -> Unit,
            onSourcePassRefused: () -> Unit,
            onFirstSwap: (Output, Long, Long) -> Unit,
            onReady: (VideoStage?) -> Unit,
        ): VideoStage = VideoStage(assets, onWindowFailure, onSourcePassRefused, onFirstSwap).also { stage ->
            stage.gl.post {
                if (stage.closed) return@post
                val ready = try {
                    stage.setUp()
                    true
                } catch (_: GlUtil.GlException) {
                    false
                } catch (_: RuntimeException) {
                    false
                }
                if (!ready) stage.warnOnce()
                if (!stage.closed) onReady(stage.takeIf { ready })
                if (!ready) stage.close()
            }
        }

        private const val TAG = "TouchVideoStage"
        // Submit shortly before the intended timestamp, after the one-frame lookahead
        // has had a chance to acquire the adjacent codec picture.
        private const val RELEASE_LEAD_NS = 4_000_000L
        private const val MAX_LATE_NS = 16_000_000L
        private const val MAX_WINDOW_FAILURES = 3
        private const val WINDOW_RETRY_MS = 20L
        private const val MAX_CODEC_RELEASES = 32
        private val ALIGNMENTS = intArrayOf(1, 2, 8, 16, 32, 64, 128, 256)
        private val INSETS = floatArrayOf(0f, 0.5f, 1f)

        private const val VERTEX = """
attribute vec4 aPos;
varying vec2 vTex;
void main() {
  gl_Position = aPos;
  vTex = aPos.xy * 0.5 + 0.5;
}
"""

        // History row 0 is the bottom. Interlaced chroma is interpolated within each field.
        private const val IMPORT_EXTERNAL = """#extension GL_OES_EGL_image_external : require
precision highp float;
uniform samplerExternalOES uExt;
uniform mat4 uTexMatrix;
uniform float uHeight;
uniform float uFields;
varying vec2 vTex;

vec3 at(float line) {
  float l = clamp(line, 0.0, uHeight - 1.0);
  return texture2D(uExt, (uTexMatrix * vec4(vTex.x, (uHeight - 0.5 - l) / uHeight, 0.0, 1.0)).xy).rgb;
}
float y709(vec3 c) { return dot(c, vec3(0.2126, 0.7152, 0.0722)); }

void main() {
  if (uFields < 0.5) {
    gl_FragColor = texture2D(uExt, (uTexMatrix * vec4(vTex, 0.0, 1.0)).xy);
    return;
  }
  float line = uHeight - 1.0 - floor(vTex.y * uHeight);
  vec3 here = at(line);
  float parity = mod(line, 2.0);
  float field = floor(line / 2.0);
  float pos = (field - 0.25 - 0.5 * parity) / 2.0;
  float k = floor(pos);
  float last = max(parity, 2.0 * floor((ceil(uHeight * 0.5) - 1.0 - parity) * 0.5) + parity);
  vec3 a = at(2.0 * clamp(2.0 * k + parity, parity, last));
  vec3 b = at(2.0 * clamp(2.0 * (k + 1.0) + parity, parity, last));
  vec3 chroma = mix(a - y709(a), b - y709(b), pos - k);
  gl_FragColor = vec4(clamp(y709(here) + chroma, 0.0, 1.0), 1.0);
}
"""

        private const val IMPORT_PLANES = """
precision highp float;
uniform sampler2D uY;
uniform sampler2D uU;
uniform sampler2D uV;
uniform float uWidth;
uniform float uHeight;
uniform float uFields;
uniform vec4 uRange;
uniform vec4 uMatrix;
varying vec2 vTex;

vec2 chromaAt(float u, float row) {
  float rows = ceil(uHeight * 0.5);
  vec2 p = vec2(u, (clamp(row, 0.0, rows - 1.0) + 0.5) / rows);
  return vec2(texture2D(uU, p).r, texture2D(uV, p).r);
}

void main() {
  float line = uHeight - 1.0 - floor(vTex.y * uHeight);
  float y = texture2D(uY, vec2(vTex.x, (line + 0.5) / uHeight)).r;
  float u = vTex.x + 0.5 / uWidth;
  vec2 c;
  if (uFields > 0.5) {
    float parity = mod(line, 2.0);
    float field = floor(line / 2.0);
    float pos = (field - 0.25 - 0.5 * parity) / 2.0;
    float k = floor(pos);
    float last = max(parity, 2.0 * floor((ceil(uHeight * 0.5) - 1.0 - parity) * 0.5) + parity);
    c = mix(chromaAt(u, clamp(2.0 * k + parity, parity, last)),
            chromaAt(u, clamp(2.0 * (k + 1.0) + parity, parity, last)), pos - k);
  } else {
    float pos = (line - 0.5) / 2.0;
    float k = floor(pos);
    c = mix(chromaAt(u, k), chromaAt(u, k + 1.0), pos - k);
  }
  y = (y - uRange.x) * uRange.z;
  c = (c - uRange.y) * uRange.w;
  vec3 rgb = vec3(y + uMatrix.x * c.y, y + dot(uMatrix.yz, c), y + uMatrix.w * c.x);
  gl_FragColor = vec4(clamp(rgb, 0.0, 1.0), 1.0);
}
"""

        // BWDIF port of FFmpeg libavfilter/vf_bwdif.c (LGPL-2.1-or-later).
        // Copyright (C) 2016 Thomas Mundt; based on YADIF by Michael Niedermayer and James Darnley.
        // Uses the Weston 3 Field Deinterlacing Filter, Copyright (C) 2012 British Broadcasting
        // Corporation, algorithm by Jim Easterbrook, based on the process by Martin Weston.
        private const val DRAW = """
precision highp float;
uniform sampler2D uPrev;
uniform sampler2D uCur;
uniform sampler2D uNext;
uniform sampler2D uPrev2;
uniform sampler2D uNext2;
uniform float uHeight;
uniform float uBwdif;
uniform float uKeepParity;
varying vec2 vTex;

vec2 uvAt(float line) {
  float l = clamp(line, 0.0, uHeight - 1.0);
  return vec2(vTex.x, (uHeight - 0.5 - l) / uHeight);
}

vec3 other(float line) {
  return texture2D(uPrev2, uvAt(line)).rgb + texture2D(uNext2, uvAt(line)).rgb;
}

vec3 bwdif(float line, float up, float down, vec3 c, vec3 e) {
  vec3 p2 = texture2D(uPrev2, uvAt(line)).rgb;
  vec3 n2 = texture2D(uNext2, uvAt(line)).rgb;
  vec3 d = 0.5 * (p2 + n2);
  vec3 td0 = abs(p2 - n2);
  vec3 td1 = 0.5 * (abs(texture2D(uPrev, uvAt(up)).rgb - c) + abs(texture2D(uPrev, uvAt(down)).rgb - e));
  vec3 td2 = 0.5 * (abs(texture2D(uNext, uvAt(up)).rgb - c) + abs(texture2D(uNext, uvAt(down)).rgb - e));
  vec3 diff = max(0.5 * td0, max(td1, td2));
  vec3 moving = step(0.5 / 255.0, diff);
  vec3 o2 = other(line - 2.0);
  vec3 o3 = other(line + 2.0);
  vec3 b = 0.5 * o2 - c;
  vec3 f = 0.5 * o3 - e;
  vec3 dc = d - c;
  vec3 de = d - e;
  vec3 maxv = max(max(de, dc), min(b, f));
  vec3 minv = min(min(de, dc), max(b, f));
  // FFmpeg's filter_edge: the outermost lines have no lines beyond them.
  float border = min(line, uHeight - 1.0 - line);
  if (border > 1.5) diff = max(max(diff, minv), -maxv);
  if (border < 3.5) return mix(d, clamp(0.5 * (c + e), d - diff, d + diff), moving);
  vec3 wide = texture2D(uCur, uvAt(up - 2.0)).rgb + texture2D(uCur, uvAt(down + 2.0)).rgb;
  vec3 high = 0.25 * (5570.0 * (p2 + n2) - 3801.0 * (o2 + o3) + 1016.0 * (other(line - 4.0) + other(line + 4.0)));
  vec3 full = (high + 4309.0 * (c + e) - 213.0 * wide) / 8192.0;
  vec3 spatial = (5077.0 * (c + e) - 981.0 * wide) / 8192.0;
  vec3 value = mix(spatial, full, step(td0 + 0.0001, abs(c - e)));
  return clamp(mix(d, clamp(value, d - diff, d + diff), moving), 0.0, 1.0);
}

void main() {
  if (uBwdif < 0.5) {
    gl_FragColor = texture2D(uCur, vTex);
    return;
  }
  float line = uHeight - 1.0 - floor(vTex.y * uHeight);
  if (abs(mod(line, 2.0) - uKeepParity) < 0.5) {
    gl_FragColor = texture2D(uCur, uvAt(line));
    return;
  }
  float up = line < 0.5 ? line + 1.0 : line - 1.0;
  float down = line > uHeight - 1.5 ? line - 1.0 : line + 1.0;
  vec3 c = texture2D(uCur, uvAt(up)).rgb;
  vec3 e = texture2D(uCur, uvAt(down)).rgb;
  gl_FragColor = vec4(bwdif(line, up, down, c, e), 1.0);
}
"""
    }
}
