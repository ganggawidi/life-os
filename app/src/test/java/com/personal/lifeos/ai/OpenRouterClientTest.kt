package com.personal.lifeos.ai

import java.io.BufferedReader
import java.io.StringReader
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenRouterClientTest {

    @Test
    fun parseSseStreamAssemblesPlainTextTokensIncrementally() {
        val ssePayload = """
            : OPENROUTER PROCESSING
            data: {"choices":[{"delta":{"content":"Halo "}}]}

            data: {"choices":[{"delta":{"content":"dari "}}]}
            data: {"choices":[{"delta":{"content":"OpenRouter!"}}]}
            data: [DONE]
        """.trimIndent()

        val partials = mutableListOf<String>()
        val parsed = OpenRouterClient.parseSseStream(BufferedReader(StringReader(ssePayload))) { chunk ->
            partials.add(chunk)
        }

        assertEquals("Halo dari OpenRouter!", parsed.contentText)
        assertEquals(0, parsed.toolCalls.length())
        assertEquals(listOf("Halo ", "Halo dari ", "Halo dari OpenRouter!"), partials)
    }

    @Test
    fun parseSseStreamAssemblesMultiChunkToolCallsAccurately() {
        val ssePayload = """
            data: {"choices":[{"delta":{"tool_calls":[{"index":0,"id":"call_abc123","type":"function","function":{"name":"add_transaction","arguments":"{\"amount\":"}}]}}]}
            data: {"choices":[{"delta":{"tool_calls":[{"index":0,"function":{"arguments":"25000,\"merchant\":\"Kopi\"}"}}]}}]}
            data: [DONE]
        """.trimIndent()

        val parsed = OpenRouterClient.parseSseStream(BufferedReader(StringReader(ssePayload)))

        assertEquals("", parsed.contentText)
        assertEquals(1, parsed.toolCalls.length())
        val tc = parsed.toolCalls.getJSONObject(0)
        assertEquals("call_abc123", tc.getString("id"))
        val fn = tc.getJSONObject("function")
        assertEquals("add_transaction", fn.getString("name"))
        val args = JSONObject(fn.getString("arguments"))
        assertEquals(25000, args.getInt("amount"))
        assertEquals("Kopi", args.getString("merchant"))
    }

    @Test
    fun buildCandidateChainSeparatesVisionAndAgentLanes() {
        val visionChain = OpenRouterClient.buildCandidateChain("qwen/qwen3-vl-30b-a3b-instruct", isVision = true)
        assertEquals("qwen/qwen3-vl-30b-a3b-instruct", visionChain.first())
        assertTrue(visionChain.contains("google/gemini-2.5-flash-lite"))
        assertTrue(visionChain.contains("openai/gpt-4o-mini"))
        assertFalse(visionChain.contains("openrouter/free"))

        val agentChain = OpenRouterClient.buildCandidateChain("deepseek/deepseek-chat-v3-0324", isVision = false)
        assertEquals("deepseek/deepseek-chat-v3-0324", agentChain.first())
        assertTrue(agentChain.contains("openrouter/free"))
    }

    @Test
    fun convertGeminiToolsToOpenAiNormalizesNestedTypesToLowercase() {
        val geminiTools = JSONArray().put(
            JSONObject().put(
                "functionDeclarations",
                JSONArray().put(
                    JSONObject()
                        .put("name", "set_budget")
                        .put("description", "Atur budget")
                        .put(
                            "parameters",
                            JSONObject()
                                .put("type", "OBJECT")
                                .put(
                                    "properties",
                                    JSONObject().put(
                                        "amount",
                                        JSONObject().put("type", "INTEGER").put("description", "Rupiah")
                                    )
                                )
                        )
                )
            )
        )

        val converted = OpenRouterClient.convertGeminiToolsToOpenAi(geminiTools)
        assertEquals(1, converted.length())
        val fn = converted.getJSONObject(0).getJSONObject("function")
        assertEquals("set_budget", fn.getString("name"))
        val params = fn.getJSONObject("parameters")
        assertEquals("object", params.getString("type"))
        assertEquals("integer", params.getJSONObject("properties").getJSONObject("amount").getString("type"))
    }
}
