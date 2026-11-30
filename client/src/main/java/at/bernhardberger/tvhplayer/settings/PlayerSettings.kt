package at.bernhardberger.tvhplayer.settings

import android.content.Context
import android.os.Build
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import at.bernhardberger.tvheadend.sdk.core.StreamProfile
import at.bernhardberger.tvheadend.sdk.core.StreamProfileId
import at.bernhardberger.tvheadend.sdk.core.ServerProfileId
import at.bernhardberger.tvhplayer.playback.StartupBufferVerdict
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.serializer

@Serializable enum class AspectRatioMode { FIT, FORCE_16_9, FORCE_4_3 }

/** How the touch player enlarges the picture; DEVICE leaves it to the device (no GPU stage). */
@Serializable enum class VideoScalingPreset { DEVICE, NATURAL, CRISP, SHARP, ENHANCED }

/** AUTOMATIC deinterlaces interlaced video with the app's own decoder; OFF leaves it to the device. */
enum class DeinterlaceMode { AUTOMATIC, OFF }

enum class AudioFormatPreference { AUTOMATIC, PREFER_DOLBY, PREFER_STEREO }
@Serializable enum class AdBreakMode { ASK, AUTOMATIC, OFF }
enum class SkipLanding(val beforeEndMs: Long) { END(0), TWO_SECONDS_BEFORE(2_000), FIVE_SECONDS_BEFORE(5_000) }

/** Presentation while browsing; AUDIO_ONLY keeps the same player and video decoding. */
enum class WarmPlaybackMode { ON, AUDIO_ONLY, OFF }

/** How the TV switches to the video's frame rate. */
enum class FrameRateSwitching {
    FOLLOW_SYSTEM, ALWAYS, SEAMLESS_ONLY, OFF;

    companion object {
        private const val ANDROID_S = 31
        private val legacyChoices = listOf(ALWAYS, SEAMLESS_ONLY, OFF)

        fun supportsFollowSystem(sdkInt: Int): Boolean = sdkInt >= ANDROID_S

        fun choices(sdkInt: Int): List<FrameRateSwitching> =
            if (supportsFollowSystem(sdkInt)) entries else legacyChoices
    }
}

val keepChannelMinuteChoices = listOf(0, 10, 20, 30, 60)

fun resolveFrameRateSwitching(storedValue: String?, sdkInt: Int = Build.VERSION.SDK_INT): FrameRateSwitching =
    FrameRateSwitching.choices(sdkInt).let { choices ->
        choices.firstOrNull { it.name == storedValue } ?: choices.first()
    }

/** Store language identities, not localized display names or duplicate preference slots. */
fun normalizeAudioLanguages(languages: List<String>): List<String> = languages
    .mapNotNull(::normalizePreferenceLanguage).distinct().take(3)

fun normalizePreferenceLanguage(value: String): String? {
    val language = java.util.Locale.forLanguageTag(value.trim().replace('_', '-')).language
        .lowercase(java.util.Locale.ROOT)
    if (language.isBlank() || language == "und") return null
    return java.util.Locale.getISOLanguages().firstOrNull { code ->
        code == language || runCatching { java.util.Locale.forLanguageTag(code).isO3Language == language }.getOrDefault(false)
    } ?: when (language) {
        "ger" -> "de"
        "fre" -> "fr"
        "dut" -> "nl"
        "cze" -> "cs"
        "slo" -> "sk"
        "rum" -> "ro"
        "gre" -> "el"
        "chi" -> "zh"
        "alb" -> "sq"
        "arm" -> "hy"
        "baq" -> "eu"
        "bur" -> "my"
        "geo" -> "ka"
        "ice" -> "is"
        "mac" -> "mk"
        "mao" -> "mi"
        "may" -> "ms"
        "per" -> "fa"
        "tib" -> "bo"
        "wel" -> "cy"
        else -> language
    }
}

fun audioLanguagesWithSlot(languages: List<String>, slot: Int, language: String?): List<String> {
    require(slot in 0..2)
    val current = normalizeAudioLanguages(languages).toMutableList()
    val selected = language?.let(::normalizePreferenceLanguage)
    // Moving an existing preference keeps the other languages in their relative order.
    if (selected !in current && slot < current.size) current.removeAt(slot)
    if (selected != null) {
        current.remove(selected)
        current.add(slot.coerceAtMost(current.size), selected)
    }
    return current.take(3)
}

