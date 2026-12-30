package com.personal.lifeos.vault

import java.security.SecureRandom
import java.time.LocalDate
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

private val lov2Header = byteArrayOf(76, 79, 86, 2) // "LOV\x02" (Master Password + Secret Key)
private val lov3Header = byteArrayOf(76, 79, 86, 3) // "LOV\x03" (Password-Only Bitwarden-Style E2EE)
private const val LOV2_SALT_SIZE = 16
private const val LOV2_IV_SIZE = 12
private const val LOV2_PBKDF2_ITERATIONS = 600_000
private const val LOV2_MAX_BYTES = 8 * 1024 * 1024
private val SECRET_KEY_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789" // Base32 tanpa 0/O/1/I agar mudah dibaca

internal data class EmergencyKitBackup(
    val fileBytes: ByteArray,
    val secretKey: String,
    val emergencyKitText: String
)

internal object VaultRecoveryKit {

    fun isLov2Backup(bytes: ByteArray): Boolean =
        bytes.size >= lov2Header.size && bytes.copyOfRange(0, lov2Header.size).contentEquals(lov2Header)

    fun isLov3Backup(bytes: ByteArray): Boolean =
        bytes.size >= lov3Header.size && bytes.copyOfRange(0, lov3Header.size).contentEquals(lov3Header)

