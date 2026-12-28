package com.personal.lifeos.ai

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class OpenRouterClientTest {

    @Test
    fun convertGeminiToolsToOpenAi_lowercasesSchemaTypesRecursively() {
        val geminiTools = JSONArray().put(
            JSONObject().put(
                "functionDeclarations",
                JSONArray().put(
                    JSONObject()
                        .put("name", "add_transaction")
                        .put("description", "Catat transaksi")
                        .put(
                            "parameters",
                            JSONObject()
                                .put("type", "OBJECT")
                                .put(
                                    "properties",
                                    JSONObject()
                                        .put("amount", JSONObject().put("type", "NUMBER"))
                                        .put("merchant", JSONObject().put("type", "STRING"))
                                        .put("tags", JSONObject().put("type", "ARRAY").put("items", JSONObject().put("type", "STRING")))
                                )
                                .put("required", JSONArray().put("amount"))
                        )
                )
            )
        )

        val openAi = OpenRouterClient.convertGeminiToolsToOpenAi(geminiTools)
        assertEquals(1, openAi.length())
        val tool = openAi.getJSONObject(0)
        assertEquals("function", tool.getString("type"))
        val fn = tool.getJSONObject("function")
        assertEquals("add_transaction", fn.getString("name"))
        val params = fn.getJSONObject("parameters")
        assertEquals("object", params.getString("type"))
        val props = params.getJSONObject("properties")
        assertEquals("number", props.getJSONObject("amount").getString("type"))
        assertEquals("string", props.getJSONObject("merchant").getString("type"))
        assertEquals("array", props.getJSONObject("tags").getString("type"))
        assertEquals("string", props.getJSONObject("tags").getJSONObject("items").getString("type"))
    }
}
