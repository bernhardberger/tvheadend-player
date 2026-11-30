@file:androidx.media3.common.util.UnstableApi

package at.bernhardberger.tvhplayer.touch.video

import android.content.res.AssetManager
import android.opengl.GLES20.*
import android.opengl.GLES30.GL_RGBA16F
import android.opengl.GLES30.glTexStorage2D
import android.util.Log
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import at.bernhardberger.tvhplayer.settings.VideoScalingPreset
import at.bernhardberger.tvhplayer.settings.VideoScalingPreset.*
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sin

/** Optional scaler. Everything except the process-wide RAVU refusal belongs to the GL thread. */
internal class PictureScaler(private val assets: AssetManager) {
    private var lanczosRefused = false
    private var gsrRefused = false
    private var intermediate: ScalingTarget? = null
    private var source: ScalingTarget? = null
    private var network: LumaNet? = null
    private var weights: ScalingTexture? = null
    private val lanczos by lazy { scalingProgram(LANCZOS) }
    private val gsr by lazy {
        scalingProgram(assets.open("video/gsr1-tuned.glsl").bufferedReader().use { it.readText() }, version = 310)
    }
    private val plain by lazy { scalingProgram(PLAIN) }
    private val size = FloatArray(2)
    private val horizontal = floatArrayOf(1f, 0f)
    private val vertical = floatArrayOf(0f, 1f)

    fun sourceTarget(width: Int, height: Int): ScalingTarget =
        matchingTarget(source, width, height).also { source = it }

    fun retainFor(preset: VideoScalingPreset) {
        if (preset != ENHANCED) forgetNetwork()
        if (preset == DEVICE || preset == CRISP || preset == SHARP) {
            intermediate?.release()
            intermediate = null
        }
        if (preset == DEVICE) {
            source?.release()
            source = null
        }
    }

    /** Returns false for the stage's known-good bilinear draw. Never swaps the window itself. */
    fun draw(preset: VideoScalingPreset, texture: Int, width: Int, height: Int, outW: Int, outH: Int, split: Boolean): Boolean {
        while (true) {
            val candidate = scalingCandidate(preset, height, ravuRefused.get(), lanczosRefused, gsrRefused)
            if (candidate == DEVICE) return false
            if (candidate != ENHANCED && network != null) forgetNetwork()
            val doubled = if (candidate == ENHANCED) doubled(texture, width, height) ?: continue else null
            try {
                if (candidate == NATURAL || candidate == ENHANCED) {
                    val input = doubled?.texture?.id ?: texture
                    val inputW = doubled?.width ?: width
                    val inputH = doubled?.height ?: height
                    val half = matchingTarget(intermediate, outW, inputH).also { intermediate = it }
                    half.focus()
                    lanczos(input, inputW, inputH, horizontal)
                    drawWindow(texture, outW, outH, split) { lanczos(half.texture.id, outW, inputH, vertical) }
                } else {
                    drawWindow(texture, outW, outH, split) {
                        drawScaling(gsr, texture) {
                            it.setFloatsUniform("uSize", dimensions(width, height))
                            it.setFloatUniform("uStrength", if (candidate == CRISP) 1.25f else 1.75f)
                        }
                    }
                }
                return true
            } catch (_: GlUtil.GlException) {
                refuse(candidate)
            } catch (_: RuntimeException) {
                refuse(candidate)
            } catch (_: IOException) {
                refuse(candidate)
            }
        }
    }

    private fun doubled(texture: Int, width: Int, height: Int): ScalingTarget? {
        try {
            var current = network
            if (current == null || current.width != width || current.height != height) {
                forgetNetwork()
                current = LumaNet(assets, width, height)
                network = current
            }
            return current.draw(texture)
        } catch (_: GlUtil.GlException) {
            refuseNetwork()
        } catch (_: RuntimeException) {
            refuseNetwork()
        } catch (_: IOException) {
            refuseNetwork()
        }
        return null
    }

    private fun forgetNetwork() {
        network?.release()
        network = null
    }

    private fun refuseNetwork() {
        forgetNetwork()
        if (ravuRefused.compareAndSet(false, true)) Log.w(TAG, "RAVU-lite unavailable; using Lanczos")
    }

    private fun refuse(candidate: VideoScalingPreset) {
        when (candidate) {
            ENHANCED, NATURAL -> {
                intermediate?.release()
                intermediate = null
                // The doubled input can fail an allocation that native-size Lanczos can make.
                if (candidate == ENHANCED) {
                    refuseNetwork()
                } else {
                    lanczosRefused = true
                    Log.w(TAG, "Lanczos unavailable; using bilinear")
                }
            }
            CRISP, SHARP -> {
                gsrRefused = true
                Log.w(TAG, "GSR unavailable; using Lanczos")
            }
            DEVICE -> Unit
        }
    }

    private inline fun drawWindow(texture: Int, width: Int, height: Int, split: Boolean, filtered: () -> Unit) {
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
        glViewport(0, 0, width, height)
        if (!split) {
            filtered()
            return
        }
        drawScaling(plain, texture) {}
        glEnable(GL_SCISSOR_TEST)
        try {
            glScissor(width / 2, 0, width - width / 2, height)
            filtered()
            // Same thin split marker as the trial.
            glScissor((width / 2 - 1).coerceAtLeast(0), 0, 2, height)
            glClearColor(1f, 1f, 1f, 1f)
            glClear(GL_COLOR_BUFFER_BIT)
        } finally {
            glDisable(GL_SCISSOR_TEST)
        }
    }

