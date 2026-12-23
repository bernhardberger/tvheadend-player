package at.bernhardberger.tvhplayer.ui.screens.onboarding

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.Inet4Address
import java.net.InetAddress

sealed interface PhoneSetupStatus {
    data object Waiting : PhoneSetupStatus
    data object Testing : PhoneSetupStatus
    data object ConfirmOnTv : PhoneSetupStatus
    data class Failed(val failure: SetupFailure) : PhoneSetupStatus
    data object Connected : PhoneSetupStatus
    data object AlreadySaved : PhoneSetupStatus
    data object Ended : PhoneSetupStatus
}

internal val PhoneSetupStatus.terminal: Boolean
    get() = this == PhoneSetupStatus.Ended || this == PhoneSetupStatus.AlreadySaved

internal const val PHONE_REQUEST_LINE_LIMIT = 512
internal const val PHONE_HEADERS_LIMIT = 8192
internal const val PHONE_BODY_LIMIT = 4096
internal const val PHONE_FAILED_OPEN_LIMIT = 5
internal const val PHONE_NONCE_LIMIT = 256
internal val phoneAssetPaths = setOf("page.css", "page.js", "noble/aes.js", "noble/_polyval.js", "noble/utils.js")

internal fun allowsPhoneSource(address: InetAddress): Boolean =
    address is Inet4Address && (address.isSiteLocalAddress || address.isLinkLocalAddress)

internal class PhoneHttpRequest(
    val method: String,
    val path: String,
    val host: String?,
    val origin: String?,
    val body: ByteArray,
)

internal sealed interface PhoneRequestRead {
    data class Refused(val status: Int) : PhoneRequestRead
    class Complete(val request: PhoneHttpRequest) : PhoneRequestRead
}

private val httpHeaderName = Regex("[!#$%&'*+.^_`|~0-9A-Za-z-]+")
private val contentLengthPattern = Regex("[0-9]{1,10}")

/** One HTTP/1.1 request, with no transfer coding, trailers or persistent connection. */
internal fun readPhoneRequest(input: InputStream): PhoneRequestRead {
    return try {
        val parts = readHttpLine(input, PHONE_REQUEST_LINE_LIMIT, 414).split(' ')
        if (parts.size != 3 || parts[2] != "HTTP/1.1" || !parts[1].startsWith('/')) {
            return PhoneRequestRead.Refused(400)
        }
        val headers = mutableMapOf<String, String>()
        var headerBudget = PHONE_HEADERS_LIMIT
        while (true) {
            val line = readHttpLine(input, headerBudget - 2, 431)
            headerBudget -= line.length + 2
            if (line.isEmpty()) break
            val colon = line.indexOf(':')
            val name = if (colon > 0) line.substring(0, colon) else ""
            if (!httpHeaderName.matches(name)) return PhoneRequestRead.Refused(400)
            val lowerName = name.lowercase()
            when (lowerName) {
                "transfer-encoding", "expect" -> return PhoneRequestRead.Refused(400)
                "host", "origin", "content-length" -> {
                    if (headers.put(lowerName, line.substring(colon + 1).trim(' ', '\t')) != null) {
                        return PhoneRequestRead.Refused(400)
                    }
                }
            }
        }
        val length = headers["content-length"] ?: if (parts[0] == "POST") return PhoneRequestRead.Refused(411) else "0"
        if (!contentLengthPattern.matches(length)) return PhoneRequestRead.Refused(400)
        val size = length.toLong()
        if (size > PHONE_BODY_LIMIT) return PhoneRequestRead.Refused(413)
        if (parts[0] == "GET" && size != 0L) return PhoneRequestRead.Refused(400)
        val body = ByteArray(size.toInt())
        var offset = 0
        while (offset < body.size) {
            val count = input.read(body, offset, body.size - offset)
            if (count < 0) return PhoneRequestRead.Refused(400)
            offset += count
        }
        PhoneRequestRead.Complete(PhoneHttpRequest(parts[0], parts[1], headers["host"], headers["origin"], body))
    } catch (error: BadPhoneHttpLine) {
        PhoneRequestRead.Refused(error.status)
    }
}

private class BadPhoneHttpLine(val status: Int) : Exception()

private fun readHttpLine(input: InputStream, limit: Int, tooLong: Int): String {
    val bytes = ByteArrayOutputStream()
    if (limit < 0) throw BadPhoneHttpLine(tooLong)
    while (true) {
        val next = input.read()
        if (next == '\r'.code && input.read() == '\n'.code) return bytes.toString(Charsets.ISO_8859_1.name())
        if (next != '\t'.code && next !in 0x20..0x7e) throw BadPhoneHttpLine(400)
        if (bytes.size() == limit) throw BadPhoneHttpLine(tooLong)
        bytes.write(next)
    }
}

internal data class PhoneRouteState(
    val status: PhoneSetupStatus = PhoneSetupStatus.Waiting,
    val failedOpens: Int = 0,
    val nonces: Set<String> = emptySet(),
    val tvBusy: Boolean = false,
)

