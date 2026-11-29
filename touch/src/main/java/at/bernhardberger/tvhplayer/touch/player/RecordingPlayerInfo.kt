package at.bernhardberger.tvhplayer.touch.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import at.bernhardberger.tvhplayer.touch.guide.FactKey
import at.bernhardberger.tvhplayer.touch.guide.GuideActions
import at.bernhardberger.tvhplayer.touch.guide.ProgramDetailsColumn
import at.bernhardberger.tvhplayer.touch.recordings.RecordingDetailsBody
import at.bernhardberger.tvhplayer.touch.recordings.RecordingProgress
import at.bernhardberger.tvhplayer.touch.recordings.dayText
import at.bernhardberger.tvhplayer.touch.recordings.recordingDay
import at.bernhardberger.tvhplayer.touch.recordings.recordingTime
import at.bernhardberger.tvhplayer.touch.ui.DetailsFacts
import at.bernhardberger.tvhplayer.touch.ui.DetailsSectionTitle
import at.bernhardberger.tvhplayer.touch.ui.joinParts
import at.bernhardberger.tvhplayer.presentation.R as SharedR

@Composable
internal fun ColumnScope.RecordingInfo(
    details: RecordingPlayerInfo,
    panel: PlayerPanel,
    info: InfoPage,
    onPanel: (PlayerPanel?) -> Unit,
    onChoice: (PlayerChoice) -> Unit,
) {
    val openAiring: (String) -> Unit = { id -> info.openDetails(id, onPanel, onChoice) }
    val rootScroll = rememberScrollState()
    val body = Modifier.weight(1f)
    if (panel == PlayerPanel.InfoDetails) {
        val airing = details.airingDetails[info.stack.shown] ?: return
        key(airing.id) {
            ProgramDetailsColumn(
                airing,
                GuideActions(
                    onWatch = null, onRecord = null, onRecordOptions = null,
                    onDay = {}, onJump = {}, onTag = {}, onShowInGuide = null, onAiring = openAiring,
                ),
                body.verticalScroll(rememberScrollState()),
                inPlayer = true,
            )
        }
        return
    }
    BoxWithConstraints(body.verticalScroll(rootScroll).testTag("recording-info")) {
        val wide = maxWidth >= WIDE_RECORDING_INFO_WIDTH
        val columns = if (wide) 2 else 1
        val keyWidth = if (wide) WIDE_KEY_WIDTH else NARROW_KEY_WIDTH
        Column(Modifier.fillMaxWidth().padding(horizontal = if (wide) 24.dp else 16.dp, vertical = 16.dp)) {
            RecordingDetailsBody(
                details.item, recordingInfoWhenLine(details),
                afterSynopsis = { RecordingInfoSections(details, openAiring, columns, keyWidth) },
                programmeFacts = details.program?.facts.orEmpty()
                    .filterNot { it.key == FactKey.Genre && details.item.details.genre != null }
                    .map { stringResource(it.key.label) to it.value },
                factsColumns = columns,
                factsKeyWidth = keyWidth,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun RecordingInfoSections(
    details: RecordingPlayerInfo,
    openAiring: (String) -> Unit,
    columns: Int,
    keyWidth: Dp,
) {
    val program = details.program
    if (program != null && program.otherAirings.isNotEmpty()) {
        DetailsSectionTitle(stringResource(SharedR.string.details_other_airings, details.item.title))
        Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
            program.otherAirings.forEachIndexed { index, airing ->
                ListItem(
                    onClick = { openAiring(airing.id) },
                    supportingContent = { Text(joinParts(airing.line)) },
                    shapes = ListItemDefaults.segmentedShapes(index, program.otherAirings.size),
                    colors = ListItemDefaults.segmentedColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                    ),
                ) { Text(airing.time) }
            }
        }
    }
    DetailsFacts(
        stringResource(SharedR.string.details_cast_and_crew),
        details.credits.map { (label, names) -> label to names.joinToString(", ") } +
            program?.credits.orEmpty().map {
                pluralStringResource(it.role.label, it.names.size) to it.names.joinToString(", ")
            },
        columns = columns, keyWidth = keyWidth,
    )
}

@Composable
private fun recordingInfoWhenLine(details: RecordingPlayerInfo): String {
    val clock = details.clock
    val running = details.item.state as? RecordingProgress.Recording
    val start = details.item.start
    return if (running != null) {
        stringResource(SharedR.string.player_recording_until, recordingTime(running.until, clock))
    } else {
        start?.let { joinParts(listOf(dayText(recordingDay(it, clock)), recordingTime(it, clock))) }
            ?.let { stringResource(SharedR.string.player_recorded_on, it) }
            .orEmpty()
    }
}

private val WIDE_RECORDING_INFO_WIDTH = 560.dp
private val WIDE_KEY_WIDTH = 132.dp
private val NARROW_KEY_WIDTH = 116.dp
