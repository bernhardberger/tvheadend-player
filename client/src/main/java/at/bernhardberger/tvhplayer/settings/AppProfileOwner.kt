package at.bernhardberger.tvhplayer.settings

import at.bernhardberger.tvheadend.sdk.core.SessionCommandResult
import at.bernhardberger.tvheadend.sdk.core.SessionRecoveryDisposition
import at.bernhardberger.tvheadend.sdk.core.SessionState
import at.bernhardberger.tvheadend.sdk.core.RetainedMetadataAuthority

import at.bernhardberger.tvheadend.sdk.android.ServerProfileEditReadResult
import at.bernhardberger.tvheadend.sdk.android.TvheadendServerProfileStore
import at.bernhardberger.tvheadend.sdk.core.CurrentSessionObservation
import at.bernhardberger.tvheadend.sdk.core.SessionObservation
import at.bernhardberger.tvheadend.sdk.core.ChannelId
import at.bernhardberger.tvheadend.sdk.core.ServerProfileAuthenticationMode
import at.bernhardberger.tvheadend.sdk.core.ServerProfileReadResult
import at.bernhardberger.tvheadend.sdk.core.ServerProfileStore
import at.bernhardberger.tvheadend.sdk.core.ServerProfileId
import at.bernhardberger.tvheadend.sdk.core.ServerProfileListResult
import at.bernhardberger.tvheadend.sdk.core.ServerProfileWriteResult
import at.bernhardberger.tvheadend.sdk.core.ServerProfileSummary
import at.bernhardberger.tvhplayer.notices.Notice
import at.bernhardberger.tvhplayer.notices.NoticeCenter
import at.bernhardberger.tvheadend.sdk.core.StreamProfileId
import at.bernhardberger.tvheadend.sdk.core.StreamProfilesResult
import at.bernhardberger.tvheadend.sdk.core.TvheadendSession
import at.bernhardberger.tvheadend.sdk.playback.TvheadendFailure
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext

/** Connection-form operations backed by the process-owned SDK profile store. */
interface ConnectionProfileEditor {
    val serverSettings: Flow<ServerSettings>

    suspend fun loadServerForEditing(
        applyAvailable: (host: String, port: Int, username: String, password: String) -> Unit,
    )

    suspend fun saveServer(host: String, htspPort: Int, label: String? = null)

    /** Setup signed in with the entered login; the save that follows may drop that session first. */
    fun signInTested() = Unit

    suspend fun savePasswordServer(
        host: String,
        htspPort: Int,
        username: String,
        password: String,
        label: String? = null,
    )

    suspend fun clearProfile()
}

