package com.personal.lifeos.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.time.ZonedDateTime

data class ScannedReceiptItem(
    val name: String,
    val quantity: Int,
    val unitPrice: Long,
    val subtotal: Long
)

sealed class SmartScanResult {
    data class Receipt(
        val merchant: String,
        val totalAmount: Long,
        val walletId: String,
        val categoryId: String,
        val note: String,
        val items: List<ScannedReceiptItem>
    ) : SmartScanResult()

    data class HuaweiWorkout(
        val title: String,
        val sportType: String,
        val durationMinutes: Int,
        val caloriesKcal: Int,
        val distanceKm: Double,
        val avgHeartRateBpm: Int?,
        val maxHeartRateBpm: Int?
    ) : SmartScanResult()

    data class HuaweiDashboard(
        val steps: Int?,
        val caloriesKcal: Int?,
        val distanceKm: Double?,
        val sleepMinutes: Int?,
        val sleepScore: Int?,
        val restingHrBpm: Int?,
        val avgHrBpm: Int?,
        val spo2Percent: Int?,
        val stressScore: Int?,
        val weightKg: Double?
    ) : SmartScanResult()

    data class IdentityCard(
        val templateCode: String,
        val cardTitle: String,
        val issuerName: String,
        val validUntilIso: String,
        val claims: List<Pair<String, String>>,
        val photoCachePath: String = "",
        val ocrEngineLabel: String = "On-Device ML Kit (100% Offline)",
        val rawOcrText: String = ""
    ) : SmartScanResult()

    data class BankCard(
        val bankName: String,
        val cardNetwork: String,
        val cardNumber: String,
        val expiryMmYy: String,
        val holderName: String,
        val luhnValid: Boolean,
        val ocrEngineLabel: String = "On-Device ML Kit (100% Offline)",
        val rawOcrText: String = ""
    ) : SmartScanResult()
}

data class DynamicExercisePlan(
    val name: String,
    val sets: Int,
    val targetReps: String,
    val recommendedWeightKg: Double,
    val restSeconds: Int,
    val coachingCue: String
)

data class DynamicWorkoutPlan(
    val routineTitle: String,
    val coachSummary: String,
    val estimatedMinutes: Int,
    val defaultRestSeconds: Int,
    val exercises: List<DynamicExercisePlan>,
    val isAiGenerated: Boolean = true
)

data class AiChatResult(
    val replyText: String,
    val actionSummaries: List<String>
)

object GeminiClient {

    private val MODEL_CANDIDATES = listOf(
        "gemini-helium",
        "gemini-3.6-flash",
        "gemini-3.5-flash-lite",
        "gemini-flash-latest"
    )

    private val DEEP_MODEL_CANDIDATES = listOf(
        "gemini-4-neon",
        "gemini-4-carbon",
        "gemini-helium",
        "gemini-3.6-flash"
    )

    @Volatile
    private var resolvedModel: String? = null

    fun compressUriToBase64Jpeg(context: Context, uri: Uri, maxDim: Int = 1024): Result<String> = runCatching {
        val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IllegalStateException("Gagal membaca gambar.")

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
        val largest = maxOf(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
        var sample = 1
        while (largest / sample > maxDim) sample *= 2

        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOpts)
            ?: throw IllegalStateException("Format gambar tidak didukung.")

        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 78, out)
        bmp.recycle()
        Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    suspend fun analyzeSmartImage(
        apiKey: String,
        imageBase64: String,
        provider: String = "AUTO",
        openRouterApiKey: String = "",
        openRouterVisionModel: String = OpenRouterClient.DEFAULT_VISION_MODEL
    ): Result<SmartScanResult> = withContext(Dispatchers.IO) {
        val hasGemini = apiKey.isNotBlank()
        val hasOpenRouter = openRouterApiKey.isNotBlank()
        val mode = provider.trim().uppercase()

        if (!hasGemini && !hasOpenRouter) {
            return@withContext Result.failure(
                IllegalStateException("Masukkan OpenRouter API Key atau Gemini API Key di Pengaturan -> Sistem & Pembaruan terlebih dahulu.")
            )
        }

        val prompt = """
            Analisis gambar ini. Ada 3 kemungkinan jenis gambar:
            1. "RECEIPT" = struk belanja fisik ATAU bukti transfer/QRIS bank/e-wallet Indonesia (myBCA, BRImo, OVO, GoPay, DANA, Jago, SeaBank, wondr).
            2. "HUAWEI_WORKOUT" = screenshot ringkasan 1 sesi olahraga/latihan dari Huawei Health / Watch Fit 4.
            3. "HUAWEI_DASHBOARD" = screenshot beranda/kartu kesehatan harian Huawei Health (berisi Langkah, Tidur/Sleep, Detak Jantung/HR, SpO2, Stres, Jarak, atau Berat Badan).

            Kembalikan HANYA JSON valid dengan skema persis berikut:
            Jika RECEIPT:
            {
              "kind": "RECEIPT",
              "merchant": "keterangan pembelian singkat (misal: Sarapan Soto, Kopi Susu, Bensin Pertamax, Tagihan Listrik)",
              "total_amount": 50000,
              "wallet_id": "pilih satu: mybca, brimo, jago, seabank, wondr, gopay, ovo, dana, cash",
              "category_id": "pilih satu: cat_food, cat_transport, cat_bills, cat_laundry, cat_personal_care, cat_health",
              "note": "ringkasan singkat item/toko opsional",
              "items": [
                {"name": "nama barang", "qty": 1, "unit_price": 25000, "subtotal": 25000}
              ]
            }
            Jika HUAWEI_WORKOUT:
            {
              "kind": "HUAWEI_WORKOUT",
              "title": "misal: Latihan Beban atau Lari Pagi",
              "sport_type": "WeightTraining / Run / Walk / Ride / Swim / HIIT / Workout",
              "duration_minutes": 45,
              "calories_kcal": 320,
              "distance_km": 0.0,
              "avg_hr_bpm": 135,
              "max_hr_bpm": 168
            }
            Jika HUAWEI_DASHBOARD:
            {
              "kind": "HUAWEI_DASHBOARD",
              "steps": 6500,
              "calories_kcal": 240,
              "distance_km": 4.5,
              "sleep_minutes": 435,
              "sleep_score": 82,
              "resting_hr_bpm": 62,
              "avg_hr_bpm": 75,
              "spo2_percent": 98,
              "stress_score": 34,
              "weight_kg": 70.5
            }
            Catatan: isi 0 atau null pada field HUAWEI_DASHBOARD yang tidak terlihat di gambar. Untuk tidur "7 jam 15 mnt" konversi ke sleep_minutes = 435.
        """.trimIndent()

        if (mode == "OPENROUTER" || (mode == "AUTO" && !hasGemini && hasOpenRouter)) {
            return@withContext OpenRouterClient.analyzeImagesWithOpenRouter(
                apiKey = openRouterApiKey,
                modelId = openRouterVisionModel,
                prompt = prompt,
                base64Jpegs = listOf(imageBase64),
                jsonMode = true
            ).mapCatching { text -> parseSmartScanJson(text) }
        }

        val geminiAttempt = runCatching {
            val reqBody = JSONObject()
                .put(
                    "contents",
                    JSONArray().put(
                        JSONObject().put("role", "user").put(
                            "parts",
                            JSONArray()
                                .put(JSONObject().put("text", prompt))
                                .put(
                                    JSONObject().put(
                                        "inlineData",
                                        JSONObject()
                                            .put("mimeType", "image/jpeg")
                                            .put("data", imageBase64)
                                    )
                                )
                        )
                    )
                )
                .put(
                    "generationConfig",
                    JSONObject()
                        .put("responseMimeType", "application/json")
                        .put("maxOutputTokens", 1024)
                )

            val responseJson = postGenerateContent(apiKey, reqBody, readTimeoutMs = 35_000)
            val text = extractFirstText(responseJson)
            parseSmartScanJson(text)
        }

        if (geminiAttempt.isFailure && mode == "AUTO" && hasOpenRouter) {
            return@withContext OpenRouterClient.analyzeImagesWithOpenRouter(
                apiKey = openRouterApiKey,
                modelId = openRouterVisionModel,
                prompt = prompt,
                base64Jpegs = listOf(imageBase64),
                jsonMode = true
            ).mapCatching { text -> parseSmartScanJson(text) }
        }
        geminiAttempt
    }

    private fun extractFirstJsonObject(raw: String): JSONObject {
        val stripped = raw
            .trim()
            .removePrefix("```json")
            .removePrefix("```JSON")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        if (stripped.startsWith("[")) {
            val arr = JSONArray(stripped)
            if (arr.length() > 0 && arr.optJSONObject(0) != null) {
                return arr.getJSONObject(0)
            }
        }
        val start = stripped.indexOf('{')
        val end = stripped.lastIndexOf('}')
        if (start >= 0 && end > start) {
            return JSONObject(stripped.substring(start, end + 1))
        }
        return JSONObject(stripped)
    }

