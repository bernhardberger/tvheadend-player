package at.bernhardberger.tvhplayer.ui.screens.onboarding

import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneSetupPolicyTest {
    private val source = ipv4(192, 168, 0, 40)
    private val authority = "${source.hostAddress}:12345"
    private val secrets = fixtureSecrets(SetupMode.ADD)
    private val path = secrets.url(authority).substringAfter(authority).substringBefore('#')
    private val page = """
        <link rel="stylesheet" href="__PHONE_SETUP_PATH__/page.css">
        <script type="module" src="__PHONE_SETUP_PATH__/page.js"></script>
    """.trimIndent().encodeToByteArray()
    private val assets = mapOf("page.css" to byteArrayOf(1), "noble/aes.js" to byteArrayOf(1), "noble/LICENSE" to byteArrayOf(1))

    @Test
    fun usesTheFirstPrivateIpv4AddressOnTheActiveNetworkOrNone() {
        val public = ipv4(192, 0, 2, 1)
        val loopback = ipv4(127, 0, 0, 1)
        val linkLocal = ipv4(169, 254, 1, 1)
        val ipv6 = InetAddress.getByAddress(ByteArray(16).apply { this[0] = 0xfd.toByte() })
        val unusable = listOf(public, loopback, linkLocal, ipv6)
        assertNull(choosePhoneSetupAddress(unusable))
        assertEquals(source, choosePhoneSetupAddress(unusable + source + ipv4(10, 0, 0, 2)))
        assertTrue(allowsPhoneSource(linkLocal))
    }

    @Test
    fun newPairingUsesAnIndependentTokenAndAFragmentKey() {
        val first = PhoneSetupSecrets.create(SetupMode.ADD).url(authority)
        val second = PhoneSetupSecrets.create(SetupMode.ADD).url(authority)
        val prefix = "http://$authority/s/"
        assertTrue(first.startsWith(prefix))
        val token = first.removePrefix(prefix).substringBefore('#')
        val key = first.substringAfter('#')
        assertEquals(16, Base64.getUrlDecoder().decode(token).size)
        assertEquals(32, Base64.getUrlDecoder().decode(key).size)
        assertFalse(first.substringBefore('#') == second.substringBefore('#'))
        assertFalse(key == second.substringAfter('#'))
    }

    @Test
    fun refusesOtherSourcesHostsAndPostOrigins() {
        assertEquals(403, request(path, peer = ipv4(192, 0, 2, 1)).code)
        assertEquals(403, request(path, host = "").code)
        assertEquals(403, request(path, host = source.hostAddress.orEmpty()).code)
        assertEquals(403, request("$path/submit", method = "POST", headers = "Origin: null\r\n").code)
        val correct = request(
            "$path/submit",
            method = "POST",
            body = nobleVector,
            headers = "Origin: http://$authority\r\n",
        )
        assertEquals(202, correct.code)
    }

    @Test
    fun capsFramingAndRejectsAmbiguousLengthOrHost() {
        assertEquals(414, request("/${"a".repeat(PHONE_REQUEST_LINE_LIMIT)}").code)
        assertEquals(431, request(path, headers = "X-Pad: ${"a".repeat(PHONE_HEADERS_LIMIT)}\r\n").code)
        assertEquals(413, request("$path/submit", method = "POST", headers = "Content-Length: ${PHONE_BODY_LIMIT + 1}\r\n").code)
        assertEquals(400, request("$path/submit", method = "POST", headers = "Content-Length: 1\r\n").code)
        assertEquals(400, request(path, headers = "Content-Length: 0\r\nContent-Length: 0\r\n").code)
        assertEquals(400, request(path, headers = "Host: $authority\r\n").code)
        assertEquals(400, request("$path/submit", method = "POST", headers = "Transfer-Encoding: chunked\r\n").code)
    }

    @Test
    fun servesOnlyTheThreeRoutesAndFixedAssetsForTheSessionToken() {
        val html = request(path)
        assertEquals(200, html.code)
        assertTrue(html.servedPage)
        val rendered = html.body.decodeToString()
        assertTrue(rendered.contains("href=\"$path/page.css\""))
        assertTrue(rendered.contains("src=\"$path/page.js\""))
        val otherPath = path.dropLast(1) + if (path.last() == 'A') "B" else "A"
        val unknownPage = request(otherPath)
        assertEquals(404, unknownPage.code)
        assertFalse(unknownPage.servedPage)
        assertEquals(404, request("$otherPath/status").code)
        assertEquals(404, request("$otherPath/submit", method = "POST", body = nobleVector).code)
        assertEquals(404, request("$otherPath/noble/aes.js").code)
        assertEquals(404, request("$path/../page.js").code)
        assertEquals(404, request("$path/noble/LICENSE").code)
        assertEquals(404, request("$path?query").code)
        val script = request("$path/noble/aes.js")
        val stylesheet = request("$path/page.css")
        assertEquals(200, script.code)
        assertEquals(200, stylesheet.code)
        assertFalse(script.servedPage || stylesheet.servedPage)
        assertEquals("text/javascript", script.contentType.substringBefore(';'))
        assertEquals("text/css", stylesheet.contentType.substringBefore(';'))
        assertEquals("""{"state":"waiting"}""", request("$path/status").body.decodeToString())
        val failed = PhoneRouteState(status = PhoneSetupStatus.Failed(SetupFailure.SIGN_IN_REJECTED))
        assertEquals("""{"state":"failed","failure":"sign_in_rejected"}""", request("$path/status", state = failed).body.decodeToString())
        val saved = PhoneRouteState(status = PhoneSetupStatus.AlreadySaved)
        assertEquals(410, request(path, state = saved).code)
        assertEquals(410, request("$path/page.js", state = saved).code)
        assertEquals(410, request("$path/submit", method = "POST", body = nobleVector, state = saved).code)
        assertEquals("""{"state":"already_saved"}""", request("$path/status", state = saved).body.decodeToString())
    }

    @Test
    fun failedOpenDoesNotConsumeTheSessionButRepeatedFailuresEndIt() {
        val bad = ByteArray(PHONE_NONCE_BYTES + PHONE_TAG_BYTES)
        val first = submit(bad)
        assertEquals(400, first.code)
        assertEquals(PhoneSetupStatus.Waiting, first.state.status)
        assertEquals(1, first.state.failedOpens)
        assertEquals(202, submit(nobleVector, first.state).code)
        assertEquals(409, submit(bad, first.state).code)

        var state = first.state
        repeat(PHONE_FAILED_OPEN_LIMIT - 1) {
            bad[0] = (it + 1).toByte()
            val reply = submit(bad, state)
            assertEquals(400, reply.code)
            assertNull(reply.submission)
            state = reply.state
        }
        assertEquals(PhoneSetupStatus.Ended, state.status)
        assertEquals(410, submit(nobleVector, state).code)
    }

    @Test
    fun opensTheFixedNobleVectorOnceEvenAfterTheTvAllowsRetry() {
        val accepted = submit(nobleVector)
        assertEquals(202, accepted.code)
        assertEquals(PhoneSetupStatus.Testing, accepted.state.status)
        val details = accepted.submission as PhoneSetupSubmission.Connection
        assertTrue(details.host == ipv4(192, 0, 2, 40).hostAddress)
        assertEquals(9982, details.port)
        assertTrue(details.username.isEmpty() && details.password.isEmpty())
        assertEquals("Résumé 📺", details.name)
        val freshNonce = nobleVector.copyOf().apply { this[0] = 0 }
        assertEquals(409, submit(freshNonce, accepted.state).code)
        val afterFailure = accepted.state.copy(status = PhoneSetupStatus.Failed(SetupFailure.UNREACHABLE))
        val replay = submit(nobleVector, afterFailure)
        assertEquals(409, replay.code)
        assertNull(replay.submission)
        assertEquals(0, replay.state.failedOpens)
    }

    @Test
    fun pairingEndsOnTheLastNonceItCanRemember() {
        var state = PhoneRouteState()
        repeat(PHONE_NONCE_LIMIT) { index ->
            val reply = submit(seal(SetupMode.ADD, fields(), counter = index), state)
            if (index < PHONE_NONCE_LIMIT - 1) {
                assertEquals(202, reply.code)
                state = reply.state.copy(status = PhoneSetupStatus.Waiting)
            } else {
                assertEquals(PhoneSetupStatus.Ended, reply.state.status)
                assertNull(reply.submission)
                assertEquals(410, submit(nobleVector, reply.state).code)
            }
        }
    }

    @Test
    fun aNonceStaysSeenWhenTheSubmissionQueueIsFullAndThenDrains() = runTest {
        offlineServer().use { server ->
            assertEquals(202, send(server, seal(SetupMode.ADD, fields())))
            server.updateStatus(PhoneSetupStatus.Waiting)
            val overflow = seal(SetupMode.ADD, fields(), counter = 1)
            assertEquals(409, send(server, overflow))
            assertEquals(PhoneSetupStatus.Waiting, server.status.value)
            server.submissions.first()
            assertEquals(409, send(server, overflow))
            assertEquals(202, send(server, seal(SetupMode.ADD, fields(), counter = 2)))
        }
    }

    @Test
    fun closingDropsBufferedSubmissionsAndCompletesTheFlow() = runTest {
        offlineServer().use { server ->
            assertEquals(202, send(server, seal(SetupMode.ADD, fields())))
            server.close()
            assertTrue(server.submissions.toList().isEmpty())
        }
    }

    @Test
    fun terminalGraceAbortsAnInFlightPageButFinishesTheSubmissionAcknowledgement() {
        val requests = listOf(
            requestBytes(path, "GET", authority, "", byteArrayOf()) to false,
            requestBytes("$path/submit", "POST", authority, "", seal(SetupMode.ADD, fields())) to true,
        )
        for ((request, acknowledgesSubmission) in requests) {
            offlineServer().use { server ->
                var closed = false
                var started = false
                val response = ByteArrayOutputStream()
                val socket = object : Socket() {
                    override fun setSoTimeout(timeout: Int) = Unit
                    override fun getInetAddress() = source
                    override fun getInputStream() = request.inputStream()
                    override fun close() { closed = true }
                    override fun getOutputStream() = object : OutputStream() {
                        override fun write(byte: Int) {
                            if (!closed) response.write(byte)
                        }

                        override fun write(bytes: ByteArray, offset: Int, length: Int) {
                            if (!started) {
                                started = true
                                server.updateStatus(PhoneSetupStatus.AlreadySaved)
                            }
                            super.write(bytes, offset, length)
                        }
                    }
                }
                PhoneSetupServer::class.java.getDeclaredField("activeSocket").apply { isAccessible = true }.set(server, socket)
                serve(server, socket)
                if (acknowledgesSubmission) {
                    val wire = response.toString(Charsets.UTF_8.name())
                    assertEquals("HTTP/1.1 202 Accepted", wire.substringBefore("\r\n"))
                    assertTrue(wire.endsWith("\r\n\r\n"))
                    assertEquals(PhoneSetupStatus.AlreadySaved, server.status.value)
                } else {
                    assertTrue(closed)
                    assertEquals(0, response.size())
                }
            }
        }
    }

    @Test
    fun sealedFieldsHonorTheModeAndWireSchema() {
        val mode = SetupMode.ADD
        val fixture = fields()
        val accepted = submit(seal(mode, fixture.toMutableList().apply { this[0] = " ${fixture[0]} " }))
        assertEquals(202, accepted.code)
        val connection = accepted.submission as PhoneSetupSubmission.Connection
        assertEquals(fixture[0], connection.host)
        assertTrue(connection.username == fixture[2] && connection.password == fixture[3])
        assertEquals(65535, connection.port)

        val edit = submit(seal(SetupMode.EDIT, fields(password = "")), session = fixtureSecrets(SetupMode.EDIT))
        assertEquals(202, edit.code)
        assertTrue((edit.submission as PhoneSetupSubmission.Connection).password.isEmpty())
        val passwordMode = SetupMode.PASSWORD
        val passwordSession = fixtureSecrets(passwordMode)
        val emptyPassword = submit(seal(passwordMode, listOf("")), session = passwordSession)
        assertEquals(202, emptyPassword.code)
        assertTrue((emptyPassword.submission as PhoneSetupSubmission.PasswordOnly).password.isEmpty())
        val passwordOnly = seal(passwordMode, listOf(fixture[3]))
        val passwordReply = submit(passwordOnly, session = passwordSession)
        assertEquals(202, passwordReply.code)
        assertTrue((passwordReply.submission as PhoneSetupSubmission.PasswordOnly).password == fixture[3])
        val wrongMode = submit(passwordOnly)
        assertEquals(400, wrongMode.code)
        assertEquals(1, wrongMode.state.failedOpens)
        assertNull(wrongMode.submission)

        val invalid = listOf(
            "username only" to encode(fields(password = "")),
            "password only" to encode(fields(username = "")),
            "low port" to encode(fields(port = "0")),
            "high port" to encode(fields(port = "65536")),
            "signed port" to encode(fields(port = "+1")),
            "host cap" to encode(fixture.toMutableList().apply { this[0] = "a".repeat(256) }),
            "username cap" to encode(fields(username = "a".repeat(257))),
            "password cap" to encode(fields(password = "a".repeat(1025))),
            "name cap" to encode(fixture.toMutableList().apply { this[4] = "a".repeat(257) }),
            "trailing bytes" to (encode(fixture) + 0.toByte()),
            "invalid UTF-8" to encode(fixture).apply { this[2] = 0xff.toByte() },
        )
        for ((case, plain) in invalid) {
            val reply = submit(seal(mode, plain))
            assertEquals(case, 400, reply.code)
            assertEquals(case, 0, reply.state.failedOpens)
            assertNull(case, reply.submission)
        }
    }

    private fun submit(body: ByteArray, state: PhoneRouteState = PhoneRouteState(), session: PhoneSetupSecrets = secrets) =
        request("$path/submit", method = "POST", body = body, state = state, session = session)

    private fun request(
        target: String,
        method: String = "GET",
        host: String = authority,
        peer: InetAddress = source,
        headers: String = "",
        body: ByteArray = ByteArray(0),
        state: PhoneRouteState = PhoneRouteState(),
        session: PhoneSetupSecrets = secrets,
    ): PhoneRouteReply {
        val wire = requestBytes(target, method, host, headers, body)
        return routePhoneRequest(readPhoneRequest(wire.inputStream()), peer, authority, session, state, page, assets)
    }

    private fun requestBytes(target: String, method: String, host: String, headers: String, body: ByteArray): ByteArray =
        buildString {
            append("$method $target HTTP/1.1\r\n")
            if (host.isNotEmpty()) append("Host: $host\r\n")
            if (method == "POST" && !headers.contains("Content-Length:")) append("Content-Length: ${body.size}\r\n")
            append(headers)
            append("\r\n")
        }.encodeToByteArray() + body

    // Exercise the real queue handoff without binding a socket or starting the listener thread.
    private fun offlineServer(): PhoneSetupServer =
        PhoneSetupServer::class.java.getDeclaredConstructor(
            ServerSocket::class.java, String::class.java, PhoneSetupSecrets::class.java, ByteArray::class.java, Map::class.java,
        ).apply { isAccessible = true }.newInstance(ServerSocket(), authority, fixtureSecrets(SetupMode.ADD), page, assets)

    private fun send(server: PhoneSetupServer, body: ByteArray): Int {
        val output = ByteArrayOutputStream()
        val socket = object : Socket() {
            override fun setSoTimeout(timeout: Int) = Unit
            override fun getInetAddress() = source
            override fun getInputStream() = requestBytes("$path/submit", "POST", authority, "", body).inputStream()
            override fun getOutputStream() = output
        }
        serve(server, socket)
        return output.toString(Charsets.UTF_8.name()).substringAfter(' ').substringBefore(' ').toInt()
    }

    private fun serve(server: PhoneSetupServer, socket: Socket) {
        PhoneSetupServer::class.java.getDeclaredMethod("serveOne", Socket::class.java)
            .apply { isAccessible = true }.invoke(server, socket)
    }

    private fun fields(port: String = "65535", username: String = "synthetic æ", password: String = "synthetic 🔐") =
        listOf(ipv4(192, 0, 2, 40).hostAddress.orEmpty(), port, username, password, "Sample")

    private fun encode(fields: List<String>) = ByteArrayOutputStream().apply {
        fields.forEach { field ->
            val bytes = field.encodeToByteArray()
            write(bytes.size shr 8)
            write(bytes.size and 0xff)
            write(bytes)
        }
    }.toByteArray()

    private fun seal(mode: SetupMode, fields: List<String>, counter: Int = 0) = seal(mode, encode(fields), counter)

    private fun seal(mode: SetupMode, plain: ByteArray, counter: Int = 0): ByteArray {
        val nonce = ByteArray(PHONE_NONCE_BYTES).apply {
            this[0] = (counter shr 8).toByte()
            this[1] = counter.toByte()
        }
        return Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(fixtureKey(), "AES"), GCMParameterSpec(PHONE_TAG_BYTES * 8, nonce))
            updateAAD("tvh-phone-setup-v1:submit:${mode.name}:${path.substringAfterLast('/')}".encodeToByteArray())
            nonce + doFinal(plain)
        }
    }

    private fun fixtureKey() = ByteArray(32) { it.toByte() }

    private fun fixtureSecrets(mode: SetupMode) = PhoneSetupSecrets(ByteArray(16) { it.toByte() }, fixtureKey(), mode)

    private fun ipv4(vararg octets: Int): InetAddress = InetAddress.getByAddress(octets.map(Int::toByte).toByteArray())

    // Captured from page.js using vendored noble 2.4.0 in Node 22. Synthetic address and name,
    // empty username and password, deterministic nonce/key/token bytes; never a live pairing.
    private val nobleVector = (
        "202122232425262728292a2bd23097495eb62a20285276fec11ccdc0e87bec9c878" +
            "063e33e35c5613ce79da0557e7a9734adb5336745aa870b7d9817824be402c9"
        ).hexToByteArray()
}
