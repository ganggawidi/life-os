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

internal data class Login(val label: String, val username: String, val password: String, val androidTarget: AndroidTarget? = null, val totpSeed: String? = null)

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
        const val MAX_ITEMS = 100
        private const val FORMAT: Byte = 1
        private const val MAX_FILE_BYTES = 2 * 1024 * 1024
        private const val KEY_ALIAS = "lifeos-vault-preview-aes-v1"
        private const val CIPHER = "AES/GCM/NoPadding"
    }
}

internal fun generatePassword(): String {
    val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789!@#%_-"
    val random = SecureRandom()
    return buildString(24) { repeat(24) { append(alphabet[random.nextInt(alphabet.length)]) } }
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
        Login(item.getString("label"), item.getString("username"), item.getString("password"), target, seed)
    }
}
