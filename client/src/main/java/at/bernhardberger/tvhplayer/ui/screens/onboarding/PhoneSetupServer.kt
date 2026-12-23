package at.bernhardberger.tvhplayer.ui.screens.onboarding

import java.io.Closeable
import java.io.IOException
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow

private const val SOCKET_DEADLINE_MILLIS = 3000L
private const val SOCKET_FIRST_BYTE_MILLIS = 1000
private const val SOCKET_BACKLOG = 4
private const val PAGE_LIMIT = 32 * 1024
private const val ASSET_LIMIT = 128 * 1024
private const val TERMINAL_GRACE_SECONDS = 5L

/** One listening socket for one visible setup flow. Call [close] on every exit path. */
class PhoneSetupServer private constructor(
    private val listener: ServerSocket,
    val authority: String,
    secrets: PhoneSetupSecrets,
    page: ByteArray,
    private val scripts: Map<String, ByteArray>,
) : Closeable {
    private val lock = Any()
    private var secrets: PhoneSetupSecrets? = secrets
    private var page = page
    private var routeState = PhoneRouteState()
    private var activeSocket: Socket? = null
    private var finishingTerminalSafeReply = false
    private val statusUpdates = MutableStateFlow<PhoneSetupStatus>(PhoneSetupStatus.Waiting)
    private val pageOpened = MutableStateFlow(false)
    private val pending = Channel<PhoneSetupSubmission>(capacity = 1)
    private val deadlines = ScheduledThreadPoolExecutor(1) { task ->
        Thread(task, "phone-setup-deadline").apply { isDaemon = true }
    }.apply { removeOnCancelPolicy = true }

    val status = statusUpdates.asStateFlow()

    /** Whether the server has sent this session's page, not proof that the browser rendered it. */
    val opened = pageOpened.asStateFlow()

    /** Collect once on the TV's state owner. Ignore a delivery from an already replaced session. */
    val submissions = pending.receiveAsFlow()

    /** Only for drawing the QR code. Never display or log this URL. */
    fun qrUrl(): String? = synchronized(lock) {
        secrets?.takeUnless { routeState.status.terminal }?.url(authority)
    }

    /** Publish the TV outcome, or return to Waiting after cancelling a phone-origin test. */
    fun updateStatus(status: PhoneSetupStatus) {
        synchronized(lock) {
            if (secrets == null || routeState.status.terminal) return
            routeState = routeState.copy(status = status)
            if (status.terminal) {
                if (!finishingTerminalSafeReply) activeSocket?.closeQuietly()
                page = ByteArray(0)
                closeSubmissions()
                deadlines.schedule(::close, TERMINAL_GRACE_SECONDS, TimeUnit.SECONDS)
            }
            statusUpdates.value = status
        }
    }

    fun setTvBusy(busy: Boolean) {
        synchronized(lock) { routeState = routeState.copy(tvBusy = busy) }
    }

    /** Future page loads can see the latest discovery snapshot without minting a new pairing. */
    fun updatePage(html: ByteArray) {
        synchronized(lock) {
            if (secrets != null && !routeState.status.terminal && html.size in 1..PAGE_LIMIT) page = html.copyOf()
        }
    }

    override fun close() {
        synchronized(lock) {
            val current = secrets ?: return
            secrets = null
            current.clear()
            page = ByteArray(0)
            routeState = PhoneRouteState(status = PhoneSetupStatus.Ended)
            listener.closeQuietly()
            activeSocket?.closeQuietly()
            activeSocket = null
            deadlines.shutdownNow()
            statusUpdates.value = PhoneSetupStatus.Ended
            closeSubmissions()
        }
    }

    // Called with lock held: no producer can refill the queue between the drain and close.
    private fun closeSubmissions() {
        while (pending.tryReceive().isSuccess) Unit
        pending.close()
    }

    private fun serve() {
        try {
            while (true) {
                val socket = listener.accept()
                try {
                    if (!allowsPhoneSource(socket.inetAddress)) continue
                    val deadline = synchronized(lock) {
                        if (secrets == null) return
                        activeSocket = socket
                        finishingTerminalSafeReply = false
                        deadlines.schedule({ socket.closeQuietly() }, SOCKET_DEADLINE_MILLIS, TimeUnit.MILLISECONDS)
                    }
                    try {
                        if (serveOne(socket)) return
                    } catch (_: IOException) {
                        // This peer disconnected or hit its deadline; later peers may still connect.
                    } finally {
                        deadline.cancel(false)
                    }
                } finally {
                    socket.closeQuietly()
                    synchronized(lock) { activeSocket = null }
                }
            }
        } catch (_: IOException) {
            // A closed/failed listener ends this pairing without exposing the address or request.
        } finally {
            close()
        }
    }

    private fun serveOne(socket: Socket): Boolean {
        val input = socket.getInputStream().buffered()
        // A browser may preconnect without sending anything. Keep the absolute deadline
        // for the entire exchange, but give its idle socket less time on the sole worker.
        socket.soTimeout = SOCKET_FIRST_BYTE_MILLIS
        input.mark(1)
        if (input.read() < 0) return false
        input.reset()
        socket.soTimeout = 0
        val request = readPhoneRequest(input)
        val (reply, stopAfterReply) = synchronized(lock) {
            val current = secrets ?: return true
            val previous = routeState
            val routed = routePhoneRequest(request, socket.inetAddress, authority, current, routeState, page, scripts)
            // A consumer can make the pairing terminal as soon as the submission is delivered.
            // Let its empty 202 finish, but never keep a page or asset response alive.
            finishingTerminalSafeReply = routed.servedStatus || routed.submission != null
            routeState = routed.state
            val stopAfterReply = !previous.status.terminal && routeState.status.terminal
            if (!stopAfterReply) statusUpdates.value = routeState.status
            if (routed.submission != null && pending.trySend(routed.submission).isFailure) {
                finishingTerminalSafeReply = false
                routeState = routed.state.copy(status = previous.status)
                statusUpdates.value = previous.status
                return@synchronized PhoneRouteReply(409, routeState) to false
            }
            routed to stopAfterReply
        }
        try {
            socket.getOutputStream().writeReply(reply)
        } finally {
            if (stopAfterReply) close()
        }
        if (reply.servedPage) synchronized(lock) {
            if (secrets != null) pageOpened.value = true
        }
        return reply.servedTerminalStatus || stopAfterReply
    }

    companion object {
        /** [scripts] is keyed by the five relative asset paths on the wire, not by request URLs. */
        fun start(
            address: Inet4Address,
            mode: SetupMode,
            page: ByteArray,
            scripts: Map<String, ByteArray>,
        ): PhoneSetupServer? {
            if (!address.isSiteLocalAddress || page.size !in 1..PAGE_LIMIT) return null
            if (scripts.keys != phoneAssetPaths || scripts.values.any { it.size !in 1..ASSET_LIMIT }) return null
            val assets = scripts.mapValues { it.value.copyOf() }
            val secrets = PhoneSetupSecrets.create(mode)
            val listener = ServerSocket()
            try {
                listener.bind(InetSocketAddress(address, 0), SOCKET_BACKLOG)
            } catch (_: IOException) {
                listener.closeQuietly()
                secrets.clear()
                return null
            } catch (_: SecurityException) {
                listener.closeQuietly()
                secrets.clear()
                return null
            }
            val server = PhoneSetupServer(
                listener, "${address.hostAddress}:${listener.localPort}", secrets, page.copyOf(), assets)
            thread(name = "phone-setup", isDaemon = true) { server.serve() }
            return server
        }
    }
}

private fun OutputStream.writeReply(reply: PhoneRouteReply) {
    val reason = when (reply.code) {
        200 -> "OK"
        202 -> "Accepted"
        400 -> "Bad Request"
        403 -> "Forbidden"
        404 -> "Not Found"
        409 -> "Conflict"
        410 -> "Gone"
        411 -> "Length Required"
        413 -> "Content Too Large"
        414 -> "URI Too Long"
        431 -> "Request Header Fields Too Large"
        else -> error("Unassigned phone setup response")
    }
    val headers = listOf(
        "HTTP/1.1 ${reply.code} $reason",
        "Content-Type: ${reply.contentType}",
        "Content-Length: ${reply.body.size}",
        "Connection: close",
        "Cache-Control: no-store",
        "Referrer-Policy: no-referrer",
        "X-Content-Type-Options: nosniff",
        "Content-Security-Policy: default-src 'none'; script-src 'self'; style-src 'self'; " +
            "connect-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'",
    ).joinToString("\r\n", postfix = "\r\n\r\n")
    write(headers.encodeToByteArray())
    write(reply.body)
    flush()
}

private fun Closeable.closeQuietly() {
    try {
        close()
    } catch (_: IOException) {
        // Shutdown is best effort.
    }
}
