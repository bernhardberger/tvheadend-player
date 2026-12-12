package at.bernhardberger.tvhplayer.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.tv.material3.MaterialTheme
import at.bernhardberger.tvheadend.sdk.core.ChannelIcon
import at.bernhardberger.tvheadend.sdk.core.ChannelId
import at.bernhardberger.tvhplayer.core.NEUTRAL_ACCENT_RGB
import at.bernhardberger.tvhplayer.core.detailsTintRgb
import at.bernhardberger.tvhplayer.core.logoGlowPixels
import at.bernhardberger.tvhplayer.images.ChannelAccents
import kotlin.math.roundToInt
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The app's channel colours. The default, for a composition outside the app, keeps them in memory only. */
val LocalChannelAccents = staticCompositionLocalOf { ChannelAccents() }

/**
 * The channel's own brand colour, taken from its picon.
 *
 * A stored colour is returned in the first frame. Otherwise this returns the neutral tint, samples
 * the picon and crossfades to its colour when it arrives, so cards never pop. Channels without an
 * icon keep the neutral tint. A caller that waits for [onSettled] instead gets the
 * colour without the crossfade.
 */
@Composable
fun rememberChannelAccent(
    piconPath: ChannelIcon?,
    channelId: ChannelId,
    onSettled: (() -> Unit)? = null,
): Color {
    val target = rememberChannelAccentTarget(piconPath, channelId, onSettled)
    return if (onSettled != null) target else animatedChannelAccent(target)
}

/** Share one lookup between the fading fill and the logo inked for its final colour. */
@Composable
internal fun rememberChannelAccentTarget(
    piconPath: ChannelIcon?,
    channelId: ChannelId,
    onSettled: (() -> Unit)? = null,
): Color {
    val context = LocalContext.current
    val accents = LocalChannelAccents.current
    val artwork = LocalArtworkContext.current
    val currentOnSettled by rememberUpdatedState(onSettled)
    // As the logo's: before a session its saved copy names the stored colour.
    val model by remember(artwork, piconPath) { derivedStateOf { piconPath?.let(artwork::logo) } }
    var rgb by remember(channelId) {
        mutableIntStateOf(model?.let(accents::stored) ?: NEUTRAL_ACCENT_RGB)
    }

    LaunchedEffect(channelId, model, accents) {
        rgb = model?.let { accents.stored(it) ?: accents.sample(context, it) } ?: NEUTRAL_ACCENT_RGB
        currentOnSettled?.invoke()
    }

    return Color(0xFF000000.toInt() or rgb)
}

@Composable
internal fun animatedChannelAccent(target: Color): Color =
    animateColorAsState(
        targetValue = target,
        animationSpec = tween(durationMillis = 320),
        label = "channelAccent",
    ).value

/**
 * The opaque backdrop for a programme without a picture: [logoGlowPixels], a soft glow from the
 * top right over the logo's ambient tint, at the same strength as a picture's tint. It is
 * baked once per colour and size off the main thread, at half the size and stretched smoothly,
 * so it costs a frame no more than a picture does. It is looked up or baked only once the colour
 * has settled. The theme background shows until then and remains the base if no usable logo
 * colour is found. The base shows while baking, and [onSettled] reports only a ready glow.
 * As [scrolled] goes to 1 the glow gives way to an even wash of the logo colour over the base.
 */
@Composable
internal fun ChannelLogoGlow(
    picon: ChannelIcon?,
    channelId: ChannelId,
    modifier: Modifier = Modifier,
    scrolled: () -> Float = { 0f },
    onSettled: (() -> Unit)? = null,
) {
    // The settled colour only: baking the accent's crossfade would bake every frame of it.
    var accentSettled by remember(channelId, picon) { mutableStateOf(false) }
    val accent = rememberChannelAccent(picon, channelId, onSettled = { accentSettled = true })
    val accentRgb = accent.toArgb() and 0xffffff
    val background = if (accentSettled && accentRgb != NEUTRAL_ACCENT_RGB) {
        Color(0xFF000000.toInt() or detailsTintRgb(accentRgb))
    } else {
        MaterialTheme.colorScheme.background
    }
    val samplingContext = LocalArtworkSamplingContext.current
    var size by remember { mutableStateOf(IntSize.Zero) }
    val key = LogoGlowKey(accentRgb, background.toArgb() and 0xffffff,
        (size.width / LogoGlowScale).coerceAtLeast(1), (size.height / LogoGlowScale).coerceAtLeast(1))
    // Kept with the key it was baked for: a glow of a colour not yet settled, or of an earlier
    // colour or size, is neither shown nor reported. A logo changed in place keeps its old colour
    // until the new one is sampled, so the key alone would still match.
    val produced by produceState<Pair<LogoGlowKey, ImageBitmap>?>(
        null, key, accentSettled, size != IntSize.Zero, samplingContext,
    ) {
        if (accentSettled && size != IntSize.Zero) {
            value = key to (LogoGlows[key] ?: LogoGlows.bake(key, samplingContext))
        }
    }
    val glow = produced?.takeIf { accentSettled && it.first == key }?.second
    val currentOnSettled by rememberUpdatedState(onSettled)
    if (glow != null) LaunchedEffect(key) { currentOnSettled?.invoke() }
    val tint = lerp(background, accent, LogoTintShare)
    Spacer(modifier.fillMaxSize().onSizeChanged { size = it }.drawBehind {
        val baked = glow
        val toTint = scrolled().coerceIn(0f, 1f)
        if (baked == null) {
            drawRect(background)
            if (accentSettled && toTint > 0f) drawRect(tint, alpha = toTint)
        } else {
            if (toTint > 0f) drawRect(tint)
            if (toTint < 1f) drawImage(baked, dstSize = IntSize(this.size.width.roundToInt(), this.size.height.roundToInt()),
                filterQuality = FilterQuality.Low, alpha = 1f - toTint)
        }
    })
}

/** The accent's share in the scrolled page's even tint: a calm wash of the channel's colour. */
private const val LogoTintShare = 0.12f

/** The glow is baked at this fraction of its size; its dither keeps the stretch free of bands. */
private const val LogoGlowScale = 2

private data class LogoGlowKey(val accent: Int, val background: Int, val width: Int, val height: Int)

/** The last few baked glows, so returning to a channel or page shows its glow at once. */
private object LogoGlows {
    private const val Capacity = 4
    private val baked = object : LinkedHashMap<LogoGlowKey, ImageBitmap>(Capacity, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<LogoGlowKey, ImageBitmap>) = size > Capacity
    }

    operator fun get(key: LogoGlowKey): ImageBitmap? = synchronized(baked) { baked[key] }

    suspend fun bake(key: LogoGlowKey, samplingContext: CoroutineContext = Dispatchers.Default): ImageBitmap =
        withContext(samplingContext) {
            val pixels = logoGlowPixels(key.accent, key.background, key.width, key.height)
            Bitmap.createBitmap(pixels, key.width, key.height, Bitmap.Config.ARGB_8888).asImageBitmap()
                .also { synchronized(baked) { baked[key] = it } }
        }
}
