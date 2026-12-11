package at.bernhardberger.tvhplayer.appliance.update

import java.net.URI
import java.net.URISyntaxException
import java.time.Instant
import java.time.format.DateTimeParseException

enum class UpdateTarget(internal val preferencesName: String, internal val assetSuffix: String) {
    COMPANION("companion_updates", "-appliance.apk"),
    PLAYER("player_updates", "-play.apk"),
}

enum class UpdateResult {
    NEVER, CHECKING, UP_TO_DATE, NO_NETWORK, RATE_LIMITED, RELEASE_PROBLEM,
    HASH_MISMATCH, WRONG_PACKAGE, NOT_NEWER, SIGNATURE_MISMATCH, INSTALL_PERMISSION,
    WAITING_STANDBY, MANUAL_UPDATE_AVAILABLE, INSTALLING, PENDING_CONFIRMATION, INSTALLER_FAILURE, STORAGE_FAILURE,
    SUCCESS, PLAY_MANAGED;

    internal val offersInstall: Boolean
        get() = this == WAITING_STANDBY || this == MANUAL_UPDATE_AVAILABLE || this == PENDING_CONFIRMATION
}

object UpdatePolicy {
    const val CHECK_INTERVAL_MILLIS = 6 * 60 * 60 * 1000L
    const val CONNECT_GUARD_MILLIS = 5 * 60 * 1000L
    internal const val INSTALL_RESULT_TIMEOUT_MILLIS = 10 * 60 * 1000L
    internal const val INSTALL_RESULT_EXTENSION_MILLIS = 3 * 60 * 1000L
    internal const val INSTALL_RESULT_RECHECK_MILLIS = 60 * 1000L

    fun parseChecksums(text: String): Map<String, String> {
        val hashes = linkedMapOf<String, String>()
        for (line in text.lineSequence().filter { it.isNotBlank() }) {
            val match = Regex("^([0-9a-fA-F]{64})  ([^/\\\\\\r\\n]+)$").matchEntire(line)
                ?: throw IllegalArgumentException("Malformed SHA256SUMS")
            val name = match.groupValues[2]
            require(name != "." && name != ".." && name == name.trim()) { "Invalid asset name" }
            require(hashes.put(name, match.groupValues[1].lowercase()) == null) { "Duplicate checksum" }
        }
        require(hashes.isNotEmpty()) { "Empty SHA256SUMS" }
        return hashes
    }

    fun releaseAsset(target: UpdateTarget, names: List<String>): String? = names.filter { it.endsWith(target.assetSuffix) }
        .singleOrNull()

    fun releaseListUrl(latest: String): String? {
        val uri = try { URI(latest) } catch (_: URISyntaxException) { return null }
        val latestPath = uri.rawPath ?: return null
        if (!latestPath.endsWith("/latest") || uri.rawQuery != null || uri.rawFragment != null) return null
        val path = latestPath.removeSuffix("/latest").ifEmpty { "/" }
        return "${uri.scheme}://${uri.rawAuthority}$path?per_page=10"
    }

    internal fun preReleaseIsNewer(preReleasePublishedAt: String, latestPublishedAt: String): Boolean = try {
        Instant.parse(preReleasePublishedAt) > Instant.parse(latestPublishedAt)
    } catch (_: DateTimeParseException) {
        false
    }

    fun isPlayManaged(installer: String?): Boolean = installer == "com.android.vending"

    fun isUpToDate(expectedHash: String, installedHash: String): Boolean =
        expectedHash.equals(installedHash, ignoreCase = true)

    fun archiveRejection(
        expectedHash: String,
        downloadedHash: String,
        installedPackage: String,
        archivePackage: String,
        installedVersion: Long,
        archiveVersion: Long,
        installedSigners: Set<String>,
        archiveSigners: Set<String>,
    ): UpdateResult? = when {
        !expectedHash.equals(downloadedHash, ignoreCase = true) -> UpdateResult.HASH_MISMATCH
        installedPackage != archivePackage -> UpdateResult.WRONG_PACKAGE
        archiveVersion <= installedVersion -> UpdateResult.NOT_NEWER
        installedSigners.isEmpty() || installedSigners != archiveSigners -> UpdateResult.SIGNATURE_MISMATCH
        else -> null
    }

    fun shouldCheckAutomatically(enabled: Boolean, interactive: Boolean, lastCheck: Long, now: Long): Boolean =
        enabled && !interactive && (lastCheck == 0L || now - lastCheck >= CHECK_INTERVAL_MILLIS)

    fun mayInstallAutomatically(enabled: Boolean, interactive: Boolean): Boolean = enabled && !interactive

    internal fun mayInstallPlayerAutomatically(sdk: Int, installer: String?, companionPackage: String): Boolean =
        sdk >= 31 && installer == companionPackage

    fun shouldLaunchOnConnect(interactive: Boolean, suppressConnect: Boolean): Boolean =
        interactive && !suppressConnect

    fun reachedCandidate(candidateVersion: Long, installedVersion: Long?): Boolean =
        candidateVersion >= 0 && installedVersion != null && installedVersion >= candidateVersion

    fun isConnectGuardFresh(startedAt: Long, now: Long): Boolean =
        startedAt > 0 && now - startedAt in 0 until CONNECT_GUARD_MILLIS

    fun installerResult(status: Int): UpdateResult = when (status) {
        -1 -> UpdateResult.PENDING_CONFIRMATION
        0 -> UpdateResult.SUCCESS
        else -> UpdateResult.INSTALLER_FAILURE
    }

    fun isAllowedUrl(url: String, debug: Boolean, feed: String): Boolean = try {
        val uri = URI(url)
        val feedUri = URI(feed)
        uri.userInfo == null && uri.fragment == null && !uri.host.isNullOrEmpty() &&
            (uri.scheme == "https" || (debug && feedUri.scheme == "http" && uri.scheme == "http" &&
                uri.host == feedUri.host && uri.port == feedUri.port &&
                uri.host in setOf("127.0.0.1", "10.0.2.2")))
    } catch (_: IllegalArgumentException) {
        false
    } catch (_: java.net.URISyntaxException) {
        false
    }
}