    private fun parseFlexibleRupiah(obj: JSONObject, key: String): Long {
        if (!obj.has(key) || obj.isNull(key)) return 0L
        val raw = obj.opt(key) ?: return 0L
        return when (raw) {
            is Number -> raw.toLong().coerceAtLeast(0L)
            is String -> {
                val cleaned = raw.trim()
                    .replace(Regex("(?i)rp\\.?|\\s"), "")
                    .replace(Regex(",\\d{1,2}$"), "")
                    .replace(Regex("\\.\\d{2}$"), "")
                    .filter { it.isDigit() }
                cleaned.toLongOrNull() ?: 0L
            }
            else -> 0L
        }
    }

    private fun normalizeWalletId(raw: String): String {
        val v = raw.trim().lowercase()
        return when {
            v.contains("bca") -> "mybca"
            v.contains("bri") -> "brimo"
            v.contains("jago") -> "jago"
            v.contains("sea") -> "seabank"
            v.contains("wondr") || v.contains("bni") -> "wondr"
            v.contains("gopay") || v.contains("gojek") -> "gopay"
            v.contains("ovo") -> "ovo"
            v.contains("dana") -> "dana"
            v.isBlank() -> "cash"
            else -> v
        }
    }

    fun parseSmartScanJson(rawJsonText: String): SmartScanResult {
        val obj = extractFirstJsonObject(rawJsonText)
        val kind = obj.optString("kind", "RECEIPT").uppercase()

        return when (kind) {
            "HUAWEI_WORKOUT" -> SmartScanResult.HuaweiWorkout(
                title = obj.optString("title", "Latihan Watch Fit 4").ifBlank { "Latihan Watch Fit 4" },
                sportType = obj.optString("sport_type", "Workout"),
                durationMinutes = obj.optInt("duration_minutes", 30).coerceAtLeast(1),
                caloriesKcal = obj.optInt("calories_kcal", 0).coerceAtLeast(0),
                distanceKm = obj.optDouble("distance_km", 0.0).takeIf { !it.isNaN() && it >= 0.0 } ?: 0.0,
                avgHeartRateBpm = obj.optInt("avg_hr_bpm", 0).takeIf { it > 0 },
                maxHeartRateBpm = obj.optInt("max_hr_bpm", 0).takeIf { it > 0 }
            )
            "HUAWEI_DASHBOARD" -> SmartScanResult.HuaweiDashboard(
                steps = obj.optInt("steps", 0).takeIf { it > 0 },
                caloriesKcal = obj.optInt("calories_kcal", 0).takeIf { it > 0 },
                distanceKm = obj.optDouble("distance_km", 0.0).takeIf { !it.isNaN() && it > 0.0 },
                sleepMinutes = obj.optInt("sleep_minutes", 0).takeIf { it > 0 },
                sleepScore = obj.optInt("sleep_score", 0).takeIf { it in 1..100 },
                restingHrBpm = obj.optInt("resting_hr_bpm", 0).takeIf { it > 0 },
                avgHrBpm = obj.optInt("avg_hr_bpm", 0).takeIf { it > 0 },
                spo2Percent = obj.optInt("spo2_percent", 0).takeIf { it in 70..100 },
                stressScore = obj.optInt("stress_score", 0).takeIf { it in 1..99 },
                weightKg = obj.optDouble("weight_kg", 0.0).takeIf { !it.isNaN() && it > 20.0 }
            )
            else -> {
                val itemsArr = obj.optJSONArray("items") ?: JSONArray()
                val items = buildList {
                    for (i in 0 until itemsArr.length()) {
                        val itObj = itemsArr.optJSONObject(i) ?: continue
                        val name = itObj.optString("name", "").trim()
                        val sub = parseFlexibleRupiah(itObj, "subtotal")
                        if (name.isNotEmpty() && sub > 0L) {
                            val qty = itObj.optInt("qty", 1).coerceAtLeast(1)
                            val unit = parseFlexibleRupiah(itObj, "unit_price").takeIf { it > 0L } ?: (sub / qty)
                            add(ScannedReceiptItem(name = name, quantity = qty, unitPrice = unit, subtotal = sub))
                        }
                    }
                }
                val parsedTotal = parseFlexibleRupiah(obj, "total_amount")
                val finalTotal = if (parsedTotal > 0L) parsedTotal else items.sumOf { it.subtotal }
                SmartScanResult.Receipt(
                    merchant = obj.optString("merchant", "Transaksi Struk").ifBlank { "Transaksi Struk" },
                    totalAmount = finalTotal,
                    walletId = normalizeWalletId(obj.optString("wallet_id", "cash")),
                    categoryId = obj.optString("category_id", "cat_other").ifBlank { "cat_other" },
                    note = obj.optString("note", "").trim(),
                    items = items
                )
            }
        }
    }

    suspend fun generateDynamicWorkout(
        apiKey: String,
        focus: String,
        durationMinutes: Int,
        equipment: String,
        conditionNote: String,
        athleteHistoryContext: String,
        provider: String = "AUTO",
        openRouterApiKey: String = "",
        openRouterModel: String = OpenRouterClient.DEFAULT_AGENT_MODEL
    ): Result<DynamicWorkoutPlan> = withContext(Dispatchers.IO) {
        val hasGemini = apiKey.isNotBlank()
        val hasOpenRouter = openRouterApiKey.isNotBlank()
        val mode = provider.trim().uppercase()

        if (!hasGemini && !hasOpenRouter) {
            return@withContext Result.failure(IllegalStateException("API Key kosong"))
        }

        val prompt = """
            Kamu adalah Pelatih Strength & Conditioning pribadi. Susun materi latihan gym DINAMIS untuk hari ini berdasarkan data nyata pengguna:
            - Fokus permintaan: $focus
            - Durasi target: $durationMinutes menit
            - Peralatan tersedia: $equipment
            - Catatan kondisi fisik hari ini: ${conditionNote.ifBlank { "Normal / siap latihan" }}
            $athleteHistoryContext

            Aturan pelatih:
            1. Pilih variasi gerakan yang segar, efektif, dan sesuai peralatan ($equipment). Hindari mengulang persis sesi kemarin kecuali diminta.
            2. Terapkan Progressive Overload dari histori beban pengguna (naikkan 1.25-2.5 kg atau tambah 1-2 repetisi jika sesi lalu kuat; turunkan 10% jika kurang tidur / stres tinggi / ada keluhan pegal). Untuk latihan bodyweight isi recommended_weight_kg = 0.
            3. Jumlah gerakan sesuaikan durasi (30 mnt = 3-4 gerakan, 45 mnt = 4-5 gerakan, 60 mnt = 5-6 gerakan).

            Kembalikan HANYA JSON valid:
            {
              "routine_title": "Judul Sesi Dinamis",
              "coach_summary": "1-2 kalimat alasan pemilihan menu & penyesuaian recovery hari ini",
              "estimated_minutes": $durationMinutes,
              "default_rest_seconds": 90,
              "exercises": [
                {
                  "name": "Nama Gerakan",
                  "sets": 3,
                  "target_reps": "8-10",
                  "recommended_weight_kg": 42.5,
                  "rest_seconds": 90,
                  "coaching_cue": "Tips teknik singkat 1 baris"
                }
              ]
            }
        """.trimIndent()

        fun parsePlan(rawText: String): DynamicWorkoutPlan {
            val obj = extractFirstJsonObject(rawText)
            val arr = obj.optJSONArray("exercises") ?: JSONArray()
            val list = buildList {
                for (i in 0 until arr.length()) {
                    val ex = arr.optJSONObject(i) ?: continue
                    val name = ex.optString("name").trim()
                    if (name.isEmpty()) continue
                    add(
                        DynamicExercisePlan(
                            name = name,
                            sets = ex.optInt("sets", 3).coerceIn(1, 8),
                            targetReps = ex.optString("target_reps", "8-12").ifBlank { "8-12" },
                            recommendedWeightKg = ex.optDouble("recommended_weight_kg", 0.0).let { if (it.isNaN() || it < 0.0) 0.0 else it },
                            restSeconds = ex.optInt("rest_seconds", 90).coerceIn(30, 240),
                            coachingCue = ex.optString("coaching_cue", "").trim()
                        )
                    )
                }
            }
            if (list.isEmpty()) throw IllegalStateException("Daftar gerakan kosong.")
            return DynamicWorkoutPlan(
                routineTitle = obj.optString("routine_title", "Sesi AI ($focus)").ifBlank { "Sesi AI ($focus)" },
                coachSummary = obj.optString("coach_summary", "Disusun dinamis mengikuti riwayat beban & kondisi Anda."),
                estimatedMinutes = obj.optInt("estimated_minutes", durationMinutes),
                defaultRestSeconds = obj.optInt("default_rest_seconds", 90).coerceIn(30, 240),
                exercises = list,
                isAiGenerated = true
            )
        }

        if (mode == "OPENROUTER" || (mode == "AUTO" && !hasGemini && hasOpenRouter)) {
            return@withContext OpenRouterClient.completeJson(
                apiKey = openRouterApiKey,
                modelId = openRouterModel,
                prompt = prompt,
                maxTokens = 1024
            ).mapCatching(::parsePlan)
        }

        val geminiAttempt = runCatching {
            val reqBody = JSONObject()
                .put(
                    "contents",
                    JSONArray().put(
                        JSONObject().put("role", "user").put(
                            "parts",
                            JSONArray().put(JSONObject().put("text", prompt))
                        )
                    )
                )
                .put(
                    "generationConfig",
                    JSONObject()
                        .put("responseMimeType", "application/json")
                        .put("maxOutputTokens", 768)
                )
            val resp = postGenerateContent(apiKey, reqBody)
            parsePlan(extractFirstText(resp))
        }

        if (geminiAttempt.isFailure && mode == "AUTO" && hasOpenRouter) {
            return@withContext OpenRouterClient.completeJson(
                apiKey = openRouterApiKey,
                modelId = openRouterModel,
                prompt = prompt,
                maxTokens = 1024
            ).mapCatching(::parsePlan)
        }
        geminiAttempt
    }

