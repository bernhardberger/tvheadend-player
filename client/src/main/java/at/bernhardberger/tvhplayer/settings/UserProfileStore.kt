package at.bernhardberger.tvhplayer.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import at.bernhardberger.tvheadend.sdk.core.ServerProfileId
import at.bernhardberger.tvheadend.sdk.core.ServerProfileListResult
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

@Serializable
enum class UserProfileMode { FULL, SIMPLE }

@Serializable
data class UserProfile(
    val id: String,
    val name: String,
    val mode: UserProfileMode,
    val connectionIds: List<String>,
    val currentConnectionId: String?,
    val pauseAndRewind: Boolean = false,
    val guide: Boolean = false,
    val recordings: Boolean = false,
)

data class ViewingPolicy(
    val simpleMode: Boolean = false,
    val pauseAndRewind: Boolean = !simpleMode,
    val guide: Boolean = !simpleMode,
    val recordings: Boolean = !simpleMode,
)

fun UserProfile?.viewingPolicy(): ViewingPolicy =
    if (this?.mode == UserProfileMode.SIMPLE) ViewingPolicy(true, pauseAndRewind, guide, recordings)
    else ViewingPolicy()

fun Preferences.viewingPolicy(): ViewingPolicy = activeUserProfile().viewingPolicy()

data class UserProfiles(
    val profiles: List<UserProfile> = emptyList(),
    val active: UserProfile? = null,
    val startWithId: String? = null,
    val lastFull: UserProfile? = null,
    val askAtStartup: Boolean = false,
)

/** The connections this profile uses, or all of them before the first profile exists. */
fun ServerProfileListResult?.usedBy(user: UserProfile?): ServerProfileListResult? =
    if (this is ServerProfileListResult.Available && user != null)
        ServerProfileListResult.Available(profiles.filter { it.id.value in user.connectionIds }, activeId)
    else this

/** True when a profile other than the active one uses the connection too, so removing it here keeps it stored. */
fun UserProfiles.shares(id: ServerProfileId): Boolean =
    profiles.any { it.id != active?.id && id.value in it.connectionIds }

data class UserConnection(val userId: String, val connectionId: ServerProfileId) {
    internal val preferencePrefix: String get() = "user:$userId:${profilePreferencePrefix(connectionId)}"
}

internal val userProfilesKey = stringPreferencesKey("userProfiles")
internal val activeUserProfileKey = stringPreferencesKey("activeUserProfileId")
private val startWithProfileKey = stringPreferencesKey("startWithUserProfileId")
private val askAtStartupKey = booleanPreferencesKey("askForUserProfileAtStartup")
private val fullProfileHistoryKey = stringPreferencesKey("fullUserProfileHistory")

private fun Preferences.userProfiles(): List<UserProfile> =
    this[userProfilesKey]?.let { Json.decodeFromString<List<UserProfile>>(it) }.orEmpty()

internal fun Preferences.activeUserProfile(): UserProfile? =
    this[activeUserProfileKey]?.let { id -> userProfiles().firstOrNull { it.id == id } }

internal fun Preferences.activeUserConnection(): UserConnection? =
    activeUserProfile()?.let { profile ->
        profile.currentConnectionId?.let { UserConnection(profile.id, ServerProfileId.from(it)) }
    }

fun Preferences.userProfileMode(): UserProfileMode = activeUserProfile()?.mode ?: UserProfileMode.FULL

fun MutablePreferences.setUserProfileMode(id: String, mode: UserProfileMode) {
    this[userProfilesKey] = Json.encodeToString(userProfiles().map {
        if (it.id == id) it.copy(mode = mode) else it
    })
    if (this[activeUserProfileKey] == id && mode == UserProfileMode.FULL) recordFullProfile(id)
}

private fun Preferences.fullProfileHistory(): List<String> =
    this[fullProfileHistoryKey]?.let { Json.decodeFromString<List<String>>(it) }.orEmpty()

private fun MutablePreferences.recordFullProfile(id: String) {
    this[fullProfileHistoryKey] = Json.encodeToString(listOf(id) + (fullProfileHistory() - id))
}

