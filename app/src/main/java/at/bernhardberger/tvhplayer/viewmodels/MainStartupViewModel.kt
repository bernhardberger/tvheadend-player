package at.bernhardberger.tvhplayer.viewmodels

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import at.bernhardberger.tvhplayer.core.ApplianceLaunchRequests
import at.bernhardberger.tvhplayer.core.MainStartupState
import at.bernhardberger.tvhplayer.core.StartupBootstrapCoordinator
import at.bernhardberger.tvhplayer.settings.AppProfileOwner
import at.bernhardberger.tvhplayer.settings.ServerSettings
import at.bernhardberger.tvhplayer.settings.UiSettingsStore
import at.bernhardberger.tvhplayer.settings.toServerSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

class MainStartupViewModel(
    profileOwner: AppProfileOwner,
    uiSettingsStore: UiSettingsStore,
    private val savedStateHandle: SavedStateHandle,
    noteViewingIntent: () -> Unit = {},
) : ViewModel() {
    private val createStartupRequest = shouldCreateStartupRequest(savedStateHandle)
    // Retained requests belong to a return, even before local settings finish loading.
    private val _freshStart = MutableStateFlow(createStartupRequest &&
        savedStateHandle.get<Long>(RETAINED_REQUEST_ID_KEY) == null &&
        savedStateHandle.get<Boolean>(FRESH_START_FINISHED_KEY) != true)
    internal val freshStart = _freshStart.asStateFlow()
    internal fun finishFreshStart() {
        savedStateHandle[FRESH_START_FINISHED_KEY] = true
        _freshStart.value = false
    }
    private val initialActivityIntentPolicy = InitialActivityIntentPolicy(
        allowRestoredIntent = createStartupRequest,
    )
    val applianceLaunchRequests = createRetainedApplianceLaunchRequests(savedStateHandle, noteViewingIntent)
    private val _state = MutableStateFlow<MainStartupState>(MainStartupState.ResolvingLocal)
    val state = _state.asStateFlow()
    private val _runtimeServerSettings = MutableStateFlow<ServerSettings?>(null)
    val runtimeServerSettings = _runtimeServerSettings.asStateFlow()
    private val bootstrapCoordinator = StartupBootstrapCoordinator(
        applianceLaunchRequests = applianceLaunchRequests,
        loadServerSettings = {
            profileOwner.serverProfile.filterNotNull().first().also {
                applianceLaunchRequests.observeProfile(it)
            }.toServerSettings()
        },
        loadUiSettings = { uiSettingsStore.settings.first() },
        createStartupRequest = createStartupRequest,
        onStartupRequestCreationHandled = {
            markStartupRequestCreationHandled(savedStateHandle)
        },
        startupState = _state,
        shouldAskForProfile = {
            if (createStartupRequest) {
                val users = profileOwner.userProfiles.first()
                (users.askAtStartup && users.profiles.size > 1).also {
                    if (it) savedStateHandle[STARTUP_PROFILE_CHOOSER_KEY] = true
                }
            } else savedStateHandle.get<Boolean>(STARTUP_PROFILE_CHOOSER_KEY) == true
        },
    )

    init {
        viewModelScope.launch {
            bootstrapCoordinator.bootstrap()
            // Ready keeps the immutable startup decision; this observation only
            // refreshes the configured/onboarding branch after bootstrap.
            profileOwner.serverProfile.filterNotNull().collect { profile ->
                applianceLaunchRequests.observeProfile(profile)
                _runtimeServerSettings.value = profile.toServerSettings()
            }
        }
    }

    internal fun shouldHandleInitialActivityIntent(activityWasRestored: Boolean): Boolean =
        initialActivityIntentPolicy.shouldHandle(activityWasRestored)

    internal class InitialActivityIntentPolicy(
        private val allowRestoredIntent: Boolean,
    ) {
        private var initialIntentHandled = false

        fun shouldHandle(activityWasRestored: Boolean): Boolean {
            if (initialIntentHandled) return false
            initialIntentHandled = true
            return !activityWasRestored || allowRestoredIntent
        }
    }

    companion object {
        private const val FRESH_START_FINISHED_KEY = "startup.freshStartFinished"
        private const val RETAINED_REQUEST_ID_KEY = "startup.retainedRequestId"
        private const val STARTUP_REQUEST_CREATION_HANDLED_KEY =
            "startup.requestCreationHandled"
        private const val STARTUP_PROFILE_CHOOSER_KEY = "startup.profileChooser"

        internal fun createRetainedApplianceLaunchRequests(
            savedStateHandle: SavedStateHandle,
            noteViewingIntent: () -> Unit = {},
        ): ApplianceLaunchRequests = ApplianceLaunchRequests(
            restoredRequestId = savedStateHandle[RETAINED_REQUEST_ID_KEY],
            onRetainedRequestIdChanged = { requestId ->
                if (requestId == null) {
                    savedStateHandle.remove<Long>(RETAINED_REQUEST_ID_KEY)
                } else {
                    savedStateHandle[RETAINED_REQUEST_ID_KEY] = requestId
                }
            },
            onLaunchRequested = noteViewingIntent,
        )

        internal fun shouldCreateStartupRequest(savedStateHandle: SavedStateHandle): Boolean =
            savedStateHandle.get<Boolean>(STARTUP_REQUEST_CREATION_HANDLED_KEY) != true

        internal fun markStartupRequestCreationHandled(savedStateHandle: SavedStateHandle) {
            savedStateHandle[STARTUP_REQUEST_CREATION_HANDLED_KEY] = true
        }
    }
}
