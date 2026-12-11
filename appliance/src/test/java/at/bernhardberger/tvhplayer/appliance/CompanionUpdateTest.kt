package at.bernhardberger.tvhplayer.appliance

import android.accessibilityservice.AccessibilityServiceInfo
import android.accessibilityservice.AccessibilityService
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import at.bernhardberger.tvhplayer.accessibility.ApplianceEntryAccessibilityService
import at.bernhardberger.tvhplayer.appliance.update.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowAccessibilityService
import org.robolectric.shadows.ShadowPackageInstaller
import org.robolectric.util.ReflectionHelpers
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], shadows = [CompanionUpdateTest.ConnectedServiceShadow::class])
class CompanionUpdateTest {
    @Test fun interruptedCheckAfterAPastSuccessDoesNotReportAnotherInstallationSuccess() {
        val context = RuntimeEnvironment.getApplication()
        val store = UpdateStore(context)
        store.setResult(UpdateResult.SUCCESS)
        store.recordCheck()
        assertEquals(UpdateResult.NEVER, UpdateStore(context).interruptedCheckResult())
        UpdateStore(context).reconcileInstalledVersion()
        assertEquals(UpdateResult.NEVER, store.result)
    }

    @Test fun interruptedCheckRestoresItsDurableStartingResultUnlessANewerArchiveWasVerified() {
        val context = RuntimeEnvironment.getApplication()
        val store = UpdateStore(context)
        store.setResult(UpdateResult.UP_TO_DATE)
        store.recordCheck()
        val restarted = UpdateStore(context)
        assertEquals(UpdateResult.UP_TO_DATE, restarted.interruptedCheckResult())
        restarted.reconcileInstalledVersion()
        assertEquals(UpdateResult.UP_TO_DATE, restarted.result)
        store.setResult(UpdateResult.WAITING_STANDBY)
        store.recordCheck()
        assertEquals(UpdateResult.NEVER, store.interruptedCheckResult())
        store.setLatest("verified newer fixture")
        assertEquals(UpdateResult.WAITING_STANDBY, store.interruptedCheckResult())
    }
    // Robolectric has no accessibility-system IPC connection. Supply only its service-info calls.
    @Implements(AccessibilityService::class)
    class ConnectedServiceShadow : ShadowAccessibilityService() {
        private var info = AccessibilityServiceInfo()
        @Implementation fun getServiceInfo(): AccessibilityServiceInfo = info
        @Implementation fun setServiceInfo(value: AccessibilityServiceInfo) { info = value }
    }

