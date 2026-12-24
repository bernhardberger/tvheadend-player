package at.bernhardberger.tvhplayer.playback

import at.bernhardberger.tvheadend.sdk.media3.PlaybackTargetResult
import at.bernhardberger.tvhplayer.settings.AppProfileOwner
import at.bernhardberger.tvhplayer.settings.PlayerSettingsStore
import at.bernhardberger.tvhplayer.settings.validAudioSyncMillis
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch

/** Application-thread choices; writes outlive the target and do not take the playback lock. */
internal class PlaybackAudioSyncChoices(
    private val settings: PlayerSettingsStore,
    private val scope: CoroutineScope,
    private val profiles: AppProfileOwner,
    private val commands: PlaybackTargetCommandSerialization,
    private val applyEffective: (Int, Boolean) -> Unit,
    private val ownsPlayer: () -> Boolean,
    private val saveFailed: () -> Unit,
) {
    private data class Key(val target: AppPlaybackTarget, val profile: String?) {
        val itemId: Long get() = when (target) {
            is AppPlaybackTarget.Live -> target.channelId.value
            is AppPlaybackTarget.Recording -> target.recordingId.value
        }

        fun store(settings: PlayerSettingsStore) = when (target) {
            is AppPlaybackTarget.Live -> settings.channelAudioSyncChoices
            is AppPlaybackTarget.Recording -> settings.recordingAudioSyncChoices
        }
    }

    private class Choice(val key: Key, var saved: Int) {
        var value = saved
    }

    private class WriteQueue(val choice: Choice) {
        var next: Int? = choice.value
        lateinit var job: Job
    }

    private val writes = mutableMapOf<Key, WriteQueue>()
    private var active: Choice? = null
    private var loaded: Choice? = null
    private var prepared: Choice? = null
    private val mutableMillis = MutableStateFlow(0)
    val millis = mutableMillis.asStateFlow()

    suspend fun load(target: AppPlaybackTarget, canApply: () -> Boolean): PlaybackTargetResult? {
        loaded = null
        val profile = profiles.serverProfile.value
        val key = Key(target, profiles.audioProfileId)
        // A pending write already has the newest value, including any held-key steps.
        val choice = currentChoice(key) ?: Choice(key, try {
            key.profile?.let { key.store(settings).read(it, key.itemId).validAudioSyncMillis() } ?: 0
        } catch (_: IOException) {
            0
        })
        return when {
            !commands.isOpen() -> PlaybackTargetResult.SHUT_DOWN
            profiles.serverProfile.value !== profile || profiles.audioProfileId != key.profile || !canApply() ->
                PlaybackTargetResult.NOT_READY
            else -> {
                loaded = currentChoice(key) ?: choice
                null
            }
        }
    }

    private fun currentChoice(key: Key): Choice? = active?.takeIf { it.key == key } ?: writes[key]?.choice

    fun prepare(target: AppPlaybackTarget) {
        val choice = checkNotNull(loaded?.takeIf { it.key.target == target })
        prepared = currentChoice(choice.key) ?: choice
        publish()
    }

    fun commit() {
        active = checkNotNull(prepared)
        prepared = null
        publish()
    }

    fun finishInstall() {
        loaded = null
        if (prepared == null) return
        prepared = null
        publish()
    }

    fun clear(updateTunneling: Boolean) {
        active = null
        prepared = null
        publish(updateTunneling)
    }

    private fun publish(updateTunneling: Boolean = true) {
        applyEffective(prepared?.value ?: active?.value ?: 0, updateTunneling)
        mutableMillis.value = active?.value ?: 0
    }

    fun set(millis: Int) {
        val choice = active ?: return
        choice.value = millis.validAudioSyncMillis()
        publish(updateTunneling = ownsPlayer())

        val key = choice.key.takeIf { it.profile != null && it.profile == profiles.audioProfileId } ?: return
        val pending = writes[key]
        if (pending != null) {
            pending.next = choice.value
        } else {
            val queue = WriteQueue(choice)
            queue.job = scope.launch(start = CoroutineStart.LAZY) { save(queue) }
            writes[key] = queue
            queue.job.start()
        }
    }

    suspend fun joinWrites() = writes.values.map { it.job }.joinAll()

    private suspend fun save(queue: WriteQueue) {
        val choice = queue.choice
        val key = choice.key
        try {
            while (true) {
                val next = queue.next ?: break
                queue.next = null
                val saved = try {
                    key.store(settings).set(key.profile, key.itemId, next.takeUnless { it == 0 })
                } catch (_: IOException) {
                    null
                }
                if (saved == true) choice.saved = next
                if (saved == null && queue.next == null) rollback(choice, next)
            }
        } finally {
            writes.remove(key)
        }
    }

    private fun rollback(choice: Choice, failed: Int) {
        if (profiles.audioProfileId != choice.key.profile || choice.value != failed || choice.value == choice.saved) {
            return
        }
        choice.value = choice.saved
        if (active === choice || prepared === choice) publish(updateTunneling = ownsPlayer())
        if (active === choice && ownsPlayer()) saveFailed()
    }
}