data class PlayerSettings(
    val audioLanguages: List<String> = emptyList(),
    val subtitleLanguage: String? = null,
    val audioFormat: AudioFormatPreference = AudioFormatPreference.AUTOMATIC,
    val audioDescription: Boolean = false,
    val timeshiftEnabled: Boolean = true,
    val frameRateSwitching: FrameRateSwitching = resolveFrameRateSwitching(null),
    /** Experimental: asks Media3 for tunnelled video when both selected renderers support it. */
    val tunnelingEnabled: Boolean = false,
    val audioPassthroughEnabled: Boolean = true,
    val keepChannelMinutes: Int = 20,
    val warmPlaybackMode: WarmPlaybackMode = WarmPlaybackMode.ON,
    /** Live start-up buffer in milliseconds; [STARTUP_BUFFER_AUTOMATIC] learns it per server. */
    val startupBufferMillis: Int = STARTUP_BUFFER_AUTOMATIC,
    val adBreakMode: AdBreakMode = AdBreakMode.ASK,
    val skipCuts: Boolean = true,
    val skipLanding: SkipLanding = SkipLanding.END,
    val offerProgramStart: Boolean = true,
    val videoScaling: VideoScalingPreset = VideoScalingPreset.DEVICE,
    val deinterlacing: DeinterlaceMode = DeinterlaceMode.AUTOMATIC,
)

/** Stored [PlayerSettings.startupBufferMillis] value for the learned, per-server buffer. */
const val STARTUP_BUFFER_AUTOMATIC = 0

internal const val STARTUP_BUFFER_LEARNED_MIN_MILLIS = 500
internal const val STARTUP_BUFFER_LEARNED_MAX_MILLIS = 3000

/** Verdicts kept per server for the Automatic level. */
internal const val STARTUP_BUFFER_RECENT_VERDICTS = 5

/**
 * Version of the Automatic learning rules. Learning stored under other rules
 * (or without a version) starts over at the default level.
 */
internal const val STARTUP_BUFFER_LEARNING_POLICY = 2

/** Fixed start-up buffer choices, in milliseconds, offered next to Automatic. */
val STARTUP_BUFFER_FIXED_MILLIS: List<Int> = listOf(500, 1000, 1500, 2000, 3000)

/**
 * Learned Automatic start-up buffer for one server identity. [profile] is the
 * server-scoped identity the level was learned for; a different identity means
 * the level no longer applies. [recentVerdicts] holds the verdicts since the
 * level last moved, oldest first, at most [STARTUP_BUFFER_RECENT_VERDICTS].
 */
data class StartupBufferLearningState(
    val profile: String? = null,
    val levelMillis: Int = STARTUP_BUFFER_LEARNED_MIN_MILLIS,
    val recentVerdicts: List<StartupBufferVerdict> = emptyList(),
)

internal const val CHANNEL_TRACK_CHOICE_LIMIT = 64
internal const val RECORDING_TRACK_CHOICE_LIMIT = 256

class PlayerSettingsStore(private val dataStore: DataStore<Preferences>) {
    constructor(context: Context) : this(context.dataStore)

    internal val audioChoices = ItemChoiceStore(
        dataStore, "explicit_audio_choices_v1", "channel", "choice",
        AudioTrackChoice.serializer(), CHANNEL_TRACK_CHOICE_LIMIT,
    )
    internal val subtitleChoices = ItemChoiceStore(
        dataStore, "channel_subtitle_choices_v1", "channel", "choice",
        SubtitleChoice.serializer(), CHANNEL_TRACK_CHOICE_LIMIT,
    )
    internal val recordingAudioChoices = ItemChoiceStore(
        dataStore, "recording_audio_choices_v1", "recording", "choice",
        AudioChoice.serializer(), RECORDING_TRACK_CHOICE_LIMIT,
    )
    internal val recordingSubtitleChoices = ItemChoiceStore(
        dataStore, "recording_subtitle_choices_v1", "recording", "choice",
        SubtitleChoice.serializer(), RECORDING_TRACK_CHOICE_LIMIT,
    )
    val channelAspects = ItemChoiceStore(
        dataStore, "channel_aspect_modes_v1", "channel", "mode", AspectRatioMode.serializer(), maxEntries = 256,
    )

    /** A channel's scaling preset; without an entry it follows [PlayerSettings.videoScaling]. */
    val channelVideoScaling = ItemChoiceStore(
        dataStore, "channel_video_scaling_v1", "channel", "preset", VideoScalingPreset.serializer(), maxEntries = 256,
    )

    val channelStreamProfiles = ItemChoiceStore(
        dataStore, "channel_stream_profiles_v1", "channel", "streamProfile", String.serializer(), maxEntries = 256,
    )

