package at.bernhardberger.tvhplayer.appliance

import android.app.AppOpsManager
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PatternMatcher
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.tv.material3.MaterialTheme
import at.bernhardberger.tvhplayer.accessibility.ApplianceEntryAccessibilityService
import at.bernhardberger.tvhplayer.appliance.update.CompanionUpdater
import at.bernhardberger.tvhplayer.appliance.update.UpdateInstallReceiver
import at.bernhardberger.tvhplayer.appliance.update.UpdatePolicy
import at.bernhardberger.tvhplayer.appliance.update.UpdateResult
import at.bernhardberger.tvhplayer.appliance.update.UpdateScreenState
import at.bernhardberger.tvhplayer.appliance.update.UpdateStore
import at.bernhardberger.tvhplayer.appliance.update.UpdateTarget
import at.bernhardberger.tvhplayer.appliance.update.isPlayerPlayManaged
import at.bernhardberger.tvhplayer.ui.TVHeadendPlayerTheme
import kotlinx.coroutines.launch

class CompanionActivity : ComponentActivity() {
    private var playerVersion by mutableStateOf<String?>(null)
    private var systemHome by mutableStateOf<ComponentName?>(null)
    private var accessibilityStatus by mutableStateOf(CompanionServiceStatus.OFF)
    private var functions by mutableStateOf(CompanionFunctions())
    private var installAllowed by mutableStateOf(false)
    private var defaultHome by mutableStateOf(false)
    private val updates by lazy { UpdateStore(this) }
    private val playerUpdates by lazy { UpdateStore(this, UpdateTarget.PLAYER) }
    private var updateState by mutableStateOf(UpdateScreenState())
    private var playerUpdateState by mutableStateOf(UpdateScreenState())
    private var includePreReleases by mutableStateOf(false)
    private var playerPlayManaged = false
    private var manualUpdateRequested: UpdateTarget? = null
    private var foreground = false
    private val updateHandler = Handler(Looper.getMainLooper())
    private val reconcileUpdateResults = Runnable(::refreshUpdates)
    private val playerPackageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_PACKAGE_REMOVED && intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return
            refreshPlayer()
            refreshUpdates()
        }
    }
    private val updateListener = SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
        updateHandler.post {
            if (prefs == playerUpdates.preferences && key == "result") refreshPlayer()
            refreshUpdates()
        }
    }
    private val homeBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = Unit
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        onBackPressedDispatcher.addCallback(this, homeBack)
        updates.reconcileInstalledVersion()
        playerUpdates.reconcileInstalledVersion()
        updates.preferences.registerOnSharedPreferenceChangeListener(updateListener)
        playerUpdates.preferences.registerOnSharedPreferenceChangeListener(updateListener)
        refreshStatus()
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                CompanionServiceState.connected.collect { connected ->
                    accessibilityStatus = serviceStatus(connected)
                }
            }
        }
        setContent {
            TVHeadendPlayerTheme {
                val capture by CompanionServiceState.captureState.collectAsState()
                // The service stores a captured button; the rows read it from the store again.
                LaunchedEffect(capture) {
                    if (capture is CaptureState.Captured) functions = FunctionStore(this@CompanionActivity).functions
                }
                CompanionContent(
                    state = CompanionScreenState(
                        playerVersion = playerVersion,
                        accessibilityStatus = accessibilityStatus,
                        installAllowed = installAllowed,
                        defaultHome = defaultHome,
                        hasSystemHome = systemHome != null,
                        update = updateState,
                        functions = functions,
                        playerUpdate = playerUpdateState,
                        includePreReleases = includePreReleases,
                    ),
                    capture = capture,
                    onRow = ::onRow,
                    onStartCapture = CompanionServiceState::startCapture,
                    onCancelCapture = CompanionServiceState::cancelCapture,
                    onDismissCapture = CompanionServiceState::dismissCapture,
                    onAssign = ::assign,
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background),
                )
            }
        }
        routeHome(intent, savedInstanceState != null)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        routeHome(intent, hasSavedState = false)
    }

    override fun onResume() {
        super.onResume()
        foreground = true
        CompanionUpdater.manualForeground = true
        // These are protected system broadcasts, scoped to the exact player package.
        registerReceiver(playerPackageReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
            addDataSchemeSpecificPart(BuildConfig.PLAYER_PACKAGE, PatternMatcher.PATTERN_LITERAL)
        })
        updates.reconcileInstalledVersion()
        playerUpdates.reconcileInstalledVersion()
        refreshStatus()
    }

    override fun onPause() {
        foreground = false
        manualUpdateRequested = null
        CompanionUpdater.manualForeground = false
        unregisterReceiver(playerPackageReceiver)
        super.onPause()
    }

    override fun onDestroy() {
        updates.preferences.unregisterOnSharedPreferenceChangeListener(updateListener)
        playerUpdates.preferences.unregisterOnSharedPreferenceChangeListener(updateListener)
        updateHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    override fun onStop() {
        CompanionServiceState.cancelCapture()
        super.onStop()
    }

    private fun refreshUpdates() {
        val nextReconciliation = listOfNotNull(updates.reconcileInstall(), playerUpdates.reconcileInstall()).minOrNull()
        updateHandler.removeCallbacks(reconcileUpdateResults)
        nextReconciliation?.let { updateHandler.postDelayed(reconcileUpdateResults, it) }
        fun snapshot(store: UpdateStore, other: UpdateStore): UpdateScreenState {
            val result = store.result
            val hidden = result == UpdateResult.PLAY_MANAGED || (!store.latestMatchesTrack && result.offersInstall)
            val blocked = store.sessionId == -1 && other.sessionId != -1
            return if (hidden) UpdateScreenState(automatic = store.automatic, blockedByOtherInstall = blocked)
            else UpdateScreenState(store.automatic, store.latestVersion, store.lastCheck, result, store.installerMessage, blocked)
        }
        updateState = snapshot(updates, playerUpdates)
        playerUpdateState = when {
            playerVersion == null -> UpdateScreenState()
            playerPlayManaged -> UpdateScreenState(result = UpdateResult.PLAY_MANAGED)
            else -> snapshot(playerUpdates, updates)
        }
        includePreReleases = updates.includePreReleases
        if (foreground) manualUpdateRequested?.let(::openUpdateConfirmation)
    }

    @Suppress("DEPRECATION") // Integer flags also support API 28.
    private fun openUpdateConfirmation(target: UpdateTarget): Boolean = synchronized(CompanionUpdater) {
        val store = if (target == UpdateTarget.COMPANION) updates else playerUpdates
        if (!foreground) return false
        store.reconcileInstall()
        if (store.result != UpdateResult.PENDING_CONFIRMATION || !store.latestMatchesTrack) return false
        val session = store.sessionId
        if (session == -1) return false
        if (target == UpdateTarget.PLAYER) {
            val installed = try { packageManager.getPackageInfo(BuildConfig.PLAYER_PACKAGE, 0) }
                catch (_: PackageManager.NameNotFoundException) { null }
            if (installed == null || store.candidateVersion < 0 ||
                UpdatePolicy.reachedCandidate(store.candidateVersion, installed.longVersionCode)) return false
            if (!canUpdatePlayer()) return false
        }
        if (CompanionUpdater.otherInstallIsLive(this, target)) return false
        val confirmation = UpdateInstallReceiver.takeConfirmation(session) ?: return false
        manualUpdateRequested = null
        if (store.markManualConfirmation()) openScreen(confirmation)
        true
    }

    private fun updateNow(target: UpdateTarget) {
        if (!foreground || (target == UpdateTarget.PLAYER && !canUpdatePlayer())) return
        manualUpdateRequested = target
        if (openUpdateConfirmation(target)) return
        CompanionUpdater.check(this, manualTarget = target)
    }

    private fun canUpdatePlayer(): Boolean = try {
        playerVersion != null && !packageManager.isPlayerPlayManaged()
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    private fun routeHome(intent: Intent, hasSavedState: Boolean) {
        if (updates.consumeManualReturn()) return
        if (!getSystemService(PowerManager::class.java).isInteractive) return
        if (shouldOpenPlayerForHome(intent.action == Intent.ACTION_MAIN,
                intent.hasCategory(Intent.CATEGORY_HOME), hasSavedState)) openPlayer()
    }

    private fun openPlayer() {
        val launch = packageManager.getLeanbackLaunchIntentForPackage(BuildConfig.PLAYER_PACKAGE)
            ?: packageManager.getLaunchIntentForPackage(BuildConfig.PLAYER_PACKAGE)
            ?: return
        openScreen(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED))
    }

    private fun openScreen(intent: Intent): Boolean = try {
        startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        refreshStatus()
        false
    } catch (_: SecurityException) {
        refreshStatus()
        false
    }

    /** Opens the first intent the system accepts; Settings screens differ between TV builds. */
    private fun openFirst(vararg intents: Intent) {
        intents.any { openScreen(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    private fun assign(function: CompanionFunction, binding: ButtonBinding): FunctionChange {
        val change = FunctionStore(this).assign(function, binding)
        functions = change.functions
        return change
    }

    private fun onRow(row: CompanionRow) {
        val wasRestricted = accessibilityStatus == CompanionServiceStatus.RESTRICTED
        refreshStatus()
        when (row) {
            CompanionRow.PLAYER ->
                if (playerVersion != null) openPlayer()
                else openFirst(
                    Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=${BuildConfig.PLAYER_PACKAGE}")),
                    Intent(Intent.ACTION_VIEW,
                        Uri.parse("https://play.google.com/store/apps/details?id=${BuildConfig.PLAYER_PACKAGE}")),
                )
            // A lifted restriction first brings back the disclosure, which is read before turning the service on.
            CompanionRow.ACCESSIBILITY -> if (!wasRestricted || accessibilityStatus == CompanionServiceStatus.RESTRICTED) openFirst(
                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS), Intent(Settings.ACTION_SETTINGS))
            CompanionRow.STARTUP -> FunctionStore(this).setStartup(!functions.startup).also { refreshStatus() }
            CompanionRow.LIVE_TV, CompanionRow.GUIDE, CompanionRow.RECORDINGS -> Unit // Opened as pages by the screen.
            CompanionRow.HOME -> openFirst(Intent(Settings.ACTION_HOME_SETTINGS), Intent(Settings.ACTION_SETTINGS))
            CompanionRow.SYSTEM_HOME -> systemHome?.let { component ->
                openScreen(homeIntent().setComponent(component).addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED))
            }
            CompanionRow.UNKNOWN_APPS -> openFirst(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")),
                Intent(Settings.ACTION_SETTINGS),
            )
            CompanionRow.AUTOMATIC -> updates.setAutomatic(!updates.automatic)
            CompanionRow.PRE_RELEASES -> updates.setIncludePreReleases(!updates.includePreReleases)
            CompanionRow.PLAYER_UPDATE -> updateNow(UpdateTarget.PLAYER)
            CompanionRow.UPDATE -> updateNow(UpdateTarget.COMPANION)
        }
    }

    private fun serviceStatus(connected: Boolean): CompanionServiceStatus {
        val enabled = isAccessibilityServiceEnabled()
        return companionServiceStatus(enabled, connected, restricted = !enabled && restrictedSettings())
    }

    /**
     * Whether Android's restricted settings keep this app from turning on its accessibility service.
     * The installer sets them for an app installed from a downloaded file; only ADB or a reinstall
     * through another installer lifts them.
     */
    private fun restrictedSettings(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        return try {
            getSystemService(AppOpsManager::class.java).unsafeCheckOpNoThrow(
                RESTRICTED_SETTINGS_OP, applicationInfo.uid, packageName) == AppOpsManager.MODE_ERRORED
        } catch (_: IllegalArgumentException) {
            false // This Android does not know the restriction.
        } catch (_: SecurityException) {
            // Android 16 can deny the lookup itself. Only MODE_ERRORED confirms a restriction.
            false
        }
    }

    private fun isAccessibilityServiceEnabled(): Boolean {
        val component = ComponentName(this, ApplianceEntryAccessibilityService::class.java)
        return Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            .orEmpty().split(':').any { ComponentName.unflattenFromString(it) == component }
    }

    @Suppress("DEPRECATION") // Integer flags also support the minimum API 28.
    private fun refreshPlayer() {
        try {
            val info = packageManager.getPackageInfo(BuildConfig.PLAYER_PACKAGE, 0)
            playerPlayManaged = packageManager.isPlayerPlayManaged()
            playerVersion = info.versionName.orEmpty().ifEmpty { info.longVersionCode.toString() }
        } catch (_: PackageManager.NameNotFoundException) {
            playerVersion = null
            playerPlayManaged = false
        }
    }

    @Suppress("DEPRECATION") // Integer flags also support the minimum API 28.
    private fun refreshStatus() {
        refreshPlayer()
        refreshUpdates()
        val home = homeIntent()
        systemHome = packageManager.queryIntentActivities(home, PackageManager.MATCH_DEFAULT_ONLY)
            .map { it.activityInfo }
            .filter { it.packageName != packageName && it.exported && it.enabled }
            .filter { it.applicationInfo.flags and
                (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0 }
            .sortedWith(compareByDescending<android.content.pm.ActivityInfo> {
                it.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0
            }.thenBy { it.packageName }.thenBy { it.name })
            .firstOrNull()?.let { ComponentName(it.packageName, it.name) }
        accessibilityStatus = serviceStatus(CompanionServiceState.connected.value)
        functions = FunctionStore(this).functions
        installAllowed = packageManager.canRequestPackageInstalls()
        defaultHome = packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo?.packageName == packageName
        homeBack.isEnabled = shouldConsumeBack(defaultHome)
    }

    private fun homeIntent() = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
}

/** AppOpsManager.OPSTR_ACCESS_RESTRICTED_SETTINGS, which the SDK does not publish. */
private const val RESTRICTED_SETTINGS_OP = "android:access_restricted_settings"
