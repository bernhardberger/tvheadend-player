package at.bernhardberger.tvhplayer.touch.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import at.bernhardberger.tvhplayer.images.ArtworkLogoCorner
import at.bernhardberger.tvhplayer.images.ArtworkLogoCornerTransformation
import at.bernhardberger.tvhplayer.images.ArtworkLogoGround
import at.bernhardberger.tvhplayer.images.ArtworkLogoPlace
import at.bernhardberger.tvhplayer.images.LogoInkTransformation
import at.bernhardberger.tvhplayer.touch.guide.PICTURE_RATIO
import at.bernhardberger.tvhplayer.touch.guide.PictureShape
import at.bernhardberger.tvhplayer.touch.guide.ProgramBar
import at.bernhardberger.tvhplayer.touch.ui.FallbackArtworkModel
import coil3.BitmapImage
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.transformations

/**
 * A recording's 16:9 picture with the watched strip flush along its foot and the channel's logo in
 * the corner the picture leaves calmest (touch-design §3): no plate, a soft shade only where the
 * picture needs one, and the channel's name in the logo's place on the same shade when there is no
 * logo. Nothing stands in while the picture loads; without a picture the logo keeps its first corner.
 */
@Composable
internal fun HomePicture(card: HomeCard, modifier: Modifier) {
    val load = remember(card.pictureModel) { CornerPictureLoad(card.pictureModel) }
    var widthPx by remember { mutableIntStateOf(0) }
    val scale = with(LocalDensity.current) { widthPx.toDp() / PictureCardWidth }
    Box(
        modifier.aspectRatio(PICTURE_RATIO).clip(PictureShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .onSizeChanged { widthPx = it.width },
    ) {
        val request = rememberCornerPictureRequest(load.active)
        if (request != null) {
            AsyncImage(
                request, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
                onSuccess = load::onSuccess, onError = { load.onError() },
            )
        }
        val bottomEdge = if (card.progress != null) StripHeight else 0.dp
        if (scale > 0f && (load.loaded || request == null)) CornerLogo(card, load.place, scale, bottomEdge)
        card.progress?.let { progress ->
            ProgramBar(
                progress, false, Modifier.align(Alignment.BottomStart).fillMaxWidth().height(StripHeight),
                watching = true, pictureEdge = true,
            )
        }
    }
}

/** The picture's load: whether it arrived, its logo places, and its fallback after an error. */
@Stable
private class CornerPictureLoad(private val model: Any?) {
    private var useFallback by mutableStateOf(false)
    private var failed by mutableStateOf(false)
    private var places by mutableStateOf<List<ArtworkLogoPlace>?>(null)
    var loaded by mutableStateOf(false)
        private set

    /** The model to load now; null without a picture or after every model failed. */
    val active: Any?
        get() {
            val pair = model as? FallbackArtworkModel
            return when {
                failed -> null
                pair == null -> model
                useFallback -> pair.fallback
                else -> pair.primary
            }
        }

    /** The picture's best place for the logo; the bottom start corner on a shade until it says. */
    val place: ArtworkLogoPlace
        get() = places?.firstOrNull() ?: ArtworkLogoPlace(ArtworkLogoCorner.BOTTOM_START, ArtworkLogoGround.SHADE)

    fun onSuccess(state: AsyncImagePainter.State.Success) {
        // Known with the picture, so the logo never jumps after it shows.
        places = (state.result.image as? BitmapImage)?.bitmap?.let(ArtworkLogoCornerTransformation::of)
        loaded = true
    }

    fun onError() {
        if (model is FallbackArtworkModel && !useFallback) useFallback = true else failed = true
    }
}

@Composable
private fun rememberCornerPictureRequest(model: Any?): ImageRequest? {
    val context = LocalPlatformContext.current
    val startAtRight = LocalLayoutDirection.current == LayoutDirection.Rtl
    return remember(model, context, startAtRight) {
        model?.let {
            ImageRequest.Builder(context).data(it)
                .transformations(ArtworkLogoCornerTransformation(PICTURE_RATIO.toDouble(), LogoShare, startAtRight))
                .build()
        }
    }
}

/**
 * The logo in [place]'s corner, shaded where the picture is busy (dark for most logos, light for a
 * dark one) or on a calm picture as it is; the name on the dark shade when there is no logo.
 */
@Composable
private fun BoxScope.CornerLogo(card: HomeCard, place: ArtworkLogoPlace, scale: Float, bottomEdge: Dp) {
    val corner = place.corner
    val atBottom = corner == ArtworkLogoCorner.BOTTOM_START || corner == ArtworkLogoCorner.BOTTOM_END
    val atStart = corner == ArtworkLogoCorner.BOTTOM_START || corner == ArtworkLogoCorner.TOP_START
    val alignment = corner.alignment()
    var logoFailed by remember(card.logoModel) { mutableStateOf(false) }
    // The logo's tone is judged once, from its first load.
    var needsLight by remember(card.logoModel) { mutableStateOf<Boolean?>(null) }
    val slot = Modifier.align(alignment).padding(bottom = if (atBottom) bottomEdge else 0.dp)
        .padding(LogoInset * scale)
    if (card.logoModel == null || logoFailed) {
        card.channelName?.let { CornerName(it, atStart, atBottom, scale, slot) }
        return
    }
    val light = needsLight == true
    val shaded = when (place.ground) {
        ArtworkLogoGround.SHADE -> needsLight != null
        ArtworkLogoGround.DARK_PICTURE -> light
        ArtworkLogoGround.LIGHT_PICTURE -> false
    }
    if (shaded) CornerShade(atStart, atBottom, light, scale)
    val ground = if (place.ground == ArtworkLogoGround.LIGHT_PICTURE || light) Color.White
        else MaterialTheme.colorScheme.background
    CornerLogoImage(card.logoModel, ground, alignment, LogoWidth * scale, LogoHeight * scale, slot,
        onTone = { tone -> if (needsLight == null) needsLight = tone }, onError = { logoFailed = true })
}

/** The channel's name in the logo's place, on the logo's dark shade drawn as far again as the name reaches. */
@Composable
private fun BoxScope.CornerName(name: String, atStart: Boolean, atBottom: Boolean, scale: Float, modifier: Modifier) {
    var nameWidth by remember { mutableIntStateOf(0) }
    val reach = with(LocalDensity.current) { nameWidth.toDp() } / (LogoWidth * scale)
    CornerShade(atStart, atBottom, light = false, scale, stretch = reach.coerceAtLeast(1f))
    Text(
        name, modifier.widthIn(max = NameMaxWidth * scale).onSizeChanged { nameWidth = it.width },
        style = MaterialTheme.typography.labelLarge,
        color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun CornerLogoImage(
    model: Any,
    ground: Color,
    alignment: Alignment,
    logoWidth: Dp,
    logoHeight: Dp,
    modifier: Modifier,
    onTone: (Boolean) -> Unit,
    onError: () -> Unit,
) {
    val context = LocalPlatformContext.current
    val density = LocalDensity.current
    val width = with(density) { logoWidth.roundToPx() }.coerceAtLeast(1)
    val height = with(density) { logoHeight.roundToPx() }.coerceAtLeast(1)
    val request = remember(model, context, ground, width, height) {
        // Trimmed, so the logo's visible shape and not its file's empty margin keeps the inset.
        ImageRequest.Builder(context).data(model).size(LOGO_SOURCE_WIDTH, LOGO_SOURCE_HEIGHT)
            .transformations(LogoInkTransformation(ground.toArgb(), width, height, trim = true, measureTone = true))
            .build()
    }
    var tone by remember(request) { mutableStateOf<Boolean?>(null) }
    tone?.let { LaunchedEffect(it) { onTone(it) } }
    AsyncImage(
        request, null, modifier.size(logoWidth, logoHeight), alignment = alignment, contentScale = ContentScale.Fit,
        onSuccess = { state ->
            tone = (state.result.image as? BitmapImage)?.bitmap?.let(LogoInkTransformation::needsLightGround)
        },
        onError = { onError() },
    )
}

/** A soft radial shade in one corner only, with no plate edge, as the TV's corner logo has. */
@Composable
private fun BoxScope.CornerShade(
    atStart: Boolean,
    atBottom: Boolean,
    light: Boolean,
    scale: Float,
    stretch: Float = 1f,
) {
    Box(
        Modifier.matchParentSize().drawBehind {
            val atLeft = atStart == (layoutDirection == LayoutDirection.Ltr)
            val center = Offset(if (atLeft) 0f else size.width, if (atBottom) size.height else 0f)
            // [stretch] widens it for a name longer than a logo; its height stays.
            val radius = (ShadeWidth * scale * stretch).toPx()
            val tone = if (light) Color.White else Color.Black
            val peak = if (light) LIGHT_SHADE_PEAK else DARK_SHADE_PEAK
            scale(1f, ShadeHeight / (ShadeWidth * stretch), pivot = center) {
                drawCircle(
                    Brush.radialGradient(
                        0f to tone.copy(alpha = peak), SHADE_STOP_1 to tone.copy(alpha = peak * SHADE_FADE_1),
                        SHADE_STOP_2 to tone.copy(alpha = peak * SHADE_FADE_2),
                        SHADE_STOP_3 to tone.copy(alpha = peak * SHADE_FADE_3),
                        1f to Color.Transparent, center = center, radius = radius,
                    ),
                    radius, center,
                )
            }
        },
    )
}

private fun ArtworkLogoCorner.alignment(): Alignment = when (this) {
    ArtworkLogoCorner.BOTTOM_START -> Alignment.BottomStart
    ArtworkLogoCorner.BOTTOM_END -> Alignment.BottomEnd
    ArtworkLogoCorner.TOP_START -> Alignment.TopStart
    ArtworkLogoCorner.TOP_END -> Alignment.TopEnd
}

// touch-design §3: about 67×29 dp on a 264 dp card, 12 dp in; a narrower card scales them down.
private val PictureCardWidth = 264.dp
private val LogoWidth = 67.dp
private val LogoHeight = 29.dp
private val LogoInset = 12.dp
private val NameMaxWidth = 160.dp
private val StripHeight = 3.dp
private val LogoShare = (LogoWidth / PictureCardWidth).toDouble()

// The TV's shade (115×70 dp on a 220 dp card), at the touch card's 264 dp.
private val ShadeWidth = 138.dp
private val ShadeHeight = 84.dp
private const val DARK_SHADE_PEAK = .8f
private const val LIGHT_SHADE_PEAK = .9f
private const val SHADE_STOP_1 = .25f
private const val SHADE_STOP_2 = .5f
private const val SHADE_STOP_3 = .75f
private const val SHADE_FADE_1 = .725f
private const val SHADE_FADE_2 = .46f
private const val SHADE_FADE_3 = .21f
private const val LOGO_SOURCE_WIDTH = 400
private const val LOGO_SOURCE_HEIGHT = 240