    private fun lanczos(texture: Int, width: Int, height: Int, axis: FloatArray) {
        val lut = weights ?: lanczosWeights().also { weights = it }
        drawScaling(lanczos, texture) {
            it.setSamplerTexIdUniform("uWeights", lut.id, 1)
            it.setFloatsUniform("uSize", dimensions(width, height))
            it.setFloatsUniform("uAxis", axis)
        }
    }

    private fun dimensions(width: Int, height: Int): FloatArray {
        size[0] = width.toFloat()
        size[1] = height.toFloat()
        return size
    }

    private fun lanczosWeights(): ScalingTexture {
        val phases = Array(256) { phase ->
            val fraction = (phase + 0.5) / 256
            val taps = DoubleArray(6) { tap ->
                val x = Math.PI * (tap - 2 - fraction)
                3 * sin(x) * sin(x / 3) / (x * x)
            }
            val sum = taps.sum()
            FloatArray(8) { if (it < 6) (taps[it] / sum).toFloat() else 0f }
        }
        val data = ByteBuffer.allocateDirect(256 * 2 * 16).order(ByteOrder.nativeOrder()).asFloatBuffer()
        for (row in 0..1) for (taps in phases) data.put(taps, row * 4, 4)
        data.flip()
        return ScalingTexture(256, 2, GL_RGBA16F, data = data)
    }

    private fun matchingTarget(current: ScalingTarget?, width: Int, height: Int): ScalingTarget {
        if (current?.width == width && current.height == height) return current
        val next = ScalingTarget(width, height)
        current?.release()
        return next
    }

    private companion object {
        val ravuRefused = AtomicBoolean()
        const val TAG = "TouchPictureScaler"
        const val PLAIN = """
uniform highp sampler2D uTex;
out vec4 color;
void main() { color = texture(uTex, vTex); }
"""
        // Separable Lanczos 3 with the trial's local anti-ringing clamp.
        const val LANCZOS = """
uniform highp sampler2D uTex;
uniform highp sampler2D uWeights;
uniform vec2 uSize;
uniform vec2 uAxis;
out vec4 color;
void main() {
  float size = dot(uSize, uAxis);
  float pos = dot(vTex, uAxis) * size - 0.5;
  float base = floor(pos);
  int phase = clamp(int(fract(pos) * 256.0), 0, 255);
  vec4 a = texelFetch(uWeights, ivec2(phase, 0), 0);
  vec2 b = texelFetch(uWeights, ivec2(phase, 1), 0).xy;
  vec2 first = mix(vTex, vec2((base - 1.5) / size), uAxis);
  vec2 stepUV = uAxis / size;
  vec3 c0 = texture(uTex, first).rgb;
  vec3 c1 = texture(uTex, first + stepUV).rgb;
  vec3 c2 = texture(uTex, first + 2.0 * stepUV).rgb;
  vec3 c3 = texture(uTex, first + 3.0 * stepUV).rgb;
  vec3 c4 = texture(uTex, first + 4.0 * stepUV).rgb;
  vec3 c5 = texture(uTex, first + 5.0 * stepUV).rgb;
  vec3 value = c0*a.x + c1*a.y + c2*a.z + c3*a.w + c4*b.x + c5*b.y;
  color = vec4(mix(value, clamp(value, min(c2,c3), max(c2,c3)), 0.8), 1.0);
}
"""
    }
}

internal fun scalingProgram(fragment: String, version: Int = 300): GlProgram = GlProgram(
    "#version $version es\nin vec4 aPos;\nout vec2 vTex;\n" +
        "void main() { gl_Position = aPos; vTex = aPos.xy * 0.5 + 0.5; }\n",
    "#version $version es\nprecision highp float;\nin vec2 vTex;\n$fragment",
).apply { setBufferAttribute("aPos", GlUtil.getNormalizedCoordinateBounds(), 4) }

internal inline fun drawScaling(program: GlProgram, input: Int, uniforms: (GlProgram) -> Unit) {
    program.use()
    program.setSamplerTexIdUniform("uTex", input, 0)
    uniforms(program)
    program.bindAttributesAndUniforms()
    glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)
    GlUtil.checkGlError()
}

internal class ScalingTexture(width: Int, height: Int, format: Int, data: java.nio.Buffer? = null) {
    val id: Int

    init {
        val names = IntArray(1)
        glGenTextures(1, names, 0)
        id = names[0]
        try {
            glBindTexture(GL_TEXTURE_2D, id)
            glTexStorage2D(GL_TEXTURE_2D, 1, format, width, height)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
            if (data != null) glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, width, height, GL_RGBA, GL_FLOAT, data)
            GlUtil.checkGlError()
        } catch (e: Exception) {
            release()
            throw e
        }
    }

    fun release() = glDeleteTextures(1, intArrayOf(id), 0)
}

internal class ScalingTarget(val width: Int, val height: Int, format: Int = android.opengl.GLES30.GL_RGBA8) {
    val texture = ScalingTexture(width, height, format)
    private val framebuffer: Int

    init {
        val names = IntArray(1)
        glGenFramebuffers(1, names, 0)
        framebuffer = names[0]
        try {
            glBindFramebuffer(GL_FRAMEBUFFER, framebuffer)
            glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, texture.id, 0)
            GlUtil.checkGlError()
            check(framebuffer != 0 && glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE)
        } catch (e: Exception) {
            release()
            throw e
        }
    }

    fun focus() {
        glBindFramebuffer(GL_FRAMEBUFFER, framebuffer)
        glViewport(0, 0, width, height)
    }

    fun release() {
        glDeleteFramebuffers(1, intArrayOf(framebuffer), 0)
        texture.release()
    }
}
