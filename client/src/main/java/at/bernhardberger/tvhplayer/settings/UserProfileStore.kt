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
)

data class UserConnection(val userId: String, val connectionId: ServerProfileId) {
    internal val preferencePrefix: String get() = "user:$userId:${profilePreferencePrefix(connectionId)}"
}

internal val userProfilesKey = stringPreferencesKey("userProfiles")
internal val activeUserProfileKey = stringPreferencesKey("activeUserProfileId")

private fun Preferences.userProfiles(): List<UserProfile> =
    this[userProfilesKey]?.let { Json.decodeFromString<List<UserProfile>>(it) }.orEmpty()

internal fun Preferences.activeUserProfile(): UserProfile? =
    this[activeUserProfileKey]?.let { id -> userProfiles().firstOrNull { it.id == id } }

internal fun Preferences.activeUserConnection(): UserConnection? =
    activeUserProfile()?.let { profile ->
        profile.currentConnectionId?.let { UserConnection(profile.id, ServerProfileId.from(it)) }
    }

fun Preferences.userProfileMode(): UserProfileMode = activeUserProfile()?.mode ?: UserProfileMode.FULL

fun MutablePreferences.setUserProfileMode(mode: UserProfileMode) {
    updateActiveUserProfile { it.copy(mode = mode) }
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
    suspend fun active(): UserProfile? = dataStore.data.first().activeUserProfile()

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
            preferences[activeUserProfileKey] = id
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
    "recordingsGrouping", "recordingsSort", "recordingsShow", "recordingsRecordingNowFolder",
)
private val movedUserKeyPrefixes = listOf("homeSection", "channelsProgramArt", "channelsChannelNames")
private val movedConnectionKeys = setOf("activeTag", "visibleScopes", "lastChannel", "recentChannels", "recentRecordings")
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
