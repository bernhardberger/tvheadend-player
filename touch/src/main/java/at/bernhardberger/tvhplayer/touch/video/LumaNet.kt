@file:androidx.media3.common.util.UnstableApi

package at.bernhardberger.tvhplayer.touch.video

import android.content.res.AssetManager
import android.opengl.GLES30.GL_R8
import android.opengl.GLES30.GL_RGBA16F
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Runs the two passes of the bundled RAVU-lite-AR r3 asset. GL thread only. */
internal class LumaNet(assets: AssetManager, val width: Int, val height: Int) {
    private val targets = ArrayList<ScalingTarget>(3)
    private val programs = ArrayList<GlProgram>(3)
    private val luma: ScalingTarget
    private val phase: ScalingTarget
    private val doubled: ScalingTarget
    private val lut: ScalingTexture
    private val toLuma: GlProgram
    private val predict: GlProgram
    private val compose: GlProgram

    init {
        try {
            val source = assets.open("video/ravu-lite-ar-r3.glsl").bufferedReader().use { it.readText() }
            val textureHeader = "//!TEXTURE ravu_lite_lut3\n//!SIZE 13 288\n//!FORMAT rgba16f\n//!FILTER NEAREST\n"
            check(textureHeader in source)
            val first = source.substringAfter("//!COMPONENTS 4\n").substringBefore("//!DESC")
            val second = source.substringAfter("//!COMPONENTS 1\n").substringBefore("//!TEXTURE")
            check(first.startsWith("vec4 hook()") && second.startsWith("vec4 hook()"))
            luma = ScalingTarget(width, height, GL_R8).also(targets::add)
            phase = ScalingTarget(width, height, GL_RGBA16F).also(targets::add)
            doubled = ScalingTarget(width * 2, height * 2).also(targets::add)
            toLuma = scalingProgram(TO_LUMA).also(programs::add)
            predict = scalingProgram(
                """
uniform highp sampler2D uTex;
uniform highp sampler2D ravu_lite_lut3;
out vec4 color;
const vec2 srcSize = vec2($width.0, $height.0);
#define HOOKED_texOff(o) texture(uTex, vTex + vec2(o) / srcSize)
vec4 nearestWeight(highp sampler2D lut, vec2 p) {
    ivec2 size = textureSize(lut, 0);
    return texelFetch(lut, clamp(ivec2(p * vec2(size)), ivec2(0), size - 1), 0);
}
${first.replace("sqrt(L2)", "sqrt(max(L2, 0.0))").replace("texture(ravu_lite_lut3,", "nearestWeight(ravu_lite_lut3,")}
void main() { color = hook(); }
""",
            ).also(programs::add)
            // Select the predicted phase and put its luma detail back into the bilinear RGB.
            compose = scalingProgram(
                """
uniform highp sampler2D uTex;
uniform highp sampler2D uLuma;
uniform highp sampler2D uPhase;
out vec4 color;
const vec2 HOOKED_size = vec2($width.0, $height.0);
#define HOOKED_pos vTex
#define ravu_lite_int_texOff(o) texture(uPhase, vTex + vec2(o) / HOOKED_size)
$second
void main() {
    float detail = (hook().r - texture(uLuma, vTex).r) * 255.0 / 219.0;
    color = vec4(clamp(texture(uTex, vTex).rgb + detail, 0.0, 1.0), 1.0);
}
""",
            ).also(programs::add)
            lut = uploadLut(source.substringAfter(textureHeader).trim())
        } catch (e: Exception) {
            releasePasses()
            throw e
        }
    }

    fun draw(picture: Int): ScalingTarget {
        luma.focus()
        drawScaling(toLuma, picture) {}
        phase.focus()
        drawScaling(predict, luma.texture.id) { it.setSamplerTexIdUniform("ravu_lite_lut3", lut.id, 1) }
        doubled.focus()
        drawScaling(compose, picture) {
            it.setSamplerTexIdUniform("uLuma", luma.texture.id, 1)
            it.setSamplerTexIdUniform("uPhase", phase.texture.id, 2)
        }
        return doubled
    }

    fun release() {
        releasePasses()
        lut.release()
    }

    private fun releasePasses() {
        programs.forEach {
            try {
                it.delete()
            } catch (_: GlUtil.GlException) {
                // The failing pass is being discarded; keep cleaning up for the fallback.
            }
        }
        targets.forEach { it.release() }
    }

    private fun uploadLut(hex: String): ScalingTexture {
        val components = 13 * 288 * 4
        check(hex.length == components * 8)
        val bytes = ByteBuffer.wrap(hex.hexToByteArray()).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        val data = ByteBuffer.allocateDirect(components * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        data.put(bytes).flip()
        return ScalingTexture(13, 288, GL_RGBA16F, data = data)
    }

    private companion object {
        // RAVU-lite was trained on limited-range luma.
        const val TO_LUMA = """
uniform highp sampler2D uTex;
out vec4 color;
void main() {
    color = vec4(16.0 / 255.0 + 219.0 / 255.0 * dot(texture(uTex, vTex).rgb, vec3(0.2126, 0.7152, 0.0722)));
}
"""
    }
}
