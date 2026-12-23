package at.bernhardberger.tvhplayer.appliance.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import at.bernhardberger.tvhplayer.appliance.BuildConfig
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicBoolean

/** One worker for both entry points; no Activity or Service is retained by the updater. */
object CompanionUpdater {
    private val worker = Executors.newSingleThreadExecutor()
    private val automaticRuns = mutableSetOf<AtomicBoolean>()
    private var activeCancellation: AtomicBoolean? = null
    private var activeManual = false
    private var activeConnection: HttpURLConnection? = null
    @Volatile var manualForeground = false
    internal val isChecking: Boolean get() = synchronized(this) { activeCancellation != null }

    @Synchronized fun otherInstallIsLive(context: Context, target: UpdateTarget): Boolean {
        val other = UpdateStore(context, if (target == UpdateTarget.COMPANION) UpdateTarget.PLAYER else UpdateTarget.COMPANION)
        other.reconcileInstall()
        return other.sessionId != -1
    }

    fun cancel(cancelled: AtomicBoolean) {
        val connection = synchronized(this) {
            cancelled.set(true)
            if (activeCancellation === cancelled) activeConnection else null
        }
        // Do not hold the worker's state lock across a platform/socket call.
        connection?.disconnect()
    }

    fun cancelAutomatic() {
        val connection = synchronized(this) {
            automaticRuns.forEach { it.set(true) }
            if (!activeManual) activeConnection else null
        }
        connection?.disconnect()
    }

    @Synchronized internal fun requestCompanionFollowUp(context: Context) {
        if (automaticRuns.isEmpty() && isStandbyUpdateAllowed(context) &&
            UpdateStore(context, UpdateTarget.PLAYER).companionFollowUpOwed) {
            CompanionUpdateJob.schedule(context)
        }
    }

    private fun isStandbyUpdateAllowed(context: Context): Boolean =
        UpdateStore(context).automatic && !context.getSystemService(PowerManager::class.java).isInteractive

    @Synchronized private fun finishAutomaticRun(context: Context, cancelled: AtomicBoolean, workerRan: Boolean) {
        val delayMillis = try {
            if (workerRan && automaticRuns.size == 1 && isStandbyUpdateAllowed(context)) {
                // Keep the reservation through reconciliation: a terminal result must not replace this worker.
                UpdateTarget.entries.mapNotNull { UpdateStore(context, it).reconcileForStandby() }.minOrNull()
            } else null
        } finally {
            automaticRuns.remove(cancelled)
        }
        if (automaticRuns.isEmpty() && isStandbyUpdateAllowed(context)) {
            if (delayMillis != null) CompanionUpdateJob.schedule(context, delayMillis)
            else if (UpdateTarget.entries.none { UpdateStore(context, it).sessionId != -1 }) requestCompanionFollowUp(context)
        }
    }

    private fun checkAutomatically(context: Context, cancelled: AtomicBoolean) {
        if (cancelled.get() || !isStandbyUpdateAllowed(context)) return
        val companionFirst = synchronized(this) {
            val player = UpdateStore(context, UpdateTarget.PLAYER)
            if (player.reconcileInstall() != null) return
            // A completed Player install gives the Companion first chance, not the whole turn.
            player.companionFollowUpOwed
        }
        val first = if (companionFirst) UpdateTarget.COMPANION else UpdateTarget.PLAYER
        val second = if (companionFirst) UpdateTarget.PLAYER else UpdateTarget.COMPANION
        if (!performCheck(context, first, manual = false, cancelled) && !cancelled.get() &&
            UpdateStore(context, first).sessionId == -1) {
            performCheck(context, second, manual = false, cancelled)
        }
    }

    fun check(context: Context, manualTarget: UpdateTarget? = null, cancelled: AtomicBoolean = AtomicBoolean(false),
              finished: () -> Unit = {}) {
        val app = context.applicationContext
        val manual = manualTarget != null
        if (manual) {
            cancelAutomatic()
        } else if (!synchronized(this) { automaticRuns.add(cancelled) }) {
            finished()
            return
        }
        val work = Runnable {
            synchronized(this) {
                activeCancellation = cancelled
                activeManual = manual
            }
            try {
                if (manualTarget != null) {
                    performCheck(app, manualTarget, manual = true, cancelled)
                } else {
                    checkAutomatically(app, cancelled)
                }
            } finally {
                try {
                    synchronized(this) {
                        activeCancellation = null
                        if (!manual) finishAutomaticRun(app, cancelled, workerRan = true)
                    }
                } finally {
                    finished()
                }
            }
        }
        try {
            worker.execute(work)
        } catch (_: RejectedExecutionException) {
            try {
                if (!manual) finishAutomaticRun(app, cancelled, workerRan = false)
            } finally {
                finished()
            }
        }
    }

