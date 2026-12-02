package at.bernhardberger.tvhplayer.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.emptyPreferences
import at.bernhardberger.tvheadend.sdk.core.ServerProfileId
import at.bernhardberger.tvheadend.sdk.core.ServerProfileListResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json

internal class InMemoryPreferencesDataStore(
    initial: Preferences = emptyPreferences(),
    private val beforeUpdate: suspend () -> Unit = {},
) : DataStore<Preferences> {
    private val state = MutableStateFlow(initial)
    private val mutex = Mutex()

    override val data: Flow<Preferences> = state

    override suspend fun updateData(
        transform: suspend (Preferences) -> Preferences,
    ): Preferences = mutex.withLock {
        beforeUpdate()
        transform(state.value).also { state.value = it }
    }
}

internal const val TEST_USER_ID = "test-user"

internal fun testUserConnection(id: ServerProfileId) = UserConnection(TEST_USER_ID, id)

internal fun testUserConnection(id: String) = testUserConnection(ServerProfileId.from(id))

internal fun Preferences.withTestUser(connection: ServerProfileId? = null): Preferences =
    toMutablePreferences().apply { setTestUser(connection) }

internal fun MutablePreferences.setTestUser(connection: ServerProfileId?) {
    val id = connection?.value
    this[activeUserProfileKey] = TEST_USER_ID
    this[userProfilesKey] = Json.encodeToString(
        listOf(UserProfile(TEST_USER_ID, "Test", UserProfileMode.FULL, listOfNotNull(id), id)),
    )
}

internal suspend fun PlayerSettingsStore.useProfile(id: ServerProfileId?) {
    if (userProfiles.active() == null) {
        userProfiles.initialize(ServerProfileListResult.Available(emptyList(), null), "Test")
    }
    userProfiles.selectConnection(id)
}

internal suspend fun PlayerSettingsStore.choiceConnection(id: ServerProfileId) =
    UserConnection(checkNotNull(userProfiles.active()).id, id)

internal suspend fun PlayerSettingsStore.removeProfile(id: ServerProfileId) {
    userProfiles.removeConnection(id, removeConnectionData = true)
}
