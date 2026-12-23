package at.bernhardberger.tvhplayer.appliance

import android.app.job.JobScheduler
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import at.bernhardberger.tvhplayer.appliance.update.CompanionUpdateJob
import at.bernhardberger.tvhplayer.appliance.update.CompanionUpdater
import at.bernhardberger.tvhplayer.appliance.update.UpdateInstallReceiver
import at.bernhardberger.tvhplayer.appliance.update.UpdateResult
import at.bernhardberger.tvhplayer.appliance.update.UpdatePolicy
import at.bernhardberger.tvhplayer.appliance.update.UpdateStore
import at.bernhardberger.tvhplayer.appliance.update.UpdateTarget
import at.bernhardberger.tvhplayer.appliance.update.isPlayerPlayManaged
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowPackageInstaller
import org.robolectric.util.ReflectionHelpers
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.lang.reflect.InvocationTargetException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class CompanionUpdaterTest {
    private fun performCheck(context: Context, target: UpdateTarget = UpdateTarget.COMPANION) {
        val method = CompanionUpdater::class.java.getDeclaredMethod("performCheck",
            Context::class.java, UpdateTarget::class.java, Boolean::class.javaPrimitiveType, AtomicBoolean::class.java)
        method.isAccessible = true
        method.invoke(CompanionUpdater, context, target, true, AtomicBoolean(false))
    }

    @Test fun onlySamePackageOrphansAreAbandonedAndRetryIsAllowed() {
        val context = RuntimeEnvironment.getApplication()
        val installer = context.packageManager.packageInstaller
        fun create(packageName: String? = null) = installer.createSession(
            PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                if (packageName != null) setAppPackageName(packageName)
            },
        )
        val orphan = create(context.packageName)
        val playerOrphan = create(BuildConfig.PLAYER_PACKAGE)
        val unknown = create()
        shadowOf(context.packageManager).setCanRequestPackageInstalls(false)
        performCheck(context)
        assertNull(installer.getSessionInfo(orphan))
        assertNotNull(installer.getSessionInfo(playerOrphan))
        assertNotNull(installer.getSessionInfo(unknown))
        assertEquals(-1, UpdateStore(context).sessionId)
        assertEquals(UpdateResult.INSTALL_PERMISSION, UpdateStore(context).result)
        // The orphan no longer blocks retries.
        performCheck(context)
        assertEquals(UpdateResult.INSTALL_PERMISSION, UpdateStore(context).result)
        shadowOf(context.packageManager).installPackage(PackageInfo().apply { packageName = BuildConfig.PLAYER_PACKAGE })
        performCheck(context, UpdateTarget.PLAYER)
        assertNull(installer.getSessionInfo(playerOrphan))
        assertNotNull(installer.getSessionInfo(unknown))
    }

    @Test fun permissionIsCheckedBeforeAnyFeedOrApkDownload() {
        val context = RuntimeEnvironment.getApplication()
        shadowOf(context.packageManager).setCanRequestPackageInstalls(false)
        performCheck(context) // The production feed is deliberately not contacted by this offline test.
        assertEquals(UpdateResult.INSTALL_PERMISSION, UpdateStore(context).result)
    }

    @Test fun missingAndPlayManagedPlayersSkipTheCheckWithoutAffectingTheCompanion() {
        val context = RuntimeEnvironment.getApplication()
        val pm = context.packageManager
        shadowOf(pm).setCanRequestPackageInstalls(false)
        val player = UpdateStore(context, UpdateTarget.PLAYER)
        assertFalse(pm.isPlayerPlayManaged())
        performCheck(context, UpdateTarget.PLAYER)
        assertEquals(UpdateResult.NEVER, player.result)
        assertEquals(-1, player.sessionId)
        assertEquals(0L, player.lastCheck)

        shadowOf(pm).installPackage(PackageInfo().apply { packageName = BuildConfig.PLAYER_PACKAGE })
        pm.setInstallerPackageName(BuildConfig.PLAYER_PACKAGE, "com.android.vending")
        performCheck(context, UpdateTarget.PLAYER)
        assertEquals(UpdateResult.PLAY_MANAGED, player.result)
        assertEquals(0L, player.lastCheck)
        assertEquals(0L, UpdateStore(context).lastCheck)
    }

    @Test fun recordedSealedSessionIsKeptButOtherSessionsAreAbandoned() {
        val context = RuntimeEnvironment.getApplication()
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
        }
        val committed = installer.createSession(params)
        val orphan = installer.createSession(params)
        ReflectionHelpers.setField(installer.getSessionInfo(committed), "sealed", true)
        ReflectionHelpers.setField(installer.getSessionInfo(orphan), "sealed", true)
        UpdateStore(context).beforeCommit(committed, manual = false)
        performCheck(context)
        assertNotNull(installer.getSessionInfo(committed))
        assertNull(installer.getSessionInfo(orphan))
        assertEquals(committed, UpdateStore(context).sessionId)
        assertEquals(UpdateResult.INSTALLING, UpdateStore(context).result)
    }

    @Test fun automaticCheckDefersTheCompanionWhileAPlayerCommitAwaitsItsFirstResult() {
        val context = RuntimeEnvironment.getApplication()
        val pm = context.packageManager
        shadowOf(pm).setCanRequestPackageInstalls(false)
        shadowOf(pm).installPackage(PackageInfo().apply { packageName = BuildConfig.PLAYER_PACKAGE })
        shadowOf(context.getSystemService(PowerManager::class.java)).setIsInteractive(false)
        val installer = pm.packageInstaller
        val player = UpdateStore(context, UpdateTarget.PLAYER)
        val companion = UpdateStore(context)
        val session = installer.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL))
        ReflectionHelpers.setField(installer.getSessionInfo(session), "sealed", true)
        player.setLatest("candidate")
        val rejectedHash = "ab".repeat(32)
        player.beforeCommit(session, manual = false, candidateVersion = 42, candidateHash = rejectedHash)

        fun runJobCheck() {
            val finished = CountDownLatch(1)
            CompanionUpdater.check(context) { finished.countDown() }
            assertTrue(finished.await(5, TimeUnit.SECONDS))
        }
        runJobCheck()
        assertEquals(0L, companion.lastCheck)
        companion.setResult(UpdateResult.UP_TO_DATE)
        performCheck(context)
        assertEquals(UpdateResult.UP_TO_DATE, companion.result)
        assertEquals(-1, companion.sessionId)
        UpdateInstallReceiver().onReceive(context, Intent("${context.packageName}.UPDATE_RESULT.$session").apply {
            putExtra(PackageInstaller.EXTRA_SESSION_ID, session)
            putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_PENDING_USER_ACTION)
            putExtra(Intent.EXTRA_INTENT, Intent("confirm.test"))
        })
        assertNull(installer.getSessionInfo(session))
        assertEquals(-1, player.sessionId)
        assertNull(UpdateInstallReceiver.takeConfirmation(session))
        assertEquals(UpdateResult.MANUAL_UPDATE_AVAILABLE, player.result)
        runJobCheck()
        assertTrue(companion.lastCheck > 0L)
        assertEquals(UpdateResult.INSTALL_PERMISSION, companion.result)
        assertTrue("A rejected install must not suppress the next due feed check", player.lastCheck > 0L)
        assertEquals(UpdateResult.INSTALL_PERMISSION, player.result)
        assertTrue(player.wasRejectedForAutomaticInstall(rejectedHash))
        assertFalse(player.wasRejectedForAutomaticInstall("cd".repeat(32)))

        val selfUpdate = installer.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL))
        ReflectionHelpers.setField(installer.getSessionInfo(selfUpdate), "sealed", true)
        companion.beforeCommit(selfUpdate, manual = false)
        performCheck(context, UpdateTarget.PLAYER)
        assertEquals(UpdateResult.INSTALL_PERMISSION, player.result)
        assertEquals(-1, player.sessionId)
        assertEquals(selfUpdate, companion.sessionId)
        assertNotNull(installer.getSessionInfo(selfUpdate))

        val scheduler = context.getSystemService(JobScheduler::class.java)
        installer.abandonSession(selfUpdate)
        fun deliverCallback(sessionId: Int) {
            UpdateInstallReceiver().onReceive(context, Intent("${context.packageName}.UPDATE_RESULT.$sessionId").apply {
                putExtra(PackageInstaller.EXTRA_SESSION_ID, sessionId)
                putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE_ABORTED)
            })
        }
        for (delivery in listOf("reconciliation", "running", "queued", "cancelled while queued")) {
            scheduler.cancel(CompanionUpdateJob.JOB_ID)
            companion.preferences.edit().clear().commit()
            player.preferences.edit().clear().commit()
            val completed = installer.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL))
            player.beforeCommit(completed, manual = false, candidateVersion = 42)
            if (delivery == "reconciliation") {
                installer.abandonSession(completed)
                player.preferences.edit().putLong("result_deadline", 0).commit()
            }
            val cancellation = AtomicBoolean(false)
            var callbackPending = delivery == "running"
            val wrapped = object : ContextWrapper(context) {
                override fun getApplicationContext(): Context = this

                override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences {
                    if (name == "player_updates" && callbackPending) {
                        callbackPending = false
                        deliverCallback(completed)
                        assertNull(scheduler.getPendingJob(CompanionUpdateJob.JOB_ID))
                    }
                    return super.getSharedPreferences(name, mode)
                }
            }
            val finished = CountDownLatch(1)
            if (delivery.endsWith("queued")) {
                val worker: ExecutorService = ReflectionHelpers.getStaticField(CompanionUpdater::class.java, "worker")
                val releaseWorker = CountDownLatch(1)
                worker.execute { check(releaseWorker.await(5, TimeUnit.SECONDS)) }
                try {
                    CompanionUpdater.check(wrapped, cancelled = cancellation) { finished.countDown() }
                    deliverCallback(completed)
                    assertNull("A queued run must not be replaced", scheduler.getPendingJob(CompanionUpdateJob.JOB_ID))
                    if (delivery == "cancelled while queued") CompanionUpdater.cancel(cancellation)
                } finally {
                    releaseWorker.countDown()
                }
            } else {
                CompanionUpdater.check(wrapped, cancelled = cancellation) { finished.countDown() }
            }
            assertTrue(finished.await(5, TimeUnit.SECONDS))
            assertEquals(-1, player.sessionId)
            if (delivery == "cancelled while queued") {
                assertEquals(0L, companion.lastCheck)
                assertNotNull(scheduler.getPendingJob(CompanionUpdateJob.JOB_ID))
            } else {
                assertFalse("Player completion must not stop the running check ($delivery)", cancellation.get())
                assertTrue(companion.lastCheck > 0L)
                assertEquals(UpdateResult.INSTALL_PERMISSION, companion.result)
                assertNull(scheduler.getPendingJob(CompanionUpdateJob.JOB_ID))
            }
        }
    }

    @Test fun lostAutomaticPlayerCallbackSchedulesDeadlineAndFollowUpDoesNotSkipADuePlayerCheck() {
        val context = RuntimeEnvironment.getApplication()
        val pm = context.packageManager
        val scheduler = context.getSystemService(JobScheduler::class.java)
        shadowOf(pm).setCanRequestPackageInstalls(false)
        shadowOf(pm).installPackage(PackageInfo().apply { packageName = BuildConfig.PLAYER_PACKAGE })
        shadowOf(context.getSystemService(PowerManager::class.java)).setIsInteractive(false)
        val player = UpdateStore(context, UpdateTarget.PLAYER)
        val companion = UpdateStore(context)
        player.recordCheck()
        val playerCheckedAt = player.lastCheck
        player.beforeCommit(9123, manual = false, candidateVersion = 42)

        fun runJobCheck() {
            val finished = CountDownLatch(1)
            CompanionUpdater.check(context) { finished.countDown() }
            assertTrue(finished.await(5, TimeUnit.SECONDS))
        }

        runJobCheck()
        assertEquals(0L, companion.lastCheck)
        val retry = scheduler.getPendingJob(CompanionUpdateJob.JOB_ID)
        assertNotNull("Outstanding marker must arrange a deadline check", retry)
        assertTrue(retry!!.minLatencyMillis in 1L..UpdatePolicy.INSTALL_RESULT_TIMEOUT_MILLIS)
        shadowOf(Looper.getMainLooper()).idleFor(retry.minLatencyMillis + 1, TimeUnit.MILLISECONDS)
        scheduler.cancel(CompanionUpdateJob.JOB_ID) // The shadow does not dispatch the due job.
        runJobCheck()
        assertEquals(UpdateResult.INSTALLER_FAILURE, player.result)
        assertEquals(playerCheckedAt, player.lastCheck)
        assertEquals(UpdateResult.INSTALL_PERMISSION, companion.result)
        assertNull(scheduler.getPendingJob(CompanionUpdateJob.JOB_ID))

        val companionCheckedAt = companion.lastCheck
        shadowOf(Looper.getMainLooper()).idleFor(1, TimeUnit.MILLISECONDS)
        player.preferences.edit().remove("last_check").commit()
        player.beforeCommit(9124, manual = false, candidateVersion = 42)
        player.finishInstall(9124, UpdateResult.INSTALLER_FAILURE)
        assertNotNull(scheduler.getPendingJob(CompanionUpdateJob.JOB_ID))
        scheduler.cancel(CompanionUpdateJob.JOB_ID)
        runJobCheck()
        assertEquals(companionCheckedAt, companion.lastCheck)
        assertEquals(UpdateResult.INSTALL_PERMISSION, player.result)
        assertNull(scheduler.getPendingJob(CompanionUpdateJob.JOB_ID))
    }

    @Test fun cancelledFollowUpLeavesTheCompanionCheckForTheReplacementJob() {
        val context = RuntimeEnvironment.getApplication()
        val pm = context.packageManager
        val scheduler = context.getSystemService(JobScheduler::class.java)
        shadowOf(pm).setCanRequestPackageInstalls(false)
        shadowOf(pm).installPackage(PackageInfo().apply { packageName = BuildConfig.PLAYER_PACKAGE })
        shadowOf(context.getSystemService(PowerManager::class.java)).setIsInteractive(false)
        val player = UpdateStore(context, UpdateTarget.PLAYER)
        val companion = UpdateStore(context)
        player.beforeCommit(9123, manual = false)
        player.finishInstall(9123, UpdateResult.INSTALLER_FAILURE)

        fun runJob(cancelBeforeCompanion: Boolean) {
            scheduler.cancel(CompanionUpdateJob.JOB_ID) // The shadow does not dispatch the due job.
            val cancelled = AtomicBoolean(false)
            val wrapped = if (cancelBeforeCompanion) object : ContextWrapper(context) {
                override fun getApplicationContext(): Context = this
                override fun getPackageName(): String {
                    CompanionUpdater.cancel(cancelled)
                    return super.getPackageName()
                }
            } else context
            val finished = CountDownLatch(1)
            CompanionUpdater.check(wrapped, cancelled = cancelled) { finished.countDown() }
            assertTrue(finished.await(5, TimeUnit.SECONDS))
        }
        runJob(cancelBeforeCompanion = true)
        assertEquals(0L, companion.lastCheck)
        assertEquals(0L, scheduler.getPendingJob(CompanionUpdateJob.JOB_ID)?.minLatencyMillis)
        runJob(cancelBeforeCompanion = false)
        assertEquals(UpdateResult.INSTALL_PERMISSION, companion.result)
        assertEquals(UpdateResult.INSTALL_PERMISSION, player.result)
        assertNull(scheduler.getPendingJob(CompanionUpdateJob.JOB_ID))
    }

    @Test fun automaticCheckDoesNotDiscardOutstandingConfirmationWhenTrackChanges() {
        val context = RuntimeEnvironment.getApplication()
        shadowOf(context.packageManager).setCanRequestPackageInstalls(false)
        shadowOf(context.getSystemService(PowerManager::class.java)).setIsInteractive(false)
        val installer = context.packageManager.packageInstaller
        val session = installer.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL))
        ReflectionHelpers.setField(installer.getSessionInfo(session), "sealed", true)
        ReflectionHelpers.setField(installer.getSessionInfo(session), "active", false)
        val store = UpdateStore(context)
        store.beforeCommit(session, manual = false)
        store.setLatest("preview", preRelease = true)
        store.setResult(UpdateResult.PENDING_CONFIRMATION)
        store.setIncludePreReleases(false)
        val finished = CountDownLatch(1)
        CompanionUpdater.check(context) { finished.countDown() }
        assertTrue(finished.await(5, TimeUnit.SECONDS))
        assertNotNull(installer.getSessionInfo(session))
        assertEquals(session, store.sessionId)
        assertEquals(UpdateResult.PENDING_CONFIRMATION, store.result)
        store.reconcileInstall(SystemClock.elapsedRealtime() + UpdatePolicy.INSTALL_RESULT_TIMEOUT_MILLIS)
        assertNull(installer.getSessionInfo(session))
        assertEquals(UpdateResult.MANUAL_UPDATE_AVAILABLE, store.result)
    }

    @Implements(PackageInstaller::class)
    class BrokenInstallerShadow : ShadowPackageInstaller() {
        @Implementation override fun getMySessions(): List<PackageInstaller.SessionInfo> =
            throw UnsupportedOperationException("Unavailable installer")
    }

    @Test @Config(shadows = [BrokenInstallerShadow::class])
    fun unexpectedInstallerRuntimeFailureIsContained() {
        val context = RuntimeEnvironment.getApplication()
        performCheck(context)
        assertEquals(UpdateResult.INSTALLER_FAILURE, UpdateStore(context).result)
        assertEquals(-1, UpdateStore(context).sessionId)
        assertFalse(File(context.cacheDir, "companion-update.apk").exists())

        shadowOf(context.getSystemService(PowerManager::class.java)).setIsInteractive(false)
        val player = UpdateStore(context, UpdateTarget.PLAYER)
        val companion = UpdateStore(context)
        val scheduler = context.getSystemService(JobScheduler::class.java)
        val recentCheck = System.currentTimeMillis() - TimeUnit.HOURS.toMillis(5)
        for (lastCheck in listOf(0L, recentCheck)) {
            companion.preferences.edit().putLong("last_check", lastCheck).commit()
            player.beforeCommit(9123, manual = false)
            player.finishInstall(9123, UpdateResult.INSTALLER_FAILURE)
            assertNotNull(scheduler.getPendingJob(CompanionUpdateJob.JOB_ID))
            scheduler.cancel(CompanionUpdateJob.JOB_ID)
            val finished = CountDownLatch(1)
            CompanionUpdater.check(context) { finished.countDown() }
            assertTrue(finished.await(5, TimeUnit.SECONDS))
            assertEquals(UpdateResult.INSTALLER_FAILURE, companion.result)
            assertNull(scheduler.getPendingJob(CompanionUpdateJob.JOB_ID))
            if (lastCheck == 0L) assertTrue(companion.lastCheck > 0L)
            else assertEquals(lastCheck, companion.lastCheck)
        }
    }

    @Test fun localStorageFailureIsNotReportedAsNoNetwork() {
        val context = RuntimeEnvironment.getApplication()
        shadowOf(context.packageManager).setCanRequestPackageInstalls(true)
        val apk = File(context.cacheDir, "companion-update.apk")
        apk.mkdirs()
        File(apk, "busy").writeText("test")
        try {
            performCheck(context)
            assertEquals(UpdateResult.STORAGE_FAILURE, UpdateStore(context).result)
        } finally { apk.deleteRecursively() }
    }

    private fun copy(input: InputStream, output: OutputStream, cancelled: AtomicBoolean, deadline: Long): UpdateResult {
        val method = CompanionUpdater::class.java.getDeclaredMethod("copyBounded", InputStream::class.java,
            OutputStream::class.java, Long::class.javaPrimitiveType, AtomicBoolean::class.java, Long::class.javaPrimitiveType)
        method.isAccessible = true
        val thrown = assertThrows(InvocationTargetException::class.java) {
            method.invoke(CompanionUpdater, input, output, 1024L, cancelled, deadline)
        }
        return ReflectionHelpers.getField(thrown.cause, "result")
    }

    @Test fun cancellationAfterBufferReadDoesNotWriteAndDeadlineStopsTrickle() {
        val cancelled = AtomicBoolean(false)
        val output = ByteArrayOutputStream()
        val input = object : InputStream() {
            override fun read(): Int = error("buffer reads only")
            override fun read(bytes: ByteArray, offset: Int, length: Int): Int {
                cancelled.set(true)
                return 1
            }
        }
        assertEquals(UpdateResult.WAITING_STANDBY, copy(input, output, cancelled, Long.MAX_VALUE))
        assertEquals(0, output.size())
        assertEquals(UpdateResult.NO_NETWORK, copy(InputStream.nullInputStream(), output,
            AtomicBoolean(false), System.nanoTime() - 1))
        val brokenDisk = object : OutputStream() {
            override fun write(value: Int) { throw java.io.IOException("No space") }
        }
        assertEquals(UpdateResult.STORAGE_FAILURE, copy(byteArrayOf(1).inputStream(), brokenDisk,
            AtomicBoolean(false), Long.MAX_VALUE))
    }

    @Test fun wakeDisconnectsActiveTransferAndManualRequestRunsAfterItUnwinds() {
        val context = RuntimeEnvironment.getApplication()
        shadowOf(context.packageManager).setCanRequestPackageInstalls(false)
        val entered = CountDownLatch(1)
        val unwind = CountDownLatch(1)
        val finished = CountDownLatch(1)
        val cancelled = AtomicBoolean(false)
        val disconnected = AtomicBoolean(false)
        val connection = object : HttpURLConnection(URL("https://example.invalid")) {
            override fun connect() = Unit
            override fun usingProxy() = false
            override fun disconnect() { disconnected.set(true) }
        }
        val worker: ExecutorService = ReflectionHelpers.getStaticField(CompanionUpdater::class.java, "worker")
        val automaticRuns: MutableSet<AtomicBoolean> =
            ReflectionHelpers.getStaticField(CompanionUpdater::class.java, "automaticRuns")
        val automatic = worker.submit {
            automaticRuns.add(cancelled)
            ReflectionHelpers.setStaticField(CompanionUpdater::class.java, "activeCancellation", cancelled)
            ReflectionHelpers.setStaticField(CompanionUpdater::class.java, "activeManual", false)
            ReflectionHelpers.setStaticField(CompanionUpdater::class.java, "activeConnection", connection)
            UpdateStore(context).recordCheck()
            entered.countDown()
            check(unwind.await(5, TimeUnit.SECONDS))
            ReflectionHelpers.setStaticField(CompanionUpdater::class.java, "activeConnection", null)
        }
        try {
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            UpdateStore(context).reconcileInstalledVersion()
            assertEquals(UpdateResult.CHECKING, UpdateStore(context).result)
            CompanionUpdater.cancelAutomatic()
            assertTrue(cancelled.get())
            assertTrue(disconnected.get())
            CompanionUpdater.check(context, manualTarget = UpdateTarget.COMPANION) { finished.countDown() }
            assertEquals(1L, finished.count) // Queued rather than silently dropped.
            unwind.countDown()
            automatic.get(5, TimeUnit.SECONDS)
            assertTrue(finished.await(5, TimeUnit.SECONDS))
            assertEquals(UpdateResult.INSTALL_PERMISSION, UpdateStore(context).result)
        } finally {
            unwind.countDown()
            automatic.get(5, TimeUnit.SECONDS)
            automaticRuns.remove(cancelled)
            ReflectionHelpers.setStaticField(CompanionUpdater::class.java, "activeCancellation", null)
        }
    }
}
