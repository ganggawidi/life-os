package com.personal.lifeos.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

enum class ScanDocMode(val label: String, val badge: String) {
    AUTO_RECEIPT_HEALTH("Struk & Health", "OpenRouter Vision"),
    ID_CARD("ID Card (KTP/ASN/SIM)", "ML Kit Offline"),
    BANK_CARD("Kartu ATM / Debit", "ML Kit Offline")
}

object HybridDocumentOcrEngine {

    /**
     * Membaca teks dari gambar 100% secara offline di perangkat Android menggunakan Google ML Kit.
     * Tidak ada byte gambar yang dikirim ke server/internet (ideal untuk KTP, Kartu ASN, SIM, Kartu ATM).
     */
    suspend fun extractTextOffline(context: Context, uri: Uri): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val image = InputImage.fromFilePath(context, uri)
            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            try {
                suspendCancellableCoroutine<String> { cont ->
                    recognizer.process(image)
                        .addOnSuccessListener { visionText ->
                            if (cont.isActive) cont.resume(visionText.text.orEmpty())
                        }
                        .addOnFailureListener { err ->
                            if (cont.isActive) cont.resumeWithException(err)
                        }
                }
            } finally {
                runCatching { recognizer.close() }
            }
        }
    }

    /**
     * Menyimpan salinan JPEG terkompresi sementara di cacheDir internal aplikasi untuk dikirim
     * path-nya ke VaultActivity (mencegah Binder TransactionTooLargeException). VaultActivity akan
     * mengenkripsinya ke VaultStore lalu segera menghapus file sementara ini.
     */
    fun saveTempPhotoForVaultHandoff(context: Context, uri: Uri, maxDim: Int = 840): String? = runCatching {
        val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
        val largest = maxOf(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
        var sample = 1
        while (largest / sample > maxDim) sample *= 2

        val bmp = BitmapFactory.decodeByteArray(
            rawBytes,
            0,
            rawBytes.size,
            BitmapFactory.Options().apply { inSampleSize = sample }
        ) ?: return null

        val dir = File(context.cacheDir, "vault_handoff").apply { mkdirs() }
        // Bersihkan sisa handoff lama agar tidak menumpuk di cache
        dir.listFiles()?.forEach { old ->
            if (System.currentTimeMillis() - old.lastModified() > 30 * 60_000L) {
                runCatching { old.delete() }
            }
        }
        val outFile = File(dir, "id_card_${System.currentTimeMillis()}.jpg")
        try {
            FileOutputStream(outFile).use { fos ->
                bmp.compress(Bitmap.CompressFormat.JPEG, 72, fos)
            }
        } finally {
            bmp.recycle()
        }
        outFile.absolutePath
    }.getOrNull()

    /**
     * Parser deterministik 100% offline untuk dokumen identitas Indonesia
     * (KTP, Kartu Pegawai ASN, SIM, BPJS/KIS, NPWP, Paspor).
     */
    fun parseIdCardFromOcrText(
        rawText: String,
        photoCachePath: String = "",
        engineLabel: String = "On-Device ML Kit (100% Offline)"
    ): SmartScanResult.IdentityCard {
        val upper = rawText.uppercase(Locale.ROOT)
        val lines = rawText.lines().map { it.trim() }.filter { it.isNotBlank() }

        val templateCode = detectIdTemplateCode(upper)
        val claims = mutableListOf<Pair<String, String>>()

        fun addIfNotBlank(key: String, value: String?) {
            val clean = value?.trim()?.trim(':', '-', '|', ' ').orEmpty()
            if (clean.isNotBlank() && claims.none { it.first == key }) {
                claims.add(key to clean)
            }
        }

        val nik16 = Regex("\\b\\d{16}\\b").find(rawText.replace(" ", ""))?.value
            ?: Regex("\\b\\d{16}\\b").find(rawText)?.value
        val nip18 = Regex("\\b(19|20)\\d{16}\\b").find(rawText.replace(" ", ""))?.value
            ?: Regex("\\b(19|20)\\d{6}\\s?\\d{6}\\s?\\d\\s?\\d{3}\\b").find(rawText)?.value?.filter { it.isDigit() }
        val bpjs13 = Regex("\\b000\\d{10}\\b").find(rawText.replace(" ", ""))?.value
        val npwpDigits = Regex("\\b\\d{2}[.\\s]?\\d{3}[.\\s]?\\d{3}[.\\s]?\\d[-.\\s]?\\d{3}[.\\s]?\\d{3}\\b")
            .find(rawText)?.value

        val namaVal = extractAfterLabel(lines, listOf("NAMA LENGKAP", "NAMA PESERTA", "NAMA WAJIB PAJAK", "NAMA", "NAME"))
        val ttlVal = extractAfterLabel(lines, listOf("TEMPAT/TGL LAHIR", "TEMPAT TGL LAHIR", "TEMPAT/TANGGAL LAHIR", "TTL", "LAHIR"))
        val jkVal = extractAfterLabel(lines, listOf("JENIS KELAMIN", "KELAMIN", "SEX"))
            ?: Regex("(?i)\\b(LAKI-LAKI|PEREMPUAN|PRIA|WANITA)\\b").find(rawText)?.value?.uppercase()
        val alamatVal = extractAfterLabel(lines, listOf("ALAMAT", "ADDRESS"))
        val rtRwVal = extractAfterLabel(lines, listOf("RT/RW", "RT / RW"))
            ?: Regex("\\b\\d{3}\\s*/\\s*\\d{3}\\b").find(rawText)?.value?.replace(" ", "")
        val kelDesaVal = extractAfterLabel(lines, listOf("KEL/DESA", "KELURAHAN", "DESA"))
        val kecVal = extractAfterLabel(lines, listOf("KECAMATAN"))
        val agamaVal = extractAfterLabel(lines, listOf("AGAMA"))
        val kawinVal = extractAfterLabel(lines, listOf("STATUS PERKAWINAN", "PERKAWINAN"))
        val pekerjaanVal = extractAfterLabel(lines, listOf("PEKERJAAN"))
        val wniVal = extractAfterLabel(lines, listOf("KEWARGANEGARAAN"))
            ?: if (upper.contains("WNI")) "WNI" else null
        val golDarahVal = Regex("(?i)gol\\.?\\s*darah\\s*[:\\-]?\\s*(AB|A|B|O|-)").find(rawText)?.groupValues?.getOrNull(1)?.uppercase()
        val jabatanVal = extractAfterLabel(lines, listOf("JABATAN"))
        val instansiVal = extractAfterLabel(lines, listOf("INSTANSI", "UNIT KERJA", "SATUAN KERJA", "KEMENTERIAN", "BADAN"))
        val golonganVal = extractAfterLabel(lines, listOf("PANGKAT", "GOLONGAN", "GOL/RUANG"))
        val faskesVal = extractAfterLabel(lines, listOf("FASKES", "TINGKAT I", "FASKES TINGKAT"))
        val kelasVal = Regex("(?i)kelas\\s*(rawat)?\\s*[:\\-]?\\s*(I{1,3}|1|2|3)").find(rawText)?.groupValues?.getOrNull(2)?.uppercase()
        val poldaVal = lines.firstOrNull { line ->
            val u = line.uppercase(Locale.ROOT)
            u.startsWith("POLDA ") || u.startsWith("POLRES ") || u == "METRO JAYA"
        } ?: extractAfterLabel(lines, listOf("DITERBITKAN", "SATPAS", "WILAYAH"))
            ?: Regex("(?i)\\b(POLDA\\s+[A-Z][A-Z ]+|METRO\\s+JAYA)\\b").find(rawText)?.value?.trim()
        val validUntilIso = extractValidityIsoDate(rawText)

        when (templateCode) {
            "KTP" -> {
                addIfNotBlank("nik", nik16)
                addIfNotBlank("nama", namaVal)
                addIfNotBlank("ttl", ttlVal)
                addIfNotBlank("jenis_kelamin", jkVal)
                addIfNotBlank("gol_darah", golDarahVal)
                addIfNotBlank("alamat", alamatVal)
                addIfNotBlank("rt_rw", rtRwVal)
                addIfNotBlank("kel_desa", kelDesaVal)
                addIfNotBlank("kecamatan", kecVal)
                addIfNotBlank("agama", agamaVal)
                addIfNotBlank("status_perkawinan", kawinVal)
                addIfNotBlank("pekerjaan", pekerjaanVal)
                addIfNotBlank("kewarganegaraan", wniVal)
            }
            "KARTU_ASN" -> {
                addIfNotBlank("nip", nip18)
                addIfNotBlank("nama", namaVal)
                addIfNotBlank("jabatan", jabatanVal)
                addIfNotBlank("instansi", instansiVal)
                addIfNotBlank("golongan", golonganVal)
            }
            "BPJS_KIS" -> {
                addIfNotBlank("no_kartu", bpjs13 ?: Regex("\\b\\d{13}\\b").find(rawText.replace(" ", ""))?.value)
                addIfNotBlank("nama", namaVal)
                addIfNotBlank("nik", nik16)
                addIfNotBlank("tgl_lahir", ttlVal)
                addIfNotBlank("alamat", alamatVal)
                addIfNotBlank("faskes", faskesVal)
                addIfNotBlank("kelas", kelasVal)
            }
            "SIM" -> {
                val noSim = Regex("\\b\\d{4}[-\\s]?\\d{4}[-\\s]?\\d{6}\\b").find(rawText)?.value
                    ?: Regex("\\b\\d{12,14}\\b").find(rawText.replace(" ", ""))?.value
                val golSim = Regex("(?i)\\bSIM\\s*(A|B1|B2|BI|BII|C|CI|CII|D)\\b").find(rawText)?.groupValues?.getOrNull(1)?.uppercase()
                    ?: Regex("(?m)^\\s*(A|B1|B2|BI|BII|C|CI|CII|D)\\s*$").find(upper)?.groupValues?.getOrNull(1)
                addIfNotBlank("no_sim", noSim)
                addIfNotBlank("gol_sim", golSim)
                addIfNotBlank("nama", namaVal)
                addIfNotBlank("ttl", ttlVal)
                addIfNotBlank("gol_darah", listOfNotNull(golDarahVal, jkVal).joinToString(" / ").ifBlank { null })
                addIfNotBlank("alamat", alamatVal)
                addIfNotBlank("pekerjaan", pekerjaanVal)
                addIfNotBlank("polda", poldaVal)
            }
            "NPWP" -> {
                addIfNotBlank("npwp", npwpDigits ?: nik16)
                addIfNotBlank("nama", namaVal)
                addIfNotBlank("nik", nik16)
                addIfNotBlank("alamat", alamatVal)
                addIfNotBlank("kpp", extractAfterLabel(lines, listOf("KPP", "TERDAFTAR")))
            }
            "PASPOR" -> {
                val noPaspor = Regex("\\b[A-Z]\\s?\\d{7}\\b").find(upper)?.value?.replace(" ", "")
                addIfNotBlank("no_paspor", noPaspor)
                addIfNotBlank("nama", namaVal)
                addIfNotBlank("kewarganegaraan", if (upper.contains("INDONESIA") || upper.contains("IDN")) "INDONESIA" else null)
                addIfNotBlank("tgl_lahir", ttlVal)
                addIfNotBlank("jenis_kelamin", jkVal)
            }
            else -> {
                addIfNotBlank("id_number", nip18 ?: nik16 ?: bpjs13 ?: npwpDigits)
                addIfNotBlank("nama", namaVal ?: lines.firstOrNull { it.length in 4..45 && it.any(Char::isLetter) })
                addIfNotBlank("keterangan", lines.take(3).joinToString(" · ").take(120))
            }
        }

        val (defaultTitle, defaultIssuer) = when (templateCode) {
            "KTP" -> "KTP / Identitas Kependudukan" to "Ditjen Dukcapil"
            "KARTU_ASN" -> "Kartu Pegawai ASN Digital" to (instansiVal?.take(48) ?: "BKN / Instansi")
            "BPJS_KIS" -> "Kartu Indonesia Sehat / BPJS" to "BPJS Kesehatan"
            "SIM" -> "SIM (Surat Izin Mengemudi)" to "Korlantas Polri"
            "NPWP" -> "NPWP / Identitas Pajak" to "Ditjen Pajak (DJP)"
            "PASPOR" -> "Paspor Republik Indonesia" to "Ditjen Imigrasi"
            else -> "Kartu Identitas Pribadi" to "Arsip Pribadi"
        }

        return SmartScanResult.IdentityCard(
            templateCode = templateCode,
            cardTitle = defaultTitle,
            issuerName = defaultIssuer,
            validUntilIso = if (upper.contains("SEUMUR HIDUP")) "" else validUntilIso,
            claims = claims,
            photoCachePath = photoCachePath,
            ocrEngineLabel = engineLabel,
            rawOcrText = rawText.trim()
        )
    }

    /**
     * Parser deterministik 100% offline untuk Kartu ATM / Debit / Kredit.
     * Memvalidasi kandidat 16 digit dengan algoritma Luhn, mendeteksi bank Indonesia,
     * jaringan kartu (Visa/Mastercard/GPN/JCB), expiry MM/YY, & nama pemegang.
     * CVV/PIN TIDAK pernah dipindai atau diekstrak.
     */
    fun parseBankCardFromOcrText(
        rawText: String,
        engineLabel: String = "On-Device ML Kit (100% Offline)"
    ): SmartScanResult.BankCard {
        val upper = rawText.uppercase(Locale.ROOT)
        val lines = rawText.lines().map { it.trim() }.filter { it.isNotBlank() }

        // Kumpulkan semua kandidat nomor kartu (15-16 digit, bisa dipisah spasi/strip per 4 digit)
        val groupMatches = Regex("(?:\\d[\\s\\-]?){15,19}").findAll(rawText)
            .map { it.value.filter(Char::isDigit) }
            .filter { it.length in 15..16 }
            .toList()

        val validLuhnCard = groupMatches.firstOrNull { isValidLuhn(it) }
        val rawDigits = validLuhnCard ?: groupMatches.firstOrNull().orEmpty()
        val luhnOk = rawDigits.length in 15..16 && isValidLuhn(rawDigits)
        val formattedNumber = if (rawDigits.length == 16) {
            rawDigits.chunked(4).joinToString(" ")
        } else if (rawDigits.length == 15) {
            "${rawDigits.substring(0, 4)} ${rawDigits.substring(4, 10)} ${rawDigits.substring(10)}"
        } else rawDigits

        val network = detectCardNetwork(rawDigits, upper)
        val bankName = detectIndonesianBank(upper)

        // Deteksi expiry date MM/YY (hindari tanggal lahir atau nomor 4 digit acak)
        val expMatch = Regex("(?:VALID\\s*THRU|EXP|GOOD\\s*THRU|THRU)?\\s*[:\\-]?\\s*\\b(0[1-9]|1[0-2])\\s*/\\s*(\\d{2}|20\\d{2})\\b")
            .find(upper)
        val expiryMmYy = if (expMatch != null) {
            val mm = expMatch.groupValues[1]
            val yyRaw = expMatch.groupValues[2]
            val yy = if (yyRaw.length == 4) yyRaw.takeLast(2) else yyRaw
            "$mm/$yy"
        } else ""

        // Deteksi nama pemegang kartu: baris huruf kapital 2-4 kata tanpa kata kunci bank/jaringan
        val blockedWords = setOf(
            "DEBIT", "CREDIT", "VISA", "MASTERCARD", "PLATINUM", "GOLD", "CLASSIC", "WORLD",
            "PRIORITAS", "PASPOR", "TAHAPAN", "VALID", "THRU", "MONTH", "YEAR", "BANK",
            "INDONESIA", "MANDIRI", "BCA", "BRI", "BNI", "JAGO", "SEABANK", "BSI", "CIMB",
            "NIAGA", "PERMATA", "OCBC", "DANAMON", "JENIUS", "ELECTRONIC", "USE", "ONLY", "GPN", "ATM"
        )
        val holderName = lines.lastOrNull { line ->
            val u = line.uppercase(Locale.ROOT)
            val words = u.split(Regex("\\s+")).filter { it.isNotBlank() }
            words.size in 2..4 &&
                u.all { it in 'A'..'Z' || it == ' ' || it == '.' || it == '\'' } &&
                words.none { it in blockedWords }
        }.orEmpty()

        return SmartScanResult.BankCard(
            bankName = bankName,
            cardNetwork = network,
            cardNumber = formattedNumber,
            expiryMmYy = expiryMmYy,
            holderName = holderName,
            luhnValid = luhnOk,
            ocrEngineLabel = engineLabel,
            rawOcrText = rawText.trim()
        )
    }

    /**
     * Opsional (Toggle Manual saat foto buram): baca ID Card menggunakan OpenRouter Vision JSON mode.
     */
    suspend fun analyzeIdCardWithVision(
        openRouterApiKey: String,
        visionModel: String,
        imageBase64: String,
        photoCachePath: String
    ): Result<SmartScanResult.IdentityCard> = withContext(Dispatchers.IO) {
        val prompt = """
            Identifikasi jenis kartu pada foto ini dan ekstrak SELURUH atribut yang tercetak dengan sangat akurat ke dalam JSON valid SAJA (tanpa teks tambahan):
            {
              "template_code": "PILIH SATU: KTP, SIM, KARTU_ASN, BPJS_KIS, NPWP, PASPOR, IJAZAH, KARTU_ATM, CUSTOM_VC",
              "card_title": "Judul Kartu (misal: e-KTP, SIM C, Kartu Pegawai ASN, BCA Visa Debit)",
              "issuer_name": "Instansi / Bank Penerbit",
              "valid_until_iso": "YYYY-MM-DD (atau kosong jika Seumur Hidup / tidak ada)",
              "claims": [
                {"key": "nama_key_persis_dibawah", "value": "nilai persis seperti tercetak"}
              ]
            }

            WAJIB gunakan nama key persis sesuai jenis kartu:
            - Jika KTP: nik, nama, ttl, jenis_kelamin, gol_darah, alamat, rt_rw, kel_desa, kecamatan, agama, status_perkawinan, pekerjaan, kewarganegaraan
            - Jika SIM: no_sim, gol_sim, nama, ttl, gol_darah, alamat, pekerjaan, polda
            - Jika KARTU_ASN: nip, nama, jabatan, instansi, golongan, status
            - Jika BPJS_KIS: no_kartu, nama, nik, tgl_lahir, alamat, faskes, kelas
            - Jika NPWP: npwp, nitku, nama, nik, alamat, kpp, tgl_terdaftar
            - Jika PASPOR: no_paspor, nama, kewarganegaraan, tgl_lahir, tempat_lahir, jenis_kelamin, tgl_terbit, kantor
            - Jika IJAZAH: no_ijazah, nama, institusi, prodi, tahun
            - Jika KARTU_ATM: no_kartu (16 digit spasi per 4), nama_bank, jaringan (Visa/Mastercard/GPN/JCB), berlaku (MM/YY), nama_pemegang

            Pastikan setiap digit NIK (16 digit), NIP (18 digit), Nomor SIM, Nomor Kartu BPJS, NPWP, dan Nomor Kartu ATM dibaca sangat teliti tanpa ada satu pun angka yang salah.
        """.trimIndent()

        OpenRouterClient.analyzeImagesWithOpenRouter(
            apiKey = openRouterApiKey,
            modelId = visionModel,
            prompt = prompt,
            base64Jpegs = listOf(imageBase64),
            jsonMode = true,
            maxTokens = 1200
        ).mapCatching { raw ->
            val obj = extractJsonObject(raw)
            val claimsArr = obj.optJSONArray("claims") ?: JSONArray()
            val claims = buildList {
                for (i in 0 until claimsArr.length()) {
                    val c = claimsArr.optJSONObject(i) ?: continue
                    val k = c.optString("key").trim()
                    val v = c.optString("value").trim()
                    if (k.isNotBlank() && v.isNotBlank()) add(k to v)
                }
            }
            SmartScanResult.IdentityCard(
                templateCode = obj.optString("template_code", "CUSTOM_VC").uppercase(Locale.ROOT),
                cardTitle = obj.optString("card_title", "Kartu Identitas").ifBlank { "Kartu Identitas" },
                issuerName = obj.optString("issuer_name", "Arsip Pribadi").ifBlank { "Arsip Pribadi" },
                validUntilIso = obj.optString("valid_until_iso", "").take(10),
                claims = claims,
                photoCachePath = photoCachePath,
                ocrEngineLabel = "OpenRouter Vision ($visionModel)"
            )
        }
    }

    /**
     * Opsional (Toggle Manual saat foto buram): baca Kartu ATM/Debit menggunakan OpenRouter Vision JSON mode.
     */
    suspend fun analyzeBankCardWithVision(
        openRouterApiKey: String,
        visionModel: String,
        imageBase64: String
    ): Result<SmartScanResult.BankCard> = withContext(Dispatchers.IO) {
        val prompt = """
            Ekstrak informasi sisi depan kartu ATM / Debit / Kredit ini ke dalam JSON valid SAJA (JANGAN baca CVV/PIN):
            {
              "bank_name": "Nama Bank (misal: BCA, BRI, Mandiri, BNI, Bank Jago, SeaBank, BSI, CIMB Niaga)",
              "card_network": "Visa / Mastercard / GPN / JCB / Lainnya",
              "card_number": "16 digit nomor kartu dengan spasi per 4 digit",
              "expiry_mm_yy": "MM/YY atau kosong",
              "holder_name": "Nama pemegang kartu atau kosong"
            }
        """.trimIndent()

        OpenRouterClient.analyzeImagesWithOpenRouter(
            apiKey = openRouterApiKey,
            modelId = visionModel,
            prompt = prompt,
            base64Jpegs = listOf(imageBase64),
            jsonMode = true,
            maxTokens = 600
        ).mapCatching { raw ->
            val obj = extractJsonObject(raw)
            val rawNum = obj.optString("card_number", "").filter(Char::isDigit)
            val formatted = if (rawNum.length == 16) rawNum.chunked(4).joinToString(" ") else obj.optString("card_number", "").trim()
            SmartScanResult.BankCard(
                bankName = obj.optString("bank_name", "Kartu Bank").ifBlank { "Kartu Bank" },
                cardNetwork = obj.optString("card_network", detectCardNetwork(rawNum, "")),
                cardNumber = formatted,
                expiryMmYy = obj.optString("expiry_mm_yy", "").trim(),
                holderName = obj.optString("holder_name", "").trim(),
                luhnValid = rawNum.length in 15..16 && isValidLuhn(rawNum),
                ocrEngineLabel = "OpenRouter Vision ($visionModel)"
            )
        }
    }

    internal fun isValidLuhn(digits: String): Boolean {
        if (digits.length < 13 || !digits.all(Char::isDigit)) return false
        var sum = 0
        var doubleNext = false
        for (i in digits.lastIndex downTo 0) {
            var d = digits[i] - '0'
            if (doubleNext) {
                d *= 2
                if (d > 9) d -= 9
            }
            sum += d
            doubleNext = !doubleNext
        }
        return sum % 10 == 0
    }

    private fun detectIdTemplateCode(upper: String): String = when {
        upper.contains("KARTU TANDA PENDUDUK") || upper.contains("PROVINSI") && upper.contains("NIK") ||
            (upper.contains("NIK") && upper.contains("KECAMATAN")) -> "KTP"
        upper.contains("KARTU PEGAWAI") || upper.contains("APARATUR SIPIL") ||
            (upper.contains("NIP") && (upper.contains("JABATAN") || upper.contains("INSTANSI") || upper.contains("BKN") || upper.contains("PEMERINTAH"))) -> "KARTU_ASN"
        upper.contains("SURAT IZIN MENGEMUDI") || upper.contains("KORLANTAS") || upper.contains("DRIVING LICENSE") -> "SIM"
        upper.contains("KARTU INDONESIA SEHAT") || upper.contains("BPJS") || upper.contains("FASKES") -> "BPJS_KIS"
        upper.contains("NPWP") || upper.contains("DIREKTORAT JENDERAL PAJAK") -> "NPWP"
        upper.contains("PASPOR") || upper.contains("PASSPORT") || upper.contains("IMIGRASI") || upper.contains("P<IDN") -> "PASPOR"
        else -> "CUSTOM_VC"
    }

    private fun detectCardNetwork(digits: String, upper: String): String = when {
        upper.contains("GPN") || digits.startsWith("589") || digits.startsWith("60") -> "GPN"
        upper.contains("VISA") || digits.startsWith("4") -> "Visa"
        upper.contains("MASTERCARD") || digits.startsWith("5") || digits.startsWith("2") -> "Mastercard"
        upper.contains("JCB") || digits.startsWith("35") -> "JCB"
        upper.contains("AMEX") || digits.startsWith("34") || digits.startsWith("37") -> "Amex"
        else -> "Debit / ATM"
    }

    private fun detectIndonesianBank(upper: String): String = when {
        upper.contains("SEABANK") -> "SeaBank"
        upper.contains("JAGO") -> "Bank Jago"
        upper.contains("BLU") && upper.contains("BCA") -> "blu by BCA"
        upper.contains("BCA") || upper.contains("PASPOR") -> "BCA"
        upper.contains("MANDIRI") || upper.contains("LIVIN") -> "Bank Mandiri"
        upper.contains("BRI") || upper.contains("BRITAMA") || upper.contains("SIMPEDES") -> "BRI"
        upper.contains("BNI") || upper.contains("WONDR") || upper.contains("TAPLUS") -> "BNI"
        upper.contains("BSI") || upper.contains("SYARIAH INDONESIA") -> "BSI"
        upper.contains("CIMB") || upper.contains("NIAGA") -> "CIMB Niaga"
        upper.contains("PERMATA") -> "Bank Permata"
        upper.contains("OCBC") -> "OCBC"
        upper.contains("DANAMON") -> "Bank Danamon"
        upper.contains("JENIUS") || upper.contains("BTPN") -> "Jenius / SMBC"
        else -> "Kartu Bank"
    }

    private fun extractAfterLabel(lines: List<String>, labels: List<String>): String? {
        for (i in lines.indices) {
            val line = lines[i]
            val u = line.uppercase(Locale.ROOT)
            val matched = labels.firstOrNull { u.startsWith(it) || u.contains("$it:") || u.contains("$it ") }
            if (matched != null) {
                val idx = u.indexOf(matched) + matched.length
                val tail = line.substring(idx).trim().trimStart(':', '-', '=', ' ')
                if (tail.length >= 2) return tail
                // Kadang nilai OCR berada tepat di baris berikutnya
                val next = lines.getOrNull(i + 1)?.trim()
                if (!next.isNullOrBlank() && labels.none { next.uppercase(Locale.ROOT).startsWith(it) }) {
                    return next
                }
            }
        }
        return null
    }

    private fun extractValidityIsoDate(rawText: String): String {
        val m = Regex("(?i)(?:berlaku|valid|exp|hingga)[^\\n]{0,18}?(\\d{2})[-/](\\d{2})[-/](\\d{4})").find(rawText)
        if (m != null) {
            val dd = m.groupValues[1]
            val mm = m.groupValues[2]
            val yyyy = m.groupValues[3]
            return "$yyyy-$mm-$dd"
        }
        return ""
    }

    private fun extractJsonObject(raw: String): JSONObject {
        val stripped = raw.trim()
            .removePrefix("```json")
            .removePrefix("```JSON")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val s = stripped.indexOf('{')
        val e = stripped.lastIndexOf('}')
        return if (s >= 0 && e > s) JSONObject(stripped.substring(s, e + 1)) else JSONObject(stripped)
    }

    fun encodeClaimsToJson(claims: List<Pair<String, String>>): String {
        val arr = JSONArray()
        claims.forEach { (k, v) ->
            if (k.isNotBlank() && v.isNotBlank()) {
                arr.put(JSONObject().put("key", k).put("value", v))
            }
        }
        return arr.toString()
    }
}
