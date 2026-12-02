package at.bernhardberger.tvhplayer.stores

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import at.bernhardberger.tvheadend.sdk.core.ChannelId
import at.bernhardberger.tvheadend.sdk.core.DvrEntryId
import at.bernhardberger.tvhplayer.core.RECENT_CHANNEL_LIMIT
import at.bernhardberger.tvhplayer.core.pushRecentChannelId
import at.bernhardberger.tvhplayer.settings.UserConnection
import at.bernhardberger.tvhplayer.settings.activeUserConnection
import at.bernhardberger.tvhplayer.settings.dataStore
import at.bernhardberger.tvhplayer.settings.persistedIdToLongOrNull
import at.bernhardberger.tvhplayer.settings.sdkU32IdOrNull
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first

private const val RECENT_RECORDING_LIMIT = 50

/** Last and recent channels and recently played recordings, kept per user and connection. */
class LastPlayedChannelStore(private val dataStore: DataStore<Preferences>) {
    constructor(context: Context) : this(context.dataStore)

    val channelId: Flow<ChannelId?> = dataStore.data.map { preferences ->
        val connection = preferences.activeUserConnection() ?: return@map null
        preferences[longPreferencesKey(connection.preferencePrefix + "lastChannel")]
            ?.let(::sdkU32IdOrNull)?.let(::ChannelId)
    }

    val recentChannelIds: Flow<List<ChannelId>> = dataStore.data.map { preferences ->
        val connection = preferences.activeUserConnection() ?: return@map emptyList()
        decode(preferences[stringPreferencesKey(connection.preferencePrefix + "recentChannels")])
    }

    val recentRecordingIds: Flow<List<DvrEntryId>> = dataStore.data.map { preferences ->
        val connection = preferences.activeUserConnection() ?: return@map emptyList()
        decodeRecordings(preferences[recentRecordingsKey(connection)])
    }

    suspend fun currentUserConnection(): UserConnection? = dataStore.data.first().activeUserConnection()

    suspend fun pushRecentRecordingId(recordingId: DvrEntryId) {
        pushRecentRecordingId(currentUserConnection() ?: return, recordingId)
    }

    suspend fun pushRecentRecordingId(connection: UserConnection, recordingId: DvrEntryId) {
        dataStore.edit { preferences ->
            if (preferences.activeUserConnection() != connection) return@edit
            val key = recentRecordingsKey(connection)
            preferences[key] = (listOf(recordingId) +
                decodeRecordings(preferences[key]).filterNot { it == recordingId })
                .take(RECENT_RECORDING_LIMIT)
                .joinToString(",") { it.value.toString() }
        }
    }

    suspend fun clear() {
        val connection = currentUserConnection() ?: return
        dataStore.edit { preferences ->
            if (preferences.activeUserConnection() != connection) return@edit
            preferences.remove(longPreferencesKey(connection.preferencePrefix + "lastChannel"))
            preferences.remove(stringPreferencesKey(connection.preferencePrefix + "recentChannels"))
            preferences.remove(recentRecordingsKey(connection))
        }
    }

    suspend fun setChannelId(channelId: ChannelId) {
        setChannelId(currentUserConnection() ?: return, channelId)
    }

    suspend fun setChannelId(connection: UserConnection, channelId: ChannelId) {
        dataStore.edit { preferences ->
            if (preferences.activeUserConnection() != connection) return@edit
            val recentKey = stringPreferencesKey(connection.preferencePrefix + "recentChannels")
            preferences[longPreferencesKey(connection.preferencePrefix + "lastChannel")] = channelId.value
            preferences[recentKey] = pushRecentChannelId(
                current = decode(preferences[recentKey]), channelId = channelId, limit = RECENT_CHANNEL_LIMIT,
            ).joinToString(",") { it.value.toString() }
        }
    }

    private fun recentRecordingsKey(connection: UserConnection) =
        stringPreferencesKey(connection.preferencePrefix + "recentRecordings")

    private fun decode(value: String?): List<ChannelId> = value?.split(',')
        ?.mapNotNull { persistedIdToLongOrNull(it.trim())?.let(::ChannelId) }.orEmpty()

    private fun decodeRecordings(value: String?): List<DvrEntryId> = value?.split(',')
        ?.mapNotNull { persistedIdToLongOrNull(it.trim())?.let(::DvrEntryId) }.orEmpty()
}
