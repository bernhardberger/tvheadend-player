package at.bernhardberger.tvhplayer.ui.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import at.bernhardberger.tvhplayer.core.humanTrackLabel

data class UiTrack(
    val group: Tracks.Group,
    val trackIndexInGroup: Int,
    val label: String,
    val secondaryLabel: String? = null,
    val selected: Boolean = false,
    val headline: String = label,
    val overline: String? = null,
)

// Converted subtitles carry the source MIME in codecs. The live teletext reader
// emits cues directly and labels them with the page number.
@OptIn(UnstableApi::class)
private fun trackSourceMime(format: Format): String? =
    if (format.sampleMimeType == MimeTypes.APPLICATION_MEDIA3_CUES) format.codecs ?: format.sampleMimeType
    else format.sampleMimeType

@OptIn(UnstableApi::class)
private fun teletextPageLabel(format: Format): String? {
    if (format.sampleMimeType != MimeTypes.APPLICATION_MEDIA3_CUES ||
        format.codecs != null || format.containerMimeType != MimeTypes.VIDEO_MP2T
    ) return null
    return format.label?.toIntOrNull()?.takeIf { it in 100..899 }?.let { "Teletext $it" }
}

fun collectTracks(
    tracks: Tracks,
    trackType: Int,
    unknownLanguageLabel: String = "Unknown language",
    multipleLanguagesLabel: String = "Multiple languages",
    monoLabel: String = "Mono",
    stereoLabel: String = "Stereo",
    surround51Label: String = "5.1",
    surround71Label: String = "7.1",
    channelsLabel: (Int) -> String = { "$it channels" },
    audioDescriptionLabel: String = "Audio description",
    clearDialogueLabel: String = "Clear dialogue",
    captionsLabel: String = "Captions",
): List<UiTrack> {
    val out = mutableListOf<UiTrack>()
    for (g in tracks.groups) {
        if (g.type != trackType) continue
        if (!g.isSupported) continue

        for (i in 0 until g.length) {
            if (!g.isTrackSupported(i)) continue
            val f = g.getTrackFormat(i)
            val role = when {
                trackType == C.TRACK_TYPE_TEXT && (f.roleFlags and C.ROLE_FLAG_CAPTION) != 0 -> captionsLabel
                (f.roleFlags and C.ROLE_FLAG_DESCRIBES_VIDEO) != 0 -> audioDescriptionLabel
                (f.roleFlags and C.ROLE_FLAG_ENHANCED_DIALOG_INTELLIGIBILITY) != 0 -> clearDialogueLabel
                (f.roleFlags and C.ROLE_FLAG_COMMENTARY) != 0 -> "Commentary"
                (f.roleFlags and C.ROLE_FLAG_ALTERNATE) != 0 -> "Alternate"
                (f.roleFlags and C.ROLE_FLAG_MAIN) != 0 -> null
                else -> null
            }
            val human = humanTrackLabel(
                languageCode = f.language,
                channelCount = f.channelCount.takeIf { it != Format.NO_VALUE },
                sampleMimeType = trackSourceMime(f),
                roleLabel = role,
                unknownLanguageLabel = unknownLanguageLabel,
                multipleLanguagesLabel = multipleLanguagesLabel,
                monoLabel = monoLabel,
                stereoLabel = stereoLabel,
                surround51Label = surround51Label,
                surround71Label = surround71Label,
                channelsLabel = channelsLabel,
                trackFallbackLabel = "Track ${i + 1}",
            )
            val pageLabel = teletextPageLabel(f)
            out += UiTrack(
                group = g,
                trackIndexInGroup = i,
                label = if (pageLabel == null) human.summary else "${human.summary} • $pageLabel",
                secondaryLabel = pageLabel ?: human.detail,
                selected = g.isTrackSelected(i),
                headline = human.name,
                overline = human.overline,
            )
        }
    }
    return out
}

fun selectAudioTrack(player: Player, choice: UiTrack) {
    val params = player.trackSelectionParameters
        .buildUpon()
        .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
        .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
        .addOverride(
            TrackSelectionOverride(
                choice.group.mediaTrackGroup,
                listOf(choice.trackIndexInGroup),
            ),
        )
        .build()

    player.trackSelectionParameters = params
}

fun selectTextTrack(player: Player, choice: UiTrack?) {
    val builder = player.trackSelectionParameters.buildUpon()
        .clearOverridesOfType(C.TRACK_TYPE_TEXT)

    if (choice == null) {
        builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
    } else {
        builder
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .addOverride(
                TrackSelectionOverride(
                    choice.group.mediaTrackGroup,
                    listOf(choice.trackIndexInGroup),
                ),
            )
    }

    player.trackSelectionParameters = builder.build()
}

fun selectedTrackLabel(
    tracks: Tracks,
    trackType: Int,
    noneLabel: String,
): String {
    val selected = collectTracks(tracks, trackType).firstOrNull { it.selected }
    return selected?.label ?: noneLabel
}
