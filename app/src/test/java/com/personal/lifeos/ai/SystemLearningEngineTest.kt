package com.personal.lifeos.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SystemLearningEngineTest {

    @Test
    fun decodePatterns_parsesJsonCleanly() {
        val raw = """
            [
              {
                "id": "fin_mybca_pagi_sarapan",
                "domain": "FINANCE",
                "triggerSummary": "mybca · Pagi (<=35rb)",
                "learnedAction": "Catat sebagai 'Sarapan' (cat_food)",
                "categoryId": "cat_food",
                "description": "Sarapan",
                "hitCount": 4,
                "updatedAtMs": 1700000000000
              }
            ]
        """.trimIndent()

        val decoded = SystemLearningEngine.decodePatterns(raw)
        assertEquals(1, decoded.size)
        assertEquals("Sarapan", decoded[0].description)
        assertEquals(4, decoded[0].hitCount)
    }

    @Test
    fun approvalGuardrail_storesAndClearsPendingApproval() {
        SystemLearningEngine.clearApproval()
        assertNull(SystemLearningEngine.pendingApproval.value)

        val req = PendingAgentApproval(
            id = "ap-1",
            title = "Konfirmasi Ubah Saldo",
            detail = "Ubah saldo BRImo?",
            toolName = "set_wallet_balance",
            argsJson = "{\"wallet_name\":\"BRImo\",\"new_balance\":20000000}"
        )
        SystemLearningEngine.requestApproval(req)
        assertEquals("ap-1", SystemLearningEngine.pendingApproval.value?.id)

        SystemLearningEngine.clearApproval()
        assertNull(SystemLearningEngine.pendingApproval.value)
    }
}
