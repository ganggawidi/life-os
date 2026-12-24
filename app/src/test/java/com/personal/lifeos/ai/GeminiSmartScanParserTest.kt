package com.personal.lifeos.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiSmartScanParserTest {

    @Test
    fun parsesReceiptWithProseWrapperStringRupiahAndWalletAlias() {
        val raw = """
            Berikut hasil analisis struknya:
            ```json
            {
              "kind": "RECEIPT",
              "merchant": "Indomaret Bekasi",
              "total_amount": "Rp 42.500",
              "wallet_id": "BCA",
              "category_id": "cat_shopping",
              "note": "Belanja harian",
              "items": [
                {"name": "Susu UHT", "qty": 2, "unit_price": "12.500", "subtotal": "25.000"},
                {"name": "Roti Tawar", "qty": 1, "unit_price": 17500, "subtotal": 17500}
              ]
            }
            ```
        """.trimIndent()

        val result = GeminiClient.parseSmartScanJson(raw)
        assertTrue(result is SmartScanResult.Receipt)
        val r = result as SmartScanResult.Receipt
        assertEquals("Indomaret Bekasi", r.merchant)
        assertEquals(42_500L, r.totalAmount)
        assertEquals("mybca", r.walletId)
        assertEquals(2, r.items.size)
        assertEquals(25_000L, r.items[0].subtotal)
    }

    @Test
    fun parsesArrayWrappedReceiptAndHuaweiDashboard() {
        val arrRaw = """
            [{"kind":"RECEIPT","merchant":"Kopi Kenangan","total_amount":28000,"wallet_id":"GoPay","category_id":"cat_food","items":[]}]
        """.trimIndent()
        val r = GeminiClient.parseSmartScanJson(arrRaw) as SmartScanResult.Receipt
        assertEquals("Kopi Kenangan", r.merchant)
        assertEquals(28_000L, r.totalAmount)
        assertEquals("gopay", r.walletId)

        val dashRaw = """
            {"kind":"HUAWEI_DASHBOARD","steps":8420,"calories_kcal":310,"sleep_minutes":450,"spo2_percent":98}
        """.trimIndent()
        val d = GeminiClient.parseSmartScanJson(dashRaw) as SmartScanResult.HuaweiDashboard
        assertEquals(8420, d.steps)
        assertEquals(450, d.sleepMinutes)
        assertEquals(98, d.spo2Percent)
    }
}