    @Test fun screenOffSchedulesOneNetworkJobAndScreenOnCancelsIt() {
        val context = RuntimeEnvironment.getApplication()
        shadowOf(context).grantPermissions("${context.packageName}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION")
        val controller = Robolectric.buildService(ApplianceEntryAccessibilityService::class.java).create()
        val service = controller.get()
        service.serviceInfo = AccessibilityServiceInfo()
        shadowOf(context.getSystemService(PowerManager::class.java)).setIsInteractive(false)
        ReflectionHelpers.callInstanceMethod<Unit>(service, "onServiceConnected")
        context.sendBroadcast(Intent(Intent.ACTION_SCREEN_OFF))
        shadowOf(Looper.getMainLooper()).idle()
        val scheduler = context.getSystemService(JobScheduler::class.java)
        val job = scheduler.getPendingJob(CompanionUpdateJob.JOB_ID)
        assertNotNull(job)
        assertEquals(android.app.job.JobInfo.NETWORK_TYPE_ANY, job!!.networkType)
        assertEquals(ComponentName(context, CompanionUpdateJob::class.java), job.service)
        context.sendBroadcast(Intent(Intent.ACTION_SCREEN_OFF))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, scheduler.allPendingJobs.size)
        // Still noninteractive, so the service must not launch anything from this synthetic broadcast.
        context.sendBroadcast(Intent(Intent.ACTION_SCREEN_ON))
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(scheduler.getPendingJob(CompanionUpdateJob.JOB_ID))
        controller.destroy()
    }

    @Test fun connectNeverLaunchesWhileOffOrAfterUpdateButStillLaunchesAtOrdinaryEnable() {
        for ((interactive, marker, expected) in listOf(Triple(false, false, 0), Triple(true, true, 0), Triple(true, false, 1))) {
            val context = RuntimeEnvironment.getApplication()
            shadowOf(context).grantPermissions("${context.packageName}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION")
            val store = UpdateStore(context)
            store.preferences.edit().clear().putBoolean("suppress_connect", marker).commit()
            FunctionStore(context).setStartup(true)
            shadowOf(context.getSystemService(PowerManager::class.java)).setIsInteractive(interactive)
            val starts = mutableListOf<Intent>()
            val controller = Robolectric.buildService(ApplianceEntryAccessibilityService::class.java).create()
            val service = controller.get()
            val wrapper = object : ContextWrapper(context) {
                override fun startActivity(intent: Intent) { starts += intent }
            }
            ReflectionHelpers.setField(service, "mBase", wrapper)
            service.serviceInfo = AccessibilityServiceInfo()
            ReflectionHelpers.callInstanceMethod<Unit>(service, "onServiceConnected")
            assertEquals(expected, starts.size)
            controller.destroy()
        }
    }

    @Test fun stateSurvivesRestartAndVersionChangeRecordsSuccessWithoutLosingConnectGuard() {
        val context = RuntimeEnvironment.getApplication()
        val store = UpdateStore(context)
        assertTrue(store.automatic)
        store.setResult(UpdateResult.INSTALLER_FAILURE, "Cancelled by user")
        store.recordCheck()
        assertEquals(UpdateResult.CHECKING, store.result)
        assertEquals("", store.installerMessage)
        assertTrue(store.lastCheck > 0)
        store.setAutomatic(false)
        val installer = context.packageManager.packageInstaller
        val session = installer.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL))
        ReflectionHelpers.setField(installer.getSessionInfo(session), "sealed", true)
        val running = BuildConfig.VERSION_CODE.toLong()
        store.beforeCommit(session, manual = true, candidateVersion = running + 1)
        store.preferences.edit().putLong("commit_from", BuildConfig.VERSION_CODE - 1L).commit()
        val restarted = UpdateStore(context)
        restarted.reconcileInstalledVersion()
        assertFalse(restarted.automatic)
        assertEquals(UpdateResult.INSTALLING, restarted.result)
        assertEquals(session, restarted.sessionId)
        assertFalse(restarted.consumeManualReturn())
        store.beforeCommit(session, manual = true, candidateVersion = running)
        restarted.reconcileInstalledVersion()
        assertEquals(UpdateResult.SUCCESS, restarted.result)
        assertEquals(-1, restarted.sessionId)
        assertTrue(restarted.consumeConnectSuppression())
        assertFalse(restarted.consumeConnectSuppression())
        assertTrue(restarted.consumeManualReturn())
        assertFalse(restarted.consumeManualReturn())
    }

    @Test fun pendingCallbackKeepsInstallOutstandingUntilMatchingTerminalCallback() {
        val context = RuntimeEnvironment.getApplication()
        val store = UpdateStore(context)
        store.beforeCommit(7, manual = false)
        val receiver = UpdateInstallReceiver()
        fun callback(session: Int, status: Int) = Intent().apply {
            action = "${context.packageName}.UPDATE_RESULT.$session"
            putExtra(PackageInstaller.EXTRA_SESSION_ID, session)
            putExtra(PackageInstaller.EXTRA_STATUS, status)
            putExtra(Intent.EXTRA_INTENT, Intent("confirm.test"))
        }
        receiver.onReceive(context, callback(8, PackageInstaller.STATUS_SUCCESS))
        assertEquals(UpdateResult.INSTALLING, store.result)
        receiver.onReceive(context, callback(7, PackageInstaller.STATUS_PENDING_USER_ACTION))
        assertEquals(UpdateResult.PENDING_CONFIRMATION, UpdateStore(context).result)
        assertTrue(CompanionUpdater.otherInstallIsLive(context, UpdateTarget.PLAYER))
        receiver.onReceive(context, callback(7, PackageInstaller.STATUS_FAILURE_ABORTED).apply {
            putExtra(PackageInstaller.EXTRA_STATUS_MESSAGE, "Cancelled by user")
        })
        assertEquals(UpdateResult.INSTALLER_FAILURE, store.result)
        assertEquals("Cancelled by user", store.installerMessage)
        assertFalse(CompanionUpdater.otherInstallIsLive(context, UpdateTarget.PLAYER))
        assertNull(UpdateInstallReceiver.takeConfirmation(7))
        assertFalse(store.consumeConnectSuppression())
    }

    @Test fun playerCallbackFinishesOnlyThePlayerInstallWithoutSelfUpdateMarkers() {
        val context = RuntimeEnvironment.getApplication()
        val companion = UpdateStore(context)
        companion.beforeCommit(7, manual = false)
        val player = UpdateStore(context, UpdateTarget.PLAYER)
        val scheduler = context.getSystemService(JobScheduler::class.java)
        val power = shadowOf(context.getSystemService(PowerManager::class.java))
        val receiver = UpdateInstallReceiver()
        val callback = Intent("${context.packageName}.UPDATE_RESULT.8").apply {
            putExtra(PackageInstaller.EXTRA_SESSION_ID, 8)
        }
        fun finishPlayer(manual: Boolean, interactive: Boolean, automatic: Boolean, status: Int) {
            power.setIsInteractive(interactive)
            player.setAutomatic(automatic)
            player.beforeCommit(8, manual)
            receiver.onReceive(context, callback.putExtra(PackageInstaller.EXTRA_STATUS, status))
            assertEquals(UpdatePolicy.installerResult(status), player.result)
            assertEquals(-1, player.sessionId)
            assertEquals(!manual && !interactive && automatic, scheduler.getPendingJob(CompanionUpdateJob.JOB_ID) != null)
            scheduler.cancel(CompanionUpdateJob.JOB_ID)
            receiver.onReceive(context, callback) // Late duplicate must not schedule again.
            assertNull(scheduler.getPendingJob(CompanionUpdateJob.JOB_ID))
        }
        finishPlayer(manual = false, interactive = false, automatic = true, PackageInstaller.STATUS_SUCCESS)
        assertTrue(UpdateStore(context, UpdateTarget.PLAYER).companionFollowUpOwed)
        finishPlayer(manual = false, interactive = false, automatic = true, PackageInstaller.STATUS_FAILURE_ABORTED)
        finishPlayer(manual = false, interactive = true, automatic = true, PackageInstaller.STATUS_SUCCESS)
        assertTrue("An awake result must not clear an already owed turn", player.companionFollowUpOwed)
        companion.consumeCompanionFollowUp() // Start without an obligation before testing whether one is created.
        finishPlayer(manual = false, interactive = true, automatic = true, PackageInstaller.STATUS_SUCCESS)
        val owedWhileAwake = player.companionFollowUpOwed
        companion.consumeCompanionFollowUp()
        finishPlayer(manual = false, interactive = false, automatic = false, PackageInstaller.STATUS_SUCCESS)
        val owedWhileDisabled = player.companionFollowUpOwed
        assertEquals(listOf(false, false), listOf(owedWhileAwake, owedWhileDisabled))
        finishPlayer(manual = true, interactive = false, automatic = true, PackageInstaller.STATUS_SUCCESS)
        assertFalse(player.companionFollowUpOwed)
        assertFalse(player.consumeConnectSuppression())
        assertFalse(player.consumeManualReturn())
        assertEquals(UpdateResult.INSTALLING, companion.result)
        assertEquals(7, companion.sessionId)
    }

    @Test fun missingInstallerSessionBecomesRetryableOnlyAfterItsDeadline() {
        val context = RuntimeEnvironment.getApplication()
        val store = UpdateStore(context)
        val now = SystemClock.elapsedRealtime()
        val deadline = now + UpdatePolicy.INSTALL_RESULT_TIMEOUT_MILLIS
        store.beforeCommit(9876, manual = false)
        store.reconcileInstall(now)
        assertEquals(UpdateResult.INSTALLING, store.result)
        assertEquals(9876, store.sessionId)
        UpdateStore(context).reconcileInstall(deadline)
        assertEquals(UpdateResult.INSTALLER_FAILURE, store.result)
        assertEquals(-1, store.sessionId)
    }

    @Test
    @Config(sdk = [34], shadows = [CompletingInstallerShadow::class])
    @LooperMode(LooperMode.Mode.PAUSED)
    fun inactiveInstallerSessionWaitsForAbandonmentBeforeBecomingRetryable() {
        val context = RuntimeEnvironment.getApplication()
        val store = UpdateStore(context)
        val installer = context.packageManager.packageInstaller
        val shadow = shadowOf(installer) as CompletingInstallerShadow
        val id = installer.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL))
        ReflectionHelpers.setField(installer.getSessionInfo(id), "active", false)
        store.beforeCommit(id, manual = false)
        UpdateStore(context).reconcileInstalledVersion()
        assertEquals(id, store.sessionId)
        val deadline = SystemClock.elapsedRealtime() + UpdatePolicy.INSTALL_RESULT_TIMEOUT_MILLIS
        shadow.beforeAbandon = { throw SecurityException("Session still present") }
        val retry = store.reconcileInstall(deadline)
        assertEquals(id, store.sessionId)
        assertNotNull(installer.getSessionInfo(id))
        assertTrue(retry != null && retry in 1..60_000L)
        // A later abandon may throw after Android has already dropped the session.
        shadow.beforeAbandon = {
            installer.abandonSession(it)
            throw IllegalStateException("Session no longer present")
        }
        assertNull(store.reconcileInstall(deadline + requireNotNull(retry)))
        assertEquals(UpdateResult.INSTALLER_FAILURE, store.result)
        assertEquals(-1, store.sessionId)
        assertNull(installer.getSessionInfo(id))
    }

    @Test
    @Config(sdk = [34], shadows = [CompletingInstallerShadow::class])
    @LooperMode(LooperMode.Mode.PAUSED)
    fun activeInstallWithNoConfirmationBecomesRetryableAfterOneExtension() {
        val context = RuntimeEnvironment.getApplication()
        val store = UpdateStore(context)
        val installer = context.packageManager.packageInstaller
        val shadow = shadowOf(installer) as CompletingInstallerShadow
        val live = installer.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL))
        ReflectionHelpers.setField(installer.getSessionInfo(live), "sealed", true)
        ReflectionHelpers.setField(installer.getSessionInfo(live), "isCommitted", true)
        ReflectionHelpers.setField(installer.getSessionInfo(live), "active", true)
        store.beforeCommit(live, manual = false)
        val deadline = SystemClock.elapsedRealtime() + UpdatePolicy.INSTALL_RESULT_TIMEOUT_MILLIS
        assertEquals(UpdatePolicy.INSTALL_RESULT_EXTENSION_MILLIS, store.reconcileInstall(deadline))
        val extendedDeadline = deadline + UpdatePolicy.INSTALL_RESULT_EXTENSION_MILLIS
        shadow.beforeQuery = { throw IllegalStateException("Installer unavailable") }
        val queryRetry = store.reconcileInstall(extendedDeadline)
        assertTrue(queryRetry != null && queryRetry in 1..60_000L)
        assertNull(store.reconcileInstall(extendedDeadline + requireNotNull(queryRetry)))
        assertEquals(UpdateResult.INSTALLER_FAILURE, store.result)
        assertEquals(-1, store.sessionId)
        assertNull(installer.getSessionInfo(live))
    }

    @Test
    @Config(sdk = [34], shadows = [CompletingInstallerShadow::class])
    @LooperMode(LooperMode.Mode.PAUSED)
    fun expiredCompanionConfirmationKeepsTheManualUpdateOfferAcrossAnAbortCallback() {
        val context = RuntimeEnvironment.getApplication()
        val store = UpdateStore(context)
        val installer = context.packageManager.packageInstaller
        val session = installer.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL))
        val candidateHash = "ab".repeat(32)
        store.beforeCommit(session, manual = false, candidateHash = candidateHash)
        store.setLatest("candidate")
        val receiver = UpdateInstallReceiver()
        val callback = Intent("${context.packageName}.UPDATE_RESULT.$session").apply {
            putExtra(PackageInstaller.EXTRA_SESSION_ID, session)
        }
        receiver.onReceive(context, Intent(callback).apply {
            putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_PENDING_USER_ACTION)
            putExtra(Intent.EXTRA_INTENT, Intent("confirm.test"))
        })
        (shadowOf(installer) as CompletingInstallerShadow).beforeAbandon = {
            receiver.onReceive(context, callback.putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE_ABORTED))
        }
        val deadline = SystemClock.elapsedRealtime() + UpdatePolicy.INSTALL_RESULT_TIMEOUT_MILLIS
        val extension = store.reconcileInstall(deadline) ?: 0L
        assertNull(store.reconcileInstall(deadline + extension))
        assertNull(installer.getSessionInfo(session))
        assertNull(UpdateInstallReceiver.takeConfirmation(session))
        assertEquals(-1, store.sessionId)
        assertEquals(UpdateResult.MANUAL_UPDATE_AVAILABLE, store.result)
        assertTrue(UpdateStore(context).wasRejectedForAutomaticInstall(candidateHash))
        assertEquals(UpdateRowMode.AVAILABLE, UpdateScreenState(result = store.result, latestVersion = store.latestVersion).mode)
    }

    @Test
    @Config(sdk = [34], shadows = [CompletingInstallerShadow::class])
    @LooperMode(LooperMode.Mode.PAUSED)
    fun expiredUnresolvedInstallerStopsStandbyJobsButCanBeRechecked() {
        val context = RuntimeEnvironment.getApplication()
        val pm = context.packageManager
        val installer = pm.packageInstaller
        val shadow = shadowOf(installer) as CompletingInstallerShadow
        val scheduler = context.getSystemService(JobScheduler::class.java)
        shadowOf(pm).setCanRequestPackageInstalls(false)
        shadowOf(context.getSystemService(PowerManager::class.java)).setIsInteractive(false)
        val store = UpdateStore(context)
        for (queryFails in listOf(true, false)) {
            val id = installer.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL))
            ReflectionHelpers.setField(installer.getSessionInfo(id), "active", false)
            store.beforeCommit(id, manual = false)
            shadowOf(Looper.getMainLooper()).idleFor(UpdatePolicy.INSTALL_RESULT_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
            fun unavailable(session: Int) {
                if (queryFails) shadow.beforeQuery = ::unavailable else shadow.beforeAbandon = ::unavailable
                assertEquals(id, session)
                throw IllegalStateException("Installer unavailable")
            }
            if (queryFails) shadow.beforeQuery = ::unavailable else shadow.beforeAbandon = ::unavailable
            val finished = CountDownLatch(1)
            CompanionUpdater.check(context) { finished.countDown() }
            assertTrue(finished.await(5, TimeUnit.SECONDS))
            assertEquals(id, store.sessionId)
            assertNull(scheduler.getPendingJob(CompanionUpdateJob.JOB_ID))
            assertEquals(UpdatePolicy.INSTALL_RESULT_RECHECK_MILLIS, store.reconcileInstall())
            shadow.beforeQuery = null
            shadow.beforeAbandon = null
            store.reconcileInstalledVersion()
            assertEquals(-1, store.sessionId)
        }
    }

    @Test
    @Config(sdk = [34], shadows = [CompletingInstallerShadow::class])
    @LooperMode(LooperMode.Mode.PAUSED)
    fun playerResultUsesTheCurrentSessionAndInstalledVersionAcrossInstallerRaces() {
        val context = RuntimeEnvironment.getApplication()
        val installer = context.packageManager.packageInstaller
        val shadow = shadowOf(installer) as CompletingInstallerShadow
        val deadline = SystemClock.elapsedRealtime() + UpdatePolicy.INSTALL_RESULT_TIMEOUT_MILLIS
        val player = UpdateStore(context, UpdateTarget.PLAYER)
        fun installPlayer(version: Long) = shadowOf(context.packageManager).installPackage(PackageInfo().apply {
            packageName = BuildConfig.PLAYER_PACKAGE
            setLongVersionCode(version)
        })
        installPlayer(41)
        val replacement = installer.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL))
        ReflectionHelpers.setField(installer.getSessionInfo(replacement), "sealed", true)
        player.beforeCommit(replacement, manual = false, candidateVersion = 42)
        player.reconcileInstalledVersion()
        assertEquals(UpdateResult.INSTALLING, player.result)
        installer.abandonSession(replacement)
        player.reconcileInstalledVersion()
        assertEquals(replacement, player.sessionId)
        assertTrue(CompanionUpdater.otherInstallIsLive(context, UpdateTarget.COMPANION))
        installPlayer(42)
        val receiver = UpdateInstallReceiver()
        receiver.onReceive(context, Intent("${context.packageName}.UPDATE_RESULT.$replacement").apply {
            putExtra(PackageInstaller.EXTRA_SESSION_ID, replacement)
            putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_SUCCESS)
        })
        assertEquals(UpdateResult.SUCCESS, player.result)
        assertFalse(CompanionUpdater.otherInstallIsLive(context, UpdateTarget.COMPANION))

        val completing = installer.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL))
        ReflectionHelpers.setField(installer.getSessionInfo(completing), "sealed", true)
        player.beforeCommit(completing, manual = false, candidateVersion = 43)
        shadow.beforeQuery = { id ->
            assertEquals(completing, id)
            installer.abandonSession(id)
            installPlayer(43)
        }
        player.reconcileInstall(deadline)
        assertEquals(UpdateResult.SUCCESS, player.result)
        assertEquals(-1, player.sessionId)

        val abandoned = installer.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL))
        ReflectionHelpers.setField(installer.getSessionInfo(abandoned), "active", false)
        player.beforeCommit(abandoned, manual = false, candidateVersion = 44)
        shadow.beforeAbandon = { id ->
            installer.abandonSession(id)
            installPlayer(44)
            throw IllegalStateException("Session completed during abandonment")
        }
        player.reconcileInstall(deadline)
        assertEquals(UpdateResult.SUCCESS, player.result)
        assertEquals(-1, player.sessionId)

        player.beforeCommit(124, manual = false, candidateVersion = 43)
        UpdateInstallReceiver().onReceive(context, Intent("${context.packageName}.UPDATE_RESULT.123").apply {
            putExtra(PackageInstaller.EXTRA_SESSION_ID, 123)
            putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE_ABORTED)
        })
        assertEquals(UpdateResult.INSTALLING, player.result)
        assertEquals(124, player.sessionId)
    }

    @Test fun automaticConfirmationBecomesManualBeforeSuccessAndHomeRecreation() {
        val context = RuntimeEnvironment.getApplication()
        val store = UpdateStore(context)
        store.beforeCommit(7, manual = false)
        store.setResult(UpdateResult.PENDING_CONFIRMATION)
        assertTrue(store.markManualConfirmation())
        // Both the success callback and the version-change reconciliation use finishInstall.
        UpdateStore(context).finishInstall(7, UpdateResult.SUCCESS)
        val controller = Robolectric.buildActivity(CompanionActivity::class.java)
        val activity = controller.get()
        val starts = mutableListOf<Intent>()
        ReflectionHelpers.setField(activity, "mBase", object : ContextWrapper(context) {
            override fun startActivity(intent: Intent) { starts += intent }
        })
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        ReflectionHelpers.callInstanceMethod<Unit>(activity, "routeHome",
            ReflectionHelpers.ClassParameter.from(Intent::class.java, home),
            ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false))
        assertTrue(starts.isEmpty())
        assertFalse(UpdateStore(context).consumeManualReturn()) // routeHome consumed it, without launching.
        controller.destroy()
    }

    @Test fun playerConfirmationDoesNotOpenForAnInstalledCandidateOrDuringACompanionInstall() {
        val context = RuntimeEnvironment.getApplication()
        val player = UpdateStore(context, UpdateTarget.PLAYER)
        val companion = UpdateStore(context)
        val installer = context.packageManager.packageInstaller
        fun sealedSession(packageName: String): Int = installer.createSession(
            PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(packageName)
            },
        ).also { ReflectionHelpers.setField(installer.getSessionInfo(it), "sealed", true) }
        shadowOf(context.packageManager).installPackage(PackageInfo().apply {
            packageName = BuildConfig.PLAYER_PACKAGE
            setLongVersionCode(42)
        })
        val activity = Robolectric.buildActivity(CompanionActivity::class.java).get()
        val activityShadow = shadowOf(activity)
        ReflectionHelpers.setField(activity, "foreground", true)
        ReflectionHelpers.callInstanceMethod<Unit>(activity, "refreshPlayer")

        fun pendingConfirmation(candidate: Long): Int {
            val id = sealedSession(BuildConfig.PLAYER_PACKAGE)
            player.beforeCommit(id, manual = true, candidateVersion = candidate)
            UpdateInstallReceiver().onReceive(context, Intent("${context.packageName}.UPDATE_RESULT.$id").apply {
                putExtra(PackageInstaller.EXTRA_SESSION_ID, id)
                putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_PENDING_USER_ACTION)
                putExtra(Intent.EXTRA_INTENT, Intent("confirm.test").putExtra(PackageInstaller.EXTRA_SESSION_ID, id))
            })
            return id
        }
        fun openConfirmation() = ReflectionHelpers.callInstanceMethod<Boolean>(activity, "openUpdateConfirmation",
            ReflectionHelpers.ClassParameter.from(UpdateTarget::class.java, UpdateTarget.PLAYER))

        val alreadyInstalled = pendingConfirmation(42)
        assertFalse(openConfirmation())
        assertEquals(alreadyInstalled, player.sessionId)
        assertNull(activityShadow.nextStartedActivity)
        player.reconcileInstall(SystemClock.elapsedRealtime() + UpdatePolicy.INSTALL_RESULT_TIMEOUT_MILLIS)
        assertEquals(UpdateResult.SUCCESS, player.result)

        val selfUpdate = sealedSession(context.packageName)
        companion.beforeCommit(selfUpdate, manual = false)
        val pending = pendingConfirmation(43)
        assertFalse(openConfirmation())
        assertNull(activityShadow.nextStartedActivity)
        assertEquals(selfUpdate, companion.sessionId)
        assertEquals(pending, player.sessionId)

        companion.finishInstall(selfUpdate, UpdateResult.SUCCESS)
        assertTrue(openConfirmation())
        assertEquals(pending, activityShadow.nextStartedActivity.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1))
        assertFalse(openConfirmation())
        assertEquals(pending, player.sessionId)
    }

    @Test fun lostConfirmationReconcilesOnRebootButNotOnWallClockChanges() {
        val context = RuntimeEnvironment.getApplication()
        val store = UpdateStore(context)
        val resolver = context.contentResolver
        Settings.Global.putInt(resolver, Settings.Global.BOOT_COUNT, 1)
        val installer = context.packageManager.packageInstaller
        val session = installer.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL))
        ReflectionHelpers.setField(installer.getSessionInfo(session), "active", false)
        val candidateHash = "ab".repeat(32)
        store.beforeCommit(session, manual = false, candidateHash = candidateHash)
        store.setLatest("candidate")
        store.setResult(UpdateResult.PENDING_CONFIRMATION)
        // Keep elapsed time fixed while the wall clock changes.
        val now = SystemClock.elapsedRealtime()
        val originalWallTime = System.currentTimeMillis()
        assertTrue(SystemClock.setCurrentTimeMillis(originalWallTime + 2 * UpdatePolicy.INSTALL_RESULT_TIMEOUT_MILLIS))
        try {
            val recreated = UpdateStore(context)
            recreated.reconcileInstall(now)
            assertEquals(session, recreated.sessionId)
            assertEquals(UpdateResult.PENDING_CONFIRMATION, recreated.result)
            Settings.Global.putInt(resolver, Settings.Global.BOOT_COUNT, 2)
            recreated.reconcileInstall(now)
            assertTrue(recreated.wasRejectedForAutomaticInstall(candidateHash))
            assertFalse(recreated.wasRejectedForAutomaticInstall("cd".repeat(32)))
            assertEquals(UpdateResult.MANUAL_UPDATE_AVAILABLE, recreated.result)
            assertEquals(-1, recreated.sessionId)
            assertNull(installer.getSessionInfo(session))
        } finally {
            SystemClock.setCurrentTimeMillis(originalWallTime)
        }
    }

    @Test fun manualRetryRestartsAnInstallWhoseConfirmationWasLost() {
        val context = RuntimeEnvironment.getApplication()
        val pm = context.packageManager
        shadowOf(pm).setCanRequestPackageInstalls(false)
        val installer = pm.packageInstaller
        val store = UpdateStore(context)
        val session = installer.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL))
        store.beforeCommit(session, manual = true, candidateVersion = BuildConfig.VERSION_CODE + 1L)
        store.setResult(UpdateResult.PENDING_CONFIRMATION)
        val finished = CountDownLatch(1)
        CompanionUpdater.manualForeground = true
        try {
            CompanionUpdater.check(context, manualTarget = UpdateTarget.COMPANION) { finished.countDown() }
            assertTrue(finished.await(5, TimeUnit.SECONDS))
            assertNull(installer.getSessionInfo(session))
            assertEquals(-1, store.sessionId)
            assertEquals(UpdateResult.INSTALL_PERMISSION, store.result)
        } finally {
            CompanionUpdater.manualForeground = false
        }
    }

    @Implements(PackageInstaller::class)
    class CompletingInstallerShadow : ShadowPackageInstaller() {
        var beforeQuery: ((Int) -> Unit)? = null
        var beforeAbandon: ((Int) -> Unit)? = null

        @Implementation
        override fun getSessionInfo(sessionId: Int): PackageInstaller.SessionInfo? {
            beforeQuery?.also { beforeQuery = null }?.invoke(sessionId)
            return super.getSessionInfo(sessionId)
        }

        @Implementation
        override fun abandonSession(sessionId: Int) {
            beforeAbandon?.also { beforeAbandon = null }?.invoke(sessionId)
            super.abandonSession(sessionId)
        }
    }

    @Test fun missingOrOldSessionDoesNotSuppressOrdinaryConnect() {
        val context = RuntimeEnvironment.getApplication()
        val installer = context.packageManager.packageInstaller
        val id = installer.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL))
        val store = UpdateStore(context)
        store.beforeCommit(id, manual = false)
        assertTrue(store.consumeConnectSuppression())
        assertFalse(store.consumeConnectSuppression())
        store.beforeCommit(id, manual = false)
        store.preferences.edit().putLong("commit_at", System.currentTimeMillis() - UpdatePolicy.CONNECT_GUARD_MILLIS).commit()
        assertFalse(store.consumeConnectSuppression())
        store.beforeCommit(id, manual = false)
        installer.abandonSession(id)
        assertFalse(store.consumeConnectSuppression())
    }
}
