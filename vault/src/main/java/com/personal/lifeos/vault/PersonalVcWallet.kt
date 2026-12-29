package com.personal.lifeos.vault

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

internal enum class VcCardTemplate(
    val code: String,
    val vcType: String,
    val displayName: String,
    val defaultIssuer: String,
    val accentHexLight: Long,
    val accentHexDark: Long,
    val defaultClaims: List<Triple<String, String, Boolean>> // key, label, sensitive
) {
    KTP(
        code = "KTP",
        vcType = "IdentitasKependudukan",
        displayName = "e-KTP (Kartu Tanda Penduduk)",
        defaultIssuer = "Ditjen Dukcapil",
        accentHexLight = 0xFF0284C7,
        accentHexDark = 0xFF0369A1,
        defaultClaims = listOf(
            Triple("nik", "NIK (16 Digit)", true),
            Triple("nama", "Nama Lengkap", false),
            Triple("ttl", "Tempat / Tgl Lahir", false),
            Triple("jenis_kelamin", "Jenis Kelamin", false),
            Triple("gol_darah", "Golongan Darah", false),
            Triple("alamat", "Alamat", true),
            Triple("rt_rw", "RT / RW", false),
            Triple("kel_desa", "Kel / Desa", false),
            Triple("kecamatan", "Kecamatan", false),
            Triple("agama", "Agama", false),
            Triple("status_perkawinan", "Status Perkawinan", false),
            Triple("pekerjaan", "Pekerjaan", false),
            Triple("kewarganegaraan", "Kewarganegaraan", false)
        )
    ),
    KARTU_ASN(
        code = "KARTU_ASN",
        vcType = "KartuPegawaiASN",
        displayName = "Kartu Pegawai ASN Digital",
        defaultIssuer = "BKN / Instansi",
        accentHexLight = 0xFF1E3A8A,
        accentHexDark = 0xFF1E40AF,
        defaultClaims = listOf(
            Triple("nip", "NIP (18 Digit)", true),
            Triple("nama", "Nama Lengkap", false),
            Triple("jabatan", "Jabatan", false),
            Triple("instansi", "Instansi / Unit Kerja", false),
            Triple("golongan", "Pangkat / Golongan", false),
            Triple("status", "Kedudukan / Status", false)
        )
    ),
    BPJS_KIS(
        code = "BPJS_KIS",
        vcType = "KartuIndonesiaSehat",
        displayName = "BPJS Kesehatan / KIS",
        defaultIssuer = "BPJS Kesehatan",
        accentHexLight = 0xFF059669,
        accentHexDark = 0xFF047857,
        defaultClaims = listOf(
            Triple("no_kartu", "Nomor Kartu (13 Digit)", true),
            Triple("nama", "Nama Peserta", false),
            Triple("nik", "NIK", true),
            Triple("tgl_lahir", "Tanggal Lahir", false),
            Triple("alamat", "Alamat", true),
            Triple("faskes", "Faskes Tingkat I", false),
            Triple("kelas", "Kelas Rawat", false)
        )
    ),
    SIM(
        code = "SIM",
        vcType = "SuratIzinMengemudi",
        displayName = "SIM (Surat Izin Mengemudi)",
        defaultIssuer = "Korlantas Polri",
        accentHexLight = 0xFF334155,
        accentHexDark = 0xFF1E293B,
        defaultClaims = listOf(
            Triple("no_sim", "Nomor SIM", true),
            Triple("gol_sim", "Golongan SIM (A/B1/B2/C/D)", false),
            Triple("nama", "Nama Pemegang", false),
            Triple("ttl", "Tempat / Tgl Lahir", false),
            Triple("gol_darah", "Gol. Darah & Kelamin", false),
            Triple("alamat", "Alamat", true),
            Triple("pekerjaan", "Pekerjaan", false),
            Triple("polda", "Polda / Wilayah Penerbit", false)
        )
    ),
    PASPOR(
        code = "PASPOR",
        vcType = "PasporRI",
        displayName = "Paspor Republik Indonesia",
        defaultIssuer = "Ditjen Imigrasi",
        accentHexLight = 0xFF0F766E,
        accentHexDark = 0xFF115E59,
        defaultClaims = listOf(
            Triple("no_paspor", "Nomor Paspor", true),
            Triple("nama", "Nama Lengkap", false),
            Triple("kewarganegaraan", "Kewarganegaraan", false),
            Triple("tgl_lahir", "Tanggal Lahir", false),
            Triple("tempat_lahir", "Tempat Lahir", false),
            Triple("jenis_kelamin", "Jenis Kelamin", false),
            Triple("tgl_terbit", "Tanggal Pengeluaran", false),
            Triple("kantor", "Kantor Penerbit", false)
        )
    ),
    NPWP(
        code = "NPWP",
        vcType = "IdentitasPajakNPWP",
        displayName = "NPWP / Identitas Pajak",
        defaultIssuer = "Ditjen Pajak (DJP)",
        accentHexLight = 0xFFB45309,
        accentHexDark = 0xFF92400E,
        defaultClaims = listOf(
            Triple("npwp", "NPWP (15 / 16 Digit)", true),
            Triple("nitku", "NITKU", false),
            Triple("nama", "Nama Wajib Pajak", false),
            Triple("nik", "NIK", true),
            Triple("alamat", "Alamat", true),
            Triple("kpp", "KPP Terdaftar", false),
            Triple("tgl_terdaftar", "Tanggal Terdaftar", false)
        )
    ),
    IJAZAH(
        code = "IJAZAH",
        vcType = "IjazahSertifikat",
        displayName = "Ijazah / Sertifikat Kompetensi",
        defaultIssuer = "Perguruan Tinggi / Lembaga",
        accentHexLight = 0xFF6D28D9,
        accentHexDark = 0xFF5B21B6,
        defaultClaims = listOf(
            Triple("no_ijazah", "Nomor Ijazah / Sertifikat", true),
            Triple("nama", "Nama Pemilik", false),
            Triple("institusi", "Institusi Penerbit", false),
            Triple("prodi", "Program Studi / Gelar", false),
            Triple("tahun", "Tahun Lulus / Terbit", false)
        )
    ),
    KARTU_ATM(
        code = "KARTU_ATM",
        vcType = "KartuBankATM",
        displayName = "Kartu ATM / Debit / Kredit",
        defaultIssuer = "Bank Penerbit",
        accentHexLight = 0xFF0F172A,
        accentHexDark = 0xFF1E293B,
        defaultClaims = listOf(
            Triple("no_kartu", "Nomor Kartu (16 Digit)", true),
            Triple("nama_bank", "Nama Bank / Dompet", false),
            Triple("jaringan", "Jaringan (Visa/Mastercard/GPN)", false),
            Triple("berlaku", "Masa Berlaku (MM/YY)", false),
            Triple("cvv", "CVV / CVC", true),
            Triple("pin", "PIN ATM (Opsional)", true),
            Triple("nama_pemegang", "Nama Pemegang", false),
            Triple("linked_wallet_id", "Tautan Dompet Keuangan (misal: mybca, brimo, jago)", false)
        )
    ),
    CUSTOM_VC(
        code = "CUSTOM_VC",
        vcType = "PersonalIdentityCredential",
        displayName = "Kartu Identitas Kustom / VC",
        defaultIssuer = "Self-Issued Personal DID",
        accentHexLight = 0xFF27272A,
        accentHexDark = 0xFF18181B,
        defaultClaims = listOf(
            Triple("id_number", "Nomor Identitas", true),
            Triple("nama", "Nama Lengkap", false),
            Triple("keterangan", "Keterangan", false)
        )
    );

    companion object {
        fun fromCode(raw: String?): VcCardTemplate =
            entries.firstOrNull { it.code.equals(raw, ignoreCase = true) || it.vcType.equals(raw, ignoreCase = true) }
                ?: CUSTOM_VC
    }
}

