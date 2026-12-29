package com.personal.lifeos.vault

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONArray
import org.json.JSONObject

internal enum class VaultItemType(val key: String, val label: String) {
    LOGIN("LOGIN", "Login"),
    CARD("CARD", "Kartu"),
    NOTE("NOTE", "Catatan"),
    IDENTITY("IDENTITY", "Identitas"),
    WIFI("WIFI", "Wi-Fi");

    companion object {
        fun fromKey(raw: String?): VaultItemType =
            entries.firstOrNull { it.key.equals(raw, ignoreCase = true) } ?: LOGIN
    }
}

internal data class Login(
    val label: String,
    val username: String,
    val password: String,
    val androidTarget: AndroidTarget? = null,
    val totpSeed: String? = null,
    val itemType: VaultItemType = VaultItemType.LOGIN,
    val url: String = "",
    val notes: String = "",
    val folder: String = "Pribadi",
    val isFavorite: Boolean = false,
    val passwordHistory: List<String> = emptyList(),
    val vcJson: String = ""
)

@androidx.annotation.RequiresApi(30)
internal class VaultStore(context: Context) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "logins.v1"))
    private val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    fun read(): List<Login> {
        val bytes = try {
            file.openRead().use { input ->
                require(input.available() in 29..MAX_FILE_BYTES)
                input.readBytes()
            }
        } catch (missing: java.io.FileNotFoundException) {
            if (file.baseFile.exists()) throw missing
            return emptyList()
        }
        require(bytes[0] == FORMAT)
        val key = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
            ?: error("Vault key unavailable")
        val cipher = Cipher.getInstance(CIPHER)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes, 1, 12))
        cipher.updateAAD(byteArrayOf(FORMAT))
        val plain = cipher.doFinal(bytes, 13, bytes.size - 13)
        return try {
            decodeLogins(plain)
        } finally {
            plain.fill(0)
        }
    }

    fun restore(items: List<Login>) {
        check(read().isEmpty())
        write(items)
    }

    fun write(items: List<Login>) {
        require(items.size <= MAX_ITEMS)
        val key = keyStore.getKey(KEY_ALIAS, null) as? SecretKey ?: run {
            check(!file.baseFile.exists())
            KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
                init(KeyGenParameterSpec.Builder(
                    KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                ).setKeySize(256)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setUserAuthenticationRequired(true)
                    .setUserAuthenticationParameters(
                        15, KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL
                    )
                    .build())
            }.generateKey()
        }
        val cipher = Cipher.getInstance(CIPHER)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        check(cipher.iv.size == 12)
        cipher.updateAAD(byteArrayOf(FORMAT))
        val plain = encodeLogins(items)
        val encrypted = try {
            require(plain.size <= MAX_FILE_BYTES - 29)
            cipher.doFinal(plain)
        } finally {
            plain.fill(0)
        }
        val output = file.startWrite()
        try {
            output.write(byteArrayOf(FORMAT))
            output.write(cipher.iv)
            output.write(encrypted)
            file.finishWrite(output)
        } catch (failure: Exception) {
            file.failWrite(output)
            throw failure
        }
    }

    companion object {
        const val MAX_ITEMS = 2_000
        private const val FORMAT: Byte = 1
        private const val MAX_FILE_BYTES = 8 * 1024 * 1024
        private const val KEY_ALIAS = "lifeos-vault-preview-aes-v1"
        private const val CIPHER = "AES/GCM/NoPadding"
    }
}

private val PASSPHRASE_WORDS = listOf(
    "kopi", "hujan", "senja", "langit", "ombak", "gunung", "hutan", "bintang",
    "bulan", "angin", "pelangi", "embun", "pantai", "sungai", "batu", "daun",
    "bunga", "kayu", "api", "air", "pasir", "awan", "kilat", "badai",
    "sepeda", "kereta", "kapal", "pesawat", "jembatan", "menara", "lampu", "kunci",
    "buku", "pena", "kertas", "meja", "kursi", "pintu", "jendela", "jam",
    "kompas", "peta", "kamera", "gitar", "piano", "biola", "nada", "irama",
    "elang", "harimau", "lumba", "penyu", "rusa", "kucing", "merpati", "panda",
    "mangga", "apel", "jeruk", "pisang", "kelapa", "coklat", "madu", "teh",
    "merah", "biru", "hijau", "emas", "perak", "putih", "hitam", "ungu",
    "tenang", "cepat", "kuat", "cerah", "segar", "hangat", "indah", "bebas"
)

