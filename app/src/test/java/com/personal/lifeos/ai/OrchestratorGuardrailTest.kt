package com.personal.lifeos.ai

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OrchestratorGuardrailTest {

    @Test
    fun routineTransactionsUnderOneMillionExecuteAutonomously() {
        val routineArgs = JSONObject()
            .put("amount", 45_000L)
            .put("merchant", "Makan Siang")
            .put("wallet_name", "mybca")

        assertNull(SystemLearningEngine.evaluateTieredGuardrail("add_transaction", routineArgs))
    }

    @Test
    fun largeTransactionsAtOrAboveOneMillionRequireOneTapApproval() {
        val largeArgs = JSONObject()
            .put("amount", 1_250_000L)
            .put("merchant", "Servis Laptop")
            .put("wallet_name", "mybca")

        val gate = SystemLearningEngine.evaluateTieredGuardrail("add_transaction", largeArgs)
        assertNotNull(gate)
        assertTrue(gate!!.first.contains("Konfirmasi Transaksi Besar"))

        val approvedArgs = JSONObject(largeArgs.toString()).put("confirmed_by_user", true)
        assertNull(SystemLearningEngine.evaluateTieredGuardrail("add_transaction", approvedArgs))
    }

    @Test
    fun destructiveDeleteActionsAlwaysRequireOneTapApproval() {
        assertNotNull(
            SystemLearningEngine.evaluateTieredGuardrail(
                "update_or_delete_transaction",
                JSONObject().put("action", "DELETE").put("merchant_query", "Kopi")
            )
        )
        assertNotNull(
            SystemLearningEngine.evaluateTieredGuardrail(
                "modify_last_transaction",
                JSONObject().put("action", "DELETE")
            )
        )
        assertNotNull(
            SystemLearningEngine.evaluateTieredGuardrail(
                "manage_todo",
                JSONObject().put("action", "DELETE").put("query", "Laporan")
            )
        )
        assertNotNull(
            SystemLearningEngine.evaluateTieredGuardrail(
                "manage_note",
                JSONObject().put("action", "DELETE").put("query", "Rapat")
            )
        )
        assertNotNull(
            SystemLearningEngine.evaluateTieredGuardrail(
                "manage_reminder",
                JSONObject().put("action", "DELETE").put("query", "Listrik")
            )
        )

        // Aksi non-destruktif (COMPLETE / RENAME) tetap langsung jalan otomatis
        assertNull(
            SystemLearningEngine.evaluateTieredGuardrail(
                "manage_todo",
                JSONObject().put("action", "COMPLETE").put("query", "Laporan")
            )
        )
    }

    @Test
    fun batchPendingConfirmationsRequireOneTapApprovalWhenMultipleItems() {
        val singleBatch = JSONObject().put(
            "confirmations",
            JSONArray().put(JSONObject().put("pending_id", "p1"))
        )
        assertNull(SystemLearningEngine.evaluateTieredGuardrail("batch_confirm_pending_transactions", singleBatch))

        val multiBatch = JSONObject().put(
            "confirmations",
            JSONArray()
                .put(JSONObject().put("pending_id", "p1"))
                .put(JSONObject().put("pending_id", "p2"))
        )
        assertNotNull(SystemLearningEngine.evaluateTieredGuardrail("batch_confirm_pending_transactions", multiBatch))
    }
}
