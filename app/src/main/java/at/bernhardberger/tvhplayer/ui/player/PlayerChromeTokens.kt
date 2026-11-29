package at.bernhardberger.tvhplayer.ui.player

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import at.bernhardberger.tvhplayer.ui.TvGridHorizontalMargin
import at.bernhardberger.tvhplayer.ui.TvGridVerticalMargin
import at.bernhardberger.tvhplayer.ui.TvOverlayFooterGradientRunout

internal object PlayerChromeTokens {
    val chipShape = RoundedCornerShape(4.dp)
    /** Behind a chip's text over a picture or video: the kit's 60% scrim step. */
    val chipScrim = Color.Black.copy(alpha = 0.60f)
    val heroShape = RoundedCornerShape(12.dp)
    val chipHeight = 24.dp
    val identityWidth = 128.dp
    val identityHeight = 72.dp
    val heroWidth = 360.dp
    val heroHeight = 202.dp
    /** From the preview to the title of the rail's focused row. */
    val previewCardGap = 20.dp

    /**
     * The timeline row's distance to the action row, for live and recordings alike; with the row's
     * 8dp below its labels and the 40dp buttons' 8dp around the glyph it leaves 24dp to the icons.
     */
    val timelineActionGap = 4.dp
    /** Trial: the channel card and the rail's cards, three grid columns wide. */
    val channelCardWidth = 196.dp
    val channelCardHeight = 110.dp
    /** Trial: a row title's height above a card row. */
    val rowTitleGap = 8.dp
    val recordingEndColumnWidth = 484.dp
    val playNextScrimWidth = 280.dp
    val playNextScrimHeight = 120.dp

    /** Full-width top fade behind the clock: 0.72 at the edge, 0.48 at 56dp, clear at 112dp. */
    val topScrimHeight = 112.dp
    val topScrimStops = arrayOf(
        0f to Color.Black.copy(alpha = 0.72f),
        0.5f to Color.Black.copy(alpha = 0.48f),
        1f to Color.Transparent,
    )
    val topScrim = Brush.verticalGradient(*topScrimStops)

    /** Hold to 800px, then fade across 700px on the 1920px TV reference canvas. */
    fun recordingEndScrim(width: Float, direction: LayoutDirection): Brush {
        val ltr = direction == LayoutDirection.Ltr
        val shade = Color.Black.copy(alpha = .70f)
        val fadeEnd = width * (1_500f / 1_920f)
        return Brush.horizontalGradient(
            0f to shade,
            (800f / 1_500f) to shade,
            1f to Color.Transparent,
            startX = if (ltr) 0f else width,
            endX = if (ltr) fadeEnd else width - fadeEnd,
        )
    }

    /**
     * The bottom scrim of a footer [height] px tall, drawn in the footer's own bounds: clear at its
     * top edge, 0.60 where its content starts after the [TvOverlayFooterGradientRunout], 0.80 52dp
     * further down, 0.92 at the bottom.
     */
    fun bottomScrim(height: Float, density: Density): Brush = with(density) {
        val runout = TvOverlayFooterGradientRunout.toPx()
        Brush.verticalGradient(
            0f to Color.Transparent,
            (runout / height).coerceAtMost(1f) to Color.Black.copy(alpha = 0.60f),
            ((runout + 52.dp.toPx()) / height).coerceAtMost(1f) to Color.Black.copy(alpha = 0.80f),
            1f to Color.Black.copy(alpha = 0.92f),
            startY = 0f, endY = height,
        )
    }
}

internal fun DrawScope.drawPlayNextCornerScrim(
    opacity: Float,
    offsetY: Float,
    bannerShown: Boolean,
    focusedButtonWidth: Float,
) {
    val safeEnd = TvGridHorizontalMargin.toPx()
    val width = if (bannerShown) {
        // All Banner text already leaves the focused button's width plus a gutter. Taper
        // within that reserved column even while the chip is moving to its lifted position.
        if (focusedButtonWidth == 0f) return
        minOf(PlayerChromeTokens.playNextScrimWidth.toPx(), safeEnd + focusedButtonWidth)
    } else PlayerChromeTokens.playNextScrimWidth.toPx()
    val height = PlayerChromeTokens.playNextScrimHeight.toPx()
    val rtl = layoutDirection == LayoutDirection.Rtl
    val end = if (rtl) -safeEnd else size.width + safeEnd
    val bottom = size.height + TvGridVerticalMargin.toPx() + offsetY
    val pivot = Offset(end, bottom)
    scale(scaleX = width / height, scaleY = 1f, pivot = pivot) {
        drawRect(
            Brush.radialGradient(
                colors = listOf(PlayerChromeTokens.chipScrim, PlayerChromeTokens.chipScrim.copy(alpha = 0.48f),
                    Color.Transparent),
                center = pivot,
                radius = height,
            ),
            topLeft = Offset(if (rtl) end else end - height, bottom - height),
            size = Size(height, height),
            alpha = opacity,
        )
    }
}