    /** A recording's own ad-break handling; a recording without an entry follows the setting. */
    val recordingAdBreaks = ItemChoiceStore(
        dataStore, "recording_ad_break_modes_v1", "recording", "mode", AdBreakMode.serializer(), maxEntries = 256,
    )

    internal suspend fun useProfile(id: ServerProfileId?) {
        dataStore.edit { if (id == null) it.remove(activeProfileKey) else it[activeProfileKey] = id.value }
    }

    internal suspend fun removeProfile(id: ServerProfileId) {
        audioChoices.removeProfile(id.value)
        subtitleChoices.removeProfile(id.value)
        recordingAudioChoices.removeProfile(id.value)
        recordingSubtitleChoices.removeProfile(id.value)
        channelAspects.removeProfile(id.value)
        channelVideoScaling.removeProfile(id.value)
        channelStreamProfiles.removeProfile(id.value)
        recordingAdBreaks.removeProfile(id.value)
        dataStore.edit { p ->
            p.asMap().keys.filter { it.name.startsWith(profilePreferencePrefix(id)) }.forEach { p.remove(it) }
        }
    }

    private object Keys {
        val AD_BREAK_MODE = stringPreferencesKey("adBreakMode")
        val SKIP_CUTS = booleanPreferencesKey("skipCuts")
        val OFFER_PROGRAM_START = booleanPreferencesKey("offerProgramStart")
        val SKIP_LANDING = stringPreferencesKey("skipLanding")
        val AUDIO_LANGUAGES = stringPreferencesKey("audioLanguages")
        val AUDIO_FORMAT = stringPreferencesKey("audioFormat")
        val AUDIO_DESCRIPTION = booleanPreferencesKey("audioDescription")
        val SUBTITLE_LANGUAGE = stringPreferencesKey("subtitleLanguage")
        val TIMESHIFT_ENABLED = booleanPreferencesKey("timeshiftEnabled")
        val FRAME_RATE_SWITCHING = stringPreferencesKey("frameRateSwitching")
        val VIDEO_SCALING = stringPreferencesKey("videoScaling")
        val DEINTERLACING = stringPreferencesKey("deinterlacing")
        val TUNNELING_ENABLED = booleanPreferencesKey("tunnelingEnabled")
        val AUDIO_PASSTHROUGH_ENABLED = booleanPreferencesKey("audioPassthroughEnabled")
        val KEEP_CHANNEL_MINUTES = intPreferencesKey("keepChannelMinutes")
        val WARM_PLAYBACK_MODE = stringPreferencesKey("warmPlaybackMode")
        val STARTUP_BUFFER_MILLIS = intPreferencesKey("startupBufferMillis")
        val STARTUP_BUFFER_LEARNED_PROFILE = stringPreferencesKey("startupBufferLearnedProfile")
        val STARTUP_BUFFER_LEARNED_MILLIS = intPreferencesKey("startupBufferLearnedMillis")
        val STARTUP_BUFFER_RECENT_VERDICTS = stringPreferencesKey("startupBufferRecentVerdicts")
        val STARTUP_BUFFER_LEARNING_POLICY = intPreferencesKey("startupBufferLearningPolicy")
    }

    val playerSettings: Flow<PlayerSettings> =
        dataStore.data.map(::playerSettingsFromPreferences)

    suspend fun setAdBreakMode(mode: AdBreakMode) {
        dataStore.edit { it[Keys.AD_BREAK_MODE] = mode.name }
    }

    suspend fun setSkipCuts(enabled: Boolean) {
        dataStore.edit { it[Keys.SKIP_CUTS] = enabled }
    }

    suspend fun setOfferProgramStart(enabled: Boolean) {
        dataStore.edit { it[Keys.OFFER_PROGRAM_START] = enabled }
    }

    suspend fun setSkipLanding(landing: SkipLanding) {
        dataStore.edit { it[Keys.SKIP_LANDING] = landing.name }
    }

    suspend fun setAudioLanguages(languages: List<String>) {
        dataStore.edit { it[Keys.AUDIO_LANGUAGES] = normalizeAudioLanguages(languages).joinToString(",") }
    }

    suspend fun setAudioLanguageSlot(slot: Int, language: String?) {
        dataStore.edit {
            it[Keys.AUDIO_LANGUAGES] = audioLanguagesWithSlot(
                decodePlayerSettings(it).audioLanguages, slot, language,
            ).joinToString(",")
        }
    }

    suspend fun setAudioFormat(format: AudioFormatPreference) {
        dataStore.edit { it[Keys.AUDIO_FORMAT] = format.name }
    }

    suspend fun setAudioDescription(enabled: Boolean) {
        dataStore.edit { it[Keys.AUDIO_DESCRIPTION] = enabled }
    }