internal data class VcClaim(
    val key: String,
    val label: String,
    val value: String,
    val sensitive: Boolean = false,
    val salt: String = generateSaltB64()
) {
    fun sdJwtDigestHex(): String {
        val raw = "[\"$salt\",\"$key\",\"$value\"]"
        val hash = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(StandardCharsets.UTF_8))
        return hash.joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }
}

internal data class VcAuditLog(
    val timestampMs: Long,
    val action: String,          // "COPY_CLAIM", "SELECTIVE_VP", "VIEW_PHOTO", "CREATED"
    val recipientOrNote: String,
    val disclosedLabels: List<String>
)

internal data class PersonalVerifiableCredential(
    val id: String = "urn:uuid:${UUID.randomUUID()}",
    val template: VcCardTemplate,
    val cardTitle: String,
    val issuerName: String,
    val issuerDid: String,
    val holderDid: String,
    val validFromIso: String,
    val validUntilIso: String,   // Kosong = Seumur Hidup
    val status: String = "ACTIVE", // ACTIVE, EXPIRED, ARCHIVED
    val claims: List<VcClaim>,
    val photoJpegBase64: String = "",
    val proofType: String = "DataIntegrityProof",
    val cryptosuite: String = "ecdsa-p256-sha256",
    val proofCreatedIso: String = "",
    val proofValueB64: String = "",
    val auditTrail: List<VcAuditLog> = emptyList()
)

