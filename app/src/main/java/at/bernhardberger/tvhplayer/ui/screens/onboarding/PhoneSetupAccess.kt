package at.bernhardberger.tvhplayer.ui.screens.onboarding

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import at.bernhardberger.tvheadend.sdk.android.DiscoveredTvheadendServer
import at.bernhardberger.tvheadend.sdk.core.DEFAULT_HTSP_PORT
import at.bernhardberger.tvhplayer.presentation.R
import java.io.IOException
import java.net.Inet4Address
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext

@Composable
internal fun PhoneSetupAccess(state: ConnectionSetupState) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(state, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) state.closePhoneNetwork()
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            state.disposePhoneSetup()
        }
    }
    LaunchedEffect(state, context, lifecycle) {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val page = withContext(Dispatchers.IO) { PhoneSetupPage.load(context) }
        if (connectivity == null || page == null) {
            state.setPhoneNetworkUnavailable()
            return@LaunchedEffect
        }
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            state.setPhoneNetworkPending()
            connectivity.phoneNetworks().collectLatest { route ->
                state.closePhoneNetwork()
                if (route == null) {
                    state.setPhoneNetworkUnavailable()
                    return@collectLatest
                }
                var prefill: PhoneSetupPrefill? = null
                state.runPhoneSetup(
                    start = { found ->
                        prefill = state.phonePrefill
                        val html = page.render(state.mode, prefill, found)
                        startPhoneSetup(route.address, state.mode, html, page.scripts)
                    },
                    update = { server, found -> server.updatePage(page.render(state.mode, prefill, found)) },
                )
            }
        }
    }
}

private suspend fun startPhoneSetup(
    address: Inet4Address, mode: SetupMode, html: ByteArray, scripts: Map<String, ByteArray>,
): PhoneSetupServer? {
    var started: PhoneSetupServer? = null
    try {
        return withContext(Dispatchers.IO) {
            PhoneSetupServer.start(address, mode, html, scripts).also { started = it }
        }
    } catch (cancelled: CancellationException) {
        // withContext can discard the result on cancellation after the bind.
        started?.close()
        throw cancelled
    }
}

private data class PhoneNetwork(val network: Network, val address: Inet4Address)

private fun ConnectivityManager.phoneNetworks() = callbackFlow {
    var current: Network? = null
    // The callback and the initial no-default check run on Main, in order.
    val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            if (current != null && current != network) trySend(null)
            current = network
        }

        override fun onLost(network: Network) {
            if (current != network) return
            current = null
            trySend(null)
        }

        override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
            if (current != network) return
            val address = choosePhoneSetupAddress(linkProperties.linkAddresses.map { it.address })
            trySend(address?.let { PhoneNetwork(network, it) })
        }
    }
    try {
        registerDefaultNetworkCallback(callback, Handler(Looper.getMainLooper()))
    } catch (_: SecurityException) {
        trySend(null)
        close()
        return@callbackFlow
    }
    if (activeNetwork == null) trySend(null)
    awaitClose { unregisterNetworkCallback(callback) }
}.distinctUntilChanged()

internal class PhoneSetupPage(
    private val context: Context,
    private val template: String,
    val scripts: Map<String, ByteArray>,
) {
    fun render(mode: SetupMode, prefill: PhoneSetupPrefill?, found: List<DiscoveredTvheadendServer>): ByteArray {
        val configuration = context.resources.configuration
        val saved = prefill.takeIf { mode == SetupMode.EDIT }
        val options = if (mode == SetupMode.PASSWORD) "" else found.take(8).mapIndexed { index, server ->
            """<option value="${index + 1}" data-host="${escape(server.host.take(255))}" """ +
                """data-port="${server.port}">${escape(server.name.take(160))}</option>"""
        }.joinToString("")
        val fields = mapOf(
            "locale_tag" to configuration.locales[0].toLanguageTag(),
            "direction" to if (configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL) "rtl" else "ltr",
            "mode" to mode.name,
            "host" to saved?.host.orEmpty().take(255),
            "port" to (saved?.port ?: DEFAULT_HTSP_PORT).toString(),
            "prefill_username" to saved?.username.orEmpty().take(256),
        )
        return placeholders.replace(template) { match ->
            val name = match.groupValues[1]
            if (name == "discovered_options") options
            else escape(fields[name] ?: strings[name]?.let(context::getString).orEmpty())
        }.encodeToByteArray()
    }

    companion object {
        private val placeholders = Regex("\\{\\{([a-z_]+)}}")
        private val strings = mapOf(
            "phone_setup_page_title" to R.string.phone_setup_page_title,
            "phone_setup_page_details" to R.string.phone_setup_page_details,
            "phone_setup_page_opening" to R.string.phone_setup_page_opening,
            "phone_setup_page_waiting" to R.string.phone_setup_page_waiting,
            "phone_setup_page_discovered" to R.string.phone_setup_page_discovered,
            "phone_setup_page_pick_server" to R.string.phone_setup_page_pick_server,
            "phone_setup_page_port" to R.string.phone_setup_page_port,
            "phone_setup_page_keep_password" to R.string.phone_setup_page_keep_password,
            "phone_setup_page_testing" to R.string.phone_setup_page_testing,
            "phone_setup_page_confirm" to R.string.phone_setup_page_confirm,
            "phone_setup_page_connected" to R.string.phone_setup_page_connected,
            "phone_setup_page_already_saved" to R.string.phone_setup_page_already_saved,
            "phone_setup_page_ended" to R.string.phone_setup_page_ended,
            "phone_setup_page_lost" to R.string.phone_setup_page_lost,
            "phone_setup_page_invalid" to R.string.phone_setup_page_invalid,
            "phone_setup_page_already_sent" to R.string.phone_setup_page_already_sent,
            "phone_setup_page_unreachable" to R.string.phone_setup_page_unreachable,
            "phone_setup_page_network" to R.string.phone_setup_page_network,
            "phone_setup_page_timeout" to R.string.phone_setup_page_timeout,
            "phone_setup_page_not_tvheadend" to R.string.phone_setup_page_not_tvheadend,
            "phone_setup_page_version" to R.string.phone_setup_page_version,
            "phone_setup_page_sign_in_rejected" to R.string.phone_setup_page_sign_in_rejected,
            "phone_setup_page_no_permission" to R.string.phone_setup_page_no_permission,
            "phone_setup_page_failed" to R.string.phone_setup_page_failed,
            "onboarding_server_address" to R.string.onboarding_server_address,
            "onboarding_connect" to R.string.onboarding_connect,
            "server_name_field" to R.string.server_name_field,
            "username" to R.string.username,
            "password" to R.string.password,
        )
        private val paths = listOf("page.css", "page.js", "noble/aes.js", "noble/_polyval.js", "noble/utils.js")

        fun load(context: Context): PhoneSetupPage? = try {
            val template = context.assets.open("phone-setup/page.html").bufferedReader().use { it.readText() }
            val scripts = paths.associateWith { path ->
                context.assets.open("phone-setup/$path").use { it.readBytes() }
            }
            PhoneSetupPage(context, template, scripts)
        } catch (_: IOException) {
            null
        }

        private fun escape(value: String): String = TextUtils.htmlEncode(value)
    }
}