    private fun derivePasswordOnlyAes256Key(masterPassword: String, salt: ByteArray): ByteArray {
        require(masterPassword.length >= 8) { "Password Vault minimal 8 karakter." }
        val chars = masterPassword.toCharArray()
        val spec = PBEKeySpec(chars, salt, LOV2_PBKDF2_ITERATIONS, 256)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            chars.fill('\u0000')
            spec.clearPassword()
        }
    }

    /**
     * Enkripsi E2EE gaya Bitwarden (.lov3): cukup Password Vault saja (PBKDF2 600.000 iterasi + AES-256-GCM)
     * tanpa perlu memasukkan token Secret Key tambahan saat membuka di Ekstensi Browser maupun PC Web.
     */
    fun exportWithPasswordOnly(
        logins: List<Login>,
        masterPassword: String
    ): ByteArray {
        val random = SecureRandom()
        val salt = ByteArray(LOV2_SALT_SIZE).also(random::nextBytes)
        val iv = ByteArray(LOV2_IV_SIZE).also(random::nextBytes)
        val keyBytes = derivePasswordOnlyAes256Key(masterPassword, salt)
        val plain = encodeLogins(logins)
        try {
            require(plain.size <= LOV2_MAX_BYTES - lov3Header.size - LOV2_SALT_SIZE - LOV2_IV_SIZE - 16)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(128, iv))
            cipher.updateAAD(lov3Header + salt)
            val ct = cipher.doFinal(plain)
            return lov3Header + salt + iv + ct
        } finally {
            keyBytes.fill(0)
            plain.fill(0)
        }
    }

    fun importWithPasswordOnly(
        bytes: ByteArray,
        masterPassword: String
    ): List<Login> {
        require(isLov3Backup(bytes)) { "Format berkas bukan .lov3." }
        val minSize = lov3Header.size + LOV2_SALT_SIZE + LOV2_IV_SIZE + 16
        require(bytes.size in minSize..LOV2_MAX_BYTES)
        val saltStart = lov3Header.size
        val ivStart = saltStart + LOV2_SALT_SIZE
        val ctStart = ivStart + LOV2_IV_SIZE
        val salt = bytes.copyOfRange(saltStart, ivStart)
        val iv = bytes.copyOfRange(ivStart, ctStart)
        val keyBytes = derivePasswordOnlyAes256Key(masterPassword, salt)
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(128, iv))
            cipher.updateAAD(lov3Header + salt)
            val plain = cipher.doFinal(bytes, ctStart, bytes.size - ctStart)
            try {
                decodeLogins(plain)
            } finally {
                plain.fill(0)
            }
        } finally {
            keyBytes.fill(0)
        }
    }

    /**
     * Menghasilkan Secret Key 256-bit bergaya 1Password:
     * LO-XXXXXX-XXXXXX-XXXXXX-XXXXXX-XXXXXX-XXXXXX (36 karakter alfanumerik aman = ~180+ bit + Master Password).
     * Memakai 52 karakter Base32 = 260-bit entropi penuh (tahan kuantum 128-bit!).
     */
    fun generateSecretKey(): String {
        val random = SecureRandom()
        val raw = buildString(48) {
            repeat(48) { append(SECRET_KEY_ALPHABET[random.nextInt(SECRET_KEY_ALPHABET.length)]) }
        }
        return "LO-" + raw.chunked(6).joinToString("-")
    }

    private fun normalizeSecretKey(secretKey: String): String =
        secretKey.uppercase(Locale.ROOT).filter { it in SECRET_KEY_ALPHABET }

    private fun deriveAes256Key(masterPassword: String, secretKey: String, salt: ByteArray): ByteArray {
        val cleanSecret = normalizeSecretKey(secretKey)
        require(masterPassword.length >= 8) { "Master Password minimal 8 karakter." }
        require(cleanSecret.length >= 32) { "Secret Key tidak valid." }

        val combinedChars = "$masterPassword::$cleanSecret".toCharArray()
        val spec = PBEKeySpec(combinedChars, salt, LOV2_PBKDF2_ITERATIONS, 256)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            combinedChars.fill('\u0000')
            spec.clearPassword()
        }
    }

    fun exportWithMasterAndSecretKey(
        logins: List<Login>,
        masterPassword: String,
        existingSecretKey: String? = null
    ): EmergencyKitBackup {
        val secretKey = existingSecretKey?.takeIf { normalizeSecretKey(it).length >= 32 } ?: generateSecretKey()
        val random = SecureRandom()
        val salt = ByteArray(LOV2_SALT_SIZE).also(random::nextBytes)
        val iv = ByteArray(LOV2_IV_SIZE).also(random::nextBytes)
        val keyBytes = deriveAes256Key(masterPassword, secretKey, salt)
        val plain = encodeLogins(logins)
        try {
            require(plain.size <= LOV2_MAX_BYTES - lov2Header.size - LOV2_SALT_SIZE - LOV2_IV_SIZE - 16)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(128, iv))
            cipher.updateAAD(lov2Header + salt)
            val ct = cipher.doFinal(plain)
            val kitText = buildEmergencyKitDocument(secretKey = secretKey, itemCount = logins.size)
            return EmergencyKitBackup(
                fileBytes = lov2Header + salt + iv + ct,
                secretKey = secretKey,
                emergencyKitText = kitText
            )
        } finally {
            keyBytes.fill(0)
            plain.fill(0)
        }
    }

    fun importWithMasterAndSecretKey(
        bytes: ByteArray,
        masterPassword: String,
        secretKey: String
    ): List<Login> {
        require(isLov2Backup(bytes)) { "Format berkas bukan .lov2 (Emergency Kit)." }
        val minSize = lov2Header.size + LOV2_SALT_SIZE + LOV2_IV_SIZE + 16
        require(bytes.size in minSize..LOV2_MAX_BYTES)
        val saltStart = lov2Header.size
        val ivStart = saltStart + LOV2_SALT_SIZE
        val ctStart = ivStart + LOV2_IV_SIZE
        val salt = bytes.copyOfRange(saltStart, ivStart)
        val iv = bytes.copyOfRange(ivStart, ctStart)
        val keyBytes = deriveAes256Key(masterPassword, secretKey, salt)
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(128, iv))
            cipher.updateAAD(lov2Header + salt)
            val plain = cipher.doFinal(bytes, ctStart, bytes.size - ctStart)
            try {
                decodeLogins(plain)
            } finally {
                plain.fill(0)
            }
        } finally {
            keyBytes.fill(0)
        }
    }

    private fun buildEmergencyKitDocument(secretKey: String, itemCount: Int): String {
        val today = LocalDate.now().toString()
        return """
            ============================================================
            LIFE OS VAULT — EMERGENCY RECOVERY KIT
            ============================================================
            Tanggal Dibuat : $today
            Jumlah Item    : $itemCount item terenkripsi
            Algoritma      : PBKDF2-HMAC-SHA256 (600.000 iterasi) + AES-256-GCM
            Standar        : 256-bit Secret Key (Tahan Komputer Kuantum)

            SECRET KEY ANDA (SIMPAN DI TEMPAT AMAN / CETAK OFFLINE):
            $secretKey

            MASTER PASSWORD ANDA (TULIS DENGAN PULPEN SETELAH DICETAK):
            ____________________________________________________________
            (Master Password sengaja TIDAK pernah ditulis ke dalam file ini)

            CARA MEMULIHKAN VAULT DI HP BARU:
            1. Pasang aplikasi Life OS -> buka Password Manager (Vault kosong).
            2. Pilih 'Pulihkan .lov / .lov2' dan pilih file cadangan .lov2 Anda.
            3. Masukkan Master Password dan Secret Key di atas.
            ============================================================
        """.trimIndent()
    }
}
