package com.personal.lifeos.work

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import com.personal.lifeos.ai.GeminiClient
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class ExtractedJdihFile(
    val fileName: String,
    val suggestedTitle: String,
    val extractedText: String
)

data class ScoredJdihChunk(
    val document: JdihDocumentEntity,
    val chunk: JdihChunkEntity,
    val score: Int
)

object JdihDocumentProcessor {

    val DOC_TYPES = listOf(
        "UU",
        "PP",
        "Perpres",
        "Permen / Perban",
        "SK / Keputusan",
        "Surat Edaran (SE)",
        "SOP / Pedoman",
        "Nota Dinas / Dokumen"
    )

    val DOC_STATUSES = listOf("Berlaku", "Diubah", "Dicabut")

    private val LEGAL_SECTION_REGEX = Regex(
        pattern = "(?m)^\\s*(BAB\\s+[IVXLCDM0-9]+[^\\n]*|Pasal\\s+\\d+[A-Za-z]?\\b[^\\n]*|Bagian\\s+(?:Kesatu|Kedua|Ketiga|Keempat|Kelima|Keenam|\\d+)[^\\n]*)",
        option = RegexOption.IGNORE_CASE
    )

    /**
     * Mengekstrak teks dari file apa pun yang dipilih pengguna (PDF digital, PDF hasil scan via OCR,
     * DOCX Microsoft Word, gambar/foto dokumen, TXT, Markdown, HTML).
     */
    suspend fun extractTextFromUri(
        context: Context,
        uri: Uri,
        geminiApiKey: String,
        provider: String = "AUTO",
        openRouterApiKey: String = "",
        openRouterVisionModel: String = com.personal.lifeos.ai.OpenRouterClient.DEFAULT_VISION_MODEL
    ): Result<ExtractedJdihFile> = withContext(Dispatchers.IO) {
        runCatching {
            val fileName = resolveFileName(context, uri)
            val mime = context.contentResolver.getType(uri).orEmpty().lowercase(Locale.ROOT)
            val lowerName = fileName.lowercase(Locale.ROOT)
            val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: error("Gagal membaca berkas dokumen.")

            val text = when {
                lowerName.endsWith(".docx") || mime.contains("wordprocessingml") ->
                    extractDocxText(rawBytes)

                lowerName.endsWith(".pdf") || mime.contains("pdf") ->
                    extractPdfTextWithOcrFallback(
                        context = context,
                        pdfBytes = rawBytes,
                        geminiApiKey = geminiApiKey,
                        provider = provider,
                        openRouterApiKey = openRouterApiKey,
                        openRouterVisionModel = openRouterVisionModel
                    )

                mime.startsWith("image/") || lowerName.endsWith(".jpg") || lowerName.endsWith(".jpeg") || lowerName.endsWith(".png") -> {
                    val b64 = GeminiClient.compressUriToBase64Jpeg(context, uri, maxDim = 1400).getOrThrow()
                    ocrBase64Images(
                        geminiApiKey = geminiApiKey,
                        provider = provider,
                        openRouterApiKey = openRouterApiKey,
                        openRouterVisionModel = openRouterVisionModel,
                        base64Jpegs = listOf(b64)
                    )
                }

                else -> String(rawBytes, StandardCharsets.UTF_8)
                    .replace(Regex("<[^>]+>"), " ")
                    .trim()
            }

            require(text.isNotBlank()) {
                "Teks dokumen belum terbaca. Jika file berupa PDF hasil scan/foto, pastikan OpenRouter API Key (atau Gemini API Key) sudah aktif untuk OCR otomatis."
            }

            val cleanTitle = fileName
                .substringBeforeLast('.')
                .replace('_', ' ')
                .replace('-', ' ')
                .trim()
                .ifBlank { "Dokumen JDIH" }

            ExtractedJdihFile(
                fileName = fileName,
                suggestedTitle = cleanTitle,
                extractedText = text
            )
        }
    }