internal fun generatePassword(): String {
    return generateCustomPassword(length = 24, includeUpper = true, includeLower = true, includeDigits = true, includeSymbols = true)
}

internal fun generateCustomPassword(
    length: Int = 20,
    includeUpper: Boolean = true,
    includeLower: Boolean = true,
    includeDigits: Boolean = true,
    includeSymbols: Boolean = true
): String {
    val safeLen = length.coerceIn(12, 64)
    val pools = buildList {
        if (includeUpper) add("ABCDEFGHIJKLMNOPQRSTUVWXYZ")
        if (includeLower) add("abcdefghijklmnopqrstuvwxyz")
        if (includeDigits) add("0123456789")
        if (includeSymbols) add("!@#%_-+=?&*")
    }.ifEmpty { listOf("ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789") }

    val combined = pools.joinToString("")
    val random = SecureRandom()
    val chars = CharArray(safeLen)
    // Pastikan minimal 1 karakter dari tiap pool terpilih
    pools.forEachIndexed { idx, pool ->
        if (idx < safeLen) chars[idx] = pool[random.nextInt(pool.length)]
    }
    for (i in pools.size until safeLen) {
        chars[i] = combined[random.nextInt(combined.length)]
    }
    // Fisher-Yates shuffle dengan SecureRandom
    for (i in safeLen - 1 downTo 1) {
        val j = random.nextInt(i + 1)
        val tmp = chars[i]
        chars[i] = chars[j]
        chars[j] = tmp
    }
    return String(chars)
}

internal fun generatePassphrase(
    wordCount: Int = 4,
    separator: String = "-",
    includeNumber: Boolean = true
): String {
    val count = wordCount.coerceIn(3, 8)
    val random = SecureRandom()
    val words = List(count) { PASSPHRASE_WORDS[random.nextInt(PASSPHRASE_WORDS.size)] }
    val suffix = if (includeNumber) "$separator${10 + random.nextInt(90)}" else ""
    return words.joinToString(separator) + suffix
}

internal fun encodeLogins(items: List<Login>): ByteArray {
    val json = JSONArray()
    items.forEach {
        val item = JSONObject().put("label", it.label).put("username", it.username).put("password", it.password)
        it.androidTarget?.let { target ->
            item.put("package", target.packageName)
            item.put("signingSha256", target.signingSha256)
        }
        it.totpSeed?.let { seed -> item.put("totpSeed", seed) }
        if (it.itemType != VaultItemType.LOGIN) item.put("itemType", it.itemType.key)
        if (it.url.isNotBlank()) item.put("url", it.url)
        if (it.notes.isNotBlank()) item.put("notes", it.notes)
        if (it.folder.isNotBlank() && it.folder != "Pribadi") item.put("folder", it.folder)
        if (it.isFavorite) item.put("isFavorite", true)
        if (it.passwordHistory.isNotEmpty()) {
            val hist = JSONArray()
            it.passwordHistory.take(5).forEach { oldPw -> hist.put(oldPw) }
            item.put("passwordHistory", hist)
        }
        if (it.vcJson.isNotBlank()) item.put("vcJson", it.vcJson)
        json.put(item)
    }
    return json.toString().toByteArray(Charsets.UTF_8)
}

internal fun decodeLogins(plain: ByteArray): List<Login> {
    val items = JSONArray(plain.toString(Charsets.UTF_8))
    require(items.length() <= VaultStore.MAX_ITEMS)
    return List(items.length()) { index ->
        val item = items.getJSONObject(index)
        val target = if (item.has("package") && item.has("signingSha256")) {
            AndroidTarget(item.getString("package"), item.getString("signingSha256"))
        } else null
        val seed = if (item.has("totpSeed")) {
            requireNotNull(normalizeTotpSeed(item.getString("totpSeed"))).takeIf(String::isNotEmpty)
        } else null
        val histArr = item.optJSONArray("passwordHistory")
        val history = if (histArr != null) {
            List(histArr.length().coerceAtMost(5)) { i -> histArr.optString(i, "") }.filter { it.isNotEmpty() }
        } else emptyList()
        Login(
            label = item.getString("label"),
            username = item.getString("username"),
            password = item.getString("password"),
            androidTarget = target,
            totpSeed = seed,
            itemType = VaultItemType.fromKey(item.optString("itemType", "LOGIN")),
            url = item.optString("url", ""),
            notes = item.optString("notes", ""),
            folder = item.optString("folder", "Pribadi").ifBlank { "Pribadi" },
            isFavorite = item.optBoolean("isFavorite", false),
            passwordHistory = history,
            vcJson = item.optString("vcJson", "")
        )
    }
}
