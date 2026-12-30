package com.personal.lifeos.work

import com.personal.lifeos.LifeOsApp
import com.personal.lifeos.ai.PersonalAssistantMemory
import com.personal.lifeos.calendar.GoogleCalendarBridge
import com.personal.lifeos.ui.util.Formatters
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class WorkAiTurnResult(
    val replyText: String,
    val citationsSummary: String,
    val actionSummary: String
)

object WorkAiAgent {

    private val MODELS = listOf(
        "gemini-helium",
        "gemini-3.6-flash",
        "gemini-3.5-flash-lite",
        "gemini-flash-latest"
    )

    suspend fun chatWithWorkKnowledge(
        app: LifeOsApp,
        userMessage: String,
        recentHistory: List<Pair<Boolean, String>>,
        onStepUpdate: (String) -> Unit
    ): Result<WorkAiTurnResult> = withContext(Dispatchers.IO) {
        runCatching {
            val apiKey = app.preferences.geminiApiKey.value.trim()
            val orKey = app.preferences.openRouterApiKey.value.trim()
            val orModel = app.preferences.openRouterModel.value.trim()
            val provider = app.preferences.aiProvider.value.trim().uppercase()
            require(apiKey.isNotBlank() || orKey.isNotBlank()) {
                "API Key AI belum diisi. Buka Pengaturan Life OS (Sistem & Pembaruan) untuk menempelkan OpenRouter API Key atau Gemini API Key."
            }

            onStepUpdate("Memindai basis pengetahuan Work OS & JDIH...")
            val workDao = app.database.workDao()
            val allDocs = workDao.getAllJdihDocumentsSnapshot()
            val allChunks = workDao.getAllJdihChunksSnapshot()
            val allEmployees = workDao.getAllEmployeesSnapshot()
            val allTodos = app.productivityRepository.todos.first()
            val allNotes = app.productivityRepository.notes.first()
            val allReminders = app.productivityRepository.reminders.first().filter { !it.isBill }
            val allMemories = app.database.aiAndReceiptDao().getAllMemoriesSnapshot()

            // 1. Local Hybrid RAG: cari otomatis potongan pasal JDIH yang relevan dengan pertanyaan pengguna
            val ragHits = JdihDocumentProcessor.searchRelevantChunks(userMessage, allDocs, allChunks, limit = 8)
            val citations = mutableSetOf<String>()
            ragHits.forEach { hit ->
                val numPart = if (hit.document.docNumber.isNotBlank()) " No. ${hit.document.docNumber}/${hit.document.docYear}" else " (${hit.document.docYear})"
                citations.add("${hit.document.docType}$numPart [${hit.chunk.heading}]")
            }

            // 2. Bangun Konteks Eksekutif Mode Kerja (TERISOLASI 100% dari saldo/keuangan pribadi!)
            val contextSb = StringBuilder()
            contextSb.appendLine("KONTEKS SISTEM WORK OS (MODE KERJA TERISOLASI):")
            contextSb.appendLine("- Waktu Lokal: ${ZonedDateTime.now()}")
            contextSb.appendLine("- Integrasi Notion: ${if (app.preferences.notionConfigured.value) "TERHUBUNG (${app.preferences.lastNotionSyncStatus.value})" else "Belum dikonfigurasi"}")

            // Ringkasan Google Calendar Kerja (3 Hari Lalu s/d 14 Hari ke Depan agar paham konteks jadwal penuh)
            val zone = ZoneId.systemDefault()
            val startRangeMs = LocalDate.now(zone).minusDays(3).atStartOfDay(zone).toInstant().toEpochMilli()
            val endRangeMs = LocalDate.now(zone).plusDays(15).atStartOfDay(zone).toInstant().toEpochMilli()
            val calFilter = app.preferences.workCalendarFilter.value.trim().lowercase(Locale.ROOT)
            val calEvents = GoogleCalendarBridge.queryEventsInRange(app.applicationContext, startRangeMs, endRangeMs)
                .filter { ev ->
                    calFilter.isBlank() ||
                        ev.calendarName.lowercase(Locale.ROOT).contains(calFilter) ||
                        ev.accountName.lowercase(Locale.ROOT).contains(calFilter)
                }
            if (calEvents.isNotEmpty()) {
                contextSb.appendLine("- Jadwal Google Calendar Kerja (-3 s/d +14 Hari):")
                calEvents.take(20).forEach { e ->
                    contextSb.appendLine("  * ${Formatters.dateTime(e.startMs)} | ${e.title}${if (e.location.isNotBlank()) " @ ${e.location}" else ""}")
                }
            } else {
                contextSb.appendLine("- Jadwal Google Calendar Kerja: Kosong / izin belum aktif.")
            }

            // Ringkasan To-Do, Note, & Reminder Kerja
            val activeTodos = allTodos.filter { !it.isCompleted }
            contextSb.appendLine("- Tugas / To-Do Aktif (${activeTodos.size}):")
            activeTodos.take(10).forEach { t ->
                val dueStr = t.dueDateEpochMs?.let { " · Tenggat ${Formatters.dayHeader(it)}" }.orEmpty()
                contextSb.appendLine("  * [P${t.priority}] ${t.title} (${t.project}$dueStr)")
            }
            if (allNotes.isNotEmpty()) {
                contextSb.appendLine("- Note Taker / Notulensi Terbaru (${allNotes.size} total):")
                allNotes.take(6).forEach { n ->
                    contextSb.appendLine("  * ${n.title}: ${n.content.replace('\n', ' ').take(120)}")
                }
            }
            val activeRems = allReminders.filter { !it.isCompleted }
            if (activeRems.isNotEmpty()) {
                contextSb.appendLine("- Reminder Kerja Mendatang:")
                activeRems.take(6).forEach { r ->
                    contextSb.appendLine("  * ${r.title} · ${Formatters.dateTime(r.triggerAtEpochMs)}")
                }
            }

            // Statistik & Auto-RAG Data Pegawai
            contextSb.appendLine("- Direktori Data Pegawai: Total ${allEmployees.size} pegawai.")
            if (allEmployees.isNotEmpty()) {
                val byKategori = allEmployees.filter { it.kategori.isNotBlank() }.groupingBy { it.kategori }.eachCount()
                val byRumpun = allEmployees.filter { it.rumpun.isNotBlank() }.groupingBy { it.rumpun }.eachCount()
                val byUker = allEmployees.filter { it.kelUker.isNotBlank() }.groupingBy { it.kelUker }.eachCount()
                val byStatus = allEmployees.filter { it.status.isNotBlank() }.groupingBy { it.status }.eachCount()
                if (byKategori.isNotEmpty()) contextSb.appendLine("  * Per Kategori: " + byKategori.entries.take(10).joinToString(", ") { "${it.key}=${it.value}" })
                if (byRumpun.isNotEmpty()) contextSb.appendLine("  * Per Rumpun: " + byRumpun.entries.take(12).joinToString(", ") { "${it.key}=${it.value}" })
                if (byUker.isNotEmpty()) contextSb.appendLine("  * Per Kel Uker: " + byUker.entries.take(15).joinToString(", ") { "${it.key}=${it.value}" })
                if (byStatus.isNotEmpty()) contextSb.appendLine("  * Per Status: " + byStatus.entries.take(8).joinToString(", ") { "${it.key}=${it.value}" })

                // Auto-RAG Pegawai berdasarkan kata kunci pertanyaan pengguna
                val stopWords = setOf(
                    "siapa", "itu", "yang", "apa", "dari", "dan", "untuk", "saya", "kamu", "bagaimana",
                    "berapa", "tentang", "ada", "bisa", "tolong", "cari", "data", "pegawai", "nama", "dengan"
                )
                val tokens = userMessage.lowercase(Locale.ROOT)
                    .split(Regex("[^a-z0-9]+"))
                    .filter { it.length >= 3 && it !in stopWords }
                    .distinct()
                if (tokens.isNotEmpty()) {
                    val matchedEmps = allEmployees.mapNotNull { e ->
                        val hayName = e.nama.lowercase(Locale.ROOT)
                        val hayMeta = "${e.kedudukan} ${e.kategori} ${e.rumpun} ${e.tingkat} ${e.kelUker} ${e.status} ${e.extraInfo}".lowercase(Locale.ROOT)
                        var sc = 0
                        for (t in tokens) {
                            sc += when {
                                hayName.contains(t) -> 3
                                hayMeta.contains(t) -> 1
                                else -> 0
                            }
                        }
                        if (sc >= 3) Pair(sc, e) else null
                    }.sortedByDescending { it.first }.take(10)
                    if (matchedEmps.isNotEmpty()) {
                        contextSb.appendLine("  * Kecocokan Langsung Pegawai:")
                        matchedEmps.forEach { (_, e) ->
                            contextSb.appendLine(
                                "    - [No.${e.orderNo}] ${e.nama} | Kedudukan=${e.kedudukan} | Kategori=${e.kategori} | Rumpun=${e.rumpun} | Tingkat=${e.tingkat} | Kel Uker=${e.kelUker} | Status=${e.status}"
                            )
                        }
                    }
                }
            }

            // Katalog Dokumen JDIH
            contextSb.appendLine("- Pustaka JDIH Tersimpan (${allDocs.size} dokumen):")
            allDocs.take(15).forEach { d ->
                val num = if (d.docNumber.isNotBlank()) "No. ${d.docNumber} Tahun ${d.docYear}" else "Tahun ${d.docYear}"
                contextSb.appendLine("  * [ID:${d.id.take(8)}] [${d.docType}] $num tentang ${d.title} (Status: ${d.status})")
            }

            // Kutipan RAG Otomatis JDIH jika cocok dengan pertanyaan
            if (ragHits.isNotEmpty()) {
                contextSb.appendLine("\nKUTIPAN PASAL / DOKUMEN JDIH RELEVAN (RAG OTOMATIS):")
                ragHits.forEach { hit ->
                    val d = hit.document
                    contextSb.appendLine("--- [${d.docType} No. ${d.docNumber}/${d.docYear}: ${d.title} | Status: ${d.status} | ${hit.chunk.heading}] ---")
                    contextSb.appendLine(hit.chunk.content.take(900))
                }
            }

            // Memori Asisten 2-Lapis (Dekode singkatan/panggilan kantor)
            val decodedShorthand = PersonalAssistantMemory.decodeShorthandMatches(userMessage, allMemories)
            if (decodedShorthand.isNotEmpty()) {
                contextSb.appendLine("\nDEKODE SINGKATAN / PANGGILAN KANTOR:")
                decodedShorthand.forEach { m ->
                    contextSb.appendLine("- ${m.key} = ${m.meaning} (${m.context})")
                }
            }

            val systemPrompt = """
                Kamu adalah **Work OS AI Agent** — asisten kerja profesional & analis regulasi JDIH yang menguasai seluruh data di Tab Kerja pengguna.
                Aturan Ketat:
                1. Setiap menjawab pertanyaan hukum, aturan, SOP, atau JDIH, WAJIB mendasarkan jawaban pada dokumen JDIH pengguna dan menyebut kutipan sumbernya (Jenis Peraturan, Nomor/Tahun, dan Pasal/Bagian). Jika topik belum ada di JDIH pengguna, nyatakan jujur bahwa dokumen tersebut belum diunggah ke JDIH lalu tanyakan apakah ingin mencari lewat tool `search_jdih`.
                2. Untuk pertanyaan Data Pegawai, gunakan kolom resmi: NO, NAMA, KEDUDUKAN, KATEGORI, RUMPUN, TINGKAT, KEL UKER, dan STATUS. Panggil `search_employees` untuk mencari nama spesifik atau menghitung rekap pegawai.
                3. Kamu adalah AI Agent eksekutor penuh: jika diminta menjadwalkan rapat (Google Calendar), membuat/menyelesaikan To-Do, menulis Note Taker / notulensi rapat, memasang Reminder kerja, menambah dokumen JDIH, memperbarui data pegawai, atau sinkronisasi Notion, WAJIB langsung memanggil tool yang sesuai!
                4. Gaya bahasa: profesional, ringkas, terstruktur jelas dalam Bahasa Indonesia.

                ${contextSb.toString().trim()}
            """.trimIndent()

            val contents = JSONArray()
            for ((isUser, txt) in recentHistory.takeLast(6)) {
                contents.put(
                    JSONObject()
                        .put("role", if (isUser) "user" else "model")
                        .put("parts", JSONArray().put(JSONObject().put("text", txt)))
                )
            }
            contents.put(
                JSONObject()
                    .put("role", "user")
                    .put("parts", JSONArray().put(JSONObject().put("text", userMessage)))
            )

            val tools = buildWorkTools()
            val actions = mutableListOf<String>()

            if (provider == "OPENROUTER" || (provider == "AUTO" && apiKey.isBlank() && orKey.isNotBlank())) {
                onStepUpdate("Work AI via OpenRouter ($orModel)...")
                val orRes = com.personal.lifeos.ai.OpenRouterClient.chatWithTools(
                    apiKey = orKey,
                    modelId = orModel,
                    systemPrompt = systemPrompt,
                    userMessage = userMessage,
                    recentHistory = recentHistory,
                    geminiTools = tools,
                    onToolStep = onStepUpdate,
                    toolExecutor = { toolName, args ->
                        val (resObj, badge, extraCites) = executeWorkTool(app, toolName, args)
                        citations.addAll(extraCites)
                        resObj to badge
                    }
                ).getOrThrow()
                return@runCatching WorkAiTurnResult(
                    replyText = orRes.replyText,
                    citationsSummary = citations.take(4).joinToString(" · "),
                    actionSummary = orRes.actionSummaries.joinToString(" · ")
                )
            }

            var finalReply = "Permintaan selesai diproses."
            val geminiAttempt = runCatching {
                for (step in 0 until 6) {
                    val reqBody = JSONObject()
                        .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt))))
                        .put("contents", contents)
                        .put("tools", tools)
                        .put("generationConfig", JSONObject().put("maxOutputTokens", 1800))

