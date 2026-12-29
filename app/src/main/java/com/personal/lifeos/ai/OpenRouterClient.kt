package com.personal.lifeos.ai

import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class OpenRouterModelPreset(
    val id: String,
    val label: String,
    val note: String
)

internal data class OpenRouterParsedResponse(
    val contentText: String,
    val toolCalls: JSONArray
)

object OpenRouterClient {

    private const val ENDPOINT = "https://openrouter.ai/api/v1/chat/completions"

    const val DEFAULT_AGENT_MODEL = "openai/gpt-4o-mini"
    const val DEFAULT_VISION_MODEL = "google/gemini-2.5-flash-lite"

    val PRESET_MODELS = listOf(
        OpenRouterModelPreset("openai/gpt-4o-mini", "GPT-4o Mini", "Sangat stabil & rapi untuk eksekusi tool Agent (\$0.15/1M)"),
        OpenRouterModelPreset("google/gemini-2.5-flash-lite", "Gemini 2.5 Flash Lite", "Cepat, super hemat & natural Bahasa Indonesia (\$0.10/1M)"),
        OpenRouterModelPreset("anthropic/claude-haiku-5.5", "Claude Haiku 5.5", "Cepat, hemat & presisi untuk JDIH/regulasi (\$0.10/1M)"),
        OpenRouterModelPreset("deepseek/deepseek-chat-v3-0324", "DeepSeek V3", "Kuat untuk analisis keuangan mendalam (\$0.25/1M)"),
        OpenRouterModelPreset("openrouter/free", "Auto Gratis (:free)", "Rp 0 · Cadangan otomatis model gratis aktif")
    )

    val PRESET_VISION_MODELS = listOf(
        OpenRouterModelPreset("google/gemini-2.5-flash-lite", "Gemini 2.5 Flash Lite", "OCR Struk, PDF & Dokumen paling hemat & cepat (\$0.10/1M)"),
        OpenRouterModelPreset("openai/gpt-4o-mini", "GPT-4o Mini Vision", "Stabil & akurat membaca struk, resi & tabel (\$0.15/1M)"),
        OpenRouterModelPreset("qwen/qwen3-vl-30b-a3b-instruct", "Qwen 3 VL 30B", "Kuat untuk OCR teks padat & multi-bahasa (\$0.15/1M)"),
        OpenRouterModelPreset("google/gemma-4-26b-a4b-it:free", "Gemma 4 26B Vision (:free)", "Opsi Vision gratis aktif di OpenRouter (Rp 0)")
    )

    internal val AGENT_FALLBACK_MODELS = listOf(
        "openai/gpt-4o-mini",
        "google/gemini-2.5-flash-lite",
        "openrouter/free"
    )

    internal val VISION_FALLBACK_MODELS = listOf(
        "google/gemini-2.5-flash-lite",
        "openai/gpt-4o-mini",
        "qwen/qwen3-vl-30b-a3b-instruct",
        "google/gemma-4-26b-a4b-it:free"
    )

    internal fun buildCandidateChain(primaryModel: String, isVision: Boolean): List<String> {
        val defaults = if (isVision) VISION_FALLBACK_MODELS else AGENT_FALLBACK_MODELS
        val fallbackDefault = if (isVision) DEFAULT_VISION_MODEL else DEFAULT_AGENT_MODEL
        val cleanPrimary = primaryModel.trim().ifBlank { fallbackDefault }
        return buildList {
            add(cleanPrimary)
            defaults.forEach { if (!contains(it)) add(it) }
        }
    }

    suspend fun chatWithTools(
        apiKey: String,
        modelId: String,
        systemPrompt: String,
        userMessage: String,
        recentHistory: List<Pair<Boolean, String>>,
        geminiTools: JSONArray,
        onPartialText: ((String) -> Unit)? = null,
        onToolStep: ((String) -> Unit)? = null,
        toolExecutor: suspend (toolName: String, args: JSONObject) -> Pair<JSONObject, String?>
    ): Result<AiChatResult> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanKey = apiKey.trim()
            require(cleanKey.isNotBlank()) {
                "OpenRouter API Key belum diisi. Tempel key (sk-or-v1-...) di Pengaturan -> Sistem & Pembaruan."
            }

