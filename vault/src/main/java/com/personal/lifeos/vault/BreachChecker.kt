package com.personal.lifeos.vault

import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale

internal object BreachChecker {

    internal fun sha1HexUpper(password: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(password.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02X".format(Locale.ROOT, it.toInt() and 0xff) }
    }

    internal fun parseRangeResponse(responseBody: String, suffixUpper: String): Int {
        for (line in responseBody.lineSequence()) {
            val sep = line.indexOf(':')
            if (sep <= 0) continue
            val candidate = line.substring(0, sep).trim().uppercase(Locale.ROOT)
            if (candidate == suffixUpper) {
                return line.substring(sep + 1).trim().toIntOrNull() ?: 0
            }
        }
        return 0
    }

    /**
     * Memeriksa kebocoran sandi dengan protokol k-Anonymity Have I Been Pwned:
     * HANYA 5 karakter pertama hash SHA-1 yang dikirim ke server; sandi asli & 35 karakter sisanya
     * tetap berada 100% lokal di HP Anda.
     */
    fun checkPasswordBreachCount(password: String): Int {
        if (password.isEmpty()) return 0
        val fullHash = sha1HexUpper(password)
        val prefix = fullHash.substring(0, 5)
        val suffix = fullHash.substring(5)

        val conn = (URL("https://api.pwnedpasswords.com/range/$prefix").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8_000
            readTimeout = 8_000
            setRequestProperty("Add-Padding", "true")
            setRequestProperty("User-Agent", "LifeOS-Vault-Android")
        }
        return try {
            val code = conn.responseCode
            if (code != 200) error("HTTP $code")
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            parseRangeResponse(body, suffix)
        } finally {
            conn.disconnect()
        }
    }

    /**
     * Memeriksa seluruh akun Login unik (deduplikasi hash prefix agar hemat & cepat).
     * Mengembalikan map index Login -> jumlah kebocoran (> 0 artinya pernah bocor).
     */
    fun auditAllLogins(logins: List<Login>): Map<Int, Int> {
        val cacheByPassword = mutableMapOf<String, Int>()
        val results = mutableMapOf<Int, Int>()
        logins.forEachIndexed { idx, login ->
            if (login.itemType == VaultItemType.LOGIN && login.password.isNotEmpty()) {
                val count = cacheByPassword.getOrPut(login.password) {
                    checkPasswordBreachCount(login.password)
                }
                if (count > 0) results[idx] = count
            }
        }
        return results
    }
}