                    val respJson = postGemini(apiKey, reqBody)
                    val parts = respJson.optJSONArray("candidates")
                        ?.optJSONObject(0)
                        ?.optJSONObject("content")
                        ?.optJSONArray("parts")
                        ?: JSONArray()

                    val calls = mutableListOf<JSONObject>()
                    val texts = mutableListOf<String>()
                    for (i in 0 until parts.length()) {
                        val p = parts.optJSONObject(i) ?: continue
                        if (p.has("functionCall")) calls.add(p.getJSONObject("functionCall"))
                        if (p.has("text")) texts.add(p.optString("text", ""))
                    }

                    if (calls.isEmpty()) {
                        finalReply = texts.joinToString("\n").trim().ifBlank { finalReply }
                        break
                    }

                    contents.put(JSONObject().put("role", "model").put("parts", parts))
                    val respParts = JSONArray()
                    for (fc in calls) {
                        val toolName = fc.optString("name")
                        val args = fc.optJSONObject("args") ?: JSONObject()
                        onStepUpdate("Menjalankan: $toolName...")
                        val (resObj, actionBadge, extraCitations) = executeWorkTool(app, toolName, args)
                        if (!actionBadge.isNullOrBlank()) actions.add(actionBadge)
                        citations.addAll(extraCitations)

                        respParts.put(
                            JSONObject().put(
                                "functionResponse",
                                JSONObject().put("name", toolName).put("response", resObj)
                            )
                        )
                    }
                    contents.put(JSONObject().put("role", "user").put("parts", respParts))
                }
                WorkAiTurnResult(
                    replyText = finalReply,
                    citationsSummary = citations.take(4).joinToString(" · "),
                    actionSummary = actions.joinToString(" · ")
                )
            }

            if (geminiAttempt.isFailure && provider == "AUTO" && orKey.isNotBlank()) {
                onStepUpdate("Gemini sibuk -> beralih ke OpenRouter ($orModel)...")
                val orRes = com.personal.lifeos.ai.OpenRouterClient.chatWithTools(
                    apiKey = orKey,
                    modelId = orModel,
                    systemPrompt = systemPrompt,
                    userMessage = userMessage,
                    recentHistory = recentHistory,
                    geminiTools = tools,
                    onToolStep = onStepUpdate,
                    toolExecutor = { toolName, args ->
                        val (resObj, badge, extraCites) = executeWorkTool(app, toolName, args)
                        citations.addAll(extraCites)
                        resObj to badge
                    }
                ).getOrThrow()
                return@runCatching WorkAiTurnResult(
                    replyText = orRes.replyText,
                    citationsSummary = citations.take(4).joinToString(" · "),
                    actionSummary = orRes.actionSummaries.joinToString(" · ")
                )
            }
            geminiAttempt.getOrThrow()
        }
    }

    private suspend fun executeWorkTool(
        app: LifeOsApp,
        name: String,
        args: JSONObject
    ): Triple<JSONObject, String?, List<String>> {
        val workDao = app.database.workDao()
        return when (name) {
            "search_jdih" -> {
                val q = args.optString("query", "").trim()
                val docs = workDao.getAllJdihDocumentsSnapshot()
                val chunks = workDao.getAllJdihChunksSnapshot()
                val hits = JdihDocumentProcessor.searchRelevantChunks(q, docs, chunks, limit = 6)
                val arr = JSONArray()
                val cites = mutableListOf<String>()
                hits.forEach { h ->
                    val cite = "${h.document.docType} No. ${h.document.docNumber}/${h.document.docYear} (${h.chunk.heading})"
                    cites.add(cite)
                    arr.put(
                        JSONObject()
                            .put("doc_id", h.document.id)
                            .put("doc_type", h.document.docType)
                            .put("number", h.document.docNumber)
                            .put("year", h.document.docYear)
                            .put("title", h.document.title)
                            .put("status", h.document.status)
                            .put("section", h.chunk.heading)
                            .put("excerpt", h.chunk.content)
                    )
                }
                Triple(JSONObject().put("matches", arr), null, cites)
            }

            "add_jdih_document" -> {
                val docType = args.optString("doc_type", "SOP / Pedoman").trim()
                val docNumber = args.optString("doc_number", "").trim()
                val docYear = args.optInt("doc_year", LocalDate.now().year)
                val title = args.optString("title", "").trim()
                val content = args.optString("content", "").trim()
                if (title.isBlank() || content.isBlank()) {
                    Triple(JSONObject().put("error", "Judul dan isi dokumen JDIH wajib diisi."), null, emptyList())
                } else {
                    val docId = UUID.randomUUID().toString()
                    val entity = JdihDocumentEntity(
                        id = docId,
                        docType = docType,
                        docNumber = docNumber,
                        docYear = docYear,
                        title = title,
                        fullText = content
                    )
                    val chunks = JdihDocumentProcessor.chunkDocumentText(docId, content)
                    workDao.upsertJdihDocument(entity)
                    workDao.insertJdihChunks(chunks)
                    Triple(
                        JSONObject().put("status", "saved").put("chunks", chunks.size),
                        "Tambah JDIH: $docType $title",
                        emptyList()
                    )
                }
            }

            "search_employees" -> {
                val q = args.optString("query", "").trim().lowercase(Locale.ROOT)
                val kedudukan = args.optString("kedudukan", "").trim().lowercase(Locale.ROOT)
                val kategori = args.optString("kategori", "").trim().lowercase(Locale.ROOT)
                val rumpun = args.optString("rumpun", "").trim().lowercase(Locale.ROOT)
                val tingkat = args.optString("tingkat", "").trim().lowercase(Locale.ROOT)
                val kelUker = args.optString("kel_uker", "").trim().lowercase(Locale.ROOT)
                val status = args.optString("status", "").trim().lowercase(Locale.ROOT)

                val all = workDao.getAllEmployeesSnapshot()
                val matched = all.filter { e ->
                    (q.isBlank() || "${e.nama} ${e.kedudukan} ${e.kategori} ${e.rumpun} ${e.tingkat} ${e.kelUker} ${e.status} ${e.extraInfo}".lowercase(Locale.ROOT).contains(q)) &&
                        (kedudukan.isBlank() || e.kedudukan.lowercase(Locale.ROOT).contains(kedudukan)) &&
                        (kategori.isBlank() || e.kategori.lowercase(Locale.ROOT).contains(kategori)) &&
                        (rumpun.isBlank() || e.rumpun.lowercase(Locale.ROOT).contains(rumpun)) &&
                        (tingkat.isBlank() || e.tingkat.lowercase(Locale.ROOT).contains(tingkat)) &&
                        (kelUker.isBlank() || e.kelUker.lowercase(Locale.ROOT).contains(kelUker)) &&
                        (status.isBlank() || e.status.lowercase(Locale.ROOT).contains(status))
                }
                val arr = JSONArray()
                matched.take(30).forEach { e ->
                    arr.put(
                        JSONObject()
                            .put("no", e.orderNo)
                            .put("nama", e.nama)
                            .put("kedudukan", e.kedudukan)
                            .put("kategori", e.kategori)
                            .put("rumpun", e.rumpun)
                            .put("tingkat", e.tingkat)
                            .put("kel_uker", e.kelUker)
                            .put("status", e.status)
                            .put("extra", e.extraInfo)
                    )
                }
                Triple(
                    JSONObject().put("total_matched", matched.size).put("employees", arr),
                    null,
                    emptyList()
                )
            }

            "upsert_employee" -> {
                val nama = args.optString("nama", "").trim()
                if (nama.isBlank()) {
                    Triple(JSONObject().put("error", "Nama pegawai wajib diisi."), null, emptyList())
                } else {
                    val existing = workDao.getAllEmployeesSnapshot().firstOrNull {
                        it.nama.equals(nama, ignoreCase = true)
                    }
                    val nextNo = existing?.orderNo ?: ((workDao.getAllEmployeesSnapshot().maxOfOrNull { it.orderNo } ?: 0) + 1)
                    val entity = WorkEmployeeEntity(
                        id = existing?.id ?: UUID.randomUUID().toString(),
                        orderNo = args.optInt("no", nextNo).takeIf { it > 0 } ?: nextNo,
                        nama = nama,
                        kedudukan = args.optString("kedudukan", existing?.kedudukan.orEmpty()).trim(),
                        kategori = args.optString("kategori", existing?.kategori.orEmpty()).trim(),
                        rumpun = args.optString("rumpun", existing?.rumpun.orEmpty()).trim(),
                        tingkat = args.optString("tingkat", existing?.tingkat.orEmpty()).trim(),
                        kelUker = args.optString("kel_uker", existing?.kelUker.orEmpty()).trim(),
                        status = args.optString("status", existing?.status.orEmpty()).trim(),
                        extraInfo = args.optString("extra_info", existing?.extraInfo.orEmpty()).trim()
                    )
                    workDao.upsertEmployee(entity)
                    Triple(
                        JSONObject().put("status", "saved").put("nama", nama),
                        "Data Pegawai: $nama",
                        emptyList()
                    )
                }
            }

            "manage_work_todos" -> {
                val action = args.optString("action", "ADD").uppercase(Locale.ROOT)
                val title = args.optString("title", "").trim()
                when (action) {
                    "ADD" -> {
                        val daysOffset = args.optInt("due_days_from_today", -1)
                        val dueMs = if (daysOffset >= 0) {
                            LocalDate.now().plusDays(daysOffset.toLong())
                                .atTime(17, 0)
                                .atZone(ZoneId.systemDefault())
                                .toInstant().toEpochMilli()
                        } else null
                        val saved = app.productivityRepository.saveTodo(
                            title = title,
                            notes = args.optString("notes", ""),
                            project = args.optString("project", "Kerjaan").ifBlank { "Kerjaan" },
                            priority = args.optInt("priority", 1).coerceIn(0, 3),
                            dueDateEpochMs = dueMs
                        )
                        Triple(JSONObject().put("status", "added").put("id", saved.id), "Tambah Tugas: $title", emptyList())
                    }
                    "COMPLETE" -> {
                        val target = app.productivityRepository.todos.first()
                            .firstOrNull { !it.isCompleted && it.title.contains(title, ignoreCase = true) }
                        if (target == null) {
                            Triple(JSONObject().put("error", "Tugas tidak ditemukan."), null, emptyList())
                        } else {
                            app.productivityRepository.toggleTodoCompleted(target)
                            Triple(JSONObject().put("status", "completed"), "Selesai Tugas: ${target.title}", emptyList())
                        }
                    }
                    "DELETE" -> {
                        val target = app.productivityRepository.todos.first()
                            .firstOrNull { it.title.contains(title, ignoreCase = true) }
                        if (target == null) {
                            Triple(JSONObject().put("error", "Tugas tidak ditemukan."), null, emptyList())
                        } else {
                            app.productivityRepository.deleteTodo(target.id)
                            Triple(JSONObject().put("status", "deleted"), "Hapus Tugas: ${target.title}", emptyList())
                        }
                    }
                    else -> Triple(JSONObject().put("error", "Aksi tidak dikenali."), null, emptyList())
                }
            }

            "manage_work_notes" -> {
                val title = args.optString("title", "").trim()
                val content = args.optString("content", "").trim()
                val saved = app.productivityRepository.saveNote(
                    title = title,
                    content = content,
                    folder = "Kerjaan",
                    isPinned = args.optBoolean("is_pinned", false)
                )
                Triple(JSONObject().put("status", "saved").put("id", saved.id), "Simpan Note: ${saved.title}", emptyList())
            }

            "manage_work_reminders" -> {
                val title = args.optString("title", "").trim()
                val days = args.optInt("days_from_today", 0).coerceAtLeast(0)
                val hour = args.optInt("hour", 9).coerceIn(0, 23)
                val minute = args.optInt("minute", 0).coerceIn(0, 59)
                val triggerMs = LocalDate.now()
                    .plusDays(days.toLong())
                    .atTime(LocalTime.of(hour, minute))
                    .atZone(ZoneId.systemDefault())
                    .toInstant()
                    .toEpochMilli()
                app.productivityRepository.saveReminder(
                    title = title,
                    notes = args.optString("notes", ""),
                    triggerAtEpochMs = triggerMs,
                    isBill = false
                )
                Triple(
                    JSONObject().put("status", "scheduled").put("time", Formatters.dateTime(triggerMs)),
                    "Reminder Kerja: $title",
                    emptyList()
                )
            }

            "schedule_work_calendar" -> {
                val title = args.optString("title", "").trim()
                val days = args.optInt("days_from_today", 0)
                val hour = args.optInt("start_hour", 9).coerceIn(0, 23)
                val minute = args.optInt("start_minute", 0).coerceIn(0, 59)
                val durationMin = args.optInt("duration_minutes", 60).coerceIn(15, 480)
                val startMs = LocalDate.now()
                    .plusDays(days.toLong())
                    .atTime(LocalTime.of(hour, minute))
                    .atZone(ZoneId.systemDefault())
                    .toInstant()
                    .toEpochMilli()
                val endMs = startMs + durationMin * 60_000L
                val ins = GoogleCalendarBridge.insertEvent(
                    context = app.applicationContext,
                    title = title,
                    description = args.optString("description", ""),
                    location = args.optString("location", ""),
                    startMs = startMs,
                    endMs = endMs
                )
                ins.fold(
                    onSuccess = {
                        Triple(
                            JSONObject().put("status", "scheduled"),
                            "Google Calendar: $title (${Formatters.dateTime(startMs)})",
                            emptyList()
                        )
                    },
                    onFailure = { err ->
                        Triple(JSONObject().put("error", err.message ?: "Gagal tulis kalender."), null, emptyList())
                    }
                )
            }

            "sync_notion_now" -> {
                val res = NotionSyncManager.syncAll(app)
                res.fold(
                    onSuccess = { rep ->
                        Triple(JSONObject().put("status", "ok").put("summary", rep.message), "Sinkron Notion selesai", emptyList())
                    },
                    onFailure = { err ->
                        Triple(JSONObject().put("error", err.message ?: "Gagal sinkron Notion."), null, emptyList())
                    }
                )
            }

            else -> Triple(JSONObject().put("error", "Unknown work tool: $name"), null, emptyList())
        }
    }

    private fun buildWorkTools(): JSONArray {
        val decls = JSONArray()

        decls.put(
            JSONObject()
                .put("name", "search_jdih")
                .put("description", "Cari pasal, ayat, atau dokumen peraturan di dalam pustaka JDIH kerja pengguna.")
                .put(
                    "parameters",
                    JSONObject().put("type", "OBJECT")
                        .put("properties", JSONObject().put("query", JSONObject().put("type", "STRING")))
                        .put("required", JSONArray().put("query"))
                )
        )

        decls.put(
            JSONObject()
                .put("name", "add_jdih_document")
                .put("description", "Tambahkan dokumen peraturan/SOP/SE baru ke dalam JDIH.")
                .put(
                    "parameters",
                    JSONObject().put("type", "OBJECT")
                        .put(
                            "properties",
                            JSONObject()
                                .put("doc_type", JSONObject().put("type", "STRING"))
                                .put("doc_number", JSONObject().put("type", "STRING"))
                                .put("doc_year", JSONObject().put("type", "INTEGER"))
                                .put("title", JSONObject().put("type", "STRING"))
                                .put("content", JSONObject().put("type", "STRING"))
                        )
                        .put("required", JSONArray().put("title").put("content"))
                )
        )

        decls.put(
            JSONObject()
                .put("name", "search_employees")
                .put("description", "Cari dan filter Data Pegawai berdasarkan NAMA, KEDUDUKAN, KATEGORI, RUMPUN, TINGKAT, KEL UKER, atau STATUS.")
                .put(
                    "parameters",
                    JSONObject().put("type", "OBJECT")
                        .put(
                            "properties",
                            JSONObject()
                                .put("query", JSONObject().put("type", "STRING"))
                                .put("kedudukan", JSONObject().put("type", "STRING"))
                                .put("kategori", JSONObject().put("type", "STRING"))
                                .put("rumpun", JSONObject().put("type", "STRING"))
                                .put("tingkat", JSONObject().put("type", "STRING"))
                                .put("kel_uker", JSONObject().put("type", "STRING"))
                                .put("status", JSONObject().put("type", "STRING"))
                        )
                )
        )

        decls.put(
            JSONObject()
                .put("name", "upsert_employee")
                .put("description", "Tambah atau perbarui satu baris Data Pegawai sesuai kolom NO, NAMA, KEDUDUKAN, KATEGORI, RUMPUN, TINGKAT, KEL UKER, STATUS.")
                .put(
                    "parameters",
                    JSONObject().put("type", "OBJECT")
                        .put(
                            "properties",
                            JSONObject()
                                .put("no", JSONObject().put("type", "INTEGER"))
                                .put("nama", JSONObject().put("type", "STRING"))
                                .put("kedudukan", JSONObject().put("type", "STRING"))
                                .put("kategori", JSONObject().put("type", "STRING"))
                                .put("rumpun", JSONObject().put("type", "STRING"))
                                .put("tingkat", JSONObject().put("type", "STRING"))
                                .put("kel_uker", JSONObject().put("type", "STRING"))
                                .put("status", JSONObject().put("type", "STRING"))
                                .put("extra_info", JSONObject().put("type", "STRING"))
                        )
                        .put("required", JSONArray().put("nama"))
                )
        )

        decls.put(
            JSONObject()
                .put("name", "manage_work_todos")
                .put("description", "Kelola To-Do Kerja (terintegrasi Notion): ADD, COMPLETE, atau DELETE.")
                .put(
                    "parameters",
                    JSONObject().put("type", "OBJECT")
                        .put(
                            "properties",
                            JSONObject()
                                .put("action", JSONObject().put("type", "STRING").put("enum", JSONArray().put("ADD").put("COMPLETE").put("DELETE")))
                                .put("title", JSONObject().put("type", "STRING"))
                                .put("notes", JSONObject().put("type", "STRING"))
                                .put("project", JSONObject().put("type", "STRING"))
                                .put("priority", JSONObject().put("type", "INTEGER"))
                                .put("due_days_from_today", JSONObject().put("type", "INTEGER"))
                        )
                        .put("required", JSONArray().put("action").put("title"))
                )
        )

        decls.put(
            JSONObject()
                .put("name", "manage_work_notes")
                .put("description", "Simpan notulensi rapat atau catatan kerja baru ke Note Taker (terintegrasi Notion).")
                .put(
                    "parameters",
                    JSONObject().put("type", "OBJECT")
                        .put(
                            "properties",
                            JSONObject()
                                .put("title", JSONObject().put("type", "STRING"))
                                .put("content", JSONObject().put("type", "STRING"))
                                .put("is_pinned", JSONObject().put("type", "BOOLEAN"))
                        )
                        .put("required", JSONArray().put("title").put("content"))
                )
        )

        decls.put(
            JSONObject()
                .put("name", "manage_work_reminders")
                .put("description", "Pasang pengingat / alarm kerja baru pada hari & jam tertentu.")
                .put(
                    "parameters",
                    JSONObject().put("type", "OBJECT")
                        .put(
                            "properties",
                            JSONObject()
                                .put("title", JSONObject().put("type", "STRING"))
                                .put("days_from_today", JSONObject().put("type", "INTEGER"))
                                .put("hour", JSONObject().put("type", "INTEGER"))
                                .put("minute", JSONObject().put("type", "INTEGER"))
                                .put("notes", JSONObject().put("type", "STRING"))
                        )
                        .put("required", JSONArray().put("title"))
                )
        )

        decls.put(
            JSONObject()
                .put("name", "schedule_work_calendar")
                .put("description", "Jadwalkan agenda/rapat baru langsung ke Google Calendar.")
                .put(
                    "parameters",
                    JSONObject().put("type", "OBJECT")
                        .put(
                            "properties",
                            JSONObject()
                                .put("title", JSONObject().put("type", "STRING"))
                                .put("days_from_today", JSONObject().put("type", "INTEGER"))
                                .put("start_hour", JSONObject().put("type", "INTEGER"))
                                .put("start_minute", JSONObject().put("type", "INTEGER"))
                                .put("duration_minutes", JSONObject().put("type", "INTEGER"))
                                .put("location", JSONObject().put("type", "STRING"))
                                .put("description", JSONObject().put("type", "STRING"))
                        )
                        .put("required", JSONArray().put("title").put("days_from_today").put("start_hour"))
                )
        )

        decls.put(
            JSONObject()
                .put("name", "sync_notion_now")
                .put("description", "Sinkronkan To-Do, Reminder, dan Note Taker dengan Notion sekarang.")
                .put("parameters", JSONObject().put("type", "OBJECT").put("properties", JSONObject()))
        )

        return JSONArray().put(JSONObject().put("functionDeclarations", decls))
    }

    private fun postGemini(apiKey: String, body: JSONObject): JSONObject {
        var lastError = "Gagal menghubungi Gemini API."
        val bytes = body.toString().toByteArray(StandardCharsets.UTF_8)
        for (model in MODELS) {
            val conn = (URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey")
                .openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15_000
                readTimeout = 30_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            }
            val attempt = runCatching {
                conn.outputStream.use { it.write(bytes) }
                val code = conn.responseCode
                val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() }.orEmpty()
                code to text
            }
            conn.disconnect()
            if (attempt.isSuccess) {
                val (code, text) = attempt.getOrThrow()
                if (code in 200..299) return JSONObject(text)
                lastError = "Gemini API ($code pada $model): ${text.take(180)}"
                if (code != 404 && code != 503 && code != 429 && code != 400) break
            } else {
                lastError = "Timeout pada $model: ${attempt.exceptionOrNull()?.message}"
            }
        }
        throw IllegalStateException(lastError)
    }
}