            val openAiTools = convertGeminiToolsToOpenAi(geminiTools)
            val messages = JSONArray()
            messages.put(JSONObject().put("role", "system").put("content", systemPrompt))
            for ((isUser, txt) in recentHistory.takeLast(6)) {
                if (!isUser && (txt.startsWith("Gemini API") || txt.startsWith("OpenRouter") || txt.equals("timeout", ignoreCase = true))) {
                    continue
                }
                messages.put(
                    JSONObject()
                        .put("role", if (isUser) "user" else "assistant")
                        .put("content", txt)
                )
            }
            messages.put(JSONObject().put("role", "user").put("content", userMessage))

            val actionLabels = mutableListOf<String>()
            var finalReply = "Maaf, OpenRouter belum mengembalikan jawaban."

            for (step in 0 until 6) {
                val payload = JSONObject()
                    .put("model", modelId.ifBlank { DEFAULT_AGENT_MODEL })
                    .put("messages", messages)
                    .put("max_tokens", 1600)
                    .put("temperature", 0.3)
                if (openAiTools.length() > 0) {
                    payload.put("tools", openAiTools)
                    payload.put("tool_choice", "auto")
                }

                val parsed = if (onPartialText != null) {
                    postStreamingOrFallback(
                        apiKey = cleanKey,
                        primaryModel = modelId,
                        basePayload = payload,
                        isVision = false,
                        readTimeoutMs = 32_000,
                        onPartialText = onPartialText
                    )
                } else {
                    val resp = postWithFallback(cleanKey, modelId, payload, isVision = false, readTimeoutMs = 30_000)
                    extractParsedResponse(resp)
                }

                val toolCalls = parsed.toolCalls
                val contentText = parsed.contentText.trim()

                if (toolCalls.length() == 0) {
                    if (contentText.isNotBlank()) finalReply = contentText
                    break
                }

                val assistantMsg = JSONObject()
                    .put("role", "assistant")
                    .put("content", contentText.ifBlank { JSONObject.NULL })
                    .put("tool_calls", toolCalls)
                messages.put(assistantMsg)

                for (i in 0 until toolCalls.length()) {
                    val tc = toolCalls.optJSONObject(i) ?: continue
                    val tcId = tc.optString("id", "call_$i")
                    val fn = tc.optJSONObject("function") ?: continue
                    val fnName = fn.optString("name", "")
                    val rawArgs = fn.optString("arguments", "{}")
                    val argsObj = runCatching { JSONObject(rawArgs) }.getOrDefault(JSONObject())

                    onToolStep?.invoke("Menjalankan: ${fnName.replace('_', ' ')}...")
                    val (resObj, badge) = toolExecutor(fnName, argsObj)
                    if (!badge.isNullOrBlank()) {
                        actionLabels.add(badge)
                        onToolStep?.invoke("Selesai: $badge")
                    }

                    messages.put(
                        JSONObject()
                            .put("role", "tool")
                            .put("tool_call_id", tcId)
                            .put("content", resObj.toString())
                    )
                }
            }

