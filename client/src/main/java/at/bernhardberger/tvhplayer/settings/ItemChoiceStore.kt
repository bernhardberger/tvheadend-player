package at.bernhardberger.tvhplayer.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put

/**
 * The remembered choices of the current server's channels or recordings. An item without an
 * entry, and any lookup before the server identity exists, has none and follows its default.
 */
data class ItemChoices<T : Any> internal constructor(val profile: String?, private val values: Map<Long, T>) {
    operator fun get(item: Long?): T? = item?.let(values::get)
}

/**
 * One choice per channel or recording, scoped by the stable SDK server profile identifier.
 * The default is the absence of an entry, so changing a setting reaches every item without
 * a choice of its own. [itemField] and [valueField] name the two stored fields of an entry.
 */
class ItemChoiceStore<T : Any>(
    private val dataStore: DataStore<Preferences>,
    name: String,
    itemField: String,
    valueField: String,
    serializer: KSerializer<T>,
    private val maxEntries: Int,
) {
    private val key = stringPreferencesKey(name)
    private val codec = ItemChoiceCodec(itemField, valueField, serializer)

    /** Re-emits only when the server identity or its choices change. */
    val choices: Flow<ItemChoices<T>> = dataStore.data
        .map { preferences ->
            val profile = preferences.activeProfileId()?.value
            ItemChoices(
                profile,
                if (profile == null) emptyMap()
                else codec.decode(preferences[key]).filter { it.profile == profile }.associate { it.item to it.value },
            )
        }
        .distinctUntilChanged()

    /** Reads the captured server's choice even before that server becomes active. */
    suspend fun read(profile: String, item: Long): T? =
        codec.decode(dataStore.data.first()[key]).lastOrNull {
            it.profile == profile && it.item == item
        }?.value

    /**
     * Remembers [value] for [item] in the [profile] captured with the choice; null forgets it.
     * Returns false, storing nothing, if that identity is absent or has since been replaced.
     */
    suspend fun set(profile: String?, item: Long, value: T?): Boolean {
        if (profile == null) return false
        var stored = false
        dataStore.edit { preferences ->
            if (preferences.activeProfileId()?.value != profile) return@edit
            val others = codec.decode(preferences[key]).filterNot { it.profile == profile && it.item == item }
            val entries = if (value == null) others else others + ItemChoiceEntry(profile, item, value)
            preferences[key] = codec.encode(
                entries.filterNot { it.profile == profile } +
                    entries.filter { it.profile == profile }.takeLast(maxEntries),
            )
            stored = true
        }
        return stored
    }

    internal fun removeProfiles(preferences: MutablePreferences, ids: Set<String>) {
        val saved = preferences[key] ?: return
        val entries = codec.decode(saved)
        val retained = entries.filterNot { it.profile in ids }
        if (retained.size != entries.size) preferences[key] = codec.encode(retained)
    }
}

/** Per-item track choices belong to a user and connection, never to the connection alone. */
class UserItemChoiceStore<T : Any>(
    private val dataStore: DataStore<Preferences>,
    private val name: String,
    itemField: String,
    valueField: String,
    serializer: KSerializer<T>,
    private val maxEntries: Int,
) {
    private val codec = ItemChoiceCodec(itemField, valueField, serializer)

    suspend fun read(connection: UserConnection, item: Long): T? =
        codec.decode(dataStore.data.first()[keyFor(connection)]).lastOrNull { it.item == item }?.value

    suspend fun set(connection: UserConnection, item: Long, value: T?): Boolean {
        var stored = false
        dataStore.edit { preferences ->
            if (preferences.activeUserConnection() != connection) return@edit
            val key = keyFor(connection)
            val others = codec.decode(preferences[key]).filterNot { it.item == item }
            val entries = if (value == null) others else others + ItemChoiceEntry(null, item, value)
            preferences[key] = codec.encode(entries.takeLast(maxEntries))
            stored = true
        }
        return stored
    }

    private fun keyFor(connection: UserConnection) = stringPreferencesKey(connection.preferencePrefix + name)
}

private class ItemChoiceEntry<T>(val profile: String?, val item: Long, val value: T)

private class ItemChoiceCodec<T : Any>(
    private val itemField: String,
    private val valueField: String,
    private val serializer: KSerializer<T>,
) {
    fun encode(entries: List<ItemChoiceEntry<T>>): String = JsonArray(
        entries.map { entry ->
            buildJsonObject {
                entry.profile?.let { put("profile", it) }
                put(itemField, entry.item)
                put(valueField, Json.encodeToJsonElement(serializer, entry.value))
            }
        },
    ).toString()

    /** An entry this version cannot read counts as no choice; the readable ones stay. */
    fun decode(value: String?): List<ItemChoiceEntry<T>> {
        val elements = try {
            value?.let { Json.parseToJsonElement(it) as? JsonArray }
        } catch (_: IllegalArgumentException) {
            null
        }
        return elements.orEmpty().mapNotNull { element ->
            try {
                val fields = element.jsonObject
                ItemChoiceEntry(
                    fields["profile"]?.jsonPrimitive?.content,
                    fields.getValue(itemField).jsonPrimitive.long,
                    Json.decodeFromJsonElement(serializer, fields.getValue(valueField)),
                )
            } catch (_: IllegalArgumentException) {
                null
            } catch (_: NoSuchElementException) {
                null
            }
        }
    }
}