    @Suppress("DEPRECATION") // API 28 supports signingInfo and longVersionCode with integer flags.
    private fun performCheck(context: Context, target: UpdateTarget, manual: Boolean, cancelled: AtomicBoolean): Boolean {
        if (cancelled.get()) return false
        val store = UpdateStore(context, target)
        var downloadedApk: File? = null
        var sessionId = -1
        var recordedCheck = false
        var recordedSession = false
        var committed = false
        fun playerNeedsManualUpdate(installerOfRecord: String?): Boolean = !manual &&
            !UpdatePolicy.mayInstallPlayerAutomatically(Build.VERSION.SDK_INT, installerOfRecord, context.packageName)

        fun recordFailure(result: UpdateResult) = synchronized(this) {
            if (sessionId != -1 && store.sessionId == sessionId) {
                store.discardInstall(sessionId, result)
            } else if (!recordedSession && store.sessionId == -1) {
                if (!recordedCheck && !manual && !cancelled.get() && target == UpdateTarget.COMPANION &&
                    isStandbyUpdateAllowed(context) && UpdateStore(context, UpdateTarget.PLAYER).companionFollowUpOwed) {
                    if (UpdatePolicy.shouldCheckAutomatically(true, false, store.lastCheck, System.currentTimeMillis())) {
                        store.recordCheck()
                    } else {
                        store.consumeCompanionFollowUp()
                    }
                }
                store.setResult(result)
            }
        }
        try {
            val packageName = if (target == UpdateTarget.COMPANION) context.packageName else BuildConfig.PLAYER_PACKAGE
            val pm = context.packageManager
            val apk = File(context.cacheDir, if (target == UpdateTarget.COMPANION) "companion-update.apk" else "player-update.apk")
                .also { downloadedApk = it }
            val installed = pm.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            if (target == UpdateTarget.PLAYER && pm.isPlayerPlayManaged()) {
                synchronized(this) {
                    if (store.sessionId == -1 && store.result != UpdateResult.PLAY_MANAGED) {
                        store.setResult(UpdateResult.PLAY_MANAGED)
                    }
                }
                return false
            }
            val power = context.getSystemService(PowerManager::class.java)
            val installer = pm.packageInstaller
            synchronized(this) {
                store.reconcileInstall()
                val previousSession = store.sessionId
                val other = if (target == UpdateTarget.COMPANION) UpdateTarget.PLAYER else UpdateTarget.COMPANION
                val otherSession = UpdateStore(context, other).sessionId
                val sessions = installer.mySessions
                for (session in sessions) {
                    if (session.appPackageName == packageName &&
                        session.sessionId != previousSession && session.sessionId != otherSession) {
                        installer.abandonSession(session.sessionId)
                    }
                }
                if (previousSession != -1 && manual && manualForeground && store.result == UpdateResult.PENDING_CONFIRMATION &&
                    !UpdateInstallReceiver.hasConfirmation(previousSession)) {
                    store.discardInstall(previousSession, UpdateResult.INSTALLER_FAILURE)
                }
                if (store.sessionId != -1) return true
                if (cancelled.get()) return false
                if (!manual) {
                    val enabled = store.automatic
                    val interactive = power.isInteractive
                    if (!UpdatePolicy.shouldCheckAutomatically(enabled, interactive, store.lastCheck, System.currentTimeMillis())) {
                        if (target == UpdateTarget.COMPANION && UpdatePolicy.mayInstallAutomatically(enabled, interactive)) {
                            store.consumeCompanionFollowUp()
                        }
                        return false
                    }
                }
                if (otherInstallIsLive(context, target)) return false
                if (cancelled.get()) return false
                store.recordCheck()
                recordedCheck = true
            }
            if (!context.packageManager.canRequestPackageInstalls()) fail(UpdateResult.INSTALL_PERMISSION)
            if (apk.exists() && !apk.delete()) fail(UpdateResult.STORAGE_FAILURE)
            // Metadata and checksums share two minutes; the larger APK has its own budget.
            val deadline = System.nanoTime() + 120_000_000_000L
            val includePreReleases = store.includePreReleases
            val feed = BuildConfig.UPDATE_FEED
            val latest = JSONObject(readText(feed, cancelled, deadline))
            if (latest.optBoolean("draft") || latest.optBoolean("prerelease")) fail(UpdateResult.RELEASE_PROBLEM)
            val release = if (includePreReleases) {
                val listUrl = UpdatePolicy.releaseListUrl(feed) ?: fail(UpdateResult.RELEASE_PROBLEM)
                selectRelease(latest, JSONArray(readText(listUrl, cancelled, deadline)))
            } else latest
            val assets = release.getJSONArray("assets")
            val names = (0 until assets.length()).map { assets.getJSONObject(it).getString("name") }
            val asset = UpdatePolicy.releaseAsset(target, names) ?: fail(UpdateResult.RELEASE_PROBLEM)
            if (names.count { it == "SHA256SUMS" } != 1) fail(UpdateResult.RELEASE_PROBLEM)
            fun assetUrl(name: String): String = assets.getJSONObject(names.indexOf(name)).getString("browser_download_url")
            val sums = readText(assetUrl("SHA256SUMS"), cancelled, deadline)
            val expected = try { UpdatePolicy.parseChecksums(sums)[asset] }
                catch (_: IllegalArgumentException) { fail(UpdateResult.RELEASE_PROBLEM) }
            if (expected == null) fail(UpdateResult.RELEASE_PROBLEM)
            val installedHash = sha256(File(installed.applicationInfo?.sourceDir ?: fail(UpdateResult.STORAGE_FAILURE)))
            store.reconcileInstalledApk(installedHash)
            if (UpdatePolicy.isUpToDate(expected, installedHash)) {
                store.setResult(UpdateResult.UP_TO_DATE)
                return false
            }
            if (expected.equals(store.notNewerHash, ignoreCase = true)) fail(UpdateResult.NOT_NEWER)
            if (cancelled.get()) fail(UpdateResult.WAITING_STANDBY)
            if (!manual) {
                val installerOfRecord = if (target == UpdateTarget.PLAYER) pm.playerInstallerOfRecord() else null
                if (UpdatePolicy.isPlayManaged(installerOfRecord)) fail(UpdateResult.PLAY_MANAGED)
                if (store.wasRejectedForAutomaticInstall(expected) ||
                    (target == UpdateTarget.PLAYER && playerNeedsManualUpdate(installerOfRecord))) {
                    if (!mayCommit(store, power, manual, cancelled)) fail(UpdateResult.WAITING_STANDBY)
                    val version = release.getString("tag_name")
                    if (version.isBlank()) fail(UpdateResult.RELEASE_PROBLEM)
                    store.setLatest(version, preRelease = release.optBoolean("prerelease"))
                    store.setResult(UpdateResult.MANUAL_UPDATE_AVAILABLE)
                    return false
                }
            }
            val apkDeadline = System.nanoTime() + 600_000_000_000L
            apk.outputStream().use { output -> download(assetUrl(asset), output, 128L * 1024 * 1024, cancelled, apkDeadline) }
            val actual = sha256(apk)
            if (!expected.equals(actual, ignoreCase = true)) fail(UpdateResult.HASH_MISMATCH)
            val archive = pm.getPackageArchiveInfo(apk.path, PackageManager.GET_SIGNING_CERTIFICATES)
                ?: fail(UpdateResult.RELEASE_PROBLEM)
            val current = pm.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            UpdatePolicy.archiveRejection(expected, actual, packageName, archive.packageName,
                current.longVersionCode, archive.longVersionCode, signers(current), signers(archive))?.let {
                if (it == UpdateResult.NOT_NEWER) store.recordNotNewer(expected)
                fail(it)
            }
            store.setLatest(archive.versionName.orEmpty().ifEmpty { archive.longVersionCode.toString() },
                preRelease = release.optBoolean("prerelease"))
            if (target == UpdateTarget.PLAYER && pm.isPlayerPlayManaged()) fail(UpdateResult.PLAY_MANAGED)
            if (!mayCommit(store, power, manual, cancelled)) fail(UpdateResult.WAITING_STANDBY)
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(packageName)
                setSize(apk.length())
                if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
            sessionId = installer.createSession(params)
            installer.openSession(sessionId).use { session ->
                session.openWrite("base.apk", 0, apk.length()).use { output ->
                    apk.inputStream().use { copyBounded(it, output, Long.MAX_VALUE, cancelled) }
                    session.fsync(output)
                }
                // Recheck after all network and disk work. A wake or toggle-off must not commit an automatic install.
                if (!mayCommit(store, power, manual, cancelled)) fail(UpdateResult.WAITING_STANDBY)
                val callback = Intent(context, UpdateInstallReceiver::class.java).apply {
                    action = "${context.packageName}.UPDATE_RESULT.$sessionId"
                }
                val pending = PendingIntent.getBroadcast(context, sessionId, callback,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
                synchronized(this) {
                    if (otherInstallIsLive(context, target)) fail(UpdateResult.WAITING_STANDBY)
                    store.beforeCommit(sessionId, manual, archive.longVersionCode, expected)
                    recordedSession = true
                    if (target == UpdateTarget.PLAYER) {
                        val installedVersion = pm.getPackageInfo(packageName, 0).longVersionCode
                        val installerOfRecord = pm.playerInstallerOfRecord()
                        if (UpdatePolicy.isPlayManaged(installerOfRecord)) fail(UpdateResult.PLAY_MANAGED)
                        if (UpdatePolicy.reachedCandidate(archive.longVersionCode, installedVersion)) fail(UpdateResult.NOT_NEWER)
                        if (playerNeedsManualUpdate(installerOfRecord)) fail(UpdateResult.MANUAL_UPDATE_AVAILABLE)
                    }
                    // Persistence can race a wake, cancellation or settings change too.
                    if (!store.latestMatchesTrack || !mayCommit(store, power, manual, cancelled)) {
                        fail(UpdateResult.WAITING_STANDBY)
                    }
                    session.commit(pending.intentSender)
                    committed = true
                }
            }
        } catch (failure: UpdateFailure) {
            recordFailure(if (failure.result == UpdateResult.WAITING_STANDBY) store.interruptedCheckResult() else failure.result)
        } catch (_: PackageManager.NameNotFoundException) {
            if (!committed) recordFailure(UpdateResult.NEVER)
        } catch (_: JSONException) {
            recordFailure(UpdateResult.RELEASE_PROBLEM)
        } catch (_: IOException) {
            recordFailure(if (cancelled.get()) store.interruptedCheckResult() else UpdateResult.STORAGE_FAILURE)
        } catch (_: RuntimeException) {
            if (!committed) recordFailure(if (cancelled.get()) store.interruptedCheckResult() else UpdateResult.INSTALLER_FAILURE)
        } finally {
            downloadedApk?.delete()
            if (sessionId != -1 && !recordedSession) {
                try { context.packageManager.packageInstaller.abandonSession(sessionId) }
                catch (_: RuntimeException) { /* Android may already have reclaimed the session. */ }
            }
        }
        return committed
    }

    private fun selectRelease(latest: JSONObject, releases: JSONArray): JSONObject {
        val preview = (0 until releases.length()).asSequence().map(releases::getJSONObject)
            .firstOrNull { !it.optBoolean("draft") && it.optBoolean("prerelease") }
        return preview?.takeIf {
            UpdatePolicy.preReleaseIsNewer(it.optString("published_at"), latest.optString("published_at"))
        } ?: latest
    }

    private fun mayCommit(store: UpdateStore, power: PowerManager, manual: Boolean, cancelled: AtomicBoolean): Boolean =
        !cancelled.get() && if (manual) manualForeground
        else UpdatePolicy.mayInstallAutomatically(store.automatic, power.isInteractive)

    private fun signers(info: PackageInfo): Set<String> = info.signingInfo?.apkContentsSigners
        ?.map { digest(it.toByteArray()) }?.toSet().orEmpty()

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(32 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count == -1) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().toHex()
    }

