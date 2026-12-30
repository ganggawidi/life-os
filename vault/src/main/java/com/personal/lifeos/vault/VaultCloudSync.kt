package com.personal.lifeos.vault

import android.os.Build
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64
import org.json.JSONArray
import org.json.JSONObject

internal data class VaultCloudConfig(
    val url: String,
    val anonKey: String,
    val email: String,
    val password: String
) {
    val isConfigured: Boolean
        get() = url.isNotBlank() && anonKey.isNotBlank() && email.isNotBlank() && password.isNotBlank()
}

internal data class VaultCloudPullResult(
    val items: List<Login>,
    val updatedAtMs: Long,
    val deviceLabel: String
)

internal object VaultCloudSync {

    private fun cleanBaseUrl(raw: String): String =
        raw.trim().removeSuffix("/").removeSuffix("/rest/v1").removeSuffix("/")

    private fun loginSupabase(cfg: VaultCloudConfig): String {
        val base = cleanBaseUrl(cfg.url)
        val conn = (URL("$base/auth/v1/token?grant_type=password").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 12_000
            readTimeout = 15_000
            setRequestProperty("apikey", cfg.anonKey)
            setRequestProperty("Content-Type", "application/json")
        }
        return try {
            val payload = JSONObject()
                .put("email", cfg.email)
                .put("password", cfg.password)
                .toString()
            conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                throw IllegalStateException("Login Supabase gagal ($code).")
            }
            JSONObject(body).optString("access_token").takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("Token akses Supabase kosong.")
        } finally {
            conn.disconnect()
        }
    }

    fun pushEncryptedVault(
        cfg: VaultCloudConfig,
        logins: List<Login>,
        masterPassword: String
    ) {
        require(cfg.isConfigured) { "Sinkronisasi Cloud Supabase belum diatur di menu Sistem Life OS." }
        val token = loginSupabase(cfg)
        val encryptedBytes = VaultRecoveryKit.exportWithPasswordOnly(
            logins = logins,
            masterPassword = masterPassword
        )
        val b64 = Base64.getEncoder().encodeToString(encryptedBytes)
        val base = cleanBaseUrl(cfg.url)
        val conn = (URL("$base/rest/v1/vault_blobs?on_conflict=id").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 12_000
            readTimeout = 20_000
            setRequestProperty("apikey", cfg.anonKey)
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Prefer", "resolution=merge-duplicates,return=minimal")
        }
        try {
            val row = JSONObject()
                .put("id", "primary")
                .put("ciphertext_b64", b64)
                .put("format_version", 3)
                .put("item_count", logins.size)
                .put("updated_at", System.currentTimeMillis())
                .put("device_label", "${Build.MANUFACTURER} ${Build.MODEL}".trim())
            conn.outputStream.use { it.write(row.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code !in 200..299) {
                val errBody = conn.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                throw IllegalStateException("Gagal unggah Vault ($code). Pastikan tabel vault_blobs aktif di Supabase. $errBody".take(220))
            }
        } finally {
            conn.disconnect()
        }
    }

    fun pullEncryptedVault(
        cfg: VaultCloudConfig,
        masterPassword: String,
        legacySecretKey: String = ""
    ): VaultCloudPullResult {
        require(cfg.isConfigured) { "Sinkronisasi Cloud Supabase belum diatur di menu Sistem Life OS." }
        val token = loginSupabase(cfg)
        val base = cleanBaseUrl(cfg.url)
        val conn = (URL("$base/rest/v1/vault_blobs?id=eq.primary&select=*").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 12_000
            readTimeout = 20_000
            setRequestProperty("apikey", cfg.anonKey)
            setRequestProperty("Authorization", "Bearer $token")
        }
        try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                throw IllegalStateException("Gagal mengunduh Vault ($code).")
            }
            val arr = JSONArray(body)
            if (arr.length() == 0) {
                throw IllegalStateException("Belum ada data Vault di Cloud. Unggah dari HP terlebih dahulu.")
            }
            val row = arr.getJSONObject(0)
            val b64 = row.optString("ciphertext_b64", "")
            val bytes = Base64.getDecoder().decode(b64)
            val logins = when {
                VaultRecoveryKit.isLov3Backup(bytes) ->
                    VaultRecoveryKit.importWithPasswordOnly(bytes, masterPassword)
                VaultRecoveryKit.isLov2Backup(bytes) -> {
                    require(legacySecretKey.trim().length >= 32) {
                        "Data Cloud masih format lama (.lov2). Isi Secret Key lama sekali untuk menarik, atau Unggah Cloud baru dari HP agar selanjutnya cukup Password saja."
                    }
                    VaultRecoveryKit.importWithMasterAndSecretKey(bytes, masterPassword, legacySecretKey)
                }
                else -> throw IllegalStateException("Format data Cloud Vault tidak dikenali.")
            }
            return VaultCloudPullResult(
                items = logins,
                updatedAtMs = row.optLong("updated_at", 0L),
                deviceLabel = row.optString("device_label", "")
            )
        } finally {
            conn.disconnect()
        }
    }
}
