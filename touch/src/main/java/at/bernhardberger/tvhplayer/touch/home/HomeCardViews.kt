package at.bernhardberger.tvhplayer.touch.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardColors
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import at.bernhardberger.tvhplayer.touch.R
import at.bernhardberger.tvhplayer.touch.channels.ScheduledMarkSize
import at.bernhardberger.tvhplayer.touch.guide.ProgramBar
import at.bernhardberger.tvhplayer.touch.recordings.RecPill
import at.bernhardberger.tvhplayer.touch.recordings.RecordingLinePart
import at.bernhardberger.tvhplayer.touch.recordings.partText
import at.bernhardberger.tvhplayer.touch.ui.channelLogoSlot
import at.bernhardberger.tvhplayer.touch.ui.PartsLine
import at.bernhardberger.tvhplayer.touch.ui.PlayingBars
import at.bernhardberger.tvhplayer.touch.ui.joinParts
import at.bernhardberger.tvhplayer.touch.ui.playingContainerColor

/**
 * Right now, Upcoming and Recent channels: the channel's logo tile, its name with REC or the clock
 * at the end, the program line, and the bar inside the card.
 */
@Composable
internal fun HomeContainedCard(
    card: HomeCard,
    onTap: (HomeTap) -> Unit,
    modifier: Modifier,
    shape: Shape = ContainedShape,
    /** Whether the row keeps a tile column; in a row with no logo at all the cards start with the name. */
    showLogoSlot: Boolean = true,
) {
    // What plays now stands out as a playing Channels row does.
    val container = if (card.playing) playingContainerColor() else MaterialTheme.colorScheme.surfaceContainer
    val colors = CardDefaults.cardColors(containerColor = container)
    val logo = channelLogoSlot(
        null, null, Modifier.padding(end = ContainedPadding).size(LogoTileWidth, LogoTileHeight),
        model = card.logoModel, showSlot = showLogoSlot,
    )
    HomeTapCard(card, onTap, modifier, shape, colors) {
        Row(
            Modifier.heightIn(min = ContainedHeight)
                .padding(horizontal = ContainedPadding, vertical = ContainedVerticalPadding),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            logo?.invoke()
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        card.headline, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    CardMark(card)
                }
                val line = lineTexts(card.line)
                if (card.scheduled) {
                    TimeKeptLine(line)
                } else {
                    PartsLine(
                        line, Modifier.fillMaxWidth(),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                card.progress?.let { progress ->
                    ProgramBar(
                        progress, card.bar == HomeBar.Recording, Modifier.padding(top = BarGap).fillMaxWidth(),
                        watching = card.bar == HomeBar.Watched,
                    )
                }
            }
        }
    }
}

/** Continue watching and New recordings: the picture with its corner logo and strip, the title and line under it. */
@Composable
internal fun HomePictureCard(card: HomeCard, onTap: (HomeTap) -> Unit, modifier: Modifier) {
    // The picture stands on the page, as drawn; the card only carries the tap and its ripple.
    val colors = CardDefaults.cardColors(containerColor = Color.Transparent)
    HomeTapCard(card, onTap, modifier, CardPictureShape, colors) {
        HomePicture(card, Modifier.fillMaxWidth())
        Text(
            card.headline, Modifier.padding(top = PictureTextGap), style = MaterialTheme.typography.titleMedium,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        PartsLine(
            lineTexts(card.line), Modifier.fillMaxWidth(),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** A stock card, clickable when the card has a tap; without one it is plain and says nothing on a tap. */
@Composable
private fun HomeTapCard(
    card: HomeCard,
    onTap: (HomeTap) -> Unit,
    modifier: Modifier,
    shape: Shape,
    colors: CardColors,
    content: @Composable ColumnScope.() -> Unit,
) {
    val tap = card.tap
    if (tap != null) {
        Card(onClick = { onTap(tap) }, modifier, shape = shape, colors = colors, content = content)
    } else {
        Card(modifier, shape = shape, colors = colors, content = content)
    }
}

/** The line's parts as text; a day and the time after it make one part, "Today 12:15 PM", as TV Home writes them. */
@Composable
private fun lineTexts(line: List<RecordingLinePart>): List<String> = buildList {
    line.forEachIndexed { index, part ->
        val previous = line.getOrNull(index - 1)
        when {
            part is RecordingLinePart.Day && line.getOrNull(index + 1) is RecordingLinePart.Time -> Unit
            part is RecordingLinePart.Time && previous is RecordingLinePart.Day ->
                add("${partText(previous)} ${part.time}")
            else -> add(partText(part))
        }
    }
}

/** Upcoming's line: the title gives way before the time at its end, which is never dropped. */
@Composable
private fun TimeKeptLine(parts: List<String>) {
    if (parts.isEmpty()) return
    val pattern = stringResource(R.string.recordings_parts)
    val style = MaterialTheme.typography.bodyMedium
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth()) {
        val lead = parts.dropLast(1)
        if (lead.isNotEmpty()) {
            Text(
                joinParts(lead), Modifier.weight(1f, fill = false), color = color, style = style,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        // The separator's own pattern with an empty lead gives " • 10:05 PM" in the locale's form.
        val end = if (lead.isEmpty()) parts.last() else pattern.format("", parts.last())
        Text(end, color = color, style = style, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun CardMark(card: HomeCard) {
    when {
        card.recording -> Row(Modifier.padding(start = MarkGap), horizontalArrangement = Arrangement.End) { RecPill() }
        card.playing -> Row(Modifier.padding(start = MarkGap)) { PlayingBars() }
        card.scheduled -> Icon(
            painterResource(R.drawable.channels_schedule), null,
            Modifier.padding(start = MarkGap).size(ScheduledMarkSize),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// Measured on the round 37 drawings; the tile is the Channels list's logo tile.
private val ContainedShape = RoundedCornerShape(16.dp)
private val CardPictureShape = RoundedCornerShape(12.dp)
private val ContainedPadding = 12.dp

// As drawn: every contained card 72dp tall, the bar's line as well as a two-line one.
private val ContainedHeight = 72.dp
private val ContainedVerticalPadding = 10.dp
private val LogoTileWidth = 88.dp
private val LogoTileHeight = 48.dp
private val BarGap = 4.dp
private val MarkGap = 8.dp
private val PictureTextGap = 3.dp