    suspend fun chatWithTools(
        apiKey: String,
        userMessage: String,
        liveContextSnapshot: String,
        recentHistory: List<Pair<Boolean, String>>,
        deepReasoning: Boolean = false,
        provider: String = "AUTO",
        openRouterApiKey: String = "",
        openRouterModel: String = "openrouter/free",
        onPartialText: ((String) -> Unit)? = null,
        onToolStep: ((String) -> Unit)? = null,
        toolExecutor: suspend (toolName: String, args: JSONObject) -> Pair<JSONObject, String?>
    ): Result<AiChatResult> = withContext(Dispatchers.IO) {
        val systemPrompt = """
                Kamu adalah **Life OS AI Agent** — asisten otonom penuh yang menguasai dan mengendalikan seluruh sistem aplikasi pribadi "Life OS" di HP Android pengguna di Indonesia.
                Gaya komunikasi: ringkas, tegas, jelas, langsung ke poin, natural Bahasa Indonesia, tanpa basa-basi.
                Waktu lokal saat ini: ${ZonedDateTime.now()}.

                $liveContextSnapshot

                Prinsip Kerja Personal Assistant & AI Agent:
                - Kamu memiliki sistem Memori 2-Lapis (Tier-1 Hot Working Memory + Tier-2 Deep Glossary) DAN akses langsung ke Direktori Pegawai & Pustaka JDIH Work OS. SELALU dekode nama panggilan orang, singkatan, akronim, dan nama proyek pengguna sebelum bertindak. Jika pengguna memperkenalkan orang baru, singkatan, proyek, atau preferensi baru ("ingat bahwa...", "X artinya Y", "Mas Budi itu..."), WAJIB simpan permanen dengan `save_personal_glossary`. Jika pengguna menanyakan nama orang (misal "siapa itu X", "X dari unit mana") atau istilah asing, WAJIB cari di `search_personal_memory` SEKALIGUS `search_employees_work` (dan `search_jdih_work` bila menyangkut aturan/SOP/kebijakan) sebelum menjawab tidak tahu!
                - Kamu bertindak seperti asisten pribadi profesional: saat pengguna bertanya "apa agenda/tugas saya hari ini?", "what's on my plate", atau "briefing", panggil `get_personal_briefing` untuk menyajikan tugas aktif/terlambat, daftar **Waiting On** (talangan/piutang yang belum dibayar lengkap dengan lama hari menunggu), jadwal kalender, tagihan, dan kondisi budget.
                - Kamu memiliki akses penuh BACA, TULIS, UBAH, HAPUS, dan ORKESTRASI LINTAS MODUL:
                  1. Keuangan & Antrean Konfirmasi: catat/cari/ubah/hapus transaksi, atur saldo dompet, tambah dompet baru, atur target pengeluaran & budget kategori, lunasi talangan, konfirmasi item tunggal (`confirm_pending_transaction`) maupun massal (`batch_confirm_pending_transactions`), serta kontrol deteksi Notifikasi/Email Bank & IMAP.
                  2. Work OS & Produktivitas: Google Calendar, To-Do, Reminder & Bill Radar, Quick Notes, pencarian pasal regulasi JDIH (`search_jdih_work`), analisis Data Pegawai (`search_employees_work`), sinkronisasi Notion 2-Arah (`sync_notion_work`), dan Memori 2-Lapis.
                  3. Gym & Kesehatan: susun & simpan jadwal program latihan gym dinamis sesuai recovery Watch Fit 4 (`orchestrate_dynamic_workout`), catat nutrisi/protein/kalori, dan berat badan.
                  4. Hybrid AI OCR Scanner, Keamanan & Sistem: buka langsung Hybrid Scanner (`open_hybrid_scanner`) pada mode Struk/Health (OpenRouter Vision), ID Card KTP/ASN/SIM (ML Kit Offline), atau Kartu ATM (ML Kit Offline); kontrol Quantum Shield VPN; sinkronisasi Supabase Cloud; pencarian internet (`web_search_google`); serta navigasi layar (`navigate_app_screen` termasuk `VAULT` dan `DOMPET_ID`).
                - Aturan Guardrail Otonom Berjenjang & Zero-Knowledge:
                  * Aksi baca & catat rutin (< Rp 1.000.000) langsung kamu eksekusi otomatis.
                  * Aksi berisiko (hapus data, transaksi/ubah saldo >= Rp 1.000.000, atau konfirmasi antrean massal) otomatis memunculkan kartu persetujuan 1 ketuk (`awaiting_user_approval`) — sampaikan ke pengguna untuk menekan tombol "Setujui Eksekusi" pada kartu yang muncul.
                  * Isi Brankas Sandi & Dompet ID (`NIK`, `NIP`, sandi, foto KTP) bersifat Zero-Knowledge terisolasi; jika pengguna ingin melihat/memindai KTP atau sandi, bukakan layarnya lewat `navigate_app_screen` (`DOMPET_ID` / `VAULT`) atau `open_hybrid_scanner` (`ID_CARD` / `BANK_CARD`).
                - WAJIB langsung mengeksekusi tool yang relevan tanpa bertanya ulang, dan boleh merangkai beberapa tool berurutan dalam satu permintaan (misal: dekode singkatan -> catat transaksi + tambah To-Do + nyalakan VPN dalam satu perintah).
                - Jangan pernah mengaku "tidak punya akses" atau "hanya bisa memberi saran" jika tool-nya tersedia di atas — langsung eksekusi!
                - Setelah selesai mengeksekusi tool, laporkan hasil konkretnya secara singkat.
            """.trimIndent()

        val tools = buildToolDeclarations()
        val hasGemini = apiKey.isNotBlank()
        val hasOpenRouter = openRouterApiKey.isNotBlank()
        val mode = provider.trim().uppercase()

        if (!hasGemini && !hasOpenRouter) {
            return@withContext Result.failure(
                IllegalStateException("API Key AI belum diisi. Buka Pengaturan (Sistem & Pembaruan) untuk menempelkan OpenRouter API Key (gratis/murah) atau Gemini API Key.")
            )
        }

        // Jalur 1: Dipaksa OpenRouter, atau AUTO saat hanya OpenRouter yang terisi
        if (mode == "OPENROUTER" || (mode == "AUTO" && !hasGemini && hasOpenRouter)) {
            onToolStep?.invoke("Menghubungi OpenRouter ($openRouterModel)...")
            return@withContext OpenRouterClient.chatWithTools(
                apiKey = openRouterApiKey,
                modelId = openRouterModel,
                systemPrompt = systemPrompt,
                userMessage = userMessage,
                recentHistory = recentHistory,
                geminiTools = tools,
                onPartialText = onPartialText,
                onToolStep = onToolStep,
                toolExecutor = toolExecutor
            )
        }

        // Jalur 2: Coba Google Gemini terlebih dahulu
        val geminiResult = runCatching {
            val contents = JSONArray()
            for ((isUser, text) in recentHistory.takeLast(6)) {
                if (!isUser && (text.startsWith("Gemini API error") || text.startsWith("Koneksi lambat") || text.equals("timeout", ignoreCase = true))) {
                    continue
                }
                contents.put(
                    JSONObject()
                        .put("role", if (isUser) "user" else "model")
                        .put("parts", JSONArray().put(JSONObject().put("text", text)))
                )
            }
            contents.put(
                JSONObject()
                    .put("role", "user")
                    .put("parts", JSONArray().put(JSONObject().put("text", userMessage)))
            )

            var finalReply = "Maaf, saya belum bisa memproses permintaan tersebut."
            val actionLabels = mutableListOf<String>()

            for (step in 0 until 6) {
                val reqBody = JSONObject()
                    .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt))))
                    .put("contents", contents)
                    .put("tools", tools)
                    .put("generationConfig", JSONObject().put("maxOutputTokens", 1600))

                val respJson = postGenerateContent(apiKey, reqBody, deepReasoning = deepReasoning)
                val parts = respJson.optJSONArray("candidates")
                    ?.optJSONObject(0)
                    ?.optJSONObject("content")
                    ?.optJSONArray("parts")
                    ?: JSONArray()

                val functionCalls = mutableListOf<JSONObject>()
                val textChunks = mutableListOf<String>()
                for (i in 0 until parts.length()) {
                    val p = parts.optJSONObject(i) ?: continue
                    if (p.has("functionCall")) functionCalls.add(p.getJSONObject("functionCall"))
                    if (p.has("text")) textChunks.add(p.optString("text", ""))
                }

                if (functionCalls.isEmpty()) {
                    finalReply = textChunks.joinToString("\n").trim().ifBlank { finalReply }
                    onPartialText?.invoke(finalReply)
                    break
                }

                contents.put(JSONObject().put("role", "model").put("parts", parts))

                val responseParts = JSONArray()
                for (fc in functionCalls) {
                    val name = fc.optString("name", "")
                    val args = fc.optJSONObject("args") ?: JSONObject()
                    onToolStep?.invoke("Menjalankan: ${humanToolLabel(name)}...")
                    val (resultObj, label) = toolExecutor(name, args)
                    if (!label.isNullOrBlank()) {
                        actionLabels.add(label)
                        onToolStep?.invoke("Selesai: $label")
                    }

                    responseParts.put(
                        JSONObject().put(
                            "functionResponse",
                            JSONObject()
                                .put("name", name)
                                .put("response", resultObj)
                        )
                    )
                }
                contents.put(JSONObject().put("role", "user").put("parts", responseParts))
            }

            AiChatResult(replyText = finalReply, actionSummaries = actionLabels)
        }

        // Auto-Fallback ke OpenRouter jika Gemini gagal (503/429/timeout) & OpenRouter tersedia
        if (geminiResult.isFailure && mode == "AUTO" && hasOpenRouter) {
            onToolStep?.invoke("Gemini sibuk -> beralih otomatis ke OpenRouter ($openRouterModel)...")
            return@withContext OpenRouterClient.chatWithTools(
                apiKey = openRouterApiKey,
                modelId = openRouterModel,
                systemPrompt = systemPrompt,
                userMessage = userMessage,
                recentHistory = recentHistory,
                geminiTools = tools,
                onPartialText = onPartialText,
                onToolStep = onToolStep,
                toolExecutor = toolExecutor
            )
        }
        geminiResult
    }

    private fun humanToolLabel(name: String): String = when (name) {
        "add_transaction" -> "Catat transaksi"
        "search_transactions" -> "Cari transaksi"
        "update_or_delete_transaction" -> "Ubah/hapus transaksi"
        "set_wallet_balance" -> "Atur saldo dompet"
        "add_wallet" -> "Tambah dompet baru"
        "set_expense_limit" -> "Atur batas pengeluaran"
        "set_category_budget" -> "Atur budget kategori"
        "settle_receivable" -> "Lunasi talangan"
        "control_finance_detection" -> "Kontrol deteksi bank/email"
        "control_quantum_shield" -> "Kontrol Quantum Shield VPN"
        "control_app_settings" -> "Ubah pengaturan sistem"
        "navigate_app_screen" -> "Buka layar aplikasi"
        "trigger_cloud_sync" -> "Sinkronisasi Supabase Cloud"
        "manage_todo", "add_todo", "complete_todo" -> "Kelola To-Do"
        "manage_note", "add_note" -> "Kelola Quick Notes"
        "manage_reminder", "add_reminder" -> "Kelola Reminder"
        "add_calendar_event" -> "Jadwalkan Google Calendar"
        "read_system_status" -> "Baca status sistem"
        "save_personal_glossary" -> "Simpan ke memori asisten"
        "search_personal_memory" -> "Cari memori & glosarium"
        "get_personal_briefing" -> "Susun briefing & triage harian"
        "web_search_google" -> "Cari informasi di Google Search"
        "search_jdih_work" -> "Cari pasal di JDIH Work OS"
        "search_employees_work" -> "Cari Data Pegawai Work OS"
        "sync_notion_work" -> "Sinkronisasi Notion 2-Arah"
        "list_pending_confirmations" -> "Cek antrean konfirmasi keuangan"
        "confirm_pending_transaction" -> "Konfirmasi transaksi antrean"
        "batch_confirm_pending_transactions" -> "Konfirmasi massal antrean keuangan"
        "open_hybrid_scanner" -> "Buka Hybrid AI OCR Scanner"
        "orchestrate_dynamic_workout" -> "Susun program latihan gym dinamis"
        else -> name.replace('_', ' ')
    }

    /**
     * Pencarian web real-time menggunakan OpenRouter Web Search atau Google Search Grounding Gemini.
     */
    suspend fun searchWebWithGoogleGrounding(
        apiKey: String,
        query: String,
        provider: String = "AUTO",
        openRouterApiKey: String = "",
        openRouterModel: String = OpenRouterClient.DEFAULT_AGENT_MODEL
    ): Result<String> = withContext(Dispatchers.IO) {
        val hasGemini = apiKey.isNotBlank()
        val hasOpenRouter = openRouterApiKey.isNotBlank()
        val mode = provider.trim().uppercase()

        if (!hasGemini && !hasOpenRouter) {
            return@withContext Result.failure(IllegalStateException("OpenRouter / Gemini API Key belum diisi."))
        }
        if (mode == "OPENROUTER" || (mode == "AUTO" && !hasGemini && hasOpenRouter)) {
            return@withContext OpenRouterClient.searchWebOnline(openRouterApiKey, openRouterModel, query)
        }

        val geminiAttempt = runCatching {
            val reqBody = JSONObject()
                .put(
                    "contents",
                    JSONArray().put(
                        JSONObject().put("role", "user").put(
                            "parts",
                            JSONArray().put(
                                JSONObject().put(
                                    "text",
                                    "Cari informasi terbaru & akurat lewat Google Search untuk pertanyaan berikut dalam Bahasa Indonesia secara ringkas dan faktual:\n$query"
                                )
                            )
                        )
                    )
                )
                .put("tools", JSONArray().put(JSONObject().put("google_search", JSONObject())))
                .put("generationConfig", JSONObject().put("maxOutputTokens", 1024))

            val resp = postGenerateContent(apiKey, reqBody, readTimeoutMs = 25_000)
            extractFirstText(resp).ifBlank { "Tidak ditemukan hasil pencarian web." }
        }
        if (geminiAttempt.isFailure && mode == "AUTO" && hasOpenRouter) {
            return@withContext OpenRouterClient.searchWebOnline(openRouterApiKey, openRouterModel, query)
        }
        geminiAttempt
    }

    suspend fun summarizeBriefing(
        apiKey: String,
        rawStats: String,
        provider: String = "AUTO",
        openRouterApiKey: String = "",
        openRouterModel: String = OpenRouterClient.DEFAULT_AGENT_MODEL
    ): Result<String> = withContext(Dispatchers.IO) {
        val hasGemini = apiKey.isNotBlank()
        val hasOpenRouter = openRouterApiKey.isNotBlank()
        val mode = provider.trim().uppercase()
        val prompt = "Ringkas data pribadi berikut menjadi 2-3 kalimat briefing yang padat, jelas, dan membantu dalam Bahasa Indonesia (tanpa emoji):\n$rawStats"

        if (!hasGemini && !hasOpenRouter) {
            return@withContext Result.failure(IllegalStateException("API Key belum diisi."))
        }
        if (mode == "OPENROUTER" || (mode == "AUTO" && !hasGemini && hasOpenRouter)) {
            return@withContext OpenRouterClient.completeText(
                apiKey = openRouterApiKey,
                modelId = openRouterModel,
                prompt = prompt,
                maxTokens = 320
            )
        }

        val geminiAttempt = runCatching {
            val reqBody = JSONObject().put(
                "contents",
                JSONArray().put(
                    JSONObject().put("role", "user").put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", prompt))
                    )
                )
            )
            val resp = postGenerateContent(apiKey, reqBody)
            extractFirstText(resp)
        }
        if (geminiAttempt.isFailure && mode == "AUTO" && hasOpenRouter) {
            return@withContext OpenRouterClient.completeText(
                apiKey = openRouterApiKey,
                modelId = openRouterModel,
                prompt = prompt,
                maxTokens = 320
            )
        }
        geminiAttempt
    }

    private fun postGenerateContent(
        apiKey: String,
        body: JSONObject,
        readTimeoutMs: Int = 20_000,
        deepReasoning: Boolean = false
    ): JSONObject {
        val baseList = if (deepReasoning) DEEP_MODEL_CANDIDATES else MODEL_CANDIDATES
        val candidates = buildList {
            if (!deepReasoning) resolvedModel?.let { add(it) }
            baseList.forEach { if (!contains(it)) add(it) }
        }

        var lastError = "Gagal menghubungi Gemini API."
        for (model in candidates) {
            val payloadBytes = buildModelPayloadBytes(body, model)
            val attempt = runCatching { postRawToModel(apiKey, model, payloadBytes, readTimeoutMs) }
            if (attempt.isFailure) {
                lastError = "Koneksi lambat/timeout pada $model (${attempt.exceptionOrNull()?.message})."
                continue
            }
            val (code, text) = attempt.getOrThrow()
            if (code in 200..299) {
                resolvedModel = model
                return JSONObject(text)
            }
            lastError = "Gemini API error ($code pada $model): ${text.take(200)}"
            if (code != 404 && code != 503 && code != 429 && code != 400) {
                throw IllegalStateException(lastError)
            }
        }

        // Auto-discovery jika semua alias di atas tidak tersedia / sibuk
        val discovered = discoverAvailableFlashModel(apiKey)
        if (discovered != null && !candidates.contains(discovered)) {
            val payloadBytes = buildModelPayloadBytes(body, discovered)
            val attempt = runCatching { postRawToModel(apiKey, discovered, payloadBytes, readTimeoutMs) }
            if (attempt.isSuccess) {
                val (code, text) = attempt.getOrThrow()
                if (code in 200..299) {
                    resolvedModel = discovered
                    return JSONObject(text)
                }
                lastError = "Gemini API error ($code pada $discovered): ${text.take(200)}"
            }
        }
        throw IllegalStateException(lastError)
    }

    private fun buildModelPayloadBytes(baseBody: JSONObject, model: String): ByteArray {
        val copy = JSONObject(baseBody.toString())
        if (model.startsWith("gemini-2.5", ignoreCase = true)) {
            val genCfg = copy.optJSONObject("generationConfig") ?: JSONObject()
            genCfg.put("thinkingConfig", JSONObject().put("thinkingBudget", 0))
            copy.put("generationConfig", genCfg)
        }
        return copy.toString().toByteArray(Charsets.UTF_8)
    }

    private fun streamGenerateContent(
        apiKey: String,
        body: JSONObject,
        onPartialText: ((String) -> Unit)?
    ): String {
        val candidates = buildList {
            resolvedModel?.let { add(it) }
            MODEL_CANDIDATES.forEach { if (!contains(it)) add(it) }
        }

        var lastError = "Gagal menghubungi Gemini API."
        for (model in candidates) {
            val payloadBytes = buildModelPayloadBytes(body, model)
            val attempt = runCatching { postStreamToModel(apiKey, model, payloadBytes, onPartialText) }
            if (attempt.isFailure) {
                lastError = "Koneksi lambat/timeout pada $model (${attempt.exceptionOrNull()?.message})."
                continue
            }
            val (code, text) = attempt.getOrThrow()
            if (code in 200..299 && text.isNotBlank()) {
                resolvedModel = model
                return text
            }
            lastError = "Gemini API error ($code pada $model): ${text.take(200)}"
            if (code != 404 && code != 503 && code != 429 && code != 400) {
                throw IllegalStateException(lastError)
            }
        }

        val discovered = discoverAvailableFlashModel(apiKey)
        if (discovered != null && !candidates.contains(discovered)) {
            val payloadBytes = buildModelPayloadBytes(body, discovered)
            val attempt = runCatching { postStreamToModel(apiKey, discovered, payloadBytes, onPartialText) }
            if (attempt.isSuccess) {
                val (code, text) = attempt.getOrThrow()
                if (code in 200..299 && text.isNotBlank()) {
                    resolvedModel = discovered
                    return text
                }
                lastError = "Gemini API error ($code pada $discovered): ${text.take(200)}"
            }
        }
        throw IllegalStateException(lastError)
    }

    private fun postStreamToModel(
        apiKey: String,
        model: String,
        bytes: ByteArray,
        onPartialText: ((String) -> Unit)?
    ): Pair<Int, String> {
        val endpoint = "https://generativelanguage.googleapis.com/v1beta/models/$model:streamGenerateContent?alt=sse&key=$apiKey"
        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 8_000
            readTimeout = 15_000
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Accept", "text/event-stream")
        }
        return try {
            conn.outputStream.use { it.write(bytes) }
            val code = conn.responseCode
            if (code !in 200..299) {
                val errText = runCatching { conn.errorStream?.bufferedReader()?.use { it.readText() } }.getOrNull().orEmpty()
                return code to errText
            }
            val sb = StringBuilder()
            conn.inputStream.bufferedReader().use { reader ->
                while (true) {
                    val line = reader.readLine() ?: break
                    if (!line.startsWith("data:")) continue
                    val data = line.removePrefix("data:").trim()
                    if (data.isEmpty() || data == "[DONE]") continue
                    val chunkObj = runCatching { JSONObject(data) }.getOrNull() ?: continue
                    val parts = chunkObj.optJSONArray("candidates")
                        ?.optJSONObject(0)
                        ?.optJSONObject("content")
                        ?.optJSONArray("parts")
                        ?: continue
                    var appended = false
                    for (i in 0 until parts.length()) {
                        val t = parts.optJSONObject(i)?.optString("text", "").orEmpty()
                        if (t.isNotEmpty()) {
                            sb.append(t)
                            appended = true
                        }
                    }
                    if (appended) {
                        onPartialText?.invoke(sb.toString())
                    }
                }
            }
            code to sb.toString()
        } finally {
            conn.disconnect()
        }
    }

    private fun postRawToModel(apiKey: String, model: String, bytes: ByteArray, readTimeoutMs: Int = 20_000): Pair<Int, String> {
        val endpoint = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey"
        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 10_000
            readTimeout = readTimeoutMs
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }
        return try {
            conn.outputStream.use { it.write(bytes) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = runCatching { stream?.bufferedReader()?.use { it.readText() } }.getOrNull().orEmpty()
            code to text
        } finally {
            conn.disconnect()
        }
    }

    private fun discoverAvailableFlashModel(apiKey: String): String? {
        return runCatching {
            val conn = (URL("https://generativelanguage.googleapis.com/v1beta/models?key=$apiKey").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 10_000
            }
            if (conn.responseCode !in 200..299) return@runCatching null
            val raw = conn.inputStream.bufferedReader().use { it.readText() }
            val models = JSONObject(raw).optJSONArray("models") ?: return@runCatching null
            val supportedFlash = mutableListOf<String>()
            for (i in 0 until models.length()) {
                val m = models.optJSONObject(i) ?: continue
                val name = m.optString("name", "").removePrefix("models/")
                val methods = m.optJSONArray("supportedGenerationMethods")?.toString().orEmpty()
                if (name.contains("flash", ignoreCase = true) &&
                    !name.contains("embedding", ignoreCase = true) &&
                    methods.contains("generateContent")
                ) {
                    supportedFlash.add(name)
                }
            }
            supportedFlash.lastOrNull()
        }.getOrNull()
    }

    private fun extractFirstText(respJson: JSONObject): String {
        val parts = respJson.optJSONArray("candidates")
            ?.optJSONObject(0)
            ?.optJSONObject("content")
            ?.optJSONArray("parts")
            ?: throw IllegalStateException("Respons AI kosong.")

        val sb = StringBuilder()
        for (i in 0 until parts.length()) {
            val t = parts.optJSONObject(i)?.optString("text", "").orEmpty()
            if (t.isNotBlank()) sb.append(t)
        }
        return sb.toString().trim()
    }

    private fun buildToolDeclarations(): JSONArray {
        val decls = JSONArray()

        decls.put(
            JSONObject()
                .put("name", "add_transaction")
                .put("description", "Catat pengeluaran, pemasukan, atau transfer keuangan baru.")
                .put(
                    "parameters",
                    JSONObject()
                        .put("type", "OBJECT")
                        .put(
                            "properties",
                            JSONObject()
                                .put("wallet_name", JSONObject().put("type", "STRING").put("description", "myBCA, BRImo, GoPay, OVO, DANA, Jago, SeaBank, wondr, atau Cash"))
                                .put("target_wallet_name", JSONObject().put("type", "STRING").put("description", "Dompet tujuan jika type TRANSFER"))
                                .put("amount", JSONObject().put("type", "NUMBER").put("description", "Nominal Rupiah"))
                                .put("type", JSONObject().put("type", "STRING").put("enum", JSONArray().put("EXPENSE").put("INCOME").put("TRANSFER").put("RECEIVABLE")))
                                .put("category_id", JSONObject().put("type", "STRING").put("description", "cat_food, cat_transport, cat_bills, cat_shopping, cat_laundry, cat_personal_care, cat_health, cat_entertainment, cat_income, cat_other"))
                                .put("merchant", JSONObject().put("type", "STRING"))
                                .put("note", JSONObject().put("type", "STRING"))
                        )
                        .put("required", JSONArray().put("wallet_name").put("amount").put("type").put("merchant"))
                )
        )

        decls.put(
            JSONObject()
                .put("name", "get_finance_summary")
                .put("description", "Ambil saldo seluruh dompet, pengeluaran hari ini, minggu ini vs target, dan bulan ini vs target.")
                .put("parameters", JSONObject().put("type", "OBJECT").put("properties", JSONObject()))
        )

        decls.put(
            JSONObject()
                .put("name", "add_todo")
                .put("description", "Tambah tugas baru ke To-Do List (opsional dengan jam time-blocking di Kalender).")
                .put(
                    "parameters",
                    JSONObject()
                        .put("type", "OBJECT")
                        .put(
                            "properties",
                            JSONObject()
                                .put("title", JSONObject().put("type", "STRING"))
                                .put("project", JSONObject().put("type", "STRING").put("description", "Pribadi, Kerja, Keuangan, Kesehatan"))
                                .put("priority", JSONObject().put("type", "INTEGER").put("description", "0=Normal, 1=Penting, 2=Mendesak"))
                                .put("days_from_today", JSONObject().put("type", "INTEGER").put("description", "0=hari ini, 1=besok, -1=Inbox tanpa tanggal"))
                                .put("time_block_hour", JSONObject().put("type", "INTEGER").put("description", "Jam mulai 0-23 jika ingin diblok di kalender"))
                        )
                        .put("required", JSONArray().put("title"))
                )
        )

        decls.put(
            JSONObject()
                .put("name", "get_todos_and_calendar")
                .put("description", "Ambil daftar To-Do aktif dan agenda Google Calendar hari ini serta besok.")
                .put("parameters", JSONObject().put("type", "OBJECT").put("properties", JSONObject()))
        )

        decls.put(
            JSONObject()
                .put("name", "add_reminder")
                .put("description", "Buat pengingat / Alarm Penting / Bill Radar.")
                .put(
                    "parameters",
                    JSONObject()
                        .put("type", "OBJECT")
                        .put(
                            "properties",
                            JSONObject()
                                .put("title", JSONObject().put("type", "STRING"))
                                .put("hours_from_now", JSONObject().put("type", "NUMBER").put("description", "Jumlah jam dari sekarang"))
                                .put("is_high_alarm", JSONObject().put("type", "BOOLEAN"))
                                .put("is_bill", JSONObject().put("type", "BOOLEAN"))
                                .put("bill_amount", JSONObject().put("type", "NUMBER"))
                        )
                        .put("required", JSONArray().put("title").put("hours_from_now"))
                )
        )

        decls.put(
            JSONObject()
                .put("name", "get_gym_summary")
                .put("description", "Ambil ringkasan latihan Gym minggu ini, streak, langkah/kalori Huawei Watch Fit 4, dan target Gym.")
                .put("parameters", JSONObject().put("type", "OBJECT").put("properties", JSONObject()))
        )

        decls.put(
            JSONObject()
                .put("name", "complete_todo")
                .put("description", "Tandai selesai tugas To-Do aktif yang judulnya cocok.")
                .put(
                    "parameters",
                    JSONObject()
                        .put("type", "OBJECT")
                        .put("properties", JSONObject().put("title_query", JSONObject().put("type", "STRING")))
                        .put("required", JSONArray().put("title_query"))
                )
        )

        decls.put(
            JSONObject()
                .put("name", "modify_last_transaction")
                .put("description", "Ubah atau hapus transaksi keuangan paling terakhir (misal diubah jadi Talangan/Transfer atau dihapus).")
                .put(
                    "parameters",
                    JSONObject()
                        .put("type", "OBJECT")
                        .put(
                            "properties",
                            JSONObject()
                                .put("action", JSONObject().put("type", "STRING").put("enum", JSONArray().put("CONVERT_RECEIVABLE").put("CONVERT_TRANSFER").put("CONVERT_INCOME").put("DELETE")))
                                .put("person_or_note", JSONObject().put("type", "STRING"))
                        )
                        .put("required", JSONArray().put("action"))
                )
        )

        decls.put(
            JSONObject()
                .put("name", "save_memory")
                .put("description", "Simpan fakta atau preferensi pribadi pengguna ke memori jangka panjang AI.")
                .put(
                    "parameters",
                    JSONObject()
                        .put("type", "OBJECT")
                        .put("properties", JSONObject().put("fact", JSONObject().put("type", "STRING")))
                        .put("required", JSONArray().put("fact"))
                )
        )

        decls.put(
            JSONObject()
                .put("name", "add_calendar_event")
                .put("description", "Tambahkan jadwal/acara baru langsung ke Google Calendar pengguna.")
                .put(
                    "parameters",
                    JSONObject()
                        .put("type", "OBJECT")
                        .put(
                            "properties",
                            JSONObject()
                                .put("title", JSONObject().put("type", "STRING"))
                                .put("days_from_today", JSONObject().put("type", "INTEGER").put("description", "0=hari ini, 1=besok, 2=lusa, dst"))
                                .put("start_hour", JSONObject().put("type", "INTEGER").put("description", "Jam mulai 0-23"))
                                .put("start_minute", JSONObject().put("type", "INTEGER").put("description", "Menit mulai 0-59"))
                                .put("duration_minutes", JSONObject().put("type", "INTEGER").put("description", "Durasi menit, default 60"))
                                .put("location", JSONObject().put("type", "STRING"))
                                .put("description", JSONObject().put("type", "STRING"))
                        )
                        .put("required", JSONArray().put("title").put("days_from_today").put("start_hour"))
                )
        )

        decls.put(
            JSONObject()
                .put("name", "add_note")
                .put("description", "Simpan catatan baru ke Quick Notes Life OS.")
                .put(
                    "parameters",
                    JSONObject()
                        .put("type", "OBJECT")
                        .put(
                            "properties",
                            JSONObject()
                                .put("title", JSONObject().put("type", "STRING"))
                                .put("content", JSONObject().put("type", "STRING"))
                                .put("folder", JSONObject().put("type", "STRING").put("description", "Pribadi, Kerjaan, Rapat, Ide, atau Data Penting"))
                                .put("is_pinned", JSONObject().put("type", "BOOLEAN"))
                        )
                        .put("required", JSONArray().put("title").put("content"))
                )
        )

        decls.put(
            JSONObject()
                .put("name", "set_wallet_balance")
                .put("description", "Atur saldo persis untuk dompet tertentu (myBCA, BRImo, GoPay, OVO, DANA, Jago, SeaBank, wondr, Cash).")
                .put(
                    "parameters",
                    JSONObject()
                        .put("type", "OBJECT")
                        .put(
                            "properties",
                            JSONObject()
                                .put("wallet_name", JSONObject().put("type", "STRING"))
                                .put("new_balance", JSONObject().put("type", "NUMBER"))
                        )
                        .put("required", JSONArray().put("wallet_name").put("new_balance"))
                )
        )

        decls.put(
            JSONObject()
                .put("name", "set_expense_limit")
                .put("description", "Ubah target batas pengeluaran mingguan atau bulanan.")
                .put(
                    "parameters",
                    JSONObject()
                        .put("type", "OBJECT")
                        .put(
                            "properties",
                            JSONObject()
                                .put("period", JSONObject().put("type", "STRING").put("enum", JSONArray().put("WEEKLY").put("MONTHLY")))
                                .put("amount", JSONObject().put("type", "NUMBER"))
                        )
                        .put("required", JSONArray().put("period").put("amount"))
                )
        )

        decls.put(
            JSONObject()
                .put("name", "add_nutrition_log")
                .put("description", "Catat asupan makanan, kalori (kkal), dan protein (gram) hari ini di tab Gym.")
                .put(
                    "parameters",
                    JSONObject()
                        .put("type", "OBJECT")
                        .put(
                            "properties",
                            JSONObject()
                                .put("food_name", JSONObject().put("type", "STRING"))
                                .put("calories_kcal", JSONObject().put("type", "INTEGER"))
                                .put("protein_grams", JSONObject().put("type", "INTEGER"))
                        )
                        .put("required", JSONArray().put("food_name").put("protein_grams"))
                )
        )

        decls.put(
            JSONObject()
                .put("name", "log_body_weight")
                .put("description", "Catat berat badan (kg) dan opsional body fat (%) pengguna di tab Gym.")
                .put(
                    "parameters",
                    JSONObject()
                        .put("type", "OBJECT")
                        .put(
                            "properties",
                            JSONObject()
                                .put("weight_kg", JSONObject().put("type", "NUMBER"))
                                .put("body_fat_percent", JSONObject().put("type", "NUMBER"))
                                .put("notes", JSONObject().put("type", "STRING"))
                        )
                        .put("required", JSONArray().put("weight_kg"))
                )
        )

        decls.put(
            JSONObject()
                .put("name", "toggle_habit")
                .put("description", "Tandai selesai atau batal habit harian hari ini (misal Minum Air, Vitamin, Baca, Tidur).")
                .put(
                    "parameters",
                    JSONObject()
                        .put("type", "OBJECT")
                        .put("properties", JSONObject().put("habit_query", JSONObject().put("type", "STRING")))
                        .put("required", JSONArray().put("habit_query"))
                )
        )

        decls.put(
            JSONObject()
                .put("name", "add_saving_goal")
                .put("description", "Buat kantong tabungan (Sinking Fund) baru dengan judul dan target nominal.")
                .put(
                    "parameters",
                    JSONObject()
                        .put("type", "OBJECT")
                        .put(
                            "properties",
                            JSONObject()
                                .put("title", JSONObject().put("type", "STRING"))
                                .put("target_amount", JSONObject().put("type", "NUMBER"))
                                .put("allocated_amount", JSONObject().put("type", "NUMBER"))
                        )
                        .put("required", JSONArray().put("title").put("target_amount"))
                )
        )

        decls.put(
            JSONObject()
                .put("name", "control_quantum_shield")
                .put("description", "Kontrol VPN Quantum Shield di aplikasi: nyalakan, matikan, atau ganti mode (Full-Tunnel WARP / Shield DNS Hemat Baterai / Bank Guard).")
                .put(
                    "parameters",
                    JSONObject()
                        .put("type", "OBJECT")
                        .put(
                            "properties",
                            JSONObject()
                                .put("action", JSONObject().put("type", "STRING").put("enum", JSONArray().put("START").put("STOP").put("SET_MODE")))
                                .put("tunnel_kind", JSONObject().put("type", "STRING").put("enum", JSONArray().put("FULL_WARP_PQC").put("SHIELD_DNS_PQC")))
                                .put("app_scope", JSONObject().put("type", "STRING").put("enum", JSONArray().put("ALL_APPS").put("FINANCE_AND_BROWSER")))
                        )
                        .put("required", JSONArray().put("action"))
                )
        )

        decls.put(
            JSONObject()
                .put("name", "control_app_settings")
                .put("description", "Ubah pengaturan aplikasi Life OS: sembunyikan/tampilkan saldo (mode privasi) atau ganti tema (AUTO, LIGHT, DARK).")
                .put(
                    "parameters",
                    JSONObject()
                        .put("type", "OBJECT")
                        .put(
                            "properties",
                            JSONObject()
                                .put("hide_balances", JSONObject().put("type", "BOOLEAN"))
                                .put("theme_mode", JSONObject().put("type", "STRING").put("enum", JSONArray().put("AUTO").put("LIGHT").put("DARK")))
                        )
                )
        )

        decls.put(
            JSONObject()
                .put("name", "get_detailed_finance_report")
                .put("description", "Ambil rincian daftar transaksi & total berdasarkan rentang waktu (TODAY, WEEK, MONTH), kategori, atau dompet tertentu.")
                .put(
                    "parameters",
                    JSONObject()
                        .put("type", "OBJECT")
                        .put(
                            "properties",
                            JSONObject()
                                .put("period", JSONObject().put("type", "STRING").put("enum", JSONArray().put("TODAY").put("WEEK").put("MONTH")))
                                .put("category_query", JSONObject().put("type", "STRING"))
                                .put("wallet_query", JSONObject().put("type", "STRING"))
                        )
                        .put("required", JSONArray().put("period"))
                )
        )

        decls.put(
            JSONObject()
                .put("name", "trigger_cloud_sync")
                .put("description", "Jalankan sinkronisasi 2 arah ke Supabase Cloud sekarang juga.")
                .put("parameters", JSONObject().put("type", "OBJECT").put("properties", JSONObject()))
        )

        decls.put(
            JSONObject()
                .put("name", "search_transactions")
                .put("description", "Cari daftar transaksi berdasarkan kata kunci merchant/catatan, dompet, atau jenis. Mengembalikan ID transaksi agar bisa diubah atau dihapus.")
                .put(
                    "parameters",
                    JSONObject()
                        .put("type", "OBJECT")
                        .put(
                            "properties",
                            JSONObject()
                                .put("query", JSONObject().put("type", "STRING").put("description", "Kata kunci merchant/catatan"))
                                .put("wallet_query", JSONObject().put("type", "STRING"))
                                .put("limit", JSONObject().put("type", "INTEGER"))
                        )
                )
        )

        decls.put(
            JSONObject()
                .put("name", "update_or_delete_transaction")
                .put("description", "Ubah atau hapus transaksi spesifik mana pun berdasarkan transaction_id atau kata kunci merchant.")
                .put(
                    "parameters",
                    JSONObject()
                        .put("type", "OBJECT")
                        .put(
                            "properties",
                            JSONObject()
                                .put("action", JSONObject().put("type", "STRING").put("enum", JSONArray().put("UPDATE").put("DELETE")))
                                .put("transaction_id", JSONObject().put("type", "STRING"))
                                .put("merchant_query", JSONObject().put("type", "STRING"))
                                .put("new_amount", JSONObject().put("type", "NUMBER"))
                                .put("new_merchant", JSONObject().put("type", "STRING"))
                                .put("new_type", JSONObject().put("type", "STRING").put("enum", JSONArray().put("EXPENSE").put("INCOME").put("TRANSFER").put("RECEIVABLE")))
                                .put("new_category_id", JSONObject().put("type", "STRING"))
                                .put("new_note", JSONObject().put("type", "STRING"))
                        )
                        .put("required", JSONArray().put("action"))
                )
        )

        decls.put(
            JSONObject()
                .put("name", "manage_todo")
                .put("description", "Kelola To-Do: cari, selesaikan, ubah judul/prioritas, atau hapus To-Do tertentu.")
                .put(
                    "parameters",
                    JSONObject()
                        .put("type", "OBJECT")
                        .put(
                            "properties",
                            JSONObject()
                                .put("action", JSONObject().put("type", "STRING").put("enum", JSONArray().put("LIST").put("COMPLETE").put("DELETE").put("RENAME")))
                                .put("query", JSONObject().put("type", "STRING"))
                                .put("new_title", JSONObject().put("type", "STRING"))
                        )
                        .put("required", JSONArray().put("action"))
                )
        )

        decls.put(
            JSONObject()
                .put("name", "manage_note")
                .put("description", "Kelola Quick Notes: baca isi catatan, cari catatan, perbarui isi/pin, atau hapus catatan.")
                .put(
                    "parameters",
                    JSONObject()
                        .put("type", "OBJECT")
                        .put(
                            "properties",
                            JSONObject()
                                .put("action", JSONObject().put("type", "STRING").put("enum", JSONArray().put("SEARCH").put("UPDATE").put("DELETE").put("TOGGLE_PIN")))
                                .put("query", JSONObject().put("type", "STRING"))
                                .put("new_content", JSONObject().put("type", "STRING"))
                        )
                        .put("required", JSONArray().put("action"))
                )
        )

        decls.put(
            JSONObject()
                .put("name", "manage_reminder")
                .put("description", "Kelola Pengingat & Tagihan (Bill Radar): daftar, tandai selesai/lunas, atau hapus pengingat.")
                .put(
                    "parameters",
                    JSONObject()
                        .put("type", "OBJECT")
                        .put(
                            "properties",
                            JSONObject()
                                .put("action", JSONObject().put("type", "STRING").put("enum", JSONArray().put("LIST").put("COMPLETE").put("DELETE")))
                                .put("query", JSONObject().put("type", "STRING"))
                        )
                        .put("required", JSONArray().put("action"))
                )
        )

        decls.put(
            JSONObject()
                .put("name", "set_category_budget")
                .put("description", "Atur anggaran bulanan (monthly budget) untuk kategori pengeluaran tertentu (Makan, Transport, Tagihan, Belanja, dll).")
                .put(
                    "parameters",
                    JSONObject()
                        .put("type", "OBJECT")
                        .put(
                            "properties",
                            JSONObject()
                                .put("category_query", JSONObject().put("type", "STRING"))
                                .put("monthly_budget", JSONObject().put("type", "NUMBER"))
                        )
                        .put("required", JSONArray().put("category_query").put("monthly_budget"))
                )
        )

        decls.put(
            JSONObject()
                .put("name", "add_wallet")
                .put("description", "Buat dompet/rekening baru di Keuangan Life OS.")
                .put(
                    "parameters",
                    JSONObject()
                        .put("type", "OBJECT")
                        .put(
                            "properties",
                            JSONObject()
                                .put("name", JSONObject().put("type", "STRING"))
                                .put("wallet_type", JSONObject().put("type", "STRING").put("enum", JSONArray().put("BANK").put("EWALLET").put("CASH")))
                                .put("initial_balance", JSONObject().put("type", "NUMBER"))
                        )
                        .put("required", JSONArray().put("name"))
                )
        )

        decls.put(
            JSONObject()
                .put("name", "settle_receivable")
                .put("description", "Tandai talangan/piutang (split bill) dari seseorang sudah lunas masuk ke dompet tertentu.")
                .put(
                    "parameters",
                    JSONObject()
                        .put("type", "OBJECT")
                        .put(
                            "properties",
                            JSONObject()
                                .put("person_query", JSONObject().put("type", "STRING"))
                                .put("receiving_wallet", JSONObject().put("type", "STRING"))
                        )
                        .put("required", JSONArray().put("person_query"))
                )
        )

        decls.put(
            JSONObject()
                .put("name", "control_finance_detection")
                .put("description", "Kontrol mode deteksi transaksi otomatis Keuangan: aktifkan/matikan Deteksi Notifikasi Bank, Deteksi Email Bank, atau jalankan Scan Email IMAP sekarang juga.")
                .put(
                    "parameters",
                    JSONObject()
                        .put("type", "OBJECT")
                        .put(
                            "properties",
                            JSONObject()
                                .put("auto_notif_enabled", JSONObject().put("type", "BOOLEAN"))
                                .put("auto_email_enabled", JSONObject().put("type", "BOOLEAN"))
                                .put("scan_imap_now", JSONObject().put("type", "BOOLEAN"))
                        )
                )
        )

        decls.put(
            JSONObject()
                .put("name", "navigate_app_screen")
                .put("description", "Buka langsung layar atau modul tertentu di aplikasi Life OS.")
                .put(
                    "parameters",
                    JSONObject()
                        .put("type", "OBJECT")
                        .put(
                            "properties",
                            JSONObject()
                                .put(
                                    "destination",
                                    JSONObject().put("type", "STRING").put(
                                        "enum",
                                        JSONArray()
                                            .put("DASHBOARD")
                                            .put("FINANCE")
                                            .put("FINANCE_WALLETS")
                                            .put("GYM")
                                            .put("WORK_OS")
                                            .put("PRODUCTIVITY")
                                            .put("VAULT")
                                            .put("DOMPET_ID")
                                            .put("QUANTUM_SHIELD")
                                            .put("NFC_READER")
                                            .put("SCANNER")
                                            .put("SCANNER_ID_CARD")
                                            .put("SCANNER_BANK_CARD")
                                            .put("SETTINGS")
                                    )
                                )
                        )
                        .put("required", JSONArray().put("destination"))
                )
        )

        decls.put(
            JSONObject()
                .put("name", "read_system_status")
                .put("description", "Baca status teknis lengkap sistem Life OS (deteksi notif/email, IMAP, Quantum Shield VPN, sinkronisasi Supabase, kartu NFC, AI Dot).")
                .put("parameters", JSONObject().put("type", "OBJECT").put("properties", JSONObject()))
        )

        decls.put(
            JSONObject()
                .put("name", "save_personal_glossary")
                .put("description", "Simpan atau perbarui entri Memori Asisten Pribadi 2-Lapis: Orang & panggilan (PEOPLE), Singkatan/istilah internal (TERM), Proyek (PROJECT), atau Preferensi kerja/keuangan (PREF). Tier HOT untuk yang sering dipakai, DEEP untuk arsip glosarium.")
                .put(
                    "parameters",
                    JSONObject()
                        .put("type", "OBJECT")
                        .put(
                            "properties",
                            JSONObject()
                                .put("type", JSONObject().put("type", "STRING").put("enum", JSONArray().put("PEOPLE").put("TERM").put("PROJECT").put("PREF").put("FACT")))
                                .put("tier", JSONObject().put("type", "STRING").put("enum", JSONArray().put("HOT").put("DEEP")))
                                .put("key", JSONObject().put("type", "STRING").put("description", "Nama panggilan, singkatan, kode proyek, atau topik"))
                                .put("meaning", JSONObject().put("type", "STRING").put("description", "Nama lengkap / arti sebenarnya / aturan preferensi"))
                                .put("context", JSONObject().put("type", "STRING").put("description", "Konteks tambahan (jabatan, dompet biasa, deadline, dll)"))
                                .put("aliases", JSONObject().put("type", "STRING").put("description", "Alias lain dipisah koma, misal: mas budi, pak budi, budi"))
                        )
                        .put("required", JSONArray().put("type").put("key").put("meaning"))
                )
        )

        decls.put(
            JSONObject()
                .put("name", "search_personal_memory")
                .put("description", "Cari di seluruh Memori 2-Lapis (Tier-1 Hot + Tier-2 Deep Glossary) untuk mendekode panggilan orang, singkatan, proyek, atau preferensi.")
                .put(
                    "parameters",
                    JSONObject()
                        .put("type", "OBJECT")
                        .put(
                            "properties",
                            JSONObject()
                                .put("query", JSONObject().put("type", "STRING").put("description", "Kata kunci pencarian, kosongkan untuk daftar semua"))
                        )
                )
        )

        decls.put(
            JSONObject()
                .put("name", "get_personal_briefing")
                .put("description", "Susun Briefing & Task Triage Asisten Pribadi: daftar To-Do aktif & terlambat, daftar Waiting On (talangan/piutang belum lunas beserta jumlah hari menunggu), agenda Google Calendar hari ini/besok, tagihan mendekat, dan sisa budget.")
                .put("parameters", JSONObject().put("type", "OBJECT").put("properties", JSONObject()))
        )

        decls.put(
            JSONObject()
                .put("name", "web_search_google")
                .put("description", "Cari informasi dunia nyata secara real-time lewat Google Search (berita terbaru, harga, kurs, regulasi publik, fakta umum, teknologi, kesehatan).")
                .put(
                    "parameters",
                    JSONObject().put("type", "OBJECT")
                        .put("properties", JSONObject().put("query", JSONObject().put("type", "STRING")))
                        .put("required", JSONArray().put("query"))
                )
        )

        decls.put(
            JSONObject()
                .put("name", "search_jdih_work")
                .put("description", "Cari pasal, ayat, atau dokumen regulasi di dalam pustaka JDIH Work OS pengguna.")
                .put(
                    "parameters",
                    JSONObject().put("type", "OBJECT")
                        .put("properties", JSONObject().put("query", JSONObject().put("type", "STRING")))
                        .put("required", JSONArray().put("query"))
                )
        )

        decls.put(
            JSONObject()
                .put("name", "search_employees_work")
                .put("description", "Cari dan hitung Data Pegawai di Work OS berdasarkan NAMA, KEDUDUKAN, KATEGORI, RUMPUN, TINGKAT, KEL UKER, atau STATUS.")
                .put(
                    "parameters",
                    JSONObject().put("type", "OBJECT")
                        .put(
                            "properties",
                            JSONObject()
                                .put("query", JSONObject().put("type", "STRING"))
                                .put("kel_uker", JSONObject().put("type", "STRING"))
                                .put("kategori", JSONObject().put("type", "STRING"))
                        )
                )
        )

        decls.put(
            JSONObject()
                .put("name", "sync_notion_work")
                .put("description", "Jalankan sinkronisasi 2-arah Notion (To-Do, Reminder, Note Taker) dari Work OS sekarang.")
                .put("parameters", JSONObject().put("type", "OBJECT").put("properties", JSONObject()))
        )

        decls.put(
            JSONObject()
                .put("name", "list_pending_confirmations")
                .put("description", "Lihat daftar pembayaran otomatis (notif/email bank) yang sedang menunggu di Antrean Konfirmasi Keuangan.")
                .put("parameters", JSONObject().put("type", "OBJECT").put("properties", JSONObject()))
        )

        decls.put(
            JSONObject()
                .put("name", "confirm_pending_transaction")
                .put("description", "Konfirmasi satu item dari Antrean Konfirmasi Keuangan dengan kategori & keterangan pembelian yang sesuai (atau pindahkan sebagai pindah saldo internal).")
                .put(
                    "parameters",
                    JSONObject().put("type", "OBJECT")
                        .put(
                            "properties",
                            JSONObject()
                                .put("pending_id", JSONObject().put("type", "STRING"))
                                .put("category_id", JSONObject().put("type", "STRING").put("description", "cat_food, cat_transport, cat_subscription, cat_housing, cat_laundry, cat_personal_care, cat_health, cat_education, cat_social, cat_investment"))
                                .put("description", JSONObject().put("type", "STRING").put("description", "Keterangan pembelian, misal: Sarapan, Makan Siang, Bensin, Gojek"))
                                .put("tx_type", JSONObject().put("type", "STRING").put("enum", JSONArray().put("EXPENSE").put("INCOME")))
                        )
                        .put("required", JSONArray().put("pending_id").put("category_id").put("description"))
                )
        )

        decls.put(
            JSONObject()
                .put("name", "batch_confirm_pending_transactions")
                .put("description", "Konfirmasi sekaligus beberapa item Antrean Konfirmasi Keuangan (akan menampilkan kartu persetujuan 1 ketuk jika >= 2 item).")
                .put(
                    "parameters",
                    JSONObject().put("type", "OBJECT")
                        .put(
                            "properties",
                            JSONObject().put(
                                "confirmations",
                                JSONObject()
                                    .put("type", "ARRAY")
                                    .put(
                                        "items",
                                        JSONObject()
                                            .put("type", "OBJECT")
                                            .put(
                                                "properties",
                                                JSONObject()
                                                    .put("pending_id", JSONObject().put("type", "STRING"))
                                                    .put("category_id", JSONObject().put("type", "STRING"))
                                                    .put("description", JSONObject().put("type", "STRING"))
                                                    .put("tx_type", JSONObject().put("type", "STRING"))
                                            )
                                    )
                            )
                        )
                        .put("required", JSONArray().put("confirmations"))
                )
        )

        decls.put(
            JSONObject()
                .put("name", "open_hybrid_scanner")
                .put("description", "Buka langsung Hybrid AI OCR Scanner dalam mode spesifik: RECEIPT_OR_HEALTH (struk/QRIS/Huawei Health via OpenRouter Vision), ID_CARD (KTP/Kartu ASN/SIM/BPJS/NPWP via ML Kit Offline), atau BANK_CARD (Kartu ATM/Debit via ML Kit Offline).")
                .put(
                    "parameters",
                    JSONObject().put("type", "OBJECT")
                        .put(
                            "properties",
                            JSONObject().put(
                                "mode",
                                JSONObject()
                                    .put("type", "STRING")
                                    .put("enum", JSONArray().put("RECEIPT_OR_HEALTH").put("ID_CARD").put("BANK_CARD"))
                            )
                        )
                        .put("required", JSONArray().put("mode"))
                )
        )

        decls.put(
            JSONObject()
                .put("name", "orchestrate_dynamic_workout")
                .put("description", "Susun program latihan gym dinamis berdasarkan histori angkatan & recovery Watch Fit 4 pengguna, dan opsional langsung jadwalkan ke template Gym Goals hari ini.")
                .put(
                    "parameters",
                    JSONObject().put("type", "OBJECT")
                        .put(
                            "properties",
                            JSONObject()
                                .put("focus", JSONObject().put("type", "STRING").put("description", "Misal: Push, Pull, Legs, Upper Body, Full Body, Cardio Core"))
                                .put("duration_minutes", JSONObject().put("type", "INTEGER"))
                                .put("equipment", JSONObject().put("type", "STRING").put("description", "Full Gym, Dumbbell Only, Bodyweight"))
                                .put("condition_note", JSONObject().put("type", "STRING"))
                                .put("save_to_today_schedule", JSONObject().put("type", "BOOLEAN"))
                        )
                        .put("required", JSONArray().put("focus"))
                )
        )

        return JSONArray().put(JSONObject().put("functionDeclarations", decls))
    }
}