    private fun extractDocxText(bytes: ByteArray): String {
        val sb = StringBuilder()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (entry.name.equals("word/document.xml", ignoreCase = true)) {
                    val xml = zis.readBytes().toString(StandardCharsets.UTF_8)
                    val withParagraphs = xml
                        .replace("</w:p>", "\n")
                        .replace("<w:br/>", "\n")
                        .replace(Regex("<[^>]+>"), "")
                        .replace("&amp;", "&")
                        .replace("&lt;", "<")
                        .replace("&gt;", ">")
                        .replace("&quot;", "\"")
                    sb.append(withParagraphs)
                    break
                }
                entry = zis.nextEntry
            }
        }
        return sb.toString().replace(Regex("\\n{3,}"), "\n\n").trim()
    }

    private suspend fun extractPdfTextWithOcrFallback(
        context: Context,
        pdfBytes: ByteArray,
        geminiApiKey: String,
        provider: String,
        openRouterApiKey: String,
        openRouterVisionModel: String
    ): String {
        // Render halaman PDF via Android PdfRenderer lalu transkripsi akurat lewat OpenRouter Vision / Gemini Vision
        val tempFile = File(context.cacheDir, "jdih_tmp_${System.currentTimeMillis()}.pdf")
        try {
            tempFile.writeBytes(pdfBytes)
            if (geminiApiKey.isNotBlank() || openRouterApiKey.isNotBlank()) {
                val pageImages = renderPdfPagesToBase64(tempFile, maxPages = 10)
                if (pageImages.isNotEmpty()) {
                    val ocr = runCatching {
                        ocrBase64Images(
                            geminiApiKey = geminiApiKey,
                            provider = provider,
                            openRouterApiKey = openRouterApiKey,
                            openRouterVisionModel = openRouterVisionModel,
                            base64Jpegs = pageImages
                        )
                    }.getOrNull()
                    if (!ocr.isNullOrBlank()) return ocr
                }
            }
            // Fallback offline: ekstrak string literal ASCII/UTF-8 dari stream PDF tidak terkompresi
            return extractPlainPdfStringsOffline(pdfBytes)
        } finally {
            runCatching { tempFile.delete() }
        }
    }

    private fun renderPdfPagesToBase64(pdfFile: File, maxPages: Int): List<String> {
        val images = mutableListOf<String>()
        val pfd = android.os.ParcelFileDescriptor.open(pdfFile, android.os.ParcelFileDescriptor.MODE_READ_ONLY)
        pfd.use { desc ->
            PdfRenderer(desc).use { renderer ->
                val count = minOf(renderer.pageCount, maxPages)
                for (i in 0 until count) {
                    renderer.openPage(i).use { page ->
                        val scale = (1280f / maxOf(page.width, page.height).coerceAtLeast(1)).coerceIn(1f, 2.2f)
                        val w = (page.width * scale).toInt().coerceAtLeast(1)
                        val h = (page.height * scale).toInt().coerceAtLeast(1)
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        val out = ByteArrayOutputStream()
                        bmp.compress(Bitmap.CompressFormat.JPEG, 76, out)
                        bmp.recycle()
                        images.add(Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP))
                    }
                }
            }
        }
        return images
    }

    private suspend fun ocrBase64Images(
        geminiApiKey: String,
        provider: String,
        openRouterApiKey: String,
        openRouterVisionModel: String,
        base64Jpegs: List<String>
    ): String {
        val hasGemini = geminiApiKey.isNotBlank()
        val hasOpenRouter = openRouterApiKey.isNotBlank()
        val mode = provider.trim().uppercase()
        val ocrPrompt = "Salin seluruh isi teks dokumen peraturan/hukum berikut secara lengkap, rapi, dan setia sesuai aslinya (pertahankan judul, nomor peraturan, BAB, Pasal, dan Ayat). Jangan meringkas."

        if (mode == "OPENROUTER" || (mode == "AUTO" && !hasGemini && hasOpenRouter)) {
            return com.personal.lifeos.ai.OpenRouterClient.analyzeImagesWithOpenRouter(
                apiKey = openRouterApiKey,
                modelId = openRouterVisionModel,
                prompt = ocrPrompt,
                base64Jpegs = base64Jpegs,
                jsonMode = false,
                maxTokens = 4096
            ).getOrThrow()
        }

        val geminiRes = runCatching { ocrBase64ImagesWithGemini(geminiApiKey, base64Jpegs) }
        if (geminiRes.isFailure && mode == "AUTO" && hasOpenRouter) {
            return com.personal.lifeos.ai.OpenRouterClient.analyzeImagesWithOpenRouter(
                apiKey = openRouterApiKey,
                modelId = openRouterVisionModel,
                prompt = ocrPrompt,
                base64Jpegs = base64Jpegs,
                jsonMode = false,
                maxTokens = 4096
            ).getOrThrow()
        }
        return geminiRes.getOrThrow()
    }

    private fun ocrBase64ImagesWithGemini(apiKey: String, base64Jpegs: List<String>): String {
        require(apiKey.isNotBlank()) { "Gemini API Key diperlukan untuk membaca PDF/gambar dokumen." }
        val parts = JSONArray()
        parts.put(
            JSONObject().put(
                "text",
                "Salin seluruh isi teks dokumen peraturan/hukum berikut secara lengkap, rapi, dan setia sesuai aslinya (pertahankan judul, nomor peraturan, BAB, Pasal, dan Ayat). Jangan meringkas."
            )
        )
        base64Jpegs.forEach { b64 ->
            parts.put(
                JSONObject().put(
                    "inlineData",
                    JSONObject().put("mimeType", "image/jpeg").put("data", b64)
                )
            )
        }
        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
            .put("generationConfig", JSONObject().put("maxOutputTokens", 4096))

        val models = listOf("gemini-3.6-flash", "gemini-2.5-flash", "gemini-flash-latest")
        var lastErr = "Gagal OCR dokumen."
        for (model in models) {
            val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15_000
                readTimeout = 45_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            }
            val attempt = runCatching {
                conn.outputStream.use { it.write(body.toString().toByteArray(StandardCharsets.UTF_8)) }
                val code = conn.responseCode
                val resp = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() }.orEmpty()
                code to resp
            }
            conn.disconnect()
            if (attempt.isSuccess) {
                val (code, resp) = attempt.getOrThrow()
                if (code in 200..299) {
                    val text = JSONObject(resp)
                        .optJSONArray("candidates")
                        ?.optJSONObject(0)
                        ?.optJSONObject("content")
                        ?.optJSONArray("parts")
                        ?.optJSONObject(0)
                        ?.optString("text", "")
                        .orEmpty()
                        .trim()
                    if (text.isNotBlank()) return text
                } else {
                    lastErr = "HTTP $code: ${resp.take(140)}"
                }
            }
        }
        throw IllegalStateException(lastErr)
    }

    private fun extractPlainPdfStringsOffline(bytes: ByteArray): String {
        val latin = String(bytes, Charsets.ISO_8859_1)
        val matches = Regex("\\(([^()\\\\]{3,200})\\)").findAll(latin)
        val extracted = matches
            .map { it.groupValues[1] }
            .filter { s -> s.count { it.isLetterOrDigit() || it == ' ' } > (s.length * 0.75) }
            .joinToString(" ")
        return extracted.replace(Regex("\\s+"), " ").trim()
    }

    /**
     * Memecah teks dokumen hukum/SOP menjadi chunk terstruktur per Pasal/BAB (atau ~900 karakter)
     * agar pencarian kata kunci & RAG Work AI Agent sangat akurat dan cepat.
     */
    fun chunkDocumentText(documentId: String, fullText: String): List<JdihChunkEntity> {
        val normalized = fullText.replace("\r\n", "\n").trim()
        if (normalized.isBlank()) return emptyList()

        val matches = LEGAL_SECTION_REGEX.findAll(normalized).toList()
        val rawPairs = mutableListOf<Pair<String, String>>()

        if (matches.size >= 2) {
            if (matches.first().range.first > 20) {
                val preamble = normalized.substring(0, matches.first().range.first).trim()
                if (preamble.isNotBlank()) rawPairs.add("Konsiderans / Pembukaan" to preamble)
            }
            for (i in matches.indices) {
                val heading = matches[i].value.trim().lines().firstOrNull()?.trim().orEmpty()
                val start = matches[i].range.first
                val end = if (i + 1 < matches.size) matches[i + 1].range.first else normalized.length
                val sectionBody = normalized.substring(start, end).trim()
                if (sectionBody.isNotBlank()) {
                    splitLongSection(heading, sectionBody).forEach { rawPairs.add(it) }
                }
            }
        } else {
            splitLongSection("Isi Dokumen", normalized).forEach { rawPairs.add(it) }
        }

        return rawPairs.mapIndexed { idx, (heading, body) ->
            JdihChunkEntity(
                id = UUID.randomUUID().toString(),
                documentId = documentId,
                chunkIndex = idx,
                heading = heading.take(100),
                content = body
            )
        }
    }

    private fun splitLongSection(heading: String, body: String, maxChars: Int = 950): List<Pair<String, String>> {
        if (body.length <= maxChars) return listOf(heading to body)
        val result = mutableListOf<Pair<String, String>>()
        var start = 0
        var part = 1
        while (start < body.length) {
            var end = minOf(start + maxChars, body.length)
            if (end < body.length) {
                val breakPos = body.lastIndexOf('\n', end)
                if (breakPos > start + 250) end = breakPos
            }
            val slice = body.substring(start, end).trim()
            if (slice.isNotBlank()) {
                val label = if (part == 1) heading else "$heading (Bag. $part)"
                result.add(label to slice)
                part++
            }
            start = end
        }
        return result
    }

    /**
     * Mesin pencari RAG lokal (Lexical + Pasal Exact Boost):
     * Mencari potongan pasal/dokumen JDIH paling relevan terhadap pertanyaan pengguna.
     */
    fun searchRelevantChunks(
        query: String,
        documents: List<JdihDocumentEntity>,
        chunks: List<JdihChunkEntity>,
        limit: Int = 6
    ): List<ScoredJdihChunk> {
        val docMap = documents.associateBy { it.id }
        val qLower = query.trim().lowercase(Locale.ROOT)
        if (qLower.isBlank()) return emptyList()

        val pasalMatch = Regex("pasal\\s+(\\d+[a-z]?)", RegexOption.IGNORE_CASE)
            .find(qLower)?.groupValues?.getOrNull(1)?.lowercase(Locale.ROOT)

        val stopWords = setOf(
            "apa", "bagaimana", "gimana", "yang", "dan", "atau", "dari", "untuk", "pada",
            "dalam", "tentang", "menurut", "aturan", "peraturan", "jdih", "dokumen", "tolong", "jelaskan"
        )
        val tokens = qLower.split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 2 && it !in stopWords }
            .distinct()

        if (tokens.isEmpty() && pasalMatch == null) return emptyList()

        val scored = mutableListOf<ScoredJdihChunk>()
        for (chunk in chunks) {
            val doc = docMap[chunk.documentId] ?: continue
            val hayChunk = "${chunk.heading} ${chunk.content}".lowercase(Locale.ROOT)
            val hayDoc = "${doc.docType} ${doc.docNumber} ${doc.docYear} ${doc.title} ${doc.tags}".lowercase(Locale.ROOT)

            var score = 0
            if (pasalMatch != null && chunk.heading.lowercase(Locale.ROOT).contains("pasal $pasalMatch")) {
                score += 50
            }
            for (tok in tokens) {
                if (hayDoc.contains(tok)) score += 6
                if (chunk.heading.lowercase(Locale.ROOT).contains(tok)) score += 8
                val occurrences = countSubstring(hayChunk, tok).coerceAtMost(5)
                score += occurrences * 3
            }
            if (doc.status.equals("Berlaku", ignoreCase = true) && score > 0) {
                score += 2
            }
            if (score > 0) {
                scored.add(ScoredJdihChunk(doc, chunk, score))
            }
        }
        return scored.sortedByDescending { it.score }.take(limit)
    }

    private fun countSubstring(text: String, sub: String): Int {
        if (sub.isEmpty()) return 0
        var count = 0
        var idx = text.indexOf(sub)
        while (idx >= 0) {
            count++
            idx = text.indexOf(sub, idx + sub.length)
        }
        return count
    }

    private fun resolveFileName(context: Context, uri: Uri): String {
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val name = c.getString(0)
                    if (!name.isNullOrBlank()) return name
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "dokumen_jdih.txt"
    }
}
