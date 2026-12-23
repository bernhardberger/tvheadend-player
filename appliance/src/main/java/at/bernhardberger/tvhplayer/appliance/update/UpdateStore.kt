package at.bernhardberger.tvhplayer.appliance.update

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import at.bernhardberger.tvhplayer.appliance.BuildConfig

class UpdateStore(private val context: Context, private val target: UpdateTarget = UpdateTarget.COMPANION) {
    val preferences: SharedPreferences = context.getSharedPreferences(target.preferencesName, Context.MODE_PRIVATE)
    private val settings: SharedPreferences = if (target == UpdateTarget.COMPANION) preferences
        else context.getSharedPreferences(UpdateTarget.COMPANION.preferencesName, Context.MODE_PRIVATE)
    val automatic: Boolean get() = settings.getBoolean("automatic", true)
    val includePreReleases: Boolean get() = settings.getBoolean("include_pre_releases", false)
    val lastCheck: Long get() = preferences.getLong("last_check", 0)
    val latestVersion: String get() = preferences.getString("latest_version", "").orEmpty()
    val result: UpdateResult get() = runCatching {
        UpdateResult.valueOf(preferences.getString("result", UpdateResult.NEVER.name)!!)
    }.getOrDefault(UpdateResult.NEVER)
    val installerMessage: String get() = preferences.getString("installer_message", "").orEmpty()
    val sessionId: Int get() = preferences.getInt("session_id", -1)
    val candidateVersion: Long get() = preferences.getLong("candidate_version", -1)
    internal val manualCommit: Boolean get() = preferences.getBoolean("commit_manual", false)
    internal val companionFollowUpOwed: Boolean
        get() = target == UpdateTarget.PLAYER && preferences.getBoolean("companion_follow_up", false)
    private val automaticConfirmationRejected: Boolean
        get() = preferences.getBoolean("automatic_confirmation_rejected", false)
    private val rejectedHashes: Set<String> get() = preferences.getStringSet("rejected_hashes", emptySet()).orEmpty()
    internal fun wasRejectedForAutomaticInstall(hash: String): Boolean = hash in rejectedHashes
    private val bootCount: Int get() = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)
    private fun remainingMillis(now: Long, boot: Int): Long =
        if (preferences.getInt("result_boot", -1) == boot) preferences.getLong("result_deadline", 0) - now else 0
    val latestMatchesTrack: Boolean get() = includePreReleases || !preferences.getBoolean("latest_pre_release", false)
    val notNewerHash: String get() = preferences.getString("not_newer_hash", "").orEmpty()

    fun reconcileInstalledApk(hash: String) {
        if (preferences.getString("installed_hash", "") != hash) {
            preferences.edit().putString("installed_hash", hash).remove("not_newer_hash").commit()
        }
    }

    fun recordNotNewer(hash: String) { preferences.edit().putString("not_newer_hash", hash).commit() }

    fun setAutomatic(enabled: Boolean) {
        settings.edit().putBoolean("automatic", enabled).apply()
        if (!enabled) CompanionUpdateJob.cancel(context)
    }

    fun setIncludePreReleases(enabled: Boolean) { settings.edit().putBoolean("include_pre_releases", enabled).apply() }
    fun setResult(result: UpdateResult, message: String = "") {
        preferences.edit().putString("result", result.name).putString("installer_message", message).commit()
    }

    fun recordCheck() {
        val from = when (result) {
            UpdateResult.CHECKING, UpdateResult.INSTALLING, UpdateResult.WAITING_STANDBY, UpdateResult.MANUAL_UPDATE_AVAILABLE,
            UpdateResult.PENDING_CONFIRMATION, UpdateResult.SUCCESS, UpdateResult.PLAY_MANAGED -> UpdateResult.NEVER
            else -> result
        }
        val recorded = preferences.edit().putLong("last_check", System.currentTimeMillis())
            .putString("check_from", from.name)
            .putString("latest_version", "").putString("installer_message", "")
            .remove("automatic_confirmation_rejected")
            .putString("result", UpdateResult.CHECKING.name).commit()
        if (recorded && target == UpdateTarget.COMPANION) consumeCompanionFollowUp()
    }

    internal fun consumeCompanionFollowUp() {
        val player = UpdateStore(context, UpdateTarget.PLAYER)
        if (player.companionFollowUpOwed) player.preferences.edit().remove("companion_follow_up").commit()
    }

    /** A wake is not an available update until the newer archive has passed every check. */
    fun interruptedCheckResult(): UpdateResult = if (latestVersion.isNotEmpty()) UpdateResult.WAITING_STANDBY
        else runCatching { UpdateResult.valueOf(preferences.getString("check_from", UpdateResult.NEVER.name)!!) }
            .getOrDefault(UpdateResult.NEVER)

    fun setLatest(version: String, preRelease: Boolean = false) {
        preferences.edit().putString("latest_version", version).putBoolean("latest_pre_release", preRelease).commit()
    }

    fun beforeCommit(sessionId: Int, manual: Boolean, candidateVersion: Long = -1, candidateHash: String = "") = synchronized(CompanionUpdater) {
        val edit = preferences.edit().putInt("session_id", sessionId).putString("result", UpdateResult.INSTALLING.name)
            .putLong("candidate_version", candidateVersion).putBoolean("commit_manual", manual)
            .startResultDeadline()
        if (target == UpdateTarget.COMPANION) {
            edit.putLong("commit_at", System.currentTimeMillis()).putBoolean("suppress_connect", true)
        }
        if (!manual) edit.putString("candidate_hash", candidateHash)
        check(edit.commit())
    }

    // Give Android's confirmation screen a full window even if approval was requested in standby.
    private fun SharedPreferences.Editor.startResultDeadline(): SharedPreferences.Editor =
        putInt("result_boot", bootCount)
            .putLong("result_deadline", SystemClock.elapsedRealtime() + UpdatePolicy.INSTALL_RESULT_TIMEOUT_MILLIS)
            .remove("result_extended")

    fun markManualConfirmation(): Boolean = synchronized(CompanionUpdater) {
        if (sessionId == -1 || result != UpdateResult.PENDING_CONFIRMATION) return false
        val edit = preferences.edit().putString("result", UpdateResult.INSTALLING.name).startResultDeadline()
        if (target == UpdateTarget.COMPANION) edit.putBoolean("commit_manual", true)
        edit.commit()
    }

    fun finishInstall(expectedSession: Int, result: UpdateResult, message: String = "") = synchronized(CompanionUpdater) {
        if (expectedSession == -1 || expectedSession != sessionId) return@synchronized
        val manual = manualCommit
        val owesCompanionFollowUp = target == UpdateTarget.PLAYER && !manual && automatic &&
            !context.getSystemService(PowerManager::class.java).isInteractive
        val manualOffer = automaticConfirmationRejected && result != UpdateResult.SUCCESS
        UpdateInstallReceiver.takeConfirmation(expectedSession)
        val edit = preferences.edit().remove("session_id").remove("candidate_version").remove("candidate_hash")
            .remove("result_deadline").remove("result_boot").remove("result_extended")
            .remove("commit_manual")
        if (!manualOffer) edit.remove("automatic_confirmation_rejected")
        if (target == UpdateTarget.COMPANION) {
            edit.remove("commit_at")
                .putBoolean("suppress_connect", result == UpdateResult.SUCCESS)
                .putBoolean("manual_return", result == UpdateResult.SUCCESS && manual)
            if (result == UpdateResult.SUCCESS) edit.remove("not_newer_hash").remove("installed_hash")
        }
        if (owesCompanionFollowUp) edit.putBoolean("companion_follow_up", true)
        if (!manual && this.result == UpdateResult.PENDING_CONFIRMATION && result == UpdateResult.MANUAL_UPDATE_AVAILABLE) {
            edit.rememberRejectedCandidate()
        }
        edit.putString("result", if (manualOffer) UpdateResult.MANUAL_UPDATE_AVAILABLE.name else result.name)
            .putString("installer_message", if (manualOffer) "" else message).commit()
        if (owesCompanionFollowUp) {
            CompanionUpdater.requestCompanionFollowUp(context)
        }
    }

    internal fun rejectAutomaticPlayerConfirmation(expectedSession: Int) =
        discardInstall(expectedSession, UpdateResult.MANUAL_UPDATE_AVAILABLE, rejectConfirmation = true)

    private fun SharedPreferences.Editor.rememberRejectedCandidate(): SharedPreferences.Editor = apply {
        preferences.getString("candidate_hash", null)?.takeIf { it.isNotEmpty() }?.let {
            putStringSet("rejected_hashes", rejectedHashes + it)
        }
    }

    fun discardInstall(expectedSession: Int, result: UpdateResult, rejectConfirmation: Boolean = false) = synchronized(CompanionUpdater) {
        if (expectedSession == -1 || expectedSession != sessionId) return@synchronized
        val rejected = !manualCommit && (rejectConfirmation || automaticConfirmationRejected ||
            (this.result == UpdateResult.PENDING_CONFIRMATION && result == UpdateResult.MANUAL_UPDATE_AVAILABLE))
        // An abort callback can finish this session as soon as Android receives abandonSession.
        if (rejected && !preferences.edit().putBoolean("automatic_confirmation_rejected", true)
                .putString("result", UpdateResult.MANUAL_UPDATE_AVAILABLE.name)
                .rememberRejectedCandidate().commit()) return@synchronized
        val installer = context.packageManager.packageInstaller
        try { installer.abandonSession(expectedSession) }
        catch (_: RuntimeException) {
            val gone = try { installer.getSessionInfo(expectedSession) == null }
                catch (_: RuntimeException) { false }
            if (!gone) return@synchronized
            val installed = try { installedVersion() }
                catch (_: RuntimeException) { return@synchronized }
            if (UpdatePolicy.reachedCandidate(candidateVersion, installed)) {
                finishInstall(expectedSession, UpdateResult.SUCCESS)
                return@synchronized
            }
        }
        finishInstall(expectedSession, result)
    }

    fun reconcileInstalledVersion() {
        // The idle snapshot and its persisted rewrite must be atomic with check() worker activation.
        synchronized(CompanionUpdater) {
            if (result == UpdateResult.CHECKING && !CompanionUpdater.isChecking) {
                setResult(interruptedCheckResult())
            }
            reconcileInstall()
        }
    }

    /** Standby jobs stop retrying an unresolved result at its deadline; activity rechecks keep their delay. */
    internal fun reconcileForStandby(): Long? = synchronized(CompanionUpdater) {
        val now = SystemClock.elapsedRealtime()
        val delay = reconcileInstall(now) ?: return null
        return remainingMillis(now, bootCount).takeIf { it > 0 }?.let { minOf(it, delay) }
    }

    internal fun reconcileInstall(now: Long = SystemClock.elapsedRealtime()): Long? = synchronized(CompanionUpdater) {
        val id = sessionId
        if (id == -1) return null
        // The running companion itself proves a self-update, even while Android still reports its session.
        if (target == UpdateTarget.COMPANION && UpdatePolicy.reachedCandidate(candidateVersion, BuildConfig.VERSION_CODE.toLong())) {
            finishInstall(id, UpdateResult.SUCCESS)
            return null
        }
        val boot = bootCount
        val remaining = remainingMillis(now, boot)
        if (remaining > 0 && !automaticConfirmationRejected) return remaining
        val pm = context.packageManager
        val session = try { pm.packageInstaller.getSessionInfo(id) }
            catch (_: RuntimeException) { return UpdatePolicy.INSTALL_RESULT_RECHECK_MILLIS }
        // Android may remove a session before delivering its final broadcast. Read identity
        // after querying the session so we can detect a replacement completed during the query.
        val installed = try { installedVersion() }
            catch (_: RuntimeException) { return UpdatePolicy.INSTALL_RESULT_RECHECK_MILLIS }
        val expiredResult = when {
            result != UpdateResult.PENDING_CONFIRMATION -> UpdateResult.INSTALLER_FAILURE
            manualCommit -> UpdateResult.WAITING_STANDBY
            else -> UpdateResult.MANUAL_UPDATE_AVAILABLE
        }
        when {
            UpdatePolicy.reachedCandidate(candidateVersion, installed) -> finishInstall(id, UpdateResult.SUCCESS)
            session == null -> finishInstall(id, expiredResult)
            // A committed session can still be inactive while waiting for lost user approval.
            !session.isActive -> discardInstall(id, expiredResult)
            !automaticConfirmationRejected && !preferences.getBoolean("result_extended", false) -> {
                val extension = UpdatePolicy.INSTALL_RESULT_EXTENSION_MILLIS
                preferences.edit().putInt("result_boot", boot).putLong("result_deadline", now + extension)
                    .putBoolean("result_extended", true).commit()
                return extension
            }
            else -> discardInstall(id, expiredResult)
        }
        if (sessionId == id) UpdatePolicy.INSTALL_RESULT_RECHECK_MILLIS else null
    }

    @Suppress("DEPRECATION") // Integer flags also support API 28.
    private fun installedVersion(): Long? {
        val packageName = if (target == UpdateTarget.COMPANION) context.packageName else BuildConfig.PLAYER_PACKAGE
        return try { context.packageManager.getPackageInfo(packageName, 0).longVersionCode }
        catch (_: PackageManager.NameNotFoundException) { null }
    }

    fun consumeConnectSuppression(): Boolean {
        val suppress = preferences.getBoolean("suppress_connect", false)
        if (sessionId != -1) {
            val liveSession = try { context.packageManager.packageInstaller.getSessionInfo(sessionId) != null }
                catch (_: RuntimeException) { false }
            if (!liveSession || !UpdatePolicy.isConnectGuardFresh(
                    preferences.getLong("commit_at", 0), System.currentTimeMillis())) {
                preferences.edit().remove("suppress_connect").commit()
                return false
            }
        }
        // Success has no session; its one-shot marker is consumed on this reconnect.
        preferences.edit().remove("suppress_connect").commit()
        return suppress
    }

    fun consumeManualReturn(): Boolean {
        val manual = preferences.getBoolean("manual_return", false)
        preferences.edit().remove("manual_return").commit()
        return manual
    }
}
