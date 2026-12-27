package com.personal.lifeos.data

import com.personal.lifeos.data.local.CategoryEntity
import com.personal.lifeos.data.local.SkippedNotificationEntity
import com.personal.lifeos.data.local.TxType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FinanceCategoryCatalogTest {

    @Test
    fun activeExpenseCategories_removesLegacyAndRenamesSubscriptionToLangganan() {
        val raw = listOf(
            CategoryEntity("cat_food", "Makan & Minum", TxType.EXPENSE),
            CategoryEntity("cat_shopping", "Belanja", TxType.EXPENSE),
            CategoryEntity("cat_entertainment", "Hiburan", TxType.EXPENSE),
            CategoryEntity("cat_other", "Lainnya", TxType.EXPENSE),
            CategoryEntity("cat_bills", "Tagihan & Utilitas", TxType.EXPENSE),
            CategoryEntity("cat_subscription", "Langganan & Digital", TxType.EXPENSE)
        )

        val active = FinanceCategoryCatalog.activeExpenseCategories(raw)
        val ids = active.map { it.id }.toSet()
        assertEquals(setOf("cat_food", "cat_subscription"), ids)
        assertEquals("Langganan", active.first { it.id == "cat_subscription" }.name)
    }

    @Test
    fun normalizeCategoryId_mergesBillsIntoSubscription() {
        assertEquals("cat_subscription", FinanceCategoryCatalog.normalizeCategoryId("cat_bills"))
        assertEquals("cat_food", FinanceCategoryCatalog.normalizeCategoryId("cat_shopping"))
    }

    @Test
    fun pendingConfirmationCodec_roundTripsCorrectly() {
        val reason = FinanceCategoryCatalog.encodePendingReason(TxType.EXPENSE, "cat_bills", "EMAIL")
        val item = SkippedNotificationEntity(
            id = "p1",
            packageName = "com.bca.mybca.omni.android",
            walletId = "mybca",
            walletName = "myBCA",
            title = "QRIS",
            body = "Pembayaran Rp 25.000",
            detectedAmount = 25_000L,
            reason = reason,
            receivedAtMs = 1_700_000_000_000L
        )
        assertTrue(FinanceCategoryCatalog.isPendingConfirmation(item))
        val meta = FinanceCategoryCatalog.parsePendingMeta(item)
        assertEquals(TxType.EXPENSE, meta.txType)
        assertEquals("cat_subscription", meta.suggestedCategoryId)
        assertEquals("EMAIL", meta.sourceLabel)

        val regularSkipped = item.copy(reason = "Diduga promo / penawaran")
        assertFalse(FinanceCategoryCatalog.isPendingConfirmation(regularSkipped))
    }

    @Test
    fun quickDescriptions_providePracticalIndonesianLabels() {
        val food = FinanceCategoryCatalog.quickDescriptionsForCategory("cat_food")
        assertTrue(food.contains("Sarapan"))
        assertTrue(food.contains("Makan Siang"))

        val transport = FinanceCategoryCatalog.quickDescriptionsForCategory("cat_transport")
        assertTrue(transport.contains("Gojek / Grab"))
        assertTrue(transport.contains("Bensin"))
    }
}