/** Preferences.Key's type is the value type; scoping changes only its name. */
@Suppress("UNCHECKED_CAST")
private fun <T> Preferences.Key<T>.withPrefix(prefix: String): Preferences.Key<T> =
    stringPreferencesKey(prefix + name) as Preferences.Key<T>

// Before takeover (including an unavailable first SDK read), readers use defaults and writes are skipped.
fun <T> Preferences.userPreference(key: Preferences.Key<T>): T? =
    this[activeUserProfileKey]?.let { this[key.withPrefix("user:$it:")] }

fun <T> MutablePreferences.setUserPreference(key: Preferences.Key<T>, value: T?) {
    val id = this[activeUserProfileKey] ?: return
    val scoped = key.withPrefix("user:$id:")
    if (value == null) remove(scoped) else this[scoped] = value
}

private fun MutablePreferences.updateActiveUserProfile(update: (UserProfile) -> UserProfile) {
    val id = this[activeUserProfileKey] ?: return
    this[userProfilesKey] = Json.encodeToString(userProfiles().map { if (it.id == id) update(it) else it })
}

internal class UserProfileStore(
    private val dataStore: DataStore<Preferences>,
    private val removeConnectionChoices: (MutablePreferences, Set<String>) -> Unit,
) {
    val state = dataStore.data.map { preferences ->
        val profiles = preferences.userProfiles()
        UserProfiles(
            profiles, preferences.activeUserProfile(), preferences[startWithProfileKey],
            preferences.fullProfileHistory().firstNotNullOfOrNull { id ->
                profiles.firstOrNull { it.id == id && it.mode == UserProfileMode.FULL }
            },
            preferences[askAtStartupKey] == true,
        )
    }.distinctUntilChanged()

    suspend fun active(): UserProfile? = dataStore.data.first().activeUserProfile()

    suspend fun add(name: String): UserProfile? {
        val id = UUID.randomUUID().toString()
        return dataStore.edit { preferences ->
            val profiles = preferences.userProfiles()
            val connection = preferences.activeUserProfile()?.currentConnectionId ?: return@edit
            val accepted = validName(name, profiles) ?: return@edit
            preferences[userProfilesKey] = Json.encodeToString(profiles + UserProfile(
                id, accepted, UserProfileMode.FULL, listOf(connection), connection,
            ))
        }.userProfiles().firstOrNull { it.id == id }
    }

    suspend fun rename(id: String, name: String): Boolean {
        var accepted = false
        dataStore.edit { preferences ->
            val profiles = preferences.userProfiles()
            val valid = validName(name, profiles.filterNot { it.id == id }) ?: return@edit
            if (profiles.none { it.id == id }) return@edit
            preferences[userProfilesKey] = Json.encodeToString(profiles.map {
                if (it.id == id) it.copy(name = valid) else it
            })
            accepted = true
        }
        return accepted
    }

    suspend fun setMode(id: String, mode: UserProfileMode) {
        dataStore.edit { it.setUserProfileMode(id, mode) }
    }

    suspend fun setSimpleSwitches(
        id: String, pauseAndRewind: Boolean? = null, guide: Boolean? = null, recordings: Boolean? = null,
    ) {
        dataStore.edit { preferences ->
            preferences[userProfilesKey] = Json.encodeToString(preferences.userProfiles().map { profile ->
                if (profile.id != id || profile.mode != UserProfileMode.SIMPLE) profile
                else profile.copy(
                    pauseAndRewind = pauseAndRewind ?: profile.pauseAndRewind,
                    guide = guide ?: profile.guide,
                    recordings = recordings ?: profile.recordings,
                )
            })
        }
    }

    suspend fun setStartWith(id: String?, askAtStartup: Boolean = false) {
        dataStore.edit { preferences ->
            if (id != null && preferences.userProfiles().none { it.id == id }) return@edit
            if (askAtStartup) preferences[askAtStartupKey] = true else preferences.remove(askAtStartupKey)
            if (id == null || askAtStartup) preferences.remove(startWithProfileKey)
            else preferences[startWithProfileKey] = id
        }
    }

    suspend fun select(id: String, checkOwnership: () -> Unit = {}): UserProfile =
        checkNotNull(dataStore.edit { preferences ->
            checkOwnership()
            preferences.userProfiles().firstOrNull { it.id == id }?.let { preferences.activate(it) }
        }.activeUserProfile()).also { check(it.id == id) }

    suspend fun selectStartup(): UserProfile = checkNotNull(dataStore.edit { preferences ->
        val profile = preferences.userProfiles().firstOrNull { it.id == preferences[startWithProfileKey] }
            ?: checkNotNull(preferences.activeUserProfile())
        preferences.activate(profile)
    }.activeUserProfile())

    suspend fun remove(id: String, unshared: Set<String>) {
        dataStore.edit { preferences ->
            val profiles = preferences.userProfiles()
            check(profiles.size > 1 && preferences[activeUserProfileKey] != id)
            preferences.removeConnectionData(emptyList(), unshared.map(ServerProfileId::from), unshared)
            preferences.asMap().keys.filter { it.name.startsWith("user:$id:") }.forEach { preferences.remove(it) }
            preferences[userProfilesKey] = Json.encodeToString(profiles.filterNot { it.id == id })
            if (preferences[startWithProfileKey] == id) preferences.remove(startWithProfileKey)
            preferences[fullProfileHistoryKey] = Json.encodeToString(preferences.fullProfileHistory() - id)
        }
    }

    private fun validName(name: String, profiles: List<UserProfile>): String? =
        name.trim().takeIf { candidate ->
            candidate.isNotEmpty() && profiles.none { it.name.equals(candidate, ignoreCase = true) }
        }

    private fun MutablePreferences.activate(profile: UserProfile) {
        this[activeUserProfileKey] = profile.id
        if (profile.mode == UserProfileMode.FULL) recordFullProfile(profile.id)
    }

    suspend fun initialize(connections: ServerProfileListResult.Available, name: String): UserProfile =
        checkNotNull(dataStore.edit { preferences ->
            if (preferences[activeUserProfileKey] != null) return@edit
            val id = UUID.randomUUID().toString()
            val simpleModeKey = booleanPreferencesKey("simpleMode")
            val profile = UserProfile(
                id = id,
                name = name,
                mode = if (preferences[simpleModeKey] == true)
                    UserProfileMode.SIMPLE else UserProfileMode.FULL,
                connectionIds = connections.profiles.map { it.id.value },
                currentConnectionId = connections.activeId?.value,
            )
            preferences.remove(simpleModeKey)
            preferences[userProfilesKey] = Json.encodeToString(listOf(profile))
            preferences.activate(profile)
            preferences.takeOver(profile)
        }.activeUserProfile())

    suspend fun selectConnection(id: ServerProfileId?) = dataStore.edit { preferences ->
        checkNotNull(preferences.activeUserProfile())
        preferences.updateActiveUserProfile { profile ->
            profile.copy(
                connectionIds = if (id == null || id.value in profile.connectionIds) profile.connectionIds
                    else profile.connectionIds + id.value,
                currentConnectionId = id?.value,
            )
        }
    }.activeUserConnection()

    suspend fun reconcile(connections: ServerProfileListResult.Available): UserProfile {
        val listed = connections.profiles.map { it.id.value }
        val available = listed.toSet()
        val snapshot = dataStore.data.first()
        val assigned = snapshot.userProfiles().flatMapTo(mutableSetOf()) { it.connectionIds }
        if (assigned == available) return checkNotNull(snapshot.activeUserProfile())
        return checkNotNull(dataStore.edit { preferences ->
            val profiles = preferences.userProfiles()
            val assignedIds = profiles.flatMapTo(mutableSetOf()) { it.connectionIds }
            val missing = assignedIds - available
            val unowned = listed.filterNot(assignedIds::contains)
            val active = preferences[activeUserProfileKey]
            val deleted = missing.map(ServerProfileId::from)
            preferences.removeConnectionData(profiles.map { it.id }, deleted, missing)
            preferences[userProfilesKey] = Json.encodeToString(profiles.map { profile ->
                profile.copy(
                    connectionIds = profile.connectionIds.filterNot(missing::contains) +
                        if (profile.id == active) unowned else emptyList(),
                    currentConnectionId = profile.currentConnectionId?.takeUnless(missing::contains),
                )
            })
        }.activeUserProfile())
    }

    suspend fun uses(id: ServerProfileId): Boolean = id.value in active()?.connectionIds.orEmpty()

    suspend fun isLastUserOf(id: ServerProfileId): Boolean = dataStore.data.first().let { preferences ->
        val active = preferences[activeUserProfileKey]
        preferences.userProfiles().none { it.id != active && id.value in it.connectionIds }
    }

    suspend fun removeConnection(id: ServerProfileId, removeConnectionData: Boolean) {
        dataStore.edit { preferences ->
            val profile = preferences.activeUserProfile() ?: return@edit
            preferences.removeConnectionData(
                listOf(profile.id), listOf(id), if (removeConnectionData) setOf(id.value) else emptySet(),
            )
            preferences.updateActiveUserProfile {
                it.copy(
                    connectionIds = it.connectionIds - id.value,
                    currentConnectionId = it.currentConnectionId.takeUnless { current -> current == id.value },
                )
            }
        }
    }

    private fun MutablePreferences.removeConnectionData(
        users: List<String>,
        removed: List<ServerProfileId>,
        unowned: Set<String>,
    ) {
        if (removed.isEmpty()) return
        val prefixes = removed.flatMap { id ->
            users.map { UserConnection(it, id).preferencePrefix } +
                listOfNotNull(profilePreferencePrefix(id).takeIf { id.value in unowned })
        }
        asMap().keys.filter { key -> prefixes.any(key.name::startsWith) }.forEach { remove(it) }
        if (unowned.isNotEmpty()) removeConnectionChoices(this, unowned)
    }
}

