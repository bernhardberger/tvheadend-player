package at.bernhardberger.tvhplayer.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import at.bernhardberger.tvheadend.sdk.core.ChannelIcon
import at.bernhardberger.tvheadend.sdk.core.ChannelId
import at.bernhardberger.tvhplayer.ui.components.LocalArtworkContext
import at.bernhardberger.tvhplayer.core.programmeArtworkModel
import at.bernhardberger.tvhplayer.presentation.R
import at.bernhardberger.tvhplayer.ui.TvSurfaceColors
import at.bernhardberger.tvhplayer.ui.components.PiconBox
import at.bernhardberger.tvhplayer.ui.components.AppChannelNumbers
import at.bernhardberger.tvhplayer.ui.components.rememberChannelAccent
import coil3.compose.SubcomposeAsyncImage
import at.bernhardberger.tvhplayer.images.ProgrammeArtworkMode
import at.bernhardberger.tvhplayer.ui.components.rememberProgrammeImageRequest

/** Cache selectors use the current session; remote pictures use the channel-logo loading path. */
@Composable
fun ProgrammeHero(
    image: ChannelIcon?,
    channelId: ChannelId,
    channelNumber: String,
    picon: ChannelIcon?,
    modifier: Modifier = Modifier,
    recordingBadge: Boolean = false,
    onPictureError: (() -> Unit)? = null,
) {
    val currentSession = LocalArtworkContext.current.currentSession
    val ground = channelFallbackGround(picon, channelId)
    val artwork = image
    BoxWithConstraints(modifier.size(PlayerChromeTokens.heroWidth, PlayerChromeTokens.heroHeight)
        .clearAndSetSemantics {}) {
        val compact = maxWidth <= PlayerChromeTokens.identityWidth
        val endRoom = if (compact && recordingBadge) 60.dp else 0.dp
        val bottomRoom = if (compact) 16.dp + with(LocalDensity.current) {
            MaterialTheme.typography.titleMedium.lineHeight.toDp()
        } else 12.dp
        val markWidth = minOf(if (compact) 80.dp else PlayerChromeTokens.identityWidth,
            maxWidth - if (endRoom > 0.dp) endRoom + 12.dp else 44.dp)
        val markHeight = minOf(if (compact) 28.dp else PlayerChromeTokens.identityHeight, maxHeight - bottomRoom)
        val fallback: @Composable () -> Unit = {
            Box(Modifier.fillMaxSize().background(ground).padding(bottom = bottomRoom, end = endRoom),
                contentAlignment = Alignment.Center) {
                Box(Modifier.size(markWidth, markHeight).testTag("programme-fallback-mark"), contentAlignment = Alignment.Center) {
                    if (picon != null && currentSession != null) {
                        // On its own colour's gradient, so no ground to ink it for.
                        PiconBox(picon, Modifier.fillMaxSize(), ground = null)
                    } else if (!AppChannelNumbers.shown) {
                        PiconBox(null, Modifier.fillMaxSize(), ground = null)
                    } else Text(channelNumber.ifBlank { stringResource(R.string.player_channel) },
                        style = if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.headlineSmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurface)
                }
            }
        }
        if (artwork != null && currentSession != null) {
            val model = programmeArtworkModel(artwork, currentSession)
            val request = rememberProgrammeImageRequest(
                model, ProgrammeArtworkMode.BOX,
                ratio = (PlayerChromeTokens.heroWidth / PlayerChromeTokens.heroHeight).toDouble())
            SubcomposeAsyncImage(request, null,
                modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
                loading = { fallback() },
                error = { state ->
                    // Replay a retained error for new fallbacks, not for a replacement picture.
                    val failedData = state.result.request.data
                    LaunchedEffect(request, failedData, onPictureError) {
                        onPictureError.takeIf { failedData == model }?.invoke()
                    }
                    fallback()
                })
        } else fallback()
    }
}

/**
 * What a missing programme picture falls back to: the channel's own colour from its [picon] fading
 * down to the darkest surface, or without a picon (or a known channel) a neutral fade. The hero and
 * the player's artwork tile share it, so the details page and the info bar agree. It is opaque, so
 * the video never shows through the tile.
 */
@Composable
internal fun channelFallbackGround(picon: ChannelIcon?, channelId: ChannelId?): Brush {
    val top = if (picon != null && channelId != null) {
        rememberChannelAccent(picon, channelId).copy(alpha = 0.48f).compositeOver(TvSurfaceColors.containerLowest)
    } else TvSurfaceColors.containerLow
    return Brush.verticalGradient(listOf(top, TvSurfaceColors.containerLowest))
}
