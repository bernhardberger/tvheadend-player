package at.bernhardberger.tvhplayer.appliance

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.Signature
import android.content.pm.SigningInfo
import android.os.PowerManager
import android.os.SystemClock
import at.bernhardberger.tvhplayer.appliance.update.CompanionUpdater
import at.bernhardberger.tvhplayer.appliance.update.UpdatePolicy
import at.bernhardberger.tvhplayer.appliance.update.UpdateResult
import at.bernhardberger.tvhplayer.appliance.update.UpdateStore
import at.bernhardberger.tvhplayer.appliance.update.UpdateTarget
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.Closeable
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/** Opt-in fixture feed: set tvhplayer.applianceUpdateFeed to the loopback origin plus /releases/latest. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class CompanionUpdaterFeedTest {
    private fun localFeed(): URI {
        val feed = URI(BuildConfig.UPDATE_FEED)
        assumeTrue("Requires the debug loopback build-time feed", BuildConfig.DEBUG &&
            feed.scheme == "http" && feed.host == "127.0.0.1" && feed.port in 1..65535)
        return feed
    }

    private fun hash(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { "%02x".format(it.toInt() and 0xff) }

    private fun performCheck(context: Context, manual: Boolean = true, cancelled: AtomicBoolean = AtomicBoolean(false),
                             target: UpdateTarget = UpdateTarget.COMPANION) {
        val method = CompanionUpdater::class.java.getDeclaredMethod("performCheck",
            Context::class.java, UpdateTarget::class.java, Boolean::class.javaPrimitiveType, AtomicBoolean::class.java)
        method.isAccessible = true
        method.invoke(CompanionUpdater, context, target, manual, cancelled)
    }

    private fun prepareArchive(context: Context, newer: Boolean) {
        val signing = SigningInfo()
        shadowOf(signing).setSignatures(arrayOf(Signature("fixture signer".toByteArray())))
        val installed = context.packageManager.getPackageInfo(context.packageName, 0).apply { signingInfo = signing }
        shadowOf(context.packageManager).installPackage(installed)
        shadowOf(context.packageManager).setPackageArchiveInfo(File(context.cacheDir, "companion-update.apk").path,
            PackageInfo().apply {
                packageName = context.packageName
                setLongVersionCode(installed.longVersionCode + if (newer) 1 else 0)
                versionName = "fixture"
                signingInfo = signing
            })
    }

    private fun prepare(context: Context): ByteArray {
        shadowOf(context.packageManager).setCanRequestPackageInstalls(true)
        val installed = "installed fixture APK".toByteArray()
        val file = File(context.cacheDir, "installed.apk").apply { writeBytes(installed) }
        context.applicationInfo.sourceDir = file.path
        UpdateStore(context).preferences.edit().clear().commit()
        return installed
    }

    @Test fun releaseChecksumsAndApkFlowRejectsBadHashAndAmbiguousAssetsWithoutDownloadingIdenticalApk() {
        val feed = localFeed()
        val context = RuntimeEnvironment.getApplication()
        val installed = prepare(context)
        Feed(feed).use { server ->
            server.expected = hash(installed)
            performCheck(context)
            assertEquals(UpdateResult.UP_TO_DATE, UpdateStore(context).result)
            assertEquals(0, server.count("/apk"))
            assertEquals(1, server.count("/sums"))

            val installer = context.packageManager.packageInstaller
            server.expected = "ab".repeat(32)
            performCheck(context)
            assertEquals(UpdateResult.HASH_MISMATCH, UpdateStore(context).result)
            assertEquals(1, server.count("/apk"))
            assertFalse(File(context.cacheDir, "companion-update.apk").exists())
            assertTrue(installer.mySessions.isEmpty())
            for (names in listOf(emptyList(), listOf("one-appliance.apk", "two-appliance.apk"))) {
                server.apkNames = names
                performCheck(context)
                assertEquals(UpdateResult.RELEASE_PROBLEM, UpdateStore(context).result)
                assertEquals(1, server.count("/apk"))
            }
            server.failure.get()?.let { throw AssertionError("Fixture server failed", it) }
        }
    }

    @Test fun wakeDuringRealDownloadDeletesPartialFileAndQueuedManualCheckCompletes() {
        val feed = localFeed()
        val context = RuntimeEnvironment.getApplication()
        val installed = prepare(context)
        shadowOf(context.getSystemService(PowerManager::class.java)).setIsInteractive(false)
        Feed(feed).use { server ->
            server.expected = "ab".repeat(32)
            server.pauseApk = true
            val automaticFinished = CountDownLatch(1)
            val manualFinished = CountDownLatch(1)
            val automaticResult = AtomicReference<UpdateResult>()
            val partialRemoved = AtomicBoolean(false)
            CompanionUpdater.check(context) {
                automaticResult.set(UpdateStore(context).result)
                partialRemoved.set(!File(context.cacheDir, "companion-update.apk").exists())
                automaticFinished.countDown()
            }
            try {
                assertTrue(server.apkStarted.await(10, TimeUnit.SECONDS))
                shadowOf(context.getSystemService(PowerManager::class.java)).setIsInteractive(true)
                CompanionUpdater.cancelAutomatic()
                server.expected = hash(installed)
                CompanionUpdater.check(context, manualTarget = UpdateTarget.COMPANION) { manualFinished.countDown() }
                assertTrue(automaticFinished.await(10, TimeUnit.SECONDS))
                assertEquals(UpdateResult.NEVER, automaticResult.get())
                assertTrue(partialRemoved.get())
                assertTrue(manualFinished.await(10, TimeUnit.SECONDS))
                assertEquals(UpdateResult.UP_TO_DATE, UpdateStore(context).result)
                assertEquals(1, server.count("/apk"))
            } finally {
                server.releaseApk.countDown()
                CompanionUpdater.cancelAutomatic()
            }
        }
    }

    @Test fun knownNotNewerAssetIsNotDownloadedAgainUntilInstalledApkChanges() {
        val feed = localFeed()
        val context = RuntimeEnvironment.getApplication()
        prepare(context)
        prepareArchive(context, newer = false)
        Feed(feed).use { server ->
            server.expected = hash(ByteArray(64) { 7 })
            performCheck(context)
            assertEquals(UpdateResult.NOT_NEWER, UpdateStore(context).result)
            assertEquals(server.expected, UpdateStore(context).notNewerHash)
            assertEquals(1, server.count("/apk"))
            performCheck(context)
            assertEquals(UpdateResult.NOT_NEWER, UpdateStore(context).result)
            assertEquals(1, server.count("/apk"))
            File(context.applicationInfo.sourceDir).writeText("changed installed fixture APK")
            performCheck(context)
            assertEquals(UpdateResult.NOT_NEWER, UpdateStore(context).result)
            assertEquals(2, server.count("/apk"))
            server.failure.get()?.let { throw AssertionError("Fixture server failed", it) }
        }
    }

    @Test fun expiredCompanionConfirmationSkipsTheSameStandbyDownloadButManualRetryCreatesANewSession() {
        val feed = localFeed()
        val context = RuntimeEnvironment.getApplication()
        prepare(context)
        prepareArchive(context, newer = true)
        val power = shadowOf(context.getSystemService(PowerManager::class.java))
        val store = UpdateStore(context)
        Feed(feed).use { server ->
            server.expected = hash(ByteArray(64) { 7 })
            store.beforeCommit(9123, manual = false, candidateHash = server.expected)
            store.setLatest("candidate")
            store.setResult(UpdateResult.PENDING_CONFIRMATION)
            assertNull(store.reconcileInstall(SystemClock.elapsedRealtime() + UpdatePolicy.INSTALL_RESULT_TIMEOUT_MILLIS))

            power.setIsInteractive(false)
            performCheck(context, manual = false)
            assertEquals(1, server.count("/sums"))
            assertEquals(0, server.count("/apk"))
            assertEquals(UpdateResult.MANUAL_UPDATE_AVAILABLE, store.result)
            assertEquals(-1, store.sessionId)

            power.setIsInteractive(true)
            CompanionUpdater.manualForeground = true
            try {
                performCheck(context)
                assertEquals(1, server.count("/apk"))
                assertNotEquals(-1, store.sessionId)
                assertNotEquals(9123, store.sessionId)
            } finally {
                CompanionUpdater.manualForeground = false
            }
        }
    }

    @Test @Config(sdk = [34])
    fun eligibilityChangesAfterPersistenceAbandonInsteadOfCommitting() {
        val feed = localFeed()
        val context = RuntimeEnvironment.getApplication()
        val power = context.getSystemService(PowerManager::class.java)
        Feed(feed).use { server ->
            for (change in listOf("wake", "cancel", "toggle", "installer")) {
                prepare(context)
                prepareArchive(context, newer = true)
                shadowOf(power).setIsInteractive(false)
                server.expected = hash(ByteArray(64) { 7 })
                val target = if (change == "installer") UpdateTarget.PLAYER else UpdateTarget.COMPANION
                val pm = shadowOf(context.packageManager)
                val apk = if (target == UpdateTarget.PLAYER) "player-update.apk" else "companion-update.apk"
                if (target == UpdateTarget.PLAYER) {
                    val signing = context.packageManager.getPackageInfo(context.packageName, 0).signingInfo
                    pm.installPackage(PackageInfo().apply {
                        packageName = BuildConfig.PLAYER_PACKAGE
                        setLongVersionCode(1)
                        signingInfo = signing
                        applicationInfo = ApplicationInfo().apply {
                            packageName = BuildConfig.PLAYER_PACKAGE
                            sourceDir = context.applicationInfo.sourceDir
                        }
                    })
                    pm.setInstallSourceInfo(BuildConfig.PLAYER_PACKAGE, null, context.packageName)
                    pm.setPackageArchiveInfo(File(context.cacheDir, apk).path, PackageInfo().apply {
                        packageName = BuildConfig.PLAYER_PACKAGE
                        setLongVersionCode(2)
                        signingInfo = signing
                    })
                }
                server.apkNames = listOf("fixture${target.assetSuffix}")
                val store = UpdateStore(context, target)
                val cancelled = AtomicBoolean(false)
                var reachedPersistence = false
                val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                    if (key == "result" && store.result == UpdateResult.INSTALLING) {
                        reachedPersistence = true
                        when (change) {
                            "wake" -> shadowOf(power).setIsInteractive(true)
                            "cancel" -> cancelled.set(true)
                            "toggle" -> store.setAutomatic(false)
                            "installer" -> pm.setInstallSourceInfo(BuildConfig.PLAYER_PACKAGE, null, "com.android.vending")
                        }
                    }
                }
                store.preferences.registerOnSharedPreferenceChangeListener(listener)
                try {
                    performCheck(context, manual = false, cancelled, target)
                    assertTrue("Must reach pre-commit persistence for $change", reachedPersistence)
                    assertEquals(change, if (change == "installer") UpdateResult.PLAY_MANAGED else UpdateResult.WAITING_STANDBY, store.result)
                    assertEquals(-1, store.sessionId)
                    assertTrue(context.packageManager.packageInstaller.mySessions.isEmpty())
                    assertFalse(File(context.cacheDir, apk).exists())
                } finally {
                    store.preferences.unregisterOnSharedPreferenceChangeListener(listener)
                }
            }
            server.failure.get()?.let { throw AssertionError("Fixture server failed", it) }
        }
    }

    @Test fun wakeBeforeLatestAnsweredRestoresThePreviousResultWithoutAPostponedMessage() {
        val feed = localFeed()
        val context = RuntimeEnvironment.getApplication()
        prepare(context)
        val store = UpdateStore(context)
        store.setResult(UpdateResult.UP_TO_DATE)
        shadowOf(context.getSystemService(PowerManager::class.java)).setIsInteractive(false)
        Feed(feed).use { server ->
            server.pauseLatest = true
            val finished = CountDownLatch(1)
            CompanionUpdater.check(context) { finished.countDown() }
            try {
                assertTrue(server.latestStarted.await(10, TimeUnit.SECONDS))
                assertEquals(UpdateResult.CHECKING, store.result)
                shadowOf(context.getSystemService(PowerManager::class.java)).setIsInteractive(true)
                CompanionUpdater.cancelAutomatic()
                assertTrue(finished.await(10, TimeUnit.SECONDS))
                assertEquals(UpdateResult.UP_TO_DATE, store.result)
                assertEquals("", store.latestVersion)
                assertEquals(0, server.count("/apk"))
            } finally {
                server.releaseLatest.countDown()
                CompanionUpdater.cancelAutomatic()
            }
        }
    }

    @Test fun trackUsesLatestByDefaultAndOnlyPrefersANewerNonDraftPreRelease() {
        val feed = localFeed()
        val context = RuntimeEnvironment.getApplication()
        val installed = prepare(context)
        val store = UpdateStore(context)
        Feed(feed).use { server ->
            server.expected = hash(installed)
            server.latestIsPreRelease = true
            performCheck(context)
            assertEquals(UpdateResult.RELEASE_PROBLEM, store.result)
            assertEquals(1, server.count(feed.rawPath))
            assertEquals(0, server.count("/releases?per_page=10"))
            assertEquals(0, server.count("/sums"))

            server.latestIsPreRelease = false
            store.setIncludePreReleases(true)
            performCheck(context)
            assertEquals(UpdateResult.UP_TO_DATE, store.result)
            assertEquals(2, server.count(feed.rawPath))
            assertEquals(1, server.count("/releases?per_page=10"))
            assertEquals(1, server.count("/preview-sums"))
            assertEquals(0, server.count("/sums"))

            server.previewPublishedAt = "2026-01-01T00:00:00Z"
            performCheck(context)
            assertEquals(UpdateResult.UP_TO_DATE, store.result)
            assertEquals(1, server.count("/preview-sums"))
            assertEquals(1, server.count("/sums"))
            assertEquals(0, server.count("/ignored-sums"))
        }
    }

    @Test @Config(sdk = [34])
    fun playerCheckUsesItsOwnApkAndSignerSetAndStandbyLeavesForeignInstallsForManualUpdate() {
        val feed = localFeed()
        val context = RuntimeEnvironment.getApplication()
        prepare(context)
        prepareArchive(context, newer = true)
        val companion = context.packageManager.getPackageInfo(context.packageName, 0)
        val playerApk = File(context.cacheDir, "installed-player.apk").apply { writeText("installed player fixture") }
        val installed = PackageInfo().apply {
            packageName = BuildConfig.PLAYER_PACKAGE
            applicationInfo = ApplicationInfo().apply { packageName = BuildConfig.PLAYER_PACKAGE; sourceDir = playerApk.path }
            setLongVersionCode(20)
            signingInfo = SigningInfo().also {
                shadowOf(it).setSignatures(arrayOf(Signature("different player signer".toByteArray())))
            }
        }
        shadowOf(context.packageManager).installPackage(installed)
        shadowOf(context.packageManager).setInstallSourceInfo(BuildConfig.PLAYER_PACKAGE, null, "fixture.downloader")
        val archive = PackageInfo().apply {
            packageName = BuildConfig.PLAYER_PACKAGE
            setLongVersionCode(maxOf(installed.longVersionCode, companion.longVersionCode) + 1)
            signingInfo = companion.signingInfo
        }
        val archivePath = File(context.cacheDir, "player-update.apk").path
        shadowOf(context.packageManager).setPackageArchiveInfo(archivePath, archive)
        val player = UpdateStore(context, UpdateTarget.PLAYER)
        Feed(feed).use { server ->
            server.apkNames = listOf("fixture-play.apk")
            server.expected = hash(playerApk.readBytes())
            performCheck(context, target = UpdateTarget.PLAYER)
            assertEquals(UpdateResult.UP_TO_DATE, player.result)
            assertEquals(0, server.count("/apk"))

            server.expected = hash(ByteArray(64) { 7 })
            performCheck(context, target = UpdateTarget.PLAYER)
            assertEquals(UpdateResult.SIGNATURE_MISMATCH, player.result)
            assertEquals(1, server.count("/apk"))
            assertEquals(-1, player.sessionId)
            assertEquals(UpdateResult.NEVER, UpdateStore(context).result)

            val pm = context.packageManager
            fun runDueStandbyCheck() {
                player.preferences.edit().remove("last_check").commit()
                val finished = CountDownLatch(1)
                CompanionUpdater.check(context) { finished.countDown() }
                assertTrue(finished.await(5, TimeUnit.SECONDS))
            }
            shadowOf(context.getSystemService(PowerManager::class.java)).setIsInteractive(false)
            server.apkNames = listOf("fixture-play.apk", "fixture-appliance.apk")
            // Only the player differs from the release checksums; the companion need not download.
            File(context.applicationInfo.sourceDir).writeBytes(ByteArray(64) { 7 })
            runDueStandbyCheck()
            assertEquals(1, server.count("/apk"))
            assertTrue(pm.packageInstaller.mySessions.isEmpty())
            assertEquals(-1, player.sessionId)
            assertEquals(UpdateResult.MANUAL_UPDATE_AVAILABLE, player.result)
            assertTrue(player.latestVersion.isNotBlank())
            assertEquals(UpdateResult.UP_TO_DATE, UpdateStore(context).result)

            shadowOf(pm).setInstallSourceInfo(BuildConfig.PLAYER_PACKAGE, null, context.packageName)
            val companionStore = UpdateStore(context)
            companionStore.preferences.edit().remove("last_check").commit()
            companionStore.setResult(UpdateResult.NEVER)
            archive.signingInfo = installed.signingInfo
            shadowOf(pm).setPackageArchiveInfo(archivePath, archive)
            player.beforeCommit(9123, manual = false, candidateVersion = archive.longVersionCode)
            player.finishInstall(9123, UpdateResult.INSTALLER_FAILURE)
            runDueStandbyCheck()
            assertEquals(UpdateResult.UP_TO_DATE, companionStore.result)
            val retrySession = player.sessionId
            assertNotEquals(-1, retrySession)
            assertEquals(2, server.count("/apk"))
            player.discardInstall(retrySession, UpdateResult.INSTALLER_FAILURE)
            assertEquals(-1, player.sessionId)

            val rejected = pm.packageInstaller.createSession(
                PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL),
            )
            player.beforeCommit(rejected, manual = false, candidateHash = server.expected)
            player.rejectAutomaticPlayerConfirmation(rejected)
            val sumsRequests = server.count("/sums")
            runDueStandbyCheck()
            assertEquals(sumsRequests + 1, server.count("/sums"))
            assertEquals(2, server.count("/apk"))
            assertEquals(UpdateResult.MANUAL_UPDATE_AVAILABLE, player.result)
            assertEquals(-1, player.sessionId)
        }
    }

    private class Feed(private val feed: URI) : Closeable {
        private val server = ServerSocket(feed.port, 8, InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)))
        private val workers = Executors.newCachedThreadPool()
        private val requests = ConcurrentHashMap<String, Int>()
        private val sockets = ConcurrentHashMap.newKeySet<Socket>()
        val failure = AtomicReference<Throwable>()
        @Volatile var expected = "ab".repeat(32)
        @Volatile var apkNames = listOf("fixture-appliance.apk")
        @Volatile var pauseApk = false
        @Volatile var pauseLatest = false
        @Volatile var latestIsPreRelease = false
        @Volatile var previewPublishedAt = "2026-01-03T00:00:00Z"
        val latestStarted = CountDownLatch(1)
        val releaseLatest = CountDownLatch(1)
        val apkStarted = CountDownLatch(1)
        val releaseApk = CountDownLatch(1)
        private val origin = "http://127.0.0.1:${feed.port}"
        private val accept = Thread {
            try {
                while (!server.isClosed) {
                    val socket = server.accept()
                    sockets.add(socket)
                    workers.execute {
                        try { respond(socket) } catch (error: Exception) {
                            if (!server.isClosed && !pauseApk && !pauseLatest) failure.compareAndSet(null, error)
                        } finally { sockets.remove(socket); socket.close() }
                    }
                }
            } catch (error: Exception) {
                if (!server.isClosed) failure.compareAndSet(null, error)
            }
        }.apply { isDaemon = true; start() }

        fun count(path: String): Int = requests[path] ?: 0

        private fun respond(socket: Socket) {
            socket.soTimeout = 10_000
            val reader = socket.getInputStream().bufferedReader()
            val path = reader.readLine().split(' ')[1]
            while (!reader.readLine().isNullOrEmpty()) { /* HTTP headers */ }
            requests.merge(path, 1, Int::plus)
            fun release(publishedAt: String, sums: String, preview: Boolean): JSONObject {
                val assets = JSONArray()
                for (name in apkNames + "SHA256SUMS") assets.put(JSONObject()
                    .put("name", name).put("browser_download_url", origin + if (name == "SHA256SUMS") sums else "/apk"))
                return JSONObject().put("assets", assets).put("tag_name", "fixture")
                    .put("prerelease", preview).put("published_at", publishedAt)
            }
            val latest = release("2026-01-02T00:00:00Z", "/sums", latestIsPreRelease)
            val body = when (path) {
                feed.rawPath -> {
                    latestStarted.countDown()
                    if (pauseLatest) check(releaseLatest.await(10, TimeUnit.SECONDS))
                    latest.toString().toByteArray()
                }
                "/releases?per_page=10" -> JSONArray()
                    .put(release("2026-01-05T00:00:00Z", "/ignored-sums", true).put("draft", true))
                    .put(release("2026-01-04T00:00:00Z", "/ignored-sums", false))
                    .put(release(previewPublishedAt, "/preview-sums", true))
                    .put(latest)
                    .toString().toByteArray()
                "/sums", "/preview-sums", "/ignored-sums" -> apkNames.joinToString("\n") { "$expected  $it" }.toByteArray()
                "/apk" -> ByteArray(if (pauseApk) 65536 else 64) { 7 }
                else -> error("Unexpected fixture request")
            }
            val output = socket.getOutputStream()
            output.write("HTTP/1.1 200 OK\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
            if (path == "/apk" && pauseApk) {
                output.write(body, 0, 1024)
                output.flush()
                apkStarted.countDown()
                check(releaseApk.await(15, TimeUnit.SECONDS))
                output.write(body, 1024, body.size - 1024)
            } else output.write(body)
            output.flush()
        }

        override fun close() {
            server.close()
            releaseApk.countDown()
            sockets.forEach { it.close() }
            workers.shutdownNow()
            accept.join(1000)
            check(workers.awaitTermination(5, TimeUnit.SECONDS))
        }
    }
}
