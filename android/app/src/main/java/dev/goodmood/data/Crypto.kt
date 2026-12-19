package dev.goodmood.data

import java.security.MessageDigest
import java.security.SecureRandom
import java.text.Normalizer
import java.util.Base64
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Сквозное шифрование. Та же схема, что в вебе (src/lib/crypto.js) — менять
 * только синхронно. Описание: docs/CRYPTO.md.
 * Только java.* — поэтому проверяется обычным JVM-тестом вместе с вектором из веба.
 */
object Crypto {
    const val PBKDF2_ITERATIONS = 600_000
    private const val ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
    private val ZERO_SALT = ByteArray(32)
    private val rnd = SecureRandom()
    private val b64e = Base64.getUrlEncoder().withoutPadding()
    private val b64d = Base64.getUrlDecoder()

    fun b64url(b: ByteArray): String = b64e.encodeToString(b)
    fun unb64url(s: String): ByteArray = b64d.decode(s)
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    // ---------- Логин ----------

    fun normalizeUsername(u: String): String = Normalizer.normalize(u.trim(), Normalizer.Form.NFC).lowercase(Locale.ROOT)

    fun usernameError(u: String): String? {
        val n = normalizeUsername(u)
        val bytes = n.toByteArray(Charsets.UTF_8).size
        return when {
            bytes < 3 -> "Логин слишком короткий (минимум 3 символа)"
            bytes > 32 -> "Логин слишком длинный"
            n.any { it.isWhitespace() || it == '@' } -> "В логине не должно быть пробелов и @"
            else -> null
        }
    }

    fun usernameToEmail(u: String, domain: String): String =
        hex(normalizeUsername(u).toByteArray(Charsets.UTF_8)) + "@" + domain

    fun emailToUsername(email: String): String {
        val h = email.substringBefore('@')
        if (h.isEmpty() || h.length % 2 != 0 || !h.all { it in '0'..'9' || it in 'a'..'f' }) return email
        return String(h.chunked(2).map { it.toInt(16).toByte() }.toByteArray(), Charsets.UTF_8)
    }

    // ---------- Примитивы ----------

    private fun hmac(key: ByteArray, data: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }.doFinal(data)

    /** HKDF-SHA256 (RFC 5869), соль — 32 нулевых байта, длина 32 */
    fun hkdf(ikm: ByteArray, info: String): ByteArray {
        val prk = hmac(ZERO_SALT, ikm)
        return hmac(prk, info.toByteArray(Charsets.UTF_8) + byteArrayOf(1))
    }

    /** PBKDF2-HMAC-SHA256, один блок (32 байта). Своя реализация — чтобы байты пароля были точно UTF-8, как в вебе. */
    fun pbkdf2(password: ByteArray, salt: ByteArray, iterations: Int): ByteArray {
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(password, "HmacSHA256")) }
        var u = mac.doFinal(salt + byteArrayOf(0, 0, 0, 1))
        val out = u.copyOf()
        repeat(iterations - 1) {
            u = mac.doFinal(u)
            for (i in out.indices) out[i] = (out[i].toInt() xor u[i].toInt()).toByte()
        }
        return out
    }

    fun randomBytes(n: Int = 32) = ByteArray(n).also { rnd.nextBytes(it) }

    fun seal(key: ByteArray, data: ByteArray): String {
        val iv = randomBytes(12)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        return "v1." + b64url(iv + c.doFinal(data))
    }

    fun seal(key: ByteArray, text: String) = seal(key, text.toByteArray(Charsets.UTF_8))

    fun openBytes(key: ByteArray, sealed: String): ByteArray {
        require(sealed.startsWith("v1.")) { "Неизвестный формат шифротекста" }
        val raw = unb64url(sealed.substring(3))
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, raw, 0, 12))
        return c.doFinal(raw, 12, raw.size - 12)
    }

    fun openText(key: ByteArray, sealed: String) = String(openBytes(key, sealed), Charsets.UTF_8)

    // ---------- Ключи из пароля ----------

    class Derived(val authPassword: String, val masterRaw: ByteArray)

    fun deriveFromPassword(username: String, password: String): Derived {
        val base = pbkdf2(
            Normalizer.normalize(password, Normalizer.Form.NFC).toByteArray(Charsets.UTF_8),
            ("goodmood/v1/" + normalizeUsername(username)).toByteArray(Charsets.UTF_8),
            PBKDF2_ITERATIONS,
        )
        return Derived(b64url(hkdf(base, "goodmood/auth")), hkdf(base, "goodmood/enc"))
    }

    // ---------- Коды ----------

    fun randomCode(len: Int = 16): String {
        val sb = StringBuilder()
        while (sb.length < len) {
            for (b in randomBytes(len * 2)) {
                val v = b.toInt() and 0xFF
                if (v < 248 && sb.length < len) sb.append(ALPHABET[v % 31])
            }
        }
        return sb.toString()
    }

    private fun groups(s: String) = s.chunked(4).joinToString("-")
    fun cleanCode(s: String) = s.uppercase(Locale.ROOT).filter { it in 'A'..'Z' || it in '0'..'9' }
    private fun utf8(s: String) = s.toByteArray(Charsets.UTF_8)

    class Invite(val secret: String, val inviteKeyEnc: String)

    fun makeInvite(coupleRaw: ByteArray): Invite {
        val secret = randomCode(16)
        return Invite(secret, seal(hkdf(utf8(secret), "goodmood/invite"), coupleRaw))
    }

    fun formatInvite(code: String, secret: String) = "$code-${groups(secret)}"

    fun parseInvite(text: String): Pair<String, String>? {
        val c = cleanCode(text)
        return if (c.length == 22) c.take(6) to c.drop(6) else null
    }

    fun openInvite(secret: String, inviteKeyEnc: String) = openBytes(hkdf(utf8(secret), "goodmood/invite"), inviteKeyEnc)

    class Recovery(val code: String, val tokenHash: String, val payload: String)

    fun makeRecovery(coupleRaw: ByteArray): Recovery {
        val secret = randomCode(16)
        val token = b64url(hkdf(utf8(secret), "goodmood/recovery-auth"))
        val hash = hex(MessageDigest.getInstance("SHA-256").digest(utf8(token)))
        return Recovery(groups(secret), hash, seal(hkdf(utf8(secret), "goodmood/recovery-key"), coupleRaw))
    }

    fun recoveryToken(codeText: String): String? {
        val s = cleanCode(codeText)
        return if (s.length == 16) b64url(hkdf(utf8(s), "goodmood/recovery-auth")) else null
    }

    fun openRecoveryPayload(codeText: String, payload: String) =
        openBytes(hkdf(utf8(cleanCode(codeText)), "goodmood/recovery-key"), payload)

    fun sealEscrow(coupleRaw: ByteArray, personalRaw: ByteArray) = seal(hkdf(coupleRaw, "goodmood/escrow"), personalRaw)
    fun openEscrow(coupleRaw: ByteArray, blob: String) = openBytes(hkdf(coupleRaw, "goodmood/escrow"), blob)
}
