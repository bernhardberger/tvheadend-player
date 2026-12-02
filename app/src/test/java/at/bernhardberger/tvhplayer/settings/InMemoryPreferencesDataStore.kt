package at.bernhardberger.tvhplayer.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import at.bernhardberger.tvheadend.sdk.core.ServerProfileId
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
internal val TEST_CONNECTION = ServerProfileId.from("00000000-0000-0000-0000-000000000001")

internal fun testUserPreferences(connection: ServerProfileId? = null): Preferences =
    emptyPreferences().toMutablePreferences().apply { setTestUser(connection) }

internal fun MutablePreferences.setTestUser(connection: ServerProfileId?, userId: String = TEST_USER_ID) {
    val id = connection?.value
    this[stringPreferencesKey("activeUserProfileId")] = userId
    this[stringPreferencesKey("userProfiles")] = Json.encodeToString(
        listOf(UserProfile(userId, "Test", UserProfileMode.FULL, listOfNotNull(id), id)),
    )
}