    suspend fun setSubtitleLanguage(language: String?) {
        dataStore.edit {
            val normalized = language?.let(::normalizePreferenceLanguage)
            if (normalized == null) it.remove(Keys.SUBTITLE_LANGUAGE)
            else it[Keys.SUBTITLE_LANGUAGE] = normalized
        }
    }

    internal suspend fun resolveStreamProfileSelection(
        discoveredProfiles: List<StreamProfile>,
        observationIsCurrent: () -> Boolean,
    ): StreamProfileId? {
        if (!observationIsCurrent()) return null
        val preferences = dataStore.data.first()
        return preferences.activeProfileId()?.let { serverId ->
            resolveStreamProfileSelection(preferences, serverId, discoveredProfiles, observationIsCurrent)
        }
    }

    private fun resolveStreamProfileSelection(
        preferences: Preferences,
        serverId: ServerProfileId,
        discoveredProfiles: List<StreamProfile>,
        observationIsCurrent: () -> Boolean,
    ): StreamProfileId? {
        val selected = preferences[streamProfileKey(serverId)]
            ?.takeIf(String::isNotBlank)
            ?.let { value -> runCatching { StreamProfileId(value) }.getOrNull() }
            ?.takeIf { id -> discoveredProfiles.any { it.id == id } }
        return selected.takeIf { observationIsCurrent() }
    }

    internal suspend fun setStreamProfile(profileId: StreamProfileId?) {
        dataStore.edit { preferences ->
            val serverId = preferences.activeProfileId() ?: return@edit
            if (profileId == null) {
                preferences.remove(streamProfileKey(serverId))
            } else {
                preferences[streamProfileKey(serverId)] = profileId.value
            }
        }
    }

    suspend fun setTimeshiftEnabled(enabled: Boolean) {
        dataStore.edit { p ->
            p[Keys.TIMESHIFT_ENABLED] = enabled
        }
    }

    suspend fun setFrameRateSwitching(switching: FrameRateSwitching) {
        dataStore.edit { it[Keys.FRAME_RATE_SWITCHING] = switching.name }
    }

    suspend fun setVideoScaling(preset: VideoScalingPreset) {
        dataStore.edit { it[Keys.VIDEO_SCALING] = preset.name }
    }

    suspend fun setDeinterlacing(mode: DeinterlaceMode) {
        dataStore.edit { it[Keys.DEINTERLACING] = mode.name }
    }