private val movedUserKeys = setOf(
    "autoStartPlayback", "timeshiftEnabled", "keepChannelMinutes", "adBreakMode", "skipCuts", "offerProgramStart",
    "continueAutomatically", "skipLanding", "audioLanguages", "audioDescription", "subtitleLanguage",
    "showChannelNumbers", "channelsLayout", "guideRowDensity", "guideHeadline", "guideGenreColors",
    "guideProgramSelection",
    "recordingsGrouping", "recordingsSort", "recordingsShow", "recordingsRecordingNowFolder",
)
private val movedUserKeyPrefixes = listOf("homeSection", "channelsProgramArt", "channelsChannelNames")
private val movedConnectionKeys =
    setOf("activeTag", "visibleScopes", "lastChannel", "recentChannels", "recentRecordings")
private val movedTrackKeys = listOf(
    "explicit_audio_choices_v1", "channel_subtitle_choices_v1", "recording_audio_choices_v1",
    "recording_subtitle_choices_v1",
)

/** Run only in the transaction that creates the first profile. */
private fun MutablePreferences.takeOver(profile: UserProfile) {
    remove(stringPreferencesKey("activeServerProfileId"))
    val userPrefix = "user:${profile.id}:"
    val connectionPrefixes = profile.connectionIds.associateWith { "server:$it:" }
    asMap().keys.toList().forEach { key ->
        val name = key.name
        when {
            name in movedUserKeys || movedUserKeyPrefixes.any(name::startsWith) -> move(key, userPrefix)
            connectionPrefixes.values.any { name.startsWith(it) && name.removePrefix(it) in movedConnectionKeys } ->
                move(key, userPrefix)
        }
    }
    movedTrackKeys.forEach { name ->
        val old = remove(stringPreferencesKey(name)) ?: return@forEach
        val entries = try {
            Json.parseToJsonElement(old) as? JsonArray
        } catch (_: IllegalArgumentException) {
            null // An unreadable list already had no choices in the old store.
        }
        val byConnection = entries.orEmpty().filterIsInstance<JsonObject>()
            .groupBy { (it["profile"] as? JsonPrimitive)?.content }
        connectionPrefixes.forEach connection@{ (id, prefix) ->
            val choices = byConnection[id] ?: return@connection
            this[stringPreferencesKey(userPrefix + prefix + name)] =
                JsonArray(choices.map { JsonObject(it - "profile") }).toString()
        }
    }
}

private fun <T> MutablePreferences.move(key: Preferences.Key<T>, prefix: String) {
    remove(key)?.let { this[key.withPrefix(prefix)] = it }
}
