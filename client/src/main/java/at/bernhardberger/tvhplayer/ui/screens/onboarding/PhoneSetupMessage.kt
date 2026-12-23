package at.bernhardberger.tvhplayer.ui.screens.onboarding

import at.bernhardberger.tvhplayer.settings.SERVER_NAME_MAX_LENGTH
import java.net.Inet4Address
import java.net.InetAddress
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** The active network's addresses in caller preference order. No usable address hides phone setup. */
fun choosePhoneSetupAddress(candidates: Iterable<InetAddress>): Inet4Address? =
    candidates.filterIsInstance<Inet4Address>().firstOrNull { it.isSiteLocalAddress }

// Deliberately not data classes: none of these fields belong in diagnostics.
sealed interface PhoneSetupSubmission {
    class Connection internal constructor(
        val host: String,
        val port: Int,
        val username: String,
        val password: String,
        val name: String,
    ) : PhoneSetupSubmission

    class PasswordOnly internal constructor(val password: String) : PhoneSetupSubmission
}

internal const val PHONE_NONCE_BYTES = 12
internal const val PHONE_TAG_BYTES = 16
private val base64Url = Base64.getUrlEncoder().withoutPadding()

internal class PhoneSetupSecrets(token: ByteArray, private val key: ByteArray, val mode: SetupMode) {
    private val tokenBytes = base64Url.encode(token)
    private val aad = "tvh-phone-setup-v1:submit:${mode.name}:${tokenBytes.decodeToString()}".encodeToByteArray()

    fun accepts(token: String): Boolean = MessageDigest.isEqual(tokenBytes, token.encodeToByteArray())

    fun url(authority: String): String =
        "http://$authority/s/${tokenBytes.decodeToString()}#${base64Url.encodeToString(key)}"

    fun open(body: ByteArray): PhoneMessage {
        val plaintext = try {
            Cipher.getInstance("AES/GCM/NoPadding").run {
                val nonce = GCMParameterSpec(PHONE_TAG_BYTES * 8, body, 0, PHONE_NONCE_BYTES)
                init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), nonce)
                updateAAD(aad)
                doFinal(body, PHONE_NONCE_BYTES, body.size - PHONE_NONCE_BYTES)
            }
        } catch (_: GeneralSecurityException) {
            return PhoneMessage.FailedOpen
        }
        return try {
            PhoneMessage.Opened(readSubmission(plaintext, mode))
        } finally {
            plaintext.fill(0)
        }
    }

    fun clear() {
        key.fill(0)
        tokenBytes.fill(0)
        aad.fill(0)
    }

    companion object {
        fun create(mode: SetupMode): PhoneSetupSecrets {
            val random = SecureRandom()
            val token = ByteArray(16).also(random::nextBytes)
            return try {
                PhoneSetupSecrets(token, ByteArray(32).also(random::nextBytes), mode)
            } finally {
                token.fill(0)
            }
        }
    }
}

internal sealed interface PhoneMessage {
    data object FailedOpen : PhoneMessage
    class Opened(val submission: PhoneSetupSubmission?) : PhoneMessage
}

internal fun phoneNonceId(body: ByteArray): String = base64Url.encodeToString(body.copyOf(PHONE_NONCE_BYTES))

/** Fields are UTF-8, each prefixed by its unsigned two-byte big-endian size. No trailing fields. */
private fun readSubmission(bytes: ByteArray, mode: SetupMode): PhoneSetupSubmission? {
    var offset = 0
    fun field(maxBytes: Int): String? {
        if (bytes.size - offset < 2) return null
        val length = ((bytes[offset].toInt() and 0xff) shl 8) or (bytes[offset + 1].toInt() and 0xff)
        offset += 2
        if (length > maxBytes || length > bytes.size - offset) return null
        val start = offset
        offset += length
        return try {
            bytes.decodeToString(start, offset, throwOnInvalidSequence = true)
        } catch (_: java.nio.charset.CharacterCodingException) {
            null
        }
    }
    if (mode == SetupMode.PASSWORD) {
        val password = field(1024) ?: return null
        return PhoneSetupSubmission.PasswordOnly(password).takeIf { offset == bytes.size }
    }
    val host = field(255)?.trim()?.takeUnless(String::isEmpty) ?: return null
    val port = field(5)?.takeIf { text -> text.all { it in '0'..'9' } }
        ?.toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
    val username = field(256) ?: return null
    val password = field(1024) ?: return null
    val name = field(256)?.takeIf { it.trim().length <= SERVER_NAME_MAX_LENGTH } ?: return null
    val canKeepSavedPassword = mode == SetupMode.EDIT && password.isEmpty()
    if (offset != bytes.size || (username.isBlank() != password.isBlank() && !canKeepSavedPassword)) return null
    return PhoneSetupSubmission.Connection(host, port, username, password, name)
}
