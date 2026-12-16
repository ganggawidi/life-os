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
}