    private fun digest(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).toHex()
    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it.toInt() and 0xff) }

    private fun readText(url: String, cancelled: AtomicBoolean, deadline: Long): String = java.io.ByteArrayOutputStream().use { output ->
        download(url, output, 1024 * 1024, cancelled, deadline)
        output.toString(Charsets.UTF_8.name())
    }

    private fun download(rawUrl: String, output: OutputStream, limit: Long, cancelled: AtomicBoolean, deadline: Long) {
        var url = rawUrl
        repeat(6) { redirect ->
            checkTransfer(cancelled, deadline)
            if (!UpdatePolicy.isAllowedUrl(url, BuildConfig.DEBUG, BuildConfig.UPDATE_FEED)) fail(UpdateResult.RELEASE_PROBLEM)
            val connection = URL(url).openConnection() as HttpURLConnection
            synchronized(this) { activeConnection = connection }
            try {
                checkTransfer(cancelled, deadline)
                connection.instanceFollowRedirects = false
                val timeout = ((deadline - System.nanoTime()) / 1_000_000).coerceIn(1, 20_000).toInt()
                connection.connectTimeout = timeout
                connection.readTimeout = timeout
                connection.setRequestProperty("User-Agent", "TvheadendPlayerAppliance/${BuildConfig.VERSION_NAME}")
                when (connection.responseCode) {
                    301, 302, 303, 307, 308 -> {
                        if (redirect == 5) fail(UpdateResult.RELEASE_PROBLEM)
                        val location = connection.getHeaderField("Location") ?: fail(UpdateResult.RELEASE_PROBLEM)
                        val next = URL(URL(url), location).toString()
                        if (URL(url).protocol == "https" && URL(next).protocol != "https") fail(UpdateResult.RELEASE_PROBLEM)
                        url = next
                    }
                    403, 429 -> fail(UpdateResult.RATE_LIMITED)
                    200 -> {
                        if (connection.contentLengthLong > limit) fail(UpdateResult.RELEASE_PROBLEM)
                        connection.inputStream.use { copyBounded(it, output, limit, cancelled, deadline) }
                        return
                    }
                    in 500..599 -> fail(UpdateResult.NO_NETWORK)
                    else -> fail(UpdateResult.RELEASE_PROBLEM)
                }
            } catch (_: IOException) {
                fail(if (cancelled.get()) UpdateResult.WAITING_STANDBY else UpdateResult.NO_NETWORK)
            } finally {
                synchronized(this) { activeConnection = null }
                connection.disconnect()
            }
        }
    }

    private fun checkTransfer(cancelled: AtomicBoolean, deadline: Long) {
        if (cancelled.get()) fail(UpdateResult.WAITING_STANDBY)
        if (System.nanoTime() >= deadline) fail(UpdateResult.NO_NETWORK)
    }

    private fun copyBounded(input: InputStream, output: OutputStream, limit: Long,
                            cancelled: AtomicBoolean, deadline: Long = Long.MAX_VALUE) {
        val buffer = ByteArray(32 * 1024)
        var total = 0L
        while (true) {
            checkTransfer(cancelled, deadline)
            val count = input.read(buffer)
            checkTransfer(cancelled, deadline)
            if (count == -1) return
            total += count
            if (total > limit) fail(UpdateResult.RELEASE_PROBLEM)
            try { output.write(buffer, 0, count) } catch (_: IOException) { fail(UpdateResult.STORAGE_FAILURE) }
        }
    }

    private class UpdateFailure(val result: UpdateResult) : Exception()
    private fun fail(result: UpdateResult): Nothing = throw UpdateFailure(result)
}

@Suppress("DEPRECATION") // The old installer-of-record lookup is needed on API 28–29.
private fun PackageManager.playerInstallerOfRecord(): String? = try {
    if (Build.VERSION.SDK_INT >= 30) getInstallSourceInfo(BuildConfig.PLAYER_PACKAGE).installingPackageName
    else getInstallerPackageName(BuildConfig.PLAYER_PACKAGE)
} catch (_: IllegalArgumentException) {
    null // API 28–29 report a missing package this way.
}

internal fun PackageManager.isPlayerPlayManaged(): Boolean = UpdatePolicy.isPlayManaged(playerInstallerOfRecord())