internal data class HolderDidInfo(
    val did: String,
    val keyFingerprint: String,
    val securityHardwareLabel: String
)

private fun generateSaltB64(): String {
    val b = ByteArray(12)
    SecureRandom().nextBytes(b)
    return Base64.getUrlEncoder().withoutPadding().encodeToString(b)
}

internal object PersonalVcWallet {

    private const val DID_KEY_ALIAS = "lifeos-personal-vc-holder-p256-v1"

    /**
     * Menyamarkan nomor identitas sensitif seperti halaman 17 dokumen BLPID:
     * "3671011707010004" -> "3671 •••• •••• 0004"
     */
    fun maskIdentifier(raw: String): String {
        val clean = raw.trim()
        if (clean.isBlank()) return "•••• ••••"
        if (clean.length <= 6) return "•••• ${clean.takeLast(2)}"
        val head = clean.take(4)
        val tail = clean.takeLast(4)
        return "$head •••• •••• $tail"
    }

    /**
     * Memeriksa masa berlaku kartu (Aktif / Segera Habis <= 30 hari / Kedaluwarsa).
     */
    fun evaluateValidityBadge(validUntilIso: String, status: String): Pair<String, Boolean> {
        if (status.equals("ARCHIVED", ignoreCase = true)) return "Diarsipkan" to false
        if (validUntilIso.isBlank()) return "Aktif · Seumur Hidup" to true
        return runCatching {
            val exp = LocalDate.parse(validUntilIso.take(10))
            val today = LocalDate.now()
            when {
                exp.isBefore(today) -> "Kedaluwarsa ($validUntilIso)" to false
                !exp.isAfter(today.plusDays(30)) -> "Segera Habis ($validUntilIso)" to true
                else -> "Aktif s/d $validUntilIso" to true
            }
        }.getOrDefault("Aktif" to true)
    }

    /**
     * Mengambil atau membangkitkan pasangan kunci ECDSA P-256 di Hardware StrongBox / TEE Android Keystore
     * untuk membentuk Personal Holder DID (did:key:...).
     */
    fun getOrCreateHolderDid(): HolderDidInfo {
        return runCatching {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            if (!ks.containsAlias(DID_KEY_ALIAS)) {
                generateHardwareEcKeyPair()
            }
            val entry = ks.getEntry(DID_KEY_ALIAS, null) as KeyStore.PrivateKeyEntry
            val pubBytes = entry.certificate.publicKey.encoded
            val digest = MessageDigest.getInstance("SHA-256").digest(pubBytes)
            val didSuffix = Base64.getUrlEncoder().withoutPadding().encodeToString(digest.copyOfRange(0, 20))
            val fp = digest.copyOfRange(0, 8).joinToString(":") { "%02X".format(it.toInt() and 0xff) }

            val hwLabel = runCatching {
                val factory = KeyFactory.getInstance(entry.privateKey.algorithm, "AndroidKeyStore")
                val keyInfo = factory.getKeySpec(entry.privateKey, KeyInfo::class.java)
                when {
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                        keyInfo.securityLevel == KeyProperties.SECURITY_LEVEL_STRONGBOX ->
                        "StrongBox Hardware Chip (ECDSA P-256)"
                    keyInfo.isInsideSecureHardware ->
                        "TEE Hardware Keystore (ECDSA P-256)"
                    else -> "Android Keystore (ECDSA P-256)"
                }
            }.getOrDefault("Android Keystore (ECDSA P-256)")

            HolderDidInfo(
                did = "did:key:zDna$didSuffix",
                keyFingerprint = fp,
                securityHardwareLabel = hwLabel
            )
        }.getOrElse {
            // Fallback untuk lingkungan unit test JVM non-Android
            HolderDidInfo(
                did = "did:key:zDnaLocalPersonalHolder",
                keyFingerprint = "LOCAL-JVM",
                securityHardwareLabel = "JVM Local Key"
            )
        }
    }

