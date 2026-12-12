package at.bernhardberger.tvhplayer.ui.screens.settings

import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.intl.LocaleList
import androidx.core.app.LocaleManagerCompat
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import at.bernhardberger.tvheadend.sdk.core.CacheStatistics
import at.bernhardberger.tvhplayer.R as AppR
import at.bernhardberger.tvhplayer.presentation.R
import at.bernhardberger.tvhplayer.core.cacheSizeMegabytes
import at.bernhardberger.tvhplayer.settings.AppLanguage
import at.bernhardberger.tvhplayer.settings.ClockFormat
import at.bernhardberger.tvhplayer.settings.GuideProgramSelection
import at.bernhardberger.tvhplayer.settings.UiSettings
import at.bernhardberger.tvhplayer.settings.UiSettingsStore
import at.bernhardberger.tvhplayer.ui.SettingsSection
import at.bernhardberger.tvhplayer.ui.components.depth.DepthLevel
import at.bernhardberger.tvhplayer.ui.components.depth.DepthNavigationState
import at.bernhardberger.tvhplayer.viewmodels.CacheClearState
import at.bernhardberger.tvhplayer.viewmodels.SettingsStorageViewModel
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import java.util.Locale

internal const val LANGUAGE_LEVEL = "app-language"
internal const val CLOCK_FORMAT_LEVEL = "clock-format"
private const val GUIDE_SELECTION_LEVEL = "guide-program-selection"

@Composable
internal fun settingsGeneralLevels(
    navigation: DepthNavigationState,
    settingsStore: UiSettingsStore = koinInject(),
    storageViewModel: SettingsStorageViewModel = koinViewModel(),
): List<DepthLevel> {
    val selectedLanguage = AppLanguage.fromLanguageTags(AppCompatDelegate.getApplicationLocales().toLanguageTags())
    val settings by settingsStore.settings.collectAsStateWithLifecycle(initialValue = UiSettings())
    val statistics by storageViewModel.statistics.collectAsStateWithLifecycle()
    val clearState by storageViewModel.clearState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    return settingsGeneralLevels(
        settings, selectedLanguage, statistics, clearState,
        onSelectLanguage = { language ->
            // Save the parent identity/viewport BEFORE AppCompat recreates the activity.
            navigation.pop()
            // A stored locale the picker no longer lists is its own entry, so Follow system still clears it.
            if (language != selectedLanguage) {
                val system = LocaleManagerCompat.getSystemLocales(context)[0] ?: Locale.getDefault()
                AppCompatDelegate.setApplicationLocales(
                    LocaleListCompat.forLanguageTags(language.applicationLocaleTag(system)))
            }
        },
        onToggleChannelNumbers = { scope.launch { settingsStore.setShowChannelNumbers(!settings.showChannelNumbers) } },
        onSelectGuideProgram = { selection ->
            navigation.pop()
            scope.launch { settingsStore.setGuideProgramSelection(selection) }
        },
        onClearCache = storageViewModel::clearCache,
        onSelectClockFormat = { format ->
            navigation.pop()
            scope.launch { settingsStore.setClockFormat(format) }
        },
    )
}

