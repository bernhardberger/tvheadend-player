package at.bernhardberger.tvhplayer.touch.settings

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import at.bernhardberger.tvheadend.sdk.core.ChannelTagId
import at.bernhardberger.tvheadend.sdk.core.ServerProfileId
import at.bernhardberger.tvheadend.sdk.core.StreamProfile
import at.bernhardberger.tvheadend.sdk.core.StreamProfileId
import at.bernhardberger.tvhplayer.presentation.R as SharedR
import at.bernhardberger.tvhplayer.settings.AdBreakMode
import at.bernhardberger.tvhplayer.settings.PlayerSettings
import at.bernhardberger.tvhplayer.touch.R
import at.bernhardberger.tvhplayer.touch.connect.ActiveConnectionUiState
import at.bernhardberger.tvhplayer.touch.connect.ConnectionStatus
import at.bernhardberger.tvhplayer.touch.ui.TouchDarkColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SettingsScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val heading = SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)

    @Test
    @Config(qualifiers = "en-rUS-w412dp-h892dp-port-xhdpi")
    fun phoneNavigatesCategoriesAndUpdatesPreferences() {
        val state = mutableStateOf(sampleState())
        var cleared = false
        var switchedTo: ServerProfileId? = null
        val actions = SettingsActions(
            onSwitchServer = { switchedTo = it },
            onTimeshift = { state.value = state.value.copy(player = state.value.player.copy(timeshiftEnabled = it)) },
            onAdBreakMode = { state.value = state.value.copy(player = state.value.player.copy(adBreakMode = it)) },
            onClearCache = { cleared = true },
        )
        compose.setContent {
            MaterialTheme(colorScheme = TouchDarkColors) {
                SettingsScreen(state.value, actions)
            }
        }
        compose.onNode(heading and hasText(compose.activity.getString(SharedR.string.nav_settings))).assertIsDisplayed()

        // Servers category drills in and switches saved servers.
        compose.onNode(hasClickAction() and hasText(compose.activity.getString(SharedR.string.server_list_title)))
            .performClick()
        compose.onAllNodesWithText("Home NAS").onFirst().assertIsDisplayed()
        compose.onNodeWithText("Cabin Tuner").performClick()
        compose.runOnIdle { assertEquals(ServerProfileId.from(CABIN_SERVER_ID), switchedTo) }
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }

        // Playback category toggles timeshift.
        compose.onNode(hasClickAction() and hasText(compose.activity.getString(SharedR.string.settings_player)))
            .performClick()
        compose.onNodeWithText(compose.activity.getString(R.string.settings_timeshift_title)).performClick()
        compose.runOnIdle { assertEquals(false, state.value.player.timeshiftEnabled) }
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }

        // Recordings & Ad-Breaks updates mode and clears cache.
        compose.onNode(hasClickAction() and hasText(compose.activity.getString(SharedR.string.nav_recordings)))
            .performClick()
        compose.onNodeWithText(compose.activity.getString(SharedR.string.ad_breaks_automatic)).performClick()
        compose.runOnIdle { assertEquals(AdBreakMode.AUTOMATIC, state.value.player.adBreakMode) }
        compose.onNodeWithText(compose.activity.getString(R.string.settings_cache_clear)).performClick()
        compose.runOnIdle { assertTrue(cleared) }
    }

    @Test
    @Config(qualifiers = "en-rUS-w1280dp-h800dp-land-xhdpi")
    fun tabletWideShowsTwoPaneListAndDetailSurface() {
        val state = mutableStateOf(sampleState())
        var defaultTag: ChannelTagId? = ChannelTagId(99)
        val actions = SettingsActions(
            onSelectDefaultTag = { defaultTag = it },
        )
        compose.setContent {
            MaterialTheme(colorScheme = TouchDarkColors) {
                SettingsScreen(state.value, actions)
            }
        }
        compose.onAllNodesWithText("Home NAS").onFirst().assertIsDisplayed()
        compose.onNode(hasClickAction() and hasText(compose.activity.getString(SharedR.string.settings_channel_tags_nav)))
            .performClick()
        compose.onNode(hasClickAction() and hasText(compose.activity.getString(SharedR.string.settings_channel_tags_nav)))
            .assertIsSelected()
        compose.onNodeWithText("Sports").assertIsDisplayed()
        compose.onNodeWithText(compose.activity.getString(R.string.settings_tags_set_default)).performClick()
        compose.runOnIdle { assertEquals(ChannelTagId(1), defaultTag) }

        compose.onNode(hasClickAction() and hasText(compose.activity.getString(SharedR.string.settings_about)))
            .performClick()
        compose.onNodeWithText("Tvheadend 4.3-2375").assertIsDisplayed()
        compose.onNodeWithText(compose.activity.getString(R.string.settings_about_license)).assertIsDisplayed()
        compose.onNode(hasClickAction() and hasText(compose.activity.getString(R.string.settings_about_license)))
            .assertIsNotEnabled()
    }

    private fun sampleState() = SettingsUiState(
        servers = SettingsServersState(
            active = ActiveConnectionUiState(
                name = "Home NAS",
                address = "nas.local",
                port = 9982,
                username = "tvuser",
                status = ConnectionStatus.Connected,
            ),
            saved = listOf(
                SettingsSavedServer(ServerProfileId.from(HOME_SERVER_ID), "Home NAS", "nas.local", active = true),
                SettingsSavedServer(ServerProfileId.from(CABIN_SERVER_ID), "Cabin Tuner", "cabin.local", active = false),
            ),
        ),
        player = PlayerSettings(),
        streamProfiles = listOf(
            StreamProfile(StreamProfileId(HTSP_PROFILE_ID), "htsp", comment = ""),
            StreamProfile(StreamProfileId(PASS_PROFILE_ID), "pass", comment = ""),
        ),
        tags = SettingsTagsState(
            rows = listOf(
                SettingsTagRow(null, "All channels", visible = true, canDisable = false, isDefault = true),
                SettingsTagRow(ChannelTagId(1), "Sports", visible = true, canDisable = true, isDefault = false),
            ),
        ),
        cacheBytes = 12_500_000L,
        about = SettingsAboutState(versionName = "0.1.0", serverSummary = "Tvheadend 4.3-2375"),
    )

    companion object {
        private const val HOME_SERVER_ID = "11111111-1111-4111-8111-111111111111"
        private const val CABIN_SERVER_ID = "22222222-2222-4222-8222-222222222222"
        private const val HTSP_PROFILE_ID = "33333333333333333333333333333333"
        private const val PASS_PROFILE_ID = "44444444444444444444444444444444"
    }
}