    private fun generateHardwareEcKeyPair(): KeyPair {
        val kpg = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val strongBoxAttempt = runCatching {
                kpg.initialize(
                    KeyGenParameterSpec.Builder(
                        DID_KEY_ALIAS,
                        KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY
                    )
                        .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                        .setDigests(KeyProperties.DIGEST_SHA256)
                        .setIsStrongBoxBacked(true)
                        .build()
                )
                kpg.generateKeyPair()
            }
            if (strongBoxAttempt.isSuccess) return strongBoxAttempt.getOrThrow()
        }
        kpg.initialize(
            KeyGenParameterSpec.Builder(
                DID_KEY_ALIAS,
                KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY
            )
                .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                .setDigests(KeyProperties.DIGEST_SHA256)
                .build()
        )
        return kpg.generateKeyPair()
    }

    /**
     * Membuat payload kanonik untuk ditandatangani (menjamin integritas atribut & metadata VC).
     */
    internal fun canonicalSigningPayload(vc: PersonalVerifiableCredential): ByteArray {
        val sb = StringBuilder()
        sb.append(vc.id).append('|')
        sb.append(vc.template.vcType).append('|')
        sb.append(vc.cardTitle).append('|')
        sb.append(vc.issuerName).append('|')
        sb.append(vc.validFromIso).append('|')
        sb.append(vc.validUntilIso).append('|')
        vc.claims.forEach { c ->
            sb.append(c.key).append('=').append(c.value).append('#').append(c.salt).append(';')
        }
        if (vc.photoJpegBase64.isNotBlank()) {
            val photoHash = MessageDigest.getInstance("SHA-256")
                .digest(vc.photoJpegBase64.toByteArray(StandardCharsets.UTF_8))
                .joinToString("") { "%02x".format(it.toInt() and 0xff) }
            sb.append("photoSha256=").append(photoHash)
        }
        return sb.toString().toByteArray(StandardCharsets.UTF_8)
    }

    /**
     * Menandatangani VC menggunakan kunci ECDSA P-256 di StrongBox / TEE (atau SHA-256 seal di JVM test).
     */
    fun signCredential(vc: PersonalVerifiableCredential): PersonalVerifiableCredential {
        val didInfo = getOrCreateHolderDid()
        val nowIso = Instant.now().toString()
        val unsigned = vc.copy(
            holderDid = didInfo.did,
            issuerDid = vc.issuerDid.ifBlank { didInfo.did },
            proofCreatedIso = nowIso
        )
        val payload = canonicalSigningPayload(unsigned)

        val sigPair = runCatching {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            val priv = (ks.getEntry(DID_KEY_ALIAS, null) as KeyStore.PrivateKeyEntry).privateKey
            val sig = Signature.getInstance("SHA256withECDSA")
            sig.initSign(priv)
            sig.update(payload)
            "ecdsa-p256-sha256" to Base64.getUrlEncoder().withoutPadding().encodeToString(sig.sign())
        }.getOrElse {
            val digest = MessageDigest.getInstance("SHA-256").digest(payload)
            "sha256-integrity-seal" to Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
        }

        return unsigned.copy(
            cryptosuite = sigPair.first,
            proofValueB64 = sigPair.second
        )
    }

    /**
     * Memverifikasi tanda tangan digital VC untuk memastikan data kartu tidak pernah dimanipulasi (Tamper-Evident).
     */
    fun verifyCredentialIntegrity(vc: PersonalVerifiableCredential): Boolean {
        if (vc.proofValueB64.isBlank()) return false
        val payload = canonicalSigningPayload(vc)
        return if (vc.cryptosuite == "ecdsa-p256-sha256") {
            runCatching {
                val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
                val cert = (ks.getEntry(DID_KEY_ALIAS, null) as KeyStore.PrivateKeyEntry).certificate
                val sig = Signature.getInstance("SHA256withECDSA")
                sig.initVerify(cert.publicKey)
                sig.update(payload)
                sig.verify(Base64.getUrlDecoder().decode(vc.proofValueB64))
            }.getOrDefault(false)
        } else {
            val expected = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(MessageDigest.getInstance("SHA-256").digest(payload))
            expected == vc.proofValueB64
        }
    }

    /**
     * Membuat paket Selective Disclosure Verifiable Presentation (W3C VP + SD-JWT Hash)
     * yang HANYA membuka atribut yang dicentang pengguna!
     */
    fun buildSelectivePresentationJson(
        vc: PersonalVerifiableCredential,
        selectedKeys: Set<String>,
        verifierOrPurpose: String
    ): String {
        val disclosedObj = JSONObject()
        val blindedDigests = JSONArray()
        vc.claims.forEach { c ->
            if (c.key in selectedKeys) {
                disclosedObj.put(c.label, c.value)
            } else {
                blindedDigests.put(c.sdJwtDigestHex())
            }
        }
        val nowIso = Instant.now().toString()
        val vpCore = JSONObject()
            .put("@context", JSONArray().put("https://www.w3.org/ns/credentials/v2"))
            .put("type", JSONArray().put("VerifiablePresentation").put("SelectiveDisclosureVP"))
            .put("holder", vc.holderDid)
            .put("credentialType", vc.template.vcType)
            .put("cardTitle", vc.cardTitle)
            .put("purpose", verifierOrPurpose.ifBlank { "Verifikasi Pribadi" })
            .put("presentedAt", nowIso)
            .put("disclosedAttributes", disclosedObj)
            .put("undisclosedCount", blindedDigests.length())
            .put("_sd_blinded", blindedDigests)

        val vpBytes = vpCore.toString().toByteArray(StandardCharsets.UTF_8)
        val vpSig = runCatching {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            val priv = (ks.getEntry(DID_KEY_ALIAS, null) as KeyStore.PrivateKeyEntry).privateKey
            val sig = Signature.getInstance("SHA256withECDSA")
            sig.initSign(priv)
            sig.update(vpBytes)
            Base64.getUrlEncoder().withoutPadding().encodeToString(sig.sign())
        }.getOrElse {
            Base64.getUrlEncoder().withoutPadding()
                .encodeToString(MessageDigest.getInstance("SHA-256").digest(vpBytes))
        }

        vpCore.put(
            "proof",
            JSONObject()
                .put("type", "DataIntegrityProof")
                .put("cryptosuite", vc.cryptosuite)
                .put("verificationMethod", vc.holderDid)
                .put("created", nowIso)
                .put("proofValue", vpSig)
        )
        return vpCore.toString()
    }

    /**
     * Serialisasi ke W3C Verifiable Credential JSON lengkap (+ SD-JWT digests + Audit Trail + Foto terenkripsi).
     */
    fun encodeToJson(vc: PersonalVerifiableCredential): String {
        val claimsArr = JSONArray()
        val sdArr = JSONArray()
        vc.claims.forEach { c ->
            claimsArr.put(
                JSONObject()
                    .put("key", c.key)
                    .put("label", c.label)
                    .put("value", c.value)
                    .put("sensitive", c.sensitive)
                    .put("salt", c.salt)
            )
            sdArr.put(c.sdJwtDigestHex())
        }
        val auditArr = JSONArray()
        vc.auditTrail.take(40).forEach { log ->
            auditArr.put(
                JSONObject()
                    .put("ts", log.timestampMs)
                    .put("action", log.action)
                    .put("note", log.recipientOrNote)
                    .put("disclosed", JSONArray(log.disclosedLabels))
            )
        }

        return JSONObject()
            .put("@context", JSONArray().put("https://www.w3.org/ns/credentials/v2"))
            .put("id", vc.id)
            .put("template", vc.template.code)
            .put("type", JSONArray().put("VerifiableCredential").put(vc.template.vcType))
            .put("cardTitle", vc.cardTitle)
            .put("issuer", JSONObject().put("id", vc.issuerDid).put("name", vc.issuerName))
            .put("holder", vc.holderDid)
            .put("validFrom", vc.validFromIso)
            .put("validUntil", vc.validUntilIso)
            .put("credentialStatus", vc.status)
            .put(
                "credentialSubject",
                JSONObject()
                    .put("id", vc.holderDid)
                    .put("claims", claimsArr)
                    .put("_sd", sdArr)
            )
            .put("photoJpegBase64", vc.photoJpegBase64)
            .put(
                "proof",
                JSONObject()
                    .put("type", vc.proofType)
                    .put("cryptosuite", vc.cryptosuite)
                    .put("verificationMethod", vc.holderDid)
                    .put("created", vc.proofCreatedIso)
                    .put("proofValue", vc.proofValueB64)
            )
            .put("localAuditTrail", auditArr)
            .toString()
    }

    /**
     * Membaca W3C VC JSON (baik format internal Life OS maupun W3C VC JSON eksternal dari QR/file!).
     */
    fun decodeFromJsonOrMigrateLegacy(login: Login): PersonalVerifiableCredential {
        if (login.vcJson.isNotBlank()) {
            runCatching { return parseStandardOrInternalVcJson(login.vcJson) }.getOrNull()?.let { return it }
        }
        // Migrasi otomatis item IDENTITY atau CARD lama menjadi format W3C VC tanpa kehilangan data
        val did = getOrCreateHolderDid().did
        if (login.itemType == VaultItemType.CARD) {
            val cardClaims = mutableListOf<VcClaim>()
            if (login.username.isNotBlank()) {
                cardClaims.add(VcClaim("no_kartu", "Nomor Kartu (16 Digit)", login.username, sensitive = true))
            }
            cardClaims.add(VcClaim("nama_bank", "Nama Bank / Dompet", login.label.ifBlank { "Bank" }, sensitive = false))
            if (login.password.isNotBlank()) {
                val isExp = login.password.contains("/") && login.password.length <= 7
                cardClaims.add(
                    VcClaim(
                        key = if (isExp) "berlaku" else "cvv",
                        label = if (isExp) "Masa Berlaku (MM/YY)" else "CVV / PIN",
                        value = login.password,
                        sensitive = !isExp
                    )
                )
            }
            if (login.notes.isNotBlank()) {
                cardClaims.add(VcClaim("catatan", "Catatan Kartu", login.notes, sensitive = false))
            }
            return signCredential(
                PersonalVerifiableCredential(
                    template = VcCardTemplate.KARTU_ATM,
                    cardTitle = login.label.ifBlank { "Kartu ATM / Bank" },
                    issuerName = login.label.ifBlank { "Bank Penerbit" },
                    issuerDid = did,
                    holderDid = did,
                    validFromIso = LocalDate.now().toString(),
                    validUntilIso = "",
                    claims = cardClaims
                )
            )
        }
        val claims = mutableListOf<VcClaim>()
        if (login.username.isNotBlank()) {
            claims.add(VcClaim("id_number", "Nomor Identitas", login.username, sensitive = true))
        }
        if (login.notes.isNotBlank()) {
            login.notes.lines().filter { it.isNotBlank() }.forEachIndexed { i, line ->
                val sep = line.indexOf(':')
                if (sep > 0) {
                    val k = line.substring(0, sep).trim()
                    val v = line.substring(sep + 1).trim()
                    claims.add(VcClaim("attr_$i", k, v, sensitive = false))
                } else {
                    claims.add(VcClaim("note_$i", "Catatan ${i + 1}", line.trim(), sensitive = false))
                }
            }
        }
        return signCredential(
            PersonalVerifiableCredential(
                template = VcCardTemplate.CUSTOM_VC,
                cardTitle = login.label.ifBlank { "Kartu Identitas" },
                issuerName = "Arsip Pribadi",
                issuerDid = did,
                holderDid = did,
                validFromIso = LocalDate.now().toString(),
                validUntilIso = "",
                claims = claims
            )
        )
    }

    fun parseStandardOrInternalVcJson(rawJson: String): PersonalVerifiableCredential {
        val obj = JSONObject(rawJson.trim())
        val typesArr = obj.optJSONArray("type")
        val typeHint = obj.optString("template").ifBlank {
            typesArr?.let { arr ->
                (0 until arr.length()).map { arr.optString(it) }.firstOrNull { it != "VerifiableCredential" }
            }.orEmpty()
        }
        val template = VcCardTemplate.fromCode(typeHint)

        val issuerVal = obj.opt("issuer")
        val (issuerDid, issuerName) = when (issuerVal) {
            is JSONObject -> issuerVal.optString("id") to issuerVal.optString("name", template.defaultIssuer)
            is String -> issuerVal to issuerVal
            else -> "" to template.defaultIssuer
        }

        val subj = obj.optJSONObject("credentialSubject") ?: JSONObject()
        val claims = mutableListOf<VcClaim>()
        val claimsArr = subj.optJSONArray("claims")
        if (claimsArr != null) {
            for (i in 0 until claimsArr.length()) {
                val c = claimsArr.optJSONObject(i) ?: continue
                claims.add(
                    VcClaim(
                        key = c.optString("key", "claim_$i"),
                        label = c.optString("label", c.optString("key", "Atribut")),
                        value = c.optString("value", ""),
                        sensitive = c.optBoolean("sensitive", false),
                        salt = c.optString("salt", generateSaltB64())
                    )
                )
            }
        } else {
            // W3C VC JSON eksternal standar (misal contoh Hal. 22: credentialSubject: {"nama": "...", "nip": "..."})
            val keys = subj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                if (k == "id" || k == "_sd") continue
                val v = subj.opt(k)?.toString().orEmpty()
                if (v.isNotBlank()) {
                    val isSens = k.lowercase() in setOf("nik", "nip", "ssn", "npwp", "no_sim", "no_paspor", "alamat")
                    claims.add(
                        VcClaim(
                            key = k,
                            label = k.replace('_', ' ').replaceFirstChar { it.uppercase() },
                            value = v,
                            sensitive = isSens
                        )
                    )
                }
            }
        }

        val proofObj = obj.optJSONObject("proof")
        val auditArr = obj.optJSONArray("localAuditTrail")
        val audits = mutableListOf<VcAuditLog>()
        if (auditArr != null) {
            for (i in 0 until auditArr.length()) {
                val a = auditArr.optJSONObject(i) ?: continue
                val discArr = a.optJSONArray("disclosed")
                val disc = if (discArr != null) {
                    (0 until discArr.length()).map { discArr.optString(it) }
                } else emptyList()
                audits.add(
                    VcAuditLog(
                        timestampMs = a.optLong("ts", System.currentTimeMillis()),
                        action = a.optString("action", "EVENT"),
                        recipientOrNote = a.optString("note", ""),
                        disclosedLabels = disc
                    )
                )
            }
        }

        val cardTitle = obj.optString("cardTitle").ifBlank { template.displayName }
        return PersonalVerifiableCredential(
            id = obj.optString("id", "urn:uuid:${UUID.randomUUID()}"),
            template = template,
            cardTitle = cardTitle,
            issuerName = issuerName.ifBlank { template.defaultIssuer },
            issuerDid = issuerDid,
            holderDid = obj.optString("holder", subj.optString("id", "")),
            validFromIso = obj.optString("validFrom", LocalDate.now().toString()).take(10),
            validUntilIso = obj.optString("validUntil", obj.optString("expirationDate", "")).take(10),
            status = obj.optString("credentialStatus", "ACTIVE"),
            claims = claims,
            photoJpegBase64 = obj.optString("photoJpegBase64", ""),
            proofType = proofObj?.optString("type", "DataIntegrityProof") ?: "DataIntegrityProof",
            cryptosuite = proofObj?.optString("cryptosuite", "ecdsa-p256-sha256") ?: "ecdsa-p256-sha256",
            proofCreatedIso = proofObj?.optString("created", "").orEmpty(),
            proofValueB64 = proofObj?.optString("proofValue", "").orEmpty(),
            auditTrail = audits
        )
    }

    fun toVaultLogin(vc: PersonalVerifiableCredential, isFavorite: Boolean = false): Login {
        val primaryId = vc.claims.firstOrNull { it.sensitive && it.value.isNotBlank() }?.value
            ?: vc.claims.firstOrNull { it.value.isNotBlank() }?.value
            .orEmpty()
        return Login(
            label = vc.cardTitle,
            username = primaryId,
            password = "",
            itemType = VaultItemType.IDENTITY,
            notes = vc.issuerName,
            folder = "Identitas",
            isFavorite = isFavorite,
            vcJson = encodeToJson(vc)
        )
    }

    /**
     * Mengompres foto fisik dokumen (KTP/SIM/Kartu ASN) menjadi Base64 JPEG hemat ruang
     * agar tersimpan 100% terenkripsi AES-256-GCM di dalam VaultStore (tidak muncul di Galeri HP!).
     */
    fun compressDocumentPhotoToBase64(context: Context, uri: Uri, maxDim: Int = 840): String? = runCatching {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
        compressBitmapBytesToBase64(bytes, maxDim)
    }.getOrNull()

    fun compressBitmapToBase64(bitmap: Bitmap, maxDim: Int = 840): String {
        val ratio = minOf(1f, maxDim.toFloat() / maxOf(bitmap.width, bitmap.height).coerceAtLeast(1))
        val scaled = if (ratio < 1f) {
            Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * ratio).toInt().coerceAtLeast(1),
                (bitmap.height * ratio).toInt().coerceAtLeast(1),
                true
            )
        } else bitmap
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 70, out)
        return Base64.getEncoder().encodeToString(out.toByteArray())
    }

    private fun compressBitmapBytesToBase64(rawBytes: ByteArray, maxDim: Int): String? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
        var sample = 1
        val largest = maxOf(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
        while (largest / sample > maxDim) sample *= 2
        val bmp = BitmapFactory.decodeByteArray(
            rawBytes,
            0,
            rawBytes.size,
            BitmapFactory.Options().apply { inSampleSize = sample }
        ) ?: return null
        return try {
            compressBitmapToBase64(bmp, maxDim)
        } finally {
            bmp.recycle()
        }
    }

    fun decodePhotoBitmap(base64Jpeg: String): Bitmap? = runCatching {
        if (base64Jpeg.isBlank()) return null
        val bytes = Base64.getDecoder().decode(base64Jpeg)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }.getOrNull()

    /**
     * Menghasilkan Bitmap QR Code offline (ZXing) untuk Verifiable Presentation (VP).
     */
    fun generateQrBitmap(content: String, sizePx: Int = 640): Bitmap? = runCatching {
        val hints = mapOf(
            EncodeHintType.CHARACTER_SET to "UTF-8",
            EncodeHintType.MARGIN to 1
        )
        val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
        val pixels = IntArray(sizePx * sizePx)
        for (y in 0 until sizePx) {
            val offset = y * sizePx
            for (x in 0 until sizePx) {
                pixels[offset + x] = if (matrix.get(x, y)) Color.BLACK else Color.WHITE
            }
        }
        Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, sizePx, 0, 0, sizePx, sizePx)
        }
    }.getOrNull()

    fun formatAuditTimestamp(epochMs: Long): String {
        val fmt = DateTimeFormatter.ofPattern("dd MMM yyyy · HH:mm")
        return Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()).format(fmt)
    }
}