/** Plain production presentation shared by runtime and deterministic captures. */
@Composable
internal fun settingsGeneralLevels(
    settings: UiSettings,
    selectedLanguage: AppLanguage,
    statistics: CacheStatistics,
    clearState: CacheClearState,
    onSelectLanguage: (AppLanguage) -> Unit,
    onClearCache: () -> Unit,
    onSelectClockFormat: (ClockFormat) -> Unit = {},
    onToggleChannelNumbers: () -> Unit = {},
    onSelectGuideProgram: (GuideProgramSelection) -> Unit = {},
): List<DepthLevel> {
    val clockFormats = listOf(
        ClockFormat.SYSTEM to stringResource(R.string.language_follow_system),
        ClockFormat.TWELVE_HOUR to stringResource(R.string.clock_format_12_hour),
        ClockFormat.TWENTY_FOUR_HOUR to stringResource(R.string.clock_format_24_hour),
    )
    val clockFormatTitle = stringResource(R.string.settings_clock_format)
    val guideSelectionTitle = stringResource(R.string.settings_guide_program_selection)
    val guideSelections = listOf(
        GuideProgramSelection.SHOW_DETAILS to stringResource(R.string.settings_guide_show_details),
        GuideProgramSelection.START_WATCHING to stringResource(R.string.home_start_watching),
    )
    val languages = listOf<Pair<AppLanguage, CharSequence>>(
        AppLanguage.SYSTEM to stringResource(R.string.language_follow_system)) +
        AppLanguage.shipped.map { it to it.nativeLabel() }
    val languageTitle = stringResource(R.string.settings_app_language)
    val announcement = when (clearState) {
        CacheClearState.IDLE -> null
        CacheClearState.CLEARING -> stringResource(R.string.cache_clearing)
        CacheClearState.CLEARED, CacheClearState.FAILED -> null
    }
    val usage = stringResource(R.string.cache_usage, cacheSizeMegabytes(statistics, LocalConfiguration.current.locales[0]))
    return listOf(
        settingsLevel(SettingsSection.GENERAL.name, stringResource(R.string.settings_general), listOf(
            settingsRow(LANGUAGE_LEVEL, languageTitle, languages.firstOrNull { it.first == selectedLanguage }?.second
                ?: selectedLanguage.nativeLabel(), child = LANGUAGE_LEVEL),
            settingsRow(CLOCK_FORMAT_LEVEL, clockFormatTitle,
                clockFormats.first { it.first == settings.clockFormat }.second, child = CLOCK_FORMAT_LEVEL),
            settingsRow("channel-numbers", stringResource(R.string.settings_channel_numbers),
                supporting = stringResource(R.string.settings_channel_numbers_help),
                checked = settings.showChannelNumbers, onClick = onToggleChannelNumbers),
            settingsRow(
                GUIDE_SELECTION_LEVEL, guideSelectionTitle,
                guideSelections.first { it.first == settings.guideProgramSelection }.second,
                child = GUIDE_SELECTION_LEVEL,
            ),
            settingsRow("clear-cache", stringResource(R.string.clear_cache),
                supporting = usage, announcement = announcement,
                busy = clearState == CacheClearState.CLEARING,
                trailingIcon = AppR.drawable.ic_delete_outlined,
                onClick = { if (clearState != CacheClearState.CLEARING) onClearCache() }),
        )),
        settingsLevel(LANGUAGE_LEVEL, languageTitle, languages.map { (language, label) ->
            settingsRow(language.rowId, label, selected = language == selectedLanguage, onClick = { onSelectLanguage(language) })
        }, initialItemId = selectedLanguage.takeIf { it in AppLanguage.shipped }?.rowId ?: AppLanguage.SYSTEM.rowId),
        settingsLevel(CLOCK_FORMAT_LEVEL, clockFormatTitle, clockFormats.map { (format, label) ->
            settingsRow(format.name, label, selected = format == settings.clockFormat, onClick = { onSelectClockFormat(format) })
        }, initialItemId = settings.clockFormat.name),
        settingsLevel(GUIDE_SELECTION_LEVEL, guideSelectionTitle, guideSelections.map { (selection, label) ->
            settingsRow(selection.name, label, selected = selection == settings.guideProgramSelection,
                onClick = { onSelectGuideProgram(selection) })
        }, initialItemId = settings.guideProgramSelection.name,
            description = stringResource(R.string.settings_guide_program_selection_help)),
    )
}

private val AppLanguage.rowId: String get() = languageTag.ifEmpty { "system" }

/** The language's own name, tagged with its locale so TalkBack reads it in that language. */
private fun AppLanguage.nativeLabel() = AnnotatedString(nativeName(), SpanStyle(localeList = LocaleList(languageTag)))