    suspend fun setTunnelingEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.TUNNELING_ENABLED] = enabled }
    }

    suspend fun setAudioPassthroughEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.AUDIO_PASSTHROUGH_ENABLED] = enabled }
    }

    suspend fun setKeepChannelMinutes(minutes: Int) {
        require(minutes in keepChannelMinuteChoices)
        dataStore.edit { it[Keys.KEEP_CHANNEL_MINUTES] = minutes }
    }

    suspend fun setWarmPlaybackMode(mode: WarmPlaybackMode) {
        dataStore.edit { it[Keys.WARM_PLAYBACK_MODE] = mode.name }
    }

    suspend fun setStartupBufferMillis(millis: Int) {
        require(millis == STARTUP_BUFFER_AUTOMATIC || millis in STARTUP_BUFFER_FIXED_MILLIS)
        dataStore.edit { it[Keys.STARTUP_BUFFER_MILLIS] = millis }
    }

    /**
     * Learned Automatic level. Kept out of [playerSettings] so that learning
     * never re-emits the settings the playback runtime applies.
     */
    val startupBufferLearning: Flow<StartupBufferLearningState> =
        dataStore.data.map(::decodeStartupBufferLearning)

    /** Atomically replaces the learned state with [transform] of the stored one. */
    internal suspend fun updateStartupBufferLearning(
        transform: (StartupBufferLearningState) -> StartupBufferLearningState,
    ): StartupBufferLearningState {
        var result = StartupBufferLearningState()
        dataStore.edit { p ->
            result = transform(decodeStartupBufferLearning(p))
            val profile = result.profile
            if (profile == null) p.remove(Keys.STARTUP_BUFFER_LEARNED_PROFILE)
            else p[Keys.STARTUP_BUFFER_LEARNED_PROFILE] = profile
            p[Keys.STARTUP_BUFFER_LEARNED_MILLIS] = result.levelMillis
            p[Keys.STARTUP_BUFFER_RECENT_VERDICTS] = result.recentVerdicts
                .takeLast(STARTUP_BUFFER_RECENT_VERDICTS)
                .joinToString("") { if (it == StartupBufferVerdict.TROUBLE) "T" else "C" }
            p[Keys.STARTUP_BUFFER_LEARNING_POLICY] = STARTUP_BUFFER_LEARNING_POLICY
        }
        return result
    }

    internal companion object {
        private fun streamProfileKey(id: ServerProfileId) =
            stringPreferencesKey(profilePreferencePrefix(id) + "streamProfile")
        fun decodeStartupBufferLearning(p: Preferences): StartupBufferLearningState {
            val profile = p[Keys.STARTUP_BUFFER_LEARNED_PROFILE]
            // Learning from other rules restarts at the default level.
            if (p[Keys.STARTUP_BUFFER_LEARNING_POLICY] != STARTUP_BUFFER_LEARNING_POLICY) {
                return StartupBufferLearningState(profile = profile)
            }
            val default = StartupBufferLearningState()
            return StartupBufferLearningState(
                profile = profile,
                levelMillis = p[Keys.STARTUP_BUFFER_LEARNED_MILLIS]
                    ?.takeIf { it in STARTUP_BUFFER_LEARNED_MIN_MILLIS..STARTUP_BUFFER_LEARNED_MAX_MILLIS }
                    ?: default.levelMillis,
                recentVerdicts = decodeRecentVerdicts(p[Keys.STARTUP_BUFFER_RECENT_VERDICTS]),
            )
        }

        /** "T" and "C" per verdict, oldest first; anything else is an empty history. */
        private fun decodeRecentVerdicts(value: String?): List<StartupBufferVerdict> {
            if (value == null || value.length > STARTUP_BUFFER_RECENT_VERDICTS) return emptyList()
            return value.map { letter ->
                when (letter) {
                    'T' -> StartupBufferVerdict.TROUBLE
                    'C' -> StartupBufferVerdict.CLEAN
                    else -> return emptyList()
                }
            }
        }

        fun decodePlayerSettings(p: Preferences): PlayerSettings {
            return PlayerSettings(
                adBreakMode = AdBreakMode.entries.firstOrNull { it.name == p[Keys.AD_BREAK_MODE] } ?: AdBreakMode.ASK,
                skipCuts = p[Keys.SKIP_CUTS] ?: true,
                offerProgramStart = p[Keys.OFFER_PROGRAM_START] ?: true,
                skipLanding = SkipLanding.entries.firstOrNull { it.name == p[Keys.SKIP_LANDING] } ?: SkipLanding.END,
                audioLanguages = normalizeAudioLanguages(p[Keys.AUDIO_LANGUAGES]?.split(',').orEmpty()),
                audioFormat = runCatching { p[Keys.AUDIO_FORMAT]?.let(AudioFormatPreference::valueOf) }
                    .getOrNull() ?: AudioFormatPreference.AUTOMATIC,
                audioDescription = p[Keys.AUDIO_DESCRIPTION] ?: false,
                subtitleLanguage = p[Keys.SUBTITLE_LANGUAGE]?.let(::normalizePreferenceLanguage),
                timeshiftEnabled = p[Keys.TIMESHIFT_ENABLED] ?: true,
                frameRateSwitching = resolveFrameRateSwitching(p[Keys.FRAME_RATE_SWITCHING]),
                videoScaling = VideoScalingPreset.entries.firstOrNull { it.name == p[Keys.VIDEO_SCALING] }
                    ?: VideoScalingPreset.DEVICE,
                deinterlacing = DeinterlaceMode.entries.firstOrNull { it.name == p[Keys.DEINTERLACING] }
                    ?: DeinterlaceMode.AUTOMATIC,
                tunnelingEnabled = p[Keys.TUNNELING_ENABLED] ?: false,
                audioPassthroughEnabled = p[Keys.AUDIO_PASSTHROUGH_ENABLED] ?: true,
                keepChannelMinutes = p[Keys.KEEP_CHANNEL_MINUTES]?.takeIf { it in keepChannelMinuteChoices } ?: 20,
                warmPlaybackMode = WarmPlaybackMode.entries.firstOrNull { it.name == p[Keys.WARM_PLAYBACK_MODE] }
                    ?: WarmPlaybackMode.ON,
                startupBufferMillis = p[Keys.STARTUP_BUFFER_MILLIS]
                    ?.takeIf { it == STARTUP_BUFFER_AUTOMATIC || it in STARTUP_BUFFER_FIXED_MILLIS }
                    ?: STARTUP_BUFFER_AUTOMATIC,
            )
        }

    }
}

internal fun playerSettingsFromPreferences(preferences: Preferences): PlayerSettings =
    PlayerSettingsStore.decodePlayerSettings(preferences)
