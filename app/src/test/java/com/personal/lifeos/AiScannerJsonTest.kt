package com.personal.lifeos

import com.personal.lifeos.ai.GeminiClient
import com.personal.lifeos.ai.SmartScanResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AiScannerJsonTest {

    @Test
    fun parsesItemizedReceiptJsonAccurately() {
        val raw = """
            ```json
            {
              "kind": "RECEIPT",
              "merchant": "Indomaret Point",
              "total_amount": 32000,
              "wallet_id": "mybca",
              "category_id": "cat_food",
              "note": "Jajan siang",
              "items": [
                {"name": "Kopi Susu", "qty": 1, "unit_price": 22000, "subtotal": 22000},
                {"name": "Roti Coklat", "qty": 2, "unit_price": 5000, "subtotal": 10000}
              ]
            }
            ```
        """.trimIndent()

        val res = GeminiClient.parseSmartScanJson(raw)
        assertTrue(res is SmartScanResult.Receipt)
        val receipt = res as SmartScanResult.Receipt
        assertEquals("Indomaret Point", receipt.merchant)
        assertEquals(32_000L, receipt.totalAmount)
        assertEquals("mybca", receipt.walletId)
        assertEquals(2, receipt.items.size)
        assertEquals("Roti Coklat", receipt.items[1].name)
        assertEquals(2, receipt.items[1].quantity)
    }

    @Test
    fun parsesHuaweiHealthWorkoutJsonAccurately() {
        val raw = """
            {
              "kind": "HUAWEI_WORKOUT",
              "title": "Lari Luar Ruangan",
              "sport_type": "Run",
              "duration_minutes": 34,
              "calories_kcal": 310,
              "distance_km": 5.12,
              "avg_hr_bpm": 152,
              "max_hr_bpm": 176
            }
        """.trimIndent()

        val res = GeminiClient.parseSmartScanJson(raw)
        assertTrue(res is SmartScanResult.HuaweiWorkout)
        val wk = res as SmartScanResult.HuaweiWorkout
        assertEquals("Lari Luar Ruangan", wk.title)
        assertEquals(34, wk.durationMinutes)
        assertEquals(310, wk.caloriesKcal)
        assertEquals(5.12, wk.distanceKm, 0.01)
        assertEquals(152, wk.avgHeartRateBpm)
        assertEquals(176, wk.maxHeartRateBpm)
    }

    @Test
    fun parsesHuaweiHealthDashboardMultiMetricsJsonAccurately() {
        val raw = """
            {
              "kind": "HUAWEI_DASHBOARD",
              "steps": 7840,
              "calories_kcal": 295,
              "distance_km": 5.4,
              "sleep_minutes": 445,
              "sleep_score": 86,
              "resting_hr_bpm": 59,
              "avg_hr_bpm": 72,
              "spo2_percent": 99,
              "stress_score": 28,
              "weight_kg": 71.2
            }
        """.trimIndent()

        val res = GeminiClient.parseSmartScanJson(raw)
        assertTrue(res is SmartScanResult.HuaweiDashboard)
        val dash = res as SmartScanResult.HuaweiDashboard
        assertEquals(7840, dash.steps)
        assertEquals(445, dash.sleepMinutes)
        assertEquals(86, dash.sleepScore)
        assertEquals(59, dash.restingHrBpm)
        assertEquals(99, dash.spo2Percent)
        assertEquals(28, dash.stressScore)
    }
}
