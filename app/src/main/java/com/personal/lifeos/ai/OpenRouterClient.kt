package com.personal.lifeos.ai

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

object OpenRouterClient {

    private const val ENDPOINT = "https://openrouter.ai/api/v1/chat/completions"

    val PRESET_MODELS = listOf(
        OpenRouterModelPreset("openrouter/free", "Auto Gratis (:free)", "Gratis Rp 0 · Otomatis pilih model aktif"),
        OpenRouterModelPreset("meta-llama/llama-3.3-70b-instruct:free", "Llama 3.3 70B (:free)", "Gratis · Bagus untuk Agent & Bahasa Indonesia"),
        OpenRouterModelPreset("qwen/qwen3-next-80b-a3b-instruct:free", "Qwen 3 80B (:free)", "Gratis · Kuat untuk tool calling & analisis"),
        OpenRouterModelPreset("deepseek/deepseek-chat-v3-0324", "DeepSeek V3", "Murah & sangat cerdas (~Rp 4rb/jt token)"),
        OpenRouterModelPreset("openai/gpt-4o-mini", "GPT-4o Mini", "Cepat, stabil, sangat akurat untuk Agent"),
        OpenRouterModelPreset("anthropic/claude-3.5-haiku", "Claude 3.5 Haiku", "Cepat & rapi untuk analisis regulasi")
    )

    private val FREE_FALLBACK_MODELS = listOf(
        "openrouter/free",
        "meta-llama/llama-3.3-70b-instruct:free",
        "qwen/qwen3-next-80b-a3b-instruct:free"
    )

    suspend fun chatWithTools(
        apiKey: String,
        modelId: String,
        systemPrompt: String,
        userMessage: String,
        recentHistory: List<Pair<Boolean, String>>,
        geminiTools: JSONArray,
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
                    .put("model", modelId.ifBlank { "openrouter/free" })
                    .put("messages", messages)
                    .put("max_tokens", 1500)
                    .put("temperature", 0.3)
                if (openAiTools.length() > 0) {
                    payload.put("tools", openAiTools)
                    payload.put("tool_choice", "auto")
                }

                val resp = postWithFallback(cleanKey, modelId, payload)
                val choiceMsg = resp.optJSONArray("choices")
                    ?.optJSONObject(0)
                    ?.optJSONObject("message")
                    ?: break

                val toolCalls = choiceMsg.optJSONArray("tool_calls")
                val contentText = choiceMsg.optString("content", "").trim()

                if (toolCalls == null || toolCalls.length() == 0) {
                    if (contentText.isNotBlank()) finalReply = contentText
                    break
                }

                // Append assistant message with tool_calls
                messages.put(choiceMsg)

                for (i in 0 until toolCalls.length()) {
                    val tc = toolCalls.optJSONObject(i) ?: continue
                    val tcId = tc.optString("id", "call_$i")
                    val fn = tc.optJSONObject("function") ?: continue
                    val fnName = fn.optString("name", "")
                    val rawArgs = fn.optString("arguments", "{}")
                    val argsObj = runCatching { JSONObject(rawArgs) }.getOrDefault(JSONObject())

                    onToolStep?.invoke("OpenRouter menjalankan: ${fnName.replace('_', ' ')}...")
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

    suspend fun analyzeImagesWithOpenRouter(
        apiKey: String,
        modelId: String,
        prompt: String,
        base64Jpegs: List<String>,
        jsonMode: Boolean = false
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
                .put("model", modelId.ifBlank { "openrouter/free" })
                .put(
                    "messages",
                    JSONArray().put(
                        JSONObject()
                            .put("role", "user")
                            .put("content", contentArr)
                    )
                )
                .put("max_tokens", 2048)
            if (jsonMode) {
                payload.put("response_format", JSONObject().put("type", "json_object"))
            }

            val resp = postWithFallback(cleanKey, modelId, payload, readTimeoutMs = 40_000)
            resp.optJSONArray("choices")
                ?.optJSONObject(0)
                ?.optJSONObject("message")
                ?.optString("content", "")
                ?.trim()
                .orEmpty()
                .ifBlank { error("Respons gambar dari OpenRouter kosong.") }
        }
    }

    private fun postWithFallback(
        apiKey: String,
        primaryModel: String,
        basePayload: JSONObject,
        readTimeoutMs: Int = 28_000
    ): JSONObject {
        val candidates = buildList {
            add(primaryModel.ifBlank { "openrouter/free" })
            FREE_FALLBACK_MODELS.forEach { if (!contains(it)) add(it) }
        }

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
            lastError = "OpenRouter HTTP $code ($candidate): ${text.take(180)}"
            if (code == 401 || code == 402) {
                // Invalid key or insufficient balance -> fail immediately with clear message
                throw IllegalStateException(lastError)
            }
        }
        throw IllegalStateException(lastError)
    }

    private fun postRaw(apiKey: String, jsonBody: String, readTimeoutMs: Int): Pair<Int, String> {
        val conn = (URL(ENDPOINT).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 12_000
            readTimeout = readTimeoutMs
            doOutput = true
            setRequestProperty("Authorization", "Bearer $apiKey")
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("HTTP-Referer", "https://lifeos.personal.app")
            setRequestProperty("X-Title", "Life OS")
        }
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
