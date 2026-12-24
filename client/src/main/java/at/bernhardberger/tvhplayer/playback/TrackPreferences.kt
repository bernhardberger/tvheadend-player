@file:androidx.media3.common.util.UnstableApi

package at.bernhardberger.tvhplayer.playback

import androidx.media3.common.C
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import at.bernhardberger.tvhplayer.settings.AudioFormatPreference
import at.bernhardberger.tvhplayer.settings.PlayerSettings
import at.bernhardberger.tvhplayer.settings.normalizeAudioLanguages

/**
 * Only preference-owned fields change. Explicit overrides and interruption-owned flags survive.
 *
 * Media3 ranks automatic audio candidates by renderer support, preferred language, preferred role
 * flags, labels, DEFAULT selection flag, main-or-no-role, device-locale match, constraints, then
 * preferred MIME order. Format is only a tie-breaker for otherwise equal tracks; without a matching
 * preferred language, the device locale wins over format. Explicit overrides bypass this ranking.
 */
fun trackPreferences(
    current: TrackSelectionParameters,
    settings: PlayerSettings,
    audioSyncMillis: Int = 0,
): TrackSelectionParameters = current.buildUpon()
    .setPreferredAudioLanguages(*normalizeAudioLanguages(settings.audioLanguages).toTypedArray())
    .setPreferredAudioMimeTypes(*when (settings.audioFormat) {
        AudioFormatPreference.AUTOMATIC -> emptyArray()
        AudioFormatPreference.PREFER_DOLBY -> arrayOf(MimeTypes.AUDIO_E_AC3_JOC, MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_AC3)
        AudioFormatPreference.PREFER_STEREO -> arrayOf(MimeTypes.AUDIO_AAC, MimeTypes.AUDIO_MPEG_L2, MimeTypes.AUDIO_MPEG)
    })
    .setPreferredAudioRoleFlags(if (settings.audioDescription) C.ROLE_FLAG_DESCRIBES_VIDEO else 0)
    // Tvheadend's Matroska files mark every track default; subtitles follow the viewer's choice instead.
    .setIgnoredTextSelectionFlags(C.SELECTION_FLAG_DEFAULT)
    .apply {
        val language = settings.subtitleLanguage
        if (language == null) {
            setPreferredTextLanguageAndRoleFlagsToCaptioningManagerSettings()
        } else {
            setPreferredTextLanguages(language)
            setPreferredTextRoleFlags(0)
        }
    }
    .build()
    // Tunnelled video is timed by hardware, outside the renderer's release schedule.
    .withTunneling(settings.tunnelingEnabled && audioSyncMillis == 0)

/**
 * The experimental tunnelling request. The default keeps the player's parameters untouched: they
 * change only when the setting differs from them. Media3 then tunnels only while exactly one audio
 * and one video renderer have a selection and both support tunnelling for it, so a disabled or
 * absent audio track plays without tunnelling.
 */
internal fun TrackSelectionParameters.withTunneling(enabled: Boolean): TrackSelectionParameters {
    val parameters = this as? DefaultTrackSelector.Parameters ?: return this
    if (parameters.tunnelingEnabled == enabled) return this
    return parameters.buildUpon().setTunnelingEnabled(enabled).build()
}

/** Whether the player's parameters ask for tunnelling; Media3 does not report whether it is active. */
internal val TrackSelectionParameters.tunnelingRequested: Boolean
    get() = (this as? DefaultTrackSelector.Parameters)?.tunnelingEnabled == true