class AppProfileOwner(
    private val session: TvheadendSession,
    private val profileStore: ServerProfileStore,
    private val playerSettings: PlayerSettingsStore,
    private val ioDispatcher: CoroutineDispatcher,
    private val readProfileForEditing: suspend (ServerProfileId) -> ServerProfileEditReadResult,
    private val noticeCenter: () -> NoticeCenter? = { null },
    private val defaultUserName: () -> String = { "Default" },
) : ConnectionProfileEditor {
    constructor(
        session: TvheadendSession,
        profileStore: TvheadendServerProfileStore,
        playerSettings: PlayerSettingsStore,
        ioDispatcher: CoroutineDispatcher,
        noticeCenter: () -> NoticeCenter? = { null },
        defaultUserName: () -> String = { "Default" },
    ) : this(
        session = session,
        profileStore = profileStore,
        playerSettings = playerSettings,
        ioDispatcher = ioDispatcher,
        readProfileForEditing = profileStore::loadForEditing,
        noticeCenter = noticeCenter,
        defaultUserName = defaultUserName,
    )

    private val serverMutex = Mutex()
    private val streamMutex = Mutex()
    // Taken only after playback has stopped: discovery must remain able to settle a
    // reconnect retune while stop waits for the playback command serializer.
    private val switchIdentity = Mutex()
    private val mutableSwitchInProgress = MutableStateFlow(false)
    private val switchLifecycle = Any()
    private var switchOwnerClosed = false
    private var activeSwitch: Job? = null
    /** Trial and fallback share a session, but neither is the in-use connection's status. */
    val switchInProgress: StateFlow<Boolean> = mutableSwitchInProgress.asStateFlow()
    private val mutableLiveProfile = MutableStateFlow<ServerProfileId?>(null)
    /** The published session identity; absent until a trial is committed or restored. */
    val liveProfile: StateFlow<ServerProfileId?> = mutableLiveProfile.asStateFlow()
    private var setupTrialConnection = false
    @Volatile private var setupTrialSignedIn = false

    /** Setup holds the connection lock, but keeps this guard across its test-to-save handoff. */
    fun setSetupTrialConnection(trial: Boolean) = synchronized(switchLifecycle) {
        setupTrialConnection = trial
        setupTrialSignedIn = false
        mutableLiveProfile.value = publishedProfileId(
            mutableServerProfile.value, trial || mutableSwitchInProgress.value,
        )
    }

    override fun signInTested() {
        setupTrialSignedIn = true
    }

    /**
     * Serializes setup tests (including their non-cancellable cleanup) with saved-profile
     * commands. A setup releases its test before submitting a save. Once a command is admitted,
     * its caller holds this lock until the process-owned command has actually completed.
     */
    val connectionChanges = Mutex()

    /**
     * Simple mode keeps trying the saved connection even when the SDK requires a profile change.
     * It never changes that profile. Recheck under the same lock as profile changes so an elapsed
     * countdown cannot restart a healthy connection or a connection being used to test setup.
     */
    suspend fun retrySimpleConnection(
        expectedGeneration: Long,
        stillOwned: () -> Boolean,
    ) = connectionChanges.withLock {
        serverMutex.withLock retry@{
            fun ownsRetry() = stillOwned() && configurationGeneration.value == expectedGeneration &&
                synchronized(switchLifecycle) { !setupTrialConnection && !switchOwnerClosed }
            if (!ownsRetry()) return@retry
            val observation = session.observation.value
            try {
                val profile = when (val current = mutableServerProfile.value) {
                    is ServerProfileReadResult.Available -> current
                    ServerProfileReadResult.Unavailable, ServerProfileReadResult.Missing -> {
                        if (ownsRetry()) recoverServerProfile(::ownsRetry)
                        return@retry
                    }
                    null -> return@retry
                }
                val restart = when (val state = observation.sessionState) {
                    is SessionState.Unavailable -> when (state.reason.recoveryDisposition) {
                        SessionRecoveryDisposition.AUTOMATIC_BACKOFF, SessionRecoveryDisposition.EXPLICIT_RETRY -> {
                            session.retry()
                            false
                        }
                        else -> true
                    }
                    is SessionState.Ready -> observation.channelCatalogAuthority == RetainedMetadataAuthority.CURRENT &&
                        observation.channelCatalogForDisplay?.channels?.isEmpty() == true
                    SessionState.Disconnected -> {
                        session.connect(profile.profile)
                        false
                    }
                    else -> false
                }
                if (restart) {
                    session.disconnect()
                    if (ownsRetry()) session.connect(profile.profile)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (ownsRetry()) recoverServerProfile(::ownsRetry)
            }
        }
    }

    private val commands = Channel<ProfileCommand>(
        capacity = Channel.UNLIMITED,
        onUndeliveredElement = { command ->
            command.releaseSensitiveMaterial()
            command.completion.completeExceptionally(
                CancellationException("Profile owner stopped before command execution"),
            )
        },
    )
    private val mutableServerProfile = MutableStateFlow<ServerProfileReadResult?>(null)
    private val mutableConfigurationGeneration = MutableStateFlow(0L)
    val configurationGeneration: StateFlow<Long> = mutableConfigurationGeneration.asStateFlow()
    private val mutableStreamProfiles =
        MutableStateFlow<StreamProfilesResult>(StreamProfilesResult.Failed(TvheadendFailure.NOT_READY))
    private val mutableSelectedStreamProfileId = MutableStateFlow<StreamProfileId?>(null)
    private val mutableSettledStreamProfilesFor =
        MutableStateFlow<CurrentSessionObservation?>(null)
    private var availableForObservation: CurrentSessionObservation? = null

    val serverProfile: StateFlow<ServerProfileReadResult?> = mutableServerProfile.asStateFlow()
    private val mutableProfiles = MutableStateFlow<ServerProfileListResult?>(null)
    val profiles: StateFlow<ServerProfileListResult?> = mutableProfiles.asStateFlow()
    val userProfiles: Flow<UserProfiles> = playerSettings.userProfiles.state
    private var startupProfileSelected = false
    internal var playbackUserConnection: UserConnection? = null
        private set
    val audioProfileId: String? get() = playbackUserConnection?.connectionId?.value
    override val serverSettings: Flow<ServerSettings> = serverProfile
        .filterNotNull()
        .map(ServerProfileReadResult::toServerSettings)
        .distinctUntilChanged()
    val streamProfiles: StateFlow<StreamProfilesResult> = mutableStreamProfiles.asStateFlow()
    val selectedStreamProfileId: StateFlow<StreamProfileId?> =
        mutableSelectedStreamProfileId.asStateFlow()

    suspend fun run() = coroutineScope {
        val discoveryJob = launch { observeStreamProfiles() }
        try {
            withContext(NonCancellable) { initializeServerProfile() }
            for (command in commands) {
                withContext(NonCancellable) { handleCommand(command) }
            }
        } finally {
            val attempt = synchronized(switchLifecycle) {
                switchOwnerClosed = true
                activeSwitch
            }
            withContext(NonCancellable) {
                commands.cancel()
                attempt?.cancelAndJoin()
                discoveryJob.cancelAndJoin()
                mutableSwitchInProgress.value = false
                mutableLiveProfile.value = null
            }
        }
    }

    override suspend fun loadServerForEditing(
        applyAvailable: (host: String, port: Int, username: String, password: String) -> Unit,
    ) {
        val id = (profiles.value as? ServerProfileListResult.Available)?.activeId ?: return
        loadServerForEditing(id, applyAvailable)
    }

    suspend fun loadServerForEditing(
        id: ServerProfileId,
        applyAvailable: (host: String, port: Int, username: String, password: String) -> Unit,
    ) = serverMutex.withLock {
        readServerForEditing(id, readProfileForEditing, profiles, applyAvailable)
    }

    override suspend fun saveServer(host: String, htspPort: Int, label: String?) {
        validateServerAddress(host, htspPort)
        submit(SaveServerCommand(host, htspPort, ServerProfileSummary.normalizeLabel(label)))
    }

    override suspend fun savePasswordServer(
        host: String,
        htspPort: Int,
        username: String,
        password: String,
        label: String?,
    ) {
        validateServerAddress(host, htspPort)
        submit(
            SavePasswordServerCommand(host, htspPort, username, password, ServerProfileSummary.normalizeLabel(label)))
    }

    override suspend fun clearProfile() {
        submit(ClearServerProfileCommand())
    }

    suspend fun selectStreamProfile(profileId: StreamProfileId?) {
        submit(SelectStreamProfileCommand(profileId))
    }

    suspend fun addAnonymous(host: String, port: Int, label: String? = null): SaveServerProfileResult {
        validateServerAddress(host, port)
        val normalizedLabel = ServerProfileSummary.normalizeLabel(label)
        return mutate {
            val list = profileStore.profiles() as? ServerProfileListResult.Available
                ?: return@mutate SaveServerProfileResult.Unavailable
            val stored = existingServerProfile(list.profiles, host, port, null)
            if (stored != null && playerSettings.userProfiles.uses(stored)) {
                postSwitchNotice(noticeCenter, Notice.ServerProfileAlreadyExists)
                return@mutate SaveServerProfileResult.AlreadyExists(stored)
            }
            saveResult(refreshAfterWrite(
                if (stored != null) profileStore.setActive(stored)
                else profileStore.addAnonymous(host, port, normalizedLabel, activate = true),
            ))
        }
    }

    suspend fun addPassword(
        host: String,
        port: Int,
        username: String,
        password: String,
        label: String? = null,
    ): SaveServerProfileResult {
        validateServerAddress(host, port)
        val normalizedLabel = ServerProfileSummary.normalizeLabel(label)
        return mutate {
            val list = profileStore.profiles() as? ServerProfileListResult.Available
                ?: return@mutate SaveServerProfileResult.Unavailable
            val stored = existingServerProfile(list.profiles, host, port, username)
            if (stored != null && playerSettings.userProfiles.uses(stored)) {
                postSwitchNotice(noticeCenter, Notice.ServerProfileAlreadyExists)
                return@mutate SaveServerProfileResult.AlreadyExists(stored)
            }
            saveResult(refreshAfterWrite(
                if (stored != null) attachStored(list, stored, host, port, username, password)
                else profileStore.addPassword(host, port, username, password, normalizedLabel, activate = true),
            ))
        }
    }

    /**
     * Another profile already stores this login, so the active profile shares it. [password] replaces
     * the stored one only when setup signed in with it (even if that session has dropped since) or the stored one
     * can't be read;
     * "Save anyway" after a failed test must not break the connection for the other profile.
     */
    private suspend fun attachStored(
        list: ServerProfileListResult.Available, id: ServerProfileId,
        host: String, port: Int, username: String, password: String,
    ): ServerProfileWriteResult {
        val stored = list.profiles.first { it.id == id }
        if (!setupTrialSignedIn && stored.credentialsAvailable) return profileStore.setActive(id)
        val updated = profileStore.updatePassword(id, host, port, username, password, stored.label)
        return if (updated is ServerProfileWriteResult.Applied) profileStore.setActive(id) else updated
    }

    suspend fun updateAnonymous(id: ServerProfileId, host: String, port: Int, label: String?): SaveServerProfileResult {
        validateServerAddress(host, port)
        val normalizedLabel = ServerProfileSummary.normalizeLabel(label)
        return mutate {
            val list = profileStore.profiles() as? ServerProfileListResult.Available
                ?: return@mutate SaveServerProfileResult.Unavailable
            duplicate(list, host, port, null, noticeCenter, excluding = id)?.let {
                return@mutate SaveServerProfileResult.AlreadyExists(it)
            }
            saveResult(refreshAfterWrite(
                profileStore.updateAnonymous(id, host, port, normalizedLabel), isInUse(id),
            ))
        }
    }

    suspend fun updatePassword(
        id: ServerProfileId,
        host: String,
        port: Int,
        username: String,
        password: String,
        label: String?,
    ): SaveServerProfileResult {
        validateServerAddress(host, port)
        val normalizedLabel = ServerProfileSummary.normalizeLabel(label)
        return mutate {
            val list = profileStore.profiles() as? ServerProfileListResult.Available
                ?: return@mutate SaveServerProfileResult.Unavailable
            duplicate(list, host, port, username, noticeCenter, excluding = id)?.let {
                return@mutate SaveServerProfileResult.AlreadyExists(it)
            }
            saveResult(refreshAfterWrite(
                profileStore.updatePassword(id, host, port, username, password, normalizedLabel), isInUse(id),
            ))
        }
    }

    /** The SDK's active connection can be one the active profile doesn't use. */
    private suspend fun isInUse(id: ServerProfileId): Boolean =
        playerSettings.userProfiles.active()?.currentConnectionId == id.value

    /** Labels do not change the connection or require readable credentials. */
    suspend fun rename(id: ServerProfileId, label: String?): ServerProfileWriteResult {
        val normalizedLabel = ServerProfileSummary.normalizeLabel(label)
        return mutate {
            val result = profileStore.updateLabel(id, normalizedLabel)
            publishStoredProfiles()
            if (result !is ServerProfileWriteResult.Applied)
                postSwitchNotice(noticeCenter, Notice.ServerProfileWriteFailed)
            result
        }
    }

    suspend fun setActive(id: ServerProfileId): ServerProfileWriteResult = mutate {
        if ((mutableProfiles.value as? ServerProfileListResult.Available)?.activeId == id) {
            return@mutate ServerProfileWriteResult.Applied(id)
        }
        refreshAfterWrite(profileStore.setActive(id))
    }

    /** A failed write says so in a notice and gives [failed]; the profiles stay as they were. */
    private suspend fun <T> writeUserProfiles(failed: T, write: suspend (UserProfileStore) -> T): T = try {
        mutate { write(playerSettings.userProfiles) }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        postSwitchNotice(noticeCenter, Notice.UserProfileWriteFailed)
        failed
    }

    /** Null when the name can't be used or the write failed. */
    suspend fun addUserProfile(name: String): UserProfile? = writeUserProfiles(null) { it.add(name) }

    suspend fun renameUserProfile(id: String, name: String): Boolean = writeUserProfiles(false) { it.rename(id, name) }

    suspend fun setUserProfileMode(id: String, mode: UserProfileMode) = writeUserProfiles(Unit) { it.setMode(id, mode) }

    suspend fun setSimpleSwitches(
        id: String, pauseAndRewind: Boolean? = null, guide: Boolean? = null, recordings: Boolean? = null,
    ) = writeUserProfiles(Unit) { it.setSimpleSwitches(id, pauseAndRewind, guide, recordings) }

    suspend fun setStartWithUserProfile(id: String?, askAtStartup: Boolean = false) =
        writeUserProfiles(Unit) { it.setStartWith(id, askAtStartup) }

    suspend fun removeUserProfile(id: String): Boolean = writeUserProfiles(false) write@{ users ->
        val state = users.state.first()
        val target = state.profiles.firstOrNull { it.id == id } ?: return@write false
        if (state.active?.id == id || state.profiles.size == 1) return@write false
        val otherConnections = state.profiles.filterNot { it.id == id }.flatMap { it.connectionIds }.toSet()
        val unshared = target.connectionIds.toSet() - otherConnections
        if (unshared.isNotEmpty()) {
            val stored = profileStore.profiles() as? ServerProfileListResult.Available
                ?: run {
                    postSwitchNotice(noticeCenter, Notice.UserProfileWriteFailed)
                    return@write false
                }
            for (summary in stored.profiles.filter { it.id.value in unshared }) {
                session.cache.clear(summary)
                if (profileStore.remove(summary.id) !is ServerProfileWriteResult.Applied) {
                    reconcileStoredProfiles()
                    postSwitchNotice(noticeCenter, Notice.UserProfileWriteFailed)
                    return@write false
                }
            }
        }
        try {
            users.remove(id, unshared)
        } catch (failure: Exception) {
            // The profile stays, but its unshared connections are gone from the SDK.
            if (unshared.isNotEmpty()) withContext(NonCancellable) { reconcileStoredProfiles() }
            throw failure
        }
        if (unshared.isNotEmpty()) publishStoredProfiles()
        true
    }

    /** Stops playback while the old profile still owns it, then commits the target's identity. */
    suspend fun useUserProfile(
        id: String,
        stillHere: () -> Boolean = { true },
        stopPlayback: suspend () -> Unit,
    ): UserProfile? = try {
        connectionChanges.withLock {
            val users = playerSettings.userProfiles.state.first()
            val target = users.profiles.firstOrNull { it.id == id } ?: return@withLock null
            if (users.active?.id == id) return@withLock null
            fun checkOwnership() {
                if (!stillHere()) throw CancellationException("The profile switch visit ended")
            }
            checkOwnership()
            val connection = target.currentConnectionId?.let(ServerProfileId::from)
            if (connection != null && availableProfiles()?.activeId != connection) {
                return@withLock target.takeIf {
                    switchActiveLocked(connection, null, stopPlayback, target, ::checkOwnership) is
                        ServerProfileWriteResult.Applied
                }
            }

            stopPlayback()
            switchIdentity.withLock {
                val stored = if (connection == null) profileStore.profiles() else null
                val caller = currentCoroutineContext()
                withContext(NonCancellable) {
                    val previous = mutableServerProfile.value
                    val selected = try {
                        if (connection == null) endPlaybackAuthority()
                        playerSettings.userProfiles.select(id) {
                            caller.ensureActive()
                            checkOwnership()
                        }
                    } catch (failure: Exception) {
                        if (connection == null && previous != null)
                            applyServerProfile(previous, disconnected = true)
                        throw failure
                    }
                    when (connection) {
                        null -> {
                            mutableServerProfile.value = ServerProfileReadResult.Missing
                            mutableProfiles.value = stored.withActiveConnection(null)
                        }
                        else -> playbackUserConnection = UserConnection(id, connection)
                    }
                    mutableConfigurationGeneration.value += 1
                    selected
                }
            }
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        postSwitchNotice(noticeCenter, Notice.ServerProfileWriteFailed)
        null
    }

    /**
     * Tests the target on the shared connection; persistence changes only after sign-in succeeds.
     * The switch's own outcome (switched, can't connect, sign-in rejected) goes to [onOutcome] when
     * the caller shows it itself, else to the notice center; a failed write is always a notice.
     */
    suspend fun switchActive(
        id: ServerProfileId,
        onOutcome: ((Notice) -> Unit)? = null,
        beforeConnect: suspend () -> Unit = {},
    ): ServerProfileWriteResult =
        connectionChanges.withLock {
            switchActiveLocked(id, onOutcome, beforeConnect)
        }

    private suspend fun switchActiveLocked(
        id: ServerProfileId,
        onOutcome: ((Notice) -> Unit)?,
        beforeConnect: suspend () -> Unit,
        user: UserProfile? = null,
        checkOwnership: () -> Unit = {},
    ): ServerProfileWriteResult {
            val list = availableProfiles() ?: return unavailableSwitch(noticeCenter)
            if (list.activeId == id) return ServerProfileWriteResult.Applied(id)
            val target = loadSwitchTarget(id) ?: return unavailableSwitch(noticeCenter)
            val previousId = list.activeId
            // A detached user has no logical selection, but the SDK can still have
            // an active summary even when it cannot read that connection's login.
            val previousStoredId = when {
                previousId != null -> previousId
                user != null -> {
                    val sdkList = profileStore.profiles() as? ServerProfileListResult.Available
                        ?: return unavailableSwitch(noticeCenter)
                    sdkList.activeId
                }
                else -> (profileStore.loadActive() as? ServerProfileReadResult.Available)?.id
            }
            val previous = if (previousId == null) ServerProfileReadResult.Missing else profileStore.loadActive()
            val generation = configurationGeneration.value
            val caller = currentCoroutineContext()
            var persisted = false
            var committed = false
            var failureNotice: Notice? = null
            val switchedNotice = switchedProfileNotice(list, id)
            beginSwitch(caller)
            try {
                beforeConnect()
                switchIdentity.lock()
                try {
                    endPlaybackAuthority()
                    val before = session.observation.value
                    if (session.connect(target.profile) != SessionCommandResult.STARTED) {
                        failureNotice = connectionFailedNotice(list, id)
                        return ServerProfileWriteResult.Unavailable
                    }
                    val outcome = awaitSwitchOutcome(session, before)
                    currentCoroutineContext().ensureActive()
                    if (configurationGeneration.value != generation)
                        return ServerProfileWriteResult.Unavailable
                    if (outcome is SessionState.Unavailable) {
                        failureNotice = failedSwitchNotice(list, id, outcome)
                        return ServerProfileWriteResult.Unavailable
                    }
                    return withContext(NonCancellable) {
                        checkOwnership()
                        val result = profileStore.setActive(id)
                        if (result is ServerProfileWriteResult.Applied) {
                            persisted = true
                            // With no previous selection there is no rollback API or connection to
                            // return to: once persistence starts, that successful selection wins.
                            if (previousStoredId != null) caller.ensureActive()
                            publishSwitchedProfile(id, target, user) {
                                if (previousStoredId != null) {
                                    caller.ensureActive()
                                    checkOwnership()
                                }
                            }
                            committed = true
                        } else {
                            postSwitchNotice(noticeCenter, Notice.ServerProfileWriteFailed)
                        }
                        result
                    }
                } finally {
                    try {
                        if (!(committed && user != null) &&
                            shouldRestoreSwitch(committed, caller, persisted, previousStoredId) {
                                switchGenerationMatches(configurationGeneration, generation, committed) })
                            withContext(NonCancellable) {
                                rollBackOrRecover(committed) {
                                    if (user != null || previousId != previousStoredId) {
                                        // The user selection did not commit. The SDK's prior stored
                                        // selection can differ from the prior logical connection.
                                        val rollbackFailed = persisted && (previousStoredId == null ||
                                            profileStore.setActive(previousStoredId) !is
                                                 ServerProfileWriteResult.Applied)
                                        if (persisted && user == null) {
                                            playerSettings.userProfiles.selectConnection(previousId)
                                        }
                                        publishStoredProfiles()
                                        applyServerProfile(if (rollbackFailed && previousId != null)
                                            ServerProfileReadResult.Unavailable else previous)
                                        if (committed) mutableConfigurationGeneration.value += 1
                                        if (rollbackFailed) {
                                            postSwitchNotice(noticeCenter, Notice.ServerProfileWriteFailed)
                                        }
                                        if (caller.isActive) reportSwitch(noticeCenter, onOutcome, failureNotice)
                                    } else {
                                        restoreSwitch(persisted, previousId, previous,
                                            caller, onOutcome, failureNotice, committed)
                                    }
                                }
                            }
                        else if (committed && caller.isActive)
                            // The retained outcome: no rollback ran. Generic connection notices stay suppressed
                            // until the switch ends, so this is the only one.
                            reportSwitch(noticeCenter, onOutcome, switchedNotice)
                    } finally {
                        switchIdentity.unlock()
                    }
                }
            } finally {
                endSwitch()
            }
    }

    private fun availableProfiles() = profiles.value as? ServerProfileListResult.Available

    private suspend fun loadSwitchTarget(id: ServerProfileId) =
        profileStore.load(id) as? ServerProfileReadResult.Available

    private fun beginSwitch(caller: CoroutineContext) = synchronized(switchLifecycle) {
        if (switchOwnerClosed) throw CancellationException("Profile owner stopped before switch execution")
        activeSwitch = caller[Job]
        mutableSwitchInProgress.value = true
        mutableLiveProfile.value = null
    }

    private fun endSwitch() = synchronized(switchLifecycle) {
        activeSwitch = null
        mutableSwitchInProgress.value = false
        mutableLiveProfile.value = publishedProfileId(mutableServerProfile.value, setupTrialConnection)
    }

    private suspend fun publishSwitchedProfile(
        id: ServerProfileId, target: ServerProfileReadResult.Available, user: UserProfile?,
        checkOwnership: () -> Unit,
    ) {
        val existingConnection = if (user == null) playerSettings.userProfiles.selectConnection(id) else null
        val profiles = profileStore.profiles()
        val connection = if (user == null) existingConnection else {
            check((profiles as? ServerProfileListResult.Available)?.activeId == id)
            UserConnection(playerSettings.userProfiles.select(user.id, checkOwnership).id, id)
        }
        // No suspension follows the generation change: a partial publication still belongs to
        // the original generation and must roll back, just like a failed persistence operation.
        mutableConfigurationGeneration.value += 1
        playbackUserConnection = connection
        mutableProfiles.value = profiles
        mutableServerProfile.value = target
    }

    /** A rollback whose own reads or writes fail must not leave the trial connected or published. */
    private suspend fun rollBackOrRecover(committed: Boolean, rollBack: suspend () -> Unit) = try {
        rollBack()
    } catch (_: Exception) {
        recoverServerProfile()
        if (committed) mutableConfigurationGeneration.value += 1
        postSwitchNotice(noticeCenter, Notice.ServerProfileWriteFailed)
    }

    private suspend fun restoreSwitch(
        persisted: Boolean, previousId: ServerProfileId?, previous: ServerProfileReadResult,
        caller: CoroutineContext, onOutcome: ((Notice) -> Unit)?, failureNotice: Notice?, committed: Boolean,
    ) {
        val (restored, sdkRollbackFailed) = if (persisted) {
            readBackSwitchRollback(profileStore, previousId, mutableProfiles)
        } else previous to false
        var settingsRollbackFailed = false
        if (persisted) {
            val id = (mutableProfiles.value as? ServerProfileListResult.Available)?.activeId
            if (id != null) {
                try {
                    playerSettings.userProfiles.selectConnection(id)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    settingsRollbackFailed = true
                }
            }
        }
        applyServerProfile(if (settingsRollbackFailed) ServerProfileReadResult.Unavailable else restored)
        if (committed) mutableConfigurationGeneration.value += 1
        if (sdkRollbackFailed || settingsRollbackFailed) postSwitchNotice(noticeCenter, Notice.ServerProfileWriteFailed)
        // A cancelled attempt has no switch outcome; rollback write failures still need feedback.
        if (caller.isActive) reportSwitch(noticeCenter, onOutcome, failureNotice)
    }

    suspend fun remove(id: ServerProfileId): ServerProfileWriteResult = mutate { removeProfile(id) }

    private suspend fun refreshAfterWrite(
        result: ServerProfileWriteResult,
        affectsActive: Boolean = true,
    ): ServerProfileWriteResult {
        if (result is ServerProfileWriteResult.Applied && affectsActive) {
            endPlaybackAuthority()
            mutableConfigurationGeneration.value += 1
            val stored = profileStore.profiles()
            mutableProfiles.value = stored
            val available = stored as? ServerProfileListResult.Available
            if (available?.activeId != result.id) {
                applyServerProfile(ServerProfileReadResult.Unavailable, disconnected = true)
                return ServerProfileWriteResult.Unavailable
            }
            val store = playerSettings.userProfiles
            if (store.active() == null) store.initialize(available, defaultUserName())
            store.selectConnection(result.id)
            applyServerProfile(profileStore.loadActive(), disconnected = true)
        } else {
            publishStoredProfiles()
        }
        return result
    }

    private suspend fun removeProfile(id: ServerProfileId): ServerProfileWriteResult {
        val active = playerSettings.userProfiles.active()?.currentConnectionId == id.value
        if (active) {
            mutableConfigurationGeneration.value += 1
            session.disconnect()
            playbackUserConnection = null
            mutableServerProfile.value = ServerProfileReadResult.Missing
            mutableLiveProfile.value = null
        }
        val listResult = profileStore.profiles()
        val list = listResult as? ServerProfileListResult.Available
        val summary = list?.profiles?.find { it.id == id }
        if (summary == null) {
            mutableProfiles.value = listResult.withActiveConnection(
                playerSettings.userProfiles.active()?.currentConnectionId,
            )
            if (active) recoverServerProfile()
            postSwitchNotice(noticeCenter, Notice.ServerProfileWriteFailed)
            return if (list == null) ServerProfileWriteResult.Unavailable else ServerProfileWriteResult.NotFound
        }
        val lastUser = playerSettings.userProfiles.isLastUserOf(id)
        if (lastUser) session.cache.clear(summary)
        val result = if (lastUser) profileStore.remove(id) else ServerProfileWriteResult.Applied(id)
        if (result is ServerProfileWriteResult.Applied) {
            var cleanupFailed = false
            val detached = try {
                playerSettings.userProfiles.removeConnection(id, removeConnectionData = lastUser)
                true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // The SDK deletion is durable even if app-owned cleanup failed. A shared
                // connection is only detached here, so without that write nothing was removed.
                cleanupFailed = true
                lastUser
            }
            // A removed connection must not stay referenced because the first cleanup failed.
            if (cleanupFailed && lastUser) reconcileStoredProfiles() else publishStoredProfiles()
            if (!detached) {
                if (active) recoverServerProfile()
                postSwitchNotice(noticeCenter, Notice.ServerProfileWriteFailed)
                return ServerProfileWriteResult.Unavailable
            }
            noticeCenter()?.let { center ->
                center.post(Notice.ServerProfileRemoved(id, serverProfileDisplayName(summary)), center.context())
            }
        } else {
            publishStoredProfiles()
            if (active) recoverServerProfile()
            postSwitchNotice(noticeCenter, Notice.ServerProfileWriteFailed)
        }
        return result
    }

    private suspend fun <T> mutate(operation: suspend () -> T): T {
        val command = MutateServerCommand(operation)
        submit(command)
        @Suppress("UNCHECKED_CAST")
        return command.result as T
    }

    suspend fun selectedStreamProfileIdFor(
        observation: CurrentSessionObservation,
        channelId: ChannelId? = null,
    ): StreamProfileId? {
        awaitStreamProfileDiscovery(mutableSettledStreamProfilesFor, session.observation, observation)
        val profile = audioProfileId
        val channelChoice = readChannelStreamProfileChoice(playerSettings, profile, channelId)
        return streamMutex.withLock {
            if (availableForObservation !== observation ||
                session.observation.value.currentSession !== observation || audioProfileId != profile
            ) return@withLock null
            listedStreamProfile(mutableStreamProfiles.value, channelChoice, mutableSelectedStreamProfileId.value)
        }
    }

    private suspend fun submit(command: ProfileCommand) {
        var submitted = false
        suspend fun submitAndAwait() {
            currentCoroutineContext().ensureActive()
            // Non-suspending admission has no prompt-cancellation gap between delivery and
            // recording ownership. A cancelled sender must still await an admitted command.
            commands.trySend(command).getOrThrow()
            submitted = true
            // Admission transfers ownership to run(); cancellation cannot release the session
            // to a setup test while that command is still changing it.
            withContext(NonCancellable) { command.completion.await() }
        }
        try {
            if (command is ServerProfileCommand) connectionChanges.withLock { submitAndAwait() }
            else submitAndAwait()
        } finally {
            // A caller cancelled while waiting for setup cleanup never reached the channel.
            if (!submitted) command.releaseSensitiveMaterial()
        }
    }

    private suspend fun handleCommand(command: ProfileCommand) {
        var failure: Exception? = null
        val generationBefore = mutableConfigurationGeneration.value
        try {
            when (command) {
                is SaveServerCommand -> commitServer(command.host, command.port, command.label)
                is SavePasswordServerCommand -> commitPasswordServer(
                    command.host,
                    command.port,
                    command.username,
                    command.password,
                    command.label,
                )
                is ClearServerProfileCommand -> clearServerProfile()
                is SelectStreamProfileCommand -> commitStreamProfileSelection(command.profileId)
                is MutateServerCommand<*> -> serverMutex.withLock { command.execute() }
            }
        } catch (error: Exception) {
            try {
                if (command is ServerProfileCommand &&
                    (command !is MutateServerCommand<*> || mutableConfigurationGeneration.value != generationBefore)) {
                    if (mutableConfigurationGeneration.value == generationBefore) {
                        mutableConfigurationGeneration.value += 1
                    }
                    recoverServerProfile()
                }
            } catch (recoveryError: Throwable) {
                command.releaseSensitiveMaterial()
                command.completion.completeExceptionally(recoveryError)
                throw recoveryError
            }
            failure = error
        } catch (error: Throwable) {
            command.releaseSensitiveMaterial()
            command.completion.completeExceptionally(error)
            throw error
        }
        command.releaseSensitiveMaterial()
        if (failure == null) {
            command.completion.complete(Unit)
        } else {
            command.completion.completeExceptionally(failure)
        }
    }

    private suspend fun commitServer(host: String, htspPort: Int, label: String?) = serverMutex.withLock {
        val list = profileStore.profiles() as? ServerProfileListResult.Available ?: error("Server profiles unavailable")
        val id = playerSettings.userProfiles.active()?.currentConnectionId?.let(ServerProfileId::from)
        duplicate(list, host, htspPort, null, noticeCenter, excluding = id)?.let {
            if (id == null) check(refreshAfterWrite(profileStore.setActive(it)) is ServerProfileWriteResult.Applied)
            return@withLock
        }
        val result = if (id == null) profileStore.addAnonymous(host, htspPort, label, activate = true)
        else profileStore.updateAnonymous(id, host, htspPort, label ?: list.profiles.find { it.id == id }?.label)
        check(refreshAfterWrite(result) is ServerProfileWriteResult.Applied)
    }

    private suspend fun commitPasswordServer(
        host: String,
        htspPort: Int,
        username: String,
        password: String,
        label: String?,
    ) = serverMutex.withLock {
        val list = profileStore.profiles() as? ServerProfileListResult.Available ?: error("Server profiles unavailable")
        val id = playerSettings.userProfiles.active()?.currentConnectionId?.let(ServerProfileId::from)
        duplicate(list, host, htspPort, username, noticeCenter, excluding = id)?.let {
            if (id == null) check(refreshAfterWrite(profileStore.setActive(it)) is ServerProfileWriteResult.Applied)
            return@withLock
        }
        val result =
            if (id == null) profileStore.addPassword(host, htspPort, username, password, label, activate = true)
        else profileStore.updatePassword(
            id, host, htspPort, username, password, label ?: list.profiles.find { it.id == id }?.label,
        )
        check(refreshAfterWrite(result) is ServerProfileWriteResult.Applied)
    }

    private suspend fun clearServerProfile() = serverMutex.withLock {
        val id = (mutableProfiles.value as? ServerProfileListResult.Available)?.activeId ?: return@withLock
        check(removeProfile(id) is ServerProfileWriteResult.Applied)
    }

    private suspend fun commitStreamProfileSelection(
        profileId: StreamProfileId?,
    ) = streamMutex.withLock {
        val observation = availableForObservation ?: return@withLock
        val available = mutableStreamProfiles.value as? StreamProfilesResult.Available
            ?: return@withLock
        if (session.observation.value.currentSession !== observation) return@withLock
        if (profileId != null && available.profiles.none { it.id == profileId }) return@withLock

        playerSettings.setStreamProfile(profileId)
        if (
            session.observation.value.currentSession === observation &&
            availableForObservation === observation &&
            mutableStreamProfiles.value === available
        ) {
            mutableSelectedStreamProfileId.value = profileId
        }
    }

    private suspend fun observeStreamProfiles() {
        session.observation
            .map { it.currentSession }
            .distinctUntilChanged { previous, current -> previous === current }
            .collectLatest { observation ->
                streamMutex.withLock {
                    availableForObservation = null
                    mutableSettledStreamProfilesFor.value = null
                    mutableSelectedStreamProfileId.value = null
                    mutableStreamProfiles.value = StreamProfilesResult.Failed(TvheadendFailure.NOT_READY)
                }
                if (observation == null) return@collectLatest

                val result = try {
                    withContext(ioDispatcher) { session.getStreamProfiles(observation) }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    StreamProfilesResult.Failed(TvheadendFailure.TRANSPORT_UNAVAILABLE)
                }
                if (session.observation.value.currentSession !== observation) {
                    return@collectLatest
                }

                // Discovery may finish during a trial connection. Resolve preferences only once
                // its identity has committed (or the previous connection has been restored).
                switchIdentity.withLock { streamMutex.withLock {
                    if (session.observation.value.currentSession !== observation) {
                        return@withLock
                    }
                    val selected = if (result is StreamProfilesResult.Available) {
                        try {
                            playerSettings.resolveStreamProfileSelection(result.profiles) {
                                session.observation.value.currentSession === observation
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            null
                        }
                    } else {
                        null
                    }
                    if (session.observation.value.currentSession !== observation) {
                        return@withLock
                    }
                    availableForObservation = observation.takeIf {
                        result is StreamProfilesResult.Available
                    }
                    mutableSelectedStreamProfileId.value = selected
                    mutableStreamProfiles.value = result
                    mutableSettledStreamProfilesFor.value = observation
                } }
            }
    }

    private suspend fun initializeServerProfile() {
        try {
            serverMutex.withLock {
                applyServerProfile(readSelectedConnection())
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            try {
                session.disconnect()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // The safe profile state still has to become observable.
            }
            mutableServerProfile.value = ServerProfileReadResult.Unavailable
        }
    }

    private suspend fun recoverServerProfile(stillOwned: () -> Boolean = { true }) {
        val readback = try {
            readSelectedConnection()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        if (!stillOwned()) return
        if (readback != null) {
            try {
                applyServerProfile(readback, stillOwned = stillOwned)
                return
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Fall through to a safe disconnected presentation.
            }
        }
        try {
            session.disconnect()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // The released profile is still unavailable to the app.
        }
        playbackUserConnection = null
        mutableServerProfile.value = ServerProfileReadResult.Unavailable
        mutableLiveProfile.value = null
    }

    private suspend fun readSelectedConnection(): ServerProfileReadResult {
        val stored = profileStore.profiles()
        var available = stored as? ServerProfileListResult.Available ?: run {
            mutableProfiles.value = stored
            return ServerProfileReadResult.Unavailable
        }
        val users = playerSettings.userProfiles
        if (users.active() == null) users.initialize(available, defaultUserName()) else users.reconcile(available)
        val profile = if (!startupProfileSelected) {
            users.selectStartup().also { startupProfileSelected = true }
        } else checkNotNull(users.active())
        val id = profile.currentConnectionId?.let(ServerProfileId::from)
        if (id != available.activeId) {
            // The SDK has no clear-active operation. Do not start an unowned selection.
            if (id == null) {
                mutableProfiles.value = ServerProfileListResult.Available(available.profiles, activeId = null)
                return ServerProfileReadResult.Missing
            }
            if (profileStore.setActive(id) !is ServerProfileWriteResult.Applied) {
                mutableProfiles.value = ServerProfileListResult.Available(available.profiles, activeId = null)
                return ServerProfileReadResult.Unavailable
            }
            val updated = profileStore.profiles()
            available = updated as? ServerProfileListResult.Available ?: run {
                mutableProfiles.value = updated
                return ServerProfileReadResult.Unavailable
            }
            if (available.activeId != id) {
                mutableProfiles.value = ServerProfileListResult.Available(available.profiles, activeId = null)
                return ServerProfileReadResult.Unavailable
            }
        }
        mutableProfiles.value = available
        if (id == null) return ServerProfileReadResult.Missing
        return profileStore.loadActive().let {
            if (it is ServerProfileReadResult.Available && it.id != id) ServerProfileReadResult.Unavailable else it
        }
    }

    /** Drops what the SDK no longer stores from the profiles; the next start repeats it when that write fails too. */
    private suspend fun reconcileStoredProfiles() {
        val stored = profileStore.profiles()
        if (stored is ServerProfileListResult.Available) try {
            playerSettings.userProfiles.reconcile(stored)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // The stored list below is still the truth for this run.
        }
        publishStoredProfiles()
    }

    private suspend fun publishStoredProfiles() {
        mutableProfiles.value = profileStore.profiles().withActiveConnection(
            playerSettings.userProfiles.active()?.currentConnectionId,
        )
    }

    private suspend fun endPlaybackAuthority() {
        mutableLiveProfile.value = null
        playbackUserConnection = null
        session.disconnect()
    }

    private suspend fun applyServerProfile(
        readback: ServerProfileReadResult,
        disconnected: Boolean = false,
        stillOwned: () -> Boolean = { true },
    ) {
        if (!disconnected) endPlaybackAuthority()
        val user = if (readback is ServerProfileReadResult.Available) playerSettings.userProfiles.active() else null
        val profile =
            if (readback is ServerProfileReadResult.Available && readback.id.value != user?.currentConnectionId)
            ServerProfileReadResult.Unavailable else readback
        val id = (profile as? ServerProfileReadResult.Available)?.id
        when (profile) {
            is ServerProfileReadResult.Available -> if (stillOwned()) session.connect(profile.profile)
            ServerProfileReadResult.Missing,
            ServerProfileReadResult.Unavailable -> Unit
        }
        playbackUserConnection = if (user != null && id != null && id.value == user.currentConnectionId)
            UserConnection(user.id, id) else null
        mutableServerProfile.value = profile
        setSetupTrialConnection(false)
    }
}

private fun ServerProfileListResult?.withActiveConnection(currentId: String?): ServerProfileListResult? =
    if (this is ServerProfileListResult.Available && activeId?.value != currentId)
        ServerProfileListResult.Available(profiles, activeId = null)
    else this

private fun reportSwitch(noticeCenter: () -> NoticeCenter?, onOutcome: ((Notice) -> Unit)?, notice: Notice?) {
    if (onOutcome != null) notice?.let(onOutcome) else postSwitchNotice(noticeCenter, notice)
}

private suspend fun awaitStreamProfileDiscovery(
    settled: StateFlow<CurrentSessionObservation?>,
    current: StateFlow<SessionObservation>,
    observation: CurrentSessionObservation,
) {
    combine(settled, current) { settledFor, session ->
        settledFor === observation || session.currentSession !== observation
    }.first { it }
}

private fun listedStreamProfile(
    profiles: StreamProfilesResult,
    channelChoice: String?,
    connectionChoice: StreamProfileId?,
): StreamProfileId? = (profiles as? StreamProfilesResult.Available)?.profiles
    ?.firstOrNull { it.id.value == channelChoice }?.id ?: connectionChoice

private suspend fun readChannelStreamProfileChoice(
    settings: PlayerSettingsStore,
    profile: String?,
    channelId: ChannelId?,
): String? = try {
    if (profile != null && channelId != null) settings.channelStreamProfiles.read(profile, channelId.value) else null
} catch (_: java.io.IOException) {
    null
}

private sealed class ProfileCommand {
    val completion = CompletableDeferred<Unit>()

    open fun releaseSensitiveMaterial() = Unit

    final override fun toString(): String = "ProfileCommand(<redacted>)"
}

private fun switchGenerationMatches(generationState: StateFlow<Long>, generation: Long, committed: Boolean): Boolean =
    generationState.value == generation || committed && generationState.value == generation + 1

private fun unavailableSwitch(noticeCenter: () -> NoticeCenter?): ServerProfileWriteResult.Unavailable {
    noticeCenter()?.let { it.post(Notice.ServerProfileWriteFailed, it.context()) }
    return ServerProfileWriteResult.Unavailable
}

private fun shouldRestoreSwitch(
    committed: Boolean,
    caller: CoroutineContext,
    persisted: Boolean,
    previousId: ServerProfileId?,
    generationMatches: () -> Boolean,
): Boolean =
    when {
        // Without an old selection, failed publication must reconcile the persisted target,
        // even though a completed switch cannot roll back to "no connection".
        !committed -> generationMatches()
        !caller.isActive -> switchCanRestore(persisted, previousId) && generationMatches()
        else -> false
    }

private fun switchCanRestore(persisted: Boolean, previousId: ServerProfileId?): Boolean =
    !persisted || previousId != null

private fun saveResult(result: ServerProfileWriteResult): SaveServerProfileResult {
    return when (result) {
        is ServerProfileWriteResult.Applied -> SaveServerProfileResult.Applied(result.id)
        ServerProfileWriteResult.NotFound -> SaveServerProfileResult.NotFound
        ServerProfileWriteResult.Unavailable -> SaveServerProfileResult.Unavailable
    }
}

private sealed class ServerProfileCommand : ProfileCommand()

private class SaveServerCommand(
    val host: String,
    val port: Int,
    val label: String?,
) : ServerProfileCommand()

private class SavePasswordServerCommand(
    val host: String,
    val port: Int,
    username: String,
    password: String,
    val label: String?,
) : ServerProfileCommand() {
    var username = username
        private set
    var password = password
        private set
    private var released = false

    override fun releaseSensitiveMaterial() = synchronized(this) {
        if (released) return@synchronized
        released = true
        username = ""
        password = ""
    }
}

private class ClearServerProfileCommand : ServerProfileCommand()

private class MutateServerCommand<T>(operation: suspend () -> T) : ServerProfileCommand() {
    private var operation: (suspend () -> T)? = operation
    var result: T? = null
        private set
    suspend fun execute() { result = checkNotNull(operation).invoke() }
    override fun releaseSensitiveMaterial() { operation = null }
}

sealed interface SaveServerProfileResult {
    data class Applied(val id: ServerProfileId) : SaveServerProfileResult
    data class AlreadyExists(val id: ServerProfileId) : SaveServerProfileResult
    data object NotFound : SaveServerProfileResult
    data object Unavailable : SaveServerProfileResult
}

private class SelectStreamProfileCommand(
    val profileId: StreamProfileId?,
) : ProfileCommand()

fun ServerProfileReadResult.toServerSettings(): ServerSettings = when (this) {
    is ServerProfileReadResult.Available -> serverSettingsForEditing(
        host = host,
        htspPort = port,
        passwordConfigured = authenticationMode == ServerProfileAuthenticationMode.PASSWORD,
    )
    ServerProfileReadResult.Missing,
    ServerProfileReadResult.Unavailable -> ServerSettings()
}