internal class PhoneRouteReply(
    val code: Int,
    val state: PhoneRouteState,
    val contentType: String = "text/plain; charset=utf-8",
    val body: ByteArray = ByteArray(0),
    val submission: PhoneSetupSubmission? = null,
    val servedPage: Boolean = false,
    val servedStatus: Boolean = false,
    val servedTerminalStatus: Boolean = false,
)

/** Deterministic: yields the next state and any submission without running TV actions or touching the socket. */
internal fun routePhoneRequest(
    read: PhoneRequestRead,
    source: InetAddress,
    authority: String,
    secrets: PhoneSetupSecrets,
    state: PhoneRouteState,
    page: ByteArray,
    scripts: Map<String, ByteArray>,
): PhoneRouteReply {
    if (!allowsPhoneSource(source)) return PhoneRouteReply(403, state)
    val request = when (read) {
        is PhoneRequestRead.Refused -> return PhoneRouteReply(read.status, state)
        is PhoneRequestRead.Complete -> read.request
    }
    val origin = "http://$authority"
    if (request.host != authority || (request.method == "POST" && request.origin != null && request.origin != origin)) {
        return PhoneRouteReply(403, state)
    }
    if (!request.path.startsWith("/s/")) return PhoneRouteReply(404, state)
    val tokenAndRoute = request.path.substring(3)
    val token = tokenAndRoute.substringBefore('/')
    if (!secrets.accepts(token)) return PhoneRouteReply(404, state)
    val suffix = tokenAndRoute.substring(token.length)
    return when (request.method) {
        "GET" -> when {
            suffix == "/status" -> PhoneRouteReply(200, state, "application/json", state.status.wireJson(),
                servedStatus = true, servedTerminalStatus = state.status.terminal)
            state.status.terminal -> PhoneRouteReply(410, state)
            suffix.isEmpty() -> {
                val html = page.decodeToString()
                    .replace("href=\"__PHONE_SETUP_PATH__/page.css\"", "href=\"/s/$token/page.css\"")
                    .replace("src=\"__PHONE_SETUP_PATH__/page.js\"", "src=\"/s/$token/page.js\"")
                PhoneRouteReply(200, state, "text/html; charset=utf-8", html.encodeToByteArray(), servedPage = true)
            }
            suffix.startsWith("/") && suffix.drop(1) in phoneAssetPaths -> {
                val asset = suffix.drop(1)
                val body = scripts[asset] ?: return PhoneRouteReply(404, state)
                val type = if (asset == "page.css") "text/css" else "text/javascript"
                PhoneRouteReply(200, state, "$type; charset=utf-8", body)
            }
            else -> PhoneRouteReply(404, state)
        }
        "POST" -> if (suffix == "/submit") openPhoneSubmission(request.body, secrets, state)
            else PhoneRouteReply(404, state)
        else -> PhoneRouteReply(404, state)
    }
}

private fun openPhoneSubmission(body: ByteArray, secrets: PhoneSetupSecrets, state: PhoneRouteState): PhoneRouteReply {
    when (state.status) {
        PhoneSetupStatus.Waiting, is PhoneSetupStatus.Failed -> Unit
        PhoneSetupStatus.Ended, PhoneSetupStatus.AlreadySaved -> return PhoneRouteReply(410, state)
        else -> return PhoneRouteReply(409, state)
    }
    if (state.tvBusy) return PhoneRouteReply(409, state)
    if (body.size < PHONE_NONCE_BYTES + PHONE_TAG_BYTES) return PhoneRouteReply(400, state)
    val nonce = phoneNonceId(body)
    if (nonce in state.nonces) return PhoneRouteReply(409, state)
    val seen = state.copy(nonces = state.nonces + nonce)
    if (seen.nonces.size >= PHONE_NONCE_LIMIT) return PhoneRouteReply(410, seen.copy(status = PhoneSetupStatus.Ended))
    return when (val message = secrets.open(body)) {
        PhoneMessage.FailedOpen -> {
            val failures = state.failedOpens + 1
            val status = if (failures >= PHONE_FAILED_OPEN_LIMIT) PhoneSetupStatus.Ended else state.status
            PhoneRouteReply(400, seen.copy(failedOpens = failures, status = status))
        }
        is PhoneMessage.Opened -> {
            if (message.submission == null) PhoneRouteReply(400, seen)
            else PhoneRouteReply(202, seen.copy(status = PhoneSetupStatus.Testing), submission = message.submission)
        }
    }
}

private fun PhoneSetupStatus.wireJson(): ByteArray = when (this) {
    PhoneSetupStatus.Waiting -> """{"state":"waiting"}"""
    PhoneSetupStatus.Testing -> """{"state":"testing"}"""
    PhoneSetupStatus.ConfirmOnTv -> """{"state":"confirm_on_tv"}"""
    is PhoneSetupStatus.Failed -> """{"state":"failed","failure":"${failure.name.lowercase()}"}"""
    PhoneSetupStatus.Connected -> """{"state":"connected"}"""
    PhoneSetupStatus.AlreadySaved -> """{"state":"already_saved"}"""
    PhoneSetupStatus.Ended -> """{"state":"ended"}"""
}.encodeToByteArray()