            AiChatResult(
                replyText = finalReply,
                actionSummaries = actionLabels
            )
        }
    }

    suspend fun completeText(
        apiKey: String,
        modelId: String,
        prompt: String,
        systemPrompt: String = "",
        maxTokens: Int = 1024,
        temperature: Double = 0.3
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanKey = apiKey.trim()
            require(cleanKey.isNotBlank()) { "OpenRouter API Key belum diisi." }

            val messages = JSONArray()
            if (systemPrompt.isNotBlank()) {
                messages.put(JSONObject().put("role", "system").put("content", systemPrompt))
            }
            messages.put(JSONObject().put("role", "user").put("content", prompt))

            val payload = JSONObject()
                .put("model", modelId.ifBlank { DEFAULT_AGENT_MODEL })
                .put("messages", messages)
                .put("max_tokens", maxTokens)
                .put("temperature", temperature)

            val resp = postWithFallback(cleanKey, modelId, payload, isVision = false, readTimeoutMs = 28_000)
            extractParsedResponse(resp).contentText.trim()
                .ifBlank { error("Respons teks dari OpenRouter kosong.") }
        }
    }

    suspend fun completeJson(
        apiKey: String,
        modelId: String,
        prompt: String,
        maxTokens: Int = 1400
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanKey = apiKey.trim()
            require(cleanKey.isNotBlank()) { "OpenRouter API Key belum diisi." }

            val messages = JSONArray().put(JSONObject().put("role", "user").put("content", prompt))
            val payload = JSONObject()
                .put("model", modelId.ifBlank { DEFAULT_AGENT_MODEL })
                .put("messages", messages)
                .put("max_tokens", maxTokens)
                .put("temperature", 0.2)
                .put("response_format", JSONObject().put("type", "json_object"))

            val resp = postWithFallback(cleanKey, modelId, payload, isVision = false, readTimeoutMs = 30_000)
            extractParsedResponse(resp).contentText.trim()
                .ifBlank { error("Respons JSON dari OpenRouter kosong.") }
        }
    }

    /**
     * Pencarian web real-time melalui plugin Web Search bawaan OpenRouter (tidak memerlukan Gemini API Key).
     */
    suspend fun searchWebOnline(
        apiKey: String,
        modelId: String,
        query: String
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanKey = apiKey.trim()
            require(cleanKey.isNotBlank()) { "OpenRouter API Key belum diisi." }

            val prompt = "Cari informasi terbaru & akurat dari internet untuk pertanyaan berikut dalam Bahasa Indonesia secara ringkas, jelas, dan faktual:\n$query"
            val messages = JSONArray().put(JSONObject().put("role", "user").put("content", prompt))

            val webPayload = JSONObject()
                .put("model", modelId.ifBlank { DEFAULT_AGENT_MODEL })
                .put("messages", messages)
                .put("max_tokens", 1024)
                .put("temperature", 0.2)
                .put("plugins", JSONArray().put(JSONObject().put("id", "web").put("max_results", 4)))

            val resp = runCatching {
                postWithFallback(cleanKey, modelId, webPayload, isVision = false, readTimeoutMs = 30_000)
            }.getOrElse {
                // Jika model tertentu tidak mendukung plugin web, fallback ke model standar
                val plainPayload = JSONObject()
                    .put("model", modelId.ifBlank { DEFAULT_AGENT_MODEL })
                    .put("messages", messages)
                    .put("max_tokens", 1024)
                postWithFallback(cleanKey, modelId, plainPayload, isVision = false, readTimeoutMs = 25_000)
            }
            extractParsedResponse(resp).contentText.trim()
                .ifBlank { "Tidak ditemukan hasil pencarian web." }
        }
    }

    suspend fun analyzeImagesWithOpenRouter(
        apiKey: String,
        modelId: String,
        prompt: String,
        base64Jpegs: List<String>,
        jsonMode: Boolean = false,
        maxTokens: Int = 2048
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanKey = apiKey.trim()
            require(cleanKey.isNotBlank()) { "OpenRouter API Key belum diisi." }

            val contentArr = JSONArray()
            contentArr.put(JSONObject().put("type", "text").put("text", prompt))
            base64Jpegs.forEach { b64 ->
                contentArr.put(
                    JSONObject()
                        .put("type", "image_url")
                        .put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$b64"))
                )
            }

            val payload = JSONObject()
                .put("model", modelId.ifBlank { DEFAULT_VISION_MODEL })
                .put(
                    "messages",
                    JSONArray().put(
                        JSONObject()
                            .put("role", "user")
                            .put("content", contentArr)
                    )
                )
                .put("max_tokens", maxTokens)
            if (jsonMode) {
                payload.put("response_format", JSONObject().put("type", "json_object"))
            }

            val resp = postWithFallback(cleanKey, modelId, payload, isVision = true, readTimeoutMs = 45_000)
            extractParsedResponse(resp).contentText.trim()
                .ifBlank { error("Respons gambar dari OpenRouter kosong.") }
        }
    }

    private fun extractParsedResponse(resp: JSONObject): OpenRouterParsedResponse {
        val msg = resp.optJSONArray("choices")
            ?.optJSONObject(0)
            ?.optJSONObject("message")
            ?: return OpenRouterParsedResponse("", JSONArray())
        val content = msg.optString("content", "")
        val tools = msg.optJSONArray("tool_calls") ?: JSONArray()
        return OpenRouterParsedResponse(content, tools)
    }

    private fun postStreamingOrFallback(
        apiKey: String,
        primaryModel: String,
        basePayload: JSONObject,
        isVision: Boolean,
        readTimeoutMs: Int,
        onPartialText: (String) -> Unit
    ): OpenRouterParsedResponse {
        val candidates = buildCandidateChain(primaryModel, isVision)
        var lastError = "Gagal menghubungi OpenRouter."

        for (candidate in candidates) {
            val streamBody = JSONObject(basePayload.toString())
                .put("model", candidate)
                .put("stream", true)

            val attempt = runCatching {
                postStreamRaw(apiKey, streamBody.toString(), readTimeoutMs, onPartialText)
            }
            if (attempt.isSuccess) {
                val (code, parsedOrError) = attempt.getOrThrow()
                if (code in 200..299 && parsedOrError is OpenRouterParsedResponse) {
                    return parsedOrError
                }
                val errText = parsedOrError.toString()
                lastError = formatHttpError(code, candidate, errText)
                if (code == 401 || code == 402) throw IllegalStateException(lastError)
            } else {
                lastError = "Koneksi streaming OpenRouter lambat pada $candidate (${attempt.exceptionOrNull()?.message})."
            }

            // Fallback non-streaming untuk kandidat yang sama jika SSE gagal/ditolak provider
            val nonStreamBody = JSONObject(basePayload.toString())
                .put("model", candidate)
                .put("stream", false)
            val fallbackAttempt = runCatching { postRaw(apiKey, nonStreamBody.toString(), readTimeoutMs) }
            if (fallbackAttempt.isSuccess) {
                val (code, text) = fallbackAttempt.getOrThrow()
                if (code in 200..299) {
                    val parsedJson = JSONObject(text)
                    if (!parsedJson.has("error")) {
                        val parsed = extractParsedResponse(parsedJson)
                        if (parsed.contentText.isNotBlank()) onPartialText(parsed.contentText)
                        return parsed
                    }
                    lastError = "OpenRouter error ($candidate): ${parsedJson.optJSONObject("error")?.optString("message") ?: text.take(150)}"
                } else {
                    lastError = formatHttpError(code, candidate, text)
                    if (code == 401 || code == 402) throw IllegalStateException(lastError)
                }
            }
        }
        throw IllegalStateException(lastError)
    }

    private fun postStreamRaw(
        apiKey: String,
        jsonBody: String,
        readTimeoutMs: Int,
        onPartialText: (String) -> Unit
    ): Pair<Int, Any> {
        val conn = openConnection(apiKey, readTimeoutMs)
        return try {
            conn.outputStream.use { it.write(jsonBody.toByteArray(StandardCharsets.UTF_8)) }
            val code = conn.responseCode
            if (code !in 200..299) {
                val errText = conn.errorStream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() }.orEmpty()
                return code to errText
            }
            val parsed = BufferedReader(InputStreamReader(conn.inputStream, StandardCharsets.UTF_8)).use { reader ->
                parseSseStream(reader, onPartialText)
            }
            code to parsed
        } finally {
            conn.disconnect()
        }
    }

    /**
     * Mem-parsing Server-Sent Events (SSE) OpenRouter/OpenAI untuk teks streaming
     * sekaligus merakit chunk `delta.tool_calls` multi-bagian secara akurat.
     */
    internal fun parseSseStream(
        reader: BufferedReader,
        onPartialText: ((String) -> Unit)? = null
    ): OpenRouterParsedResponse {
        val contentBuf = StringBuilder()
        val toolOrder = mutableListOf<Int>()
        val toolIds = mutableMapOf<Int, String>()
        val toolNames = mutableMapOf<Int, String>()
        val toolArgs = mutableMapOf<Int, StringBuilder>()

        while (true) {
            val rawLine = reader.readLine() ?: break
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith(":")) continue
            if (!line.startsWith("data:")) continue
            val data = line.removePrefix("data:").trim()
            if (data == "[DONE]") break

            val chunk = runCatching { JSONObject(data) }.getOrNull() ?: continue
            if (chunk.has("error")) {
                val msg = chunk.optJSONObject("error")?.optString("message") ?: data.take(150)
                throw IllegalStateException("OpenRouter stream error: $msg")
            }

            val delta = chunk.optJSONArray("choices")
                ?.optJSONObject(0)
                ?.optJSONObject("delta")
                ?: continue

            val piece = delta.optString("content", "")
            if (piece.isNotEmpty() && piece != "null") {
                contentBuf.append(piece)
                onPartialText?.invoke(contentBuf.toString())
            }

            val tcDeltaArr = delta.optJSONArray("tool_calls")
            if (tcDeltaArr != null) {
                for (i in 0 until tcDeltaArr.length()) {
                    val tc = tcDeltaArr.optJSONObject(i) ?: continue
                    val idx = tc.optInt("index", i)
                    if (!toolOrder.contains(idx)) toolOrder.add(idx)

                    val id = tc.optString("id", "")
                    if (id.isNotBlank()) toolIds[idx] = id

                    val fn = tc.optJSONObject("function")
                    if (fn != null) {
                        val fnName = fn.optString("name", "")
                        if (fnName.isNotBlank()) {
                            toolNames[idx] = (toolNames[idx].orEmpty()) + fnName
                        }
                        val argChunk = fn.optString("arguments", "")
                        if (argChunk.isNotEmpty()) {
                            toolArgs.getOrPut(idx) { StringBuilder() }.append(argChunk)
                        }
                    }
                }
            }
        }

        val assembledTools = JSONArray()
        toolOrder.sorted().forEach { idx ->
            val name = toolNames[idx].orEmpty()
            if (name.isNotBlank()) {
                assembledTools.put(
                    JSONObject()
                        .put("id", toolIds[idx] ?: "call_$idx")
                        .put("type", "function")
                        .put(
                            "function",
                            JSONObject()
                                .put("name", name)
                                .put("arguments", toolArgs[idx]?.toString().orEmpty().ifBlank { "{}" })
                        )
                )
            }
        }
        return OpenRouterParsedResponse(contentBuf.toString(), assembledTools)
    }

    private fun postWithFallback(
        apiKey: String,
        primaryModel: String,
        basePayload: JSONObject,
        isVision: Boolean,
        readTimeoutMs: Int = 28_000
    ): JSONObject {
        val candidates = buildCandidateChain(primaryModel, isVision)

        var lastError = "Gagal menghubungi OpenRouter."
        for (candidate in candidates) {
            val body = JSONObject(basePayload.toString()).put("model", candidate)
            val attempt = runCatching { postRaw(apiKey, body.toString(), readTimeoutMs) }
            if (attempt.isFailure) {
                lastError = "Koneksi OpenRouter lambat pada $candidate (${attempt.exceptionOrNull()?.message})."
                continue
            }
            val (code, text) = attempt.getOrThrow()
            if (code in 200..299) {
                val parsed = JSONObject(text)
                if (parsed.has("error")) {
                    lastError = "OpenRouter error ($candidate): ${parsed.optJSONObject("error")?.optString("message") ?: text.take(150)}"
                    continue
                }
                return parsed
            }
            // Beberapa model Vision/Gratis menolak parameter response_format -> coba ulang tanpa response_format
            if (code == 400 && body.has("response_format")) {
                body.remove("response_format")
                val retry = runCatching { postRaw(apiKey, body.toString(), readTimeoutMs) }
                if (retry.isSuccess) {
                    val (rCode, rText) = retry.getOrThrow()
                    if (rCode in 200..299) {
                        val rParsed = JSONObject(rText)
                        if (!rParsed.has("error")) return rParsed
                    }
                }
            }
            lastError = formatHttpError(code, candidate, text)
            if (code == 401 || code == 402) {
                throw IllegalStateException(lastError)
            }
        }
        throw IllegalStateException(lastError)
    }

    private fun formatHttpError(code: Int, model: String, body: String): String = when (code) {
        401 -> "API Key OpenRouter tidak valid. Periksa kembali key (sk-or-v1-...) di Pengaturan."
        402 -> "Saldo kredit OpenRouter tidak cukup untuk model $model. Top-up saldo di openrouter.ai/credits atau pilih model :free."
        else -> "OpenRouter HTTP $code ($model): ${body.take(180)}"
    }

    private fun openConnection(apiKey: String, readTimeoutMs: Int): HttpURLConnection =
        (URL(ENDPOINT).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 12_000
            readTimeout = readTimeoutMs
            doOutput = true
            setRequestProperty("Authorization", "Bearer $apiKey")
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("HTTP-Referer", "https://lifeos.personal.app")
            setRequestProperty("X-Title", "Life OS")
        }

    private fun postRaw(apiKey: String, jsonBody: String, readTimeoutMs: Int): Pair<Int, String> {
        val conn = openConnection(apiKey, readTimeoutMs)
        return try {
            conn.outputStream.use { it.write(jsonBody.toByteArray(StandardCharsets.UTF_8)) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() }.orEmpty()
            code to text
        } finally {
            conn.disconnect()
        }
    }

    /**
     * Mengonversi deklarasi tool format Gemini (type: "OBJECT"/"STRING") ke format OpenAI/OpenRouter
     * secara rekursif agar 40+ tools Life OS & Work OS berjalan 100% di OpenRouter.
     */
    internal fun convertGeminiToolsToOpenAi(geminiTools: JSONArray): JSONArray {
        val result = JSONArray()
        for (i in 0 until geminiTools.length()) {
            val block = geminiTools.optJSONObject(i) ?: continue
            val decls = block.optJSONArray("functionDeclarations") ?: continue
            for (j in 0 until decls.length()) {
                val fn = decls.optJSONObject(j) ?: continue
                val params = fn.optJSONObject("parameters") ?: JSONObject().put("type", "object").put("properties", JSONObject())
                val normalizedParams = normalizeSchemaObject(params)
                result.put(
                    JSONObject()
                        .put("type", "function")
                        .put(
                            "function",
                            JSONObject()
                                .put("name", fn.optString("name"))
                                .put("description", fn.optString("description"))
                                .put("parameters", normalizedParams)
                        )
                )
            }
        }
        return result
    }

    private fun normalizeSchemaObject(src: JSONObject): JSONObject {
        val out = JSONObject()
        val keys = src.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = src.get(k)
            when {
                k == "type" && v is String -> out.put("type", v.lowercase(Locale.ROOT))
                v is JSONObject -> out.put(k, normalizeSchemaObject(v))
                v is JSONArray -> {
                    val newArr = JSONArray()
                    for (idx in 0 until v.length()) {
                        val item = v.get(idx)
                        newArr.put(if (item is JSONObject) normalizeSchemaObject(item) else item)
                    }
                    out.put(k, newArr)
                }
                else -> out.put(k, v)
            }
        }
        return out
    }
}
