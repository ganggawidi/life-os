package com.personal.lifeos.data

import com.personal.lifeos.data.local.CategoryEntity
import com.personal.lifeos.data.local.SkippedNotificationEntity
import com.personal.lifeos.data.local.TxType

/**
 * Katalog kategori keuangan yang disederhanakan + chip keterangan pembelian cepat
 * + codec Antrean Konfirmasi Transaksi (Pending Queue) tanpa mengubah skema Room.
 */
object FinanceCategoryCatalog {

    val REMOVED_CATEGORY_IDS: Set<String> = setOf(
        "cat_shopping",
        "cat_other",
        "cat_entertainment",
        "cat_bills"
    )

    const val PENDING_PREFIX = "PENDING_CONFIRM|"

    fun normalizeCategoryId(rawId: String): String = when (rawId.trim()) {
        "cat_bills" -> "cat_subscription"
        "cat_shopping", "cat_other", "cat_entertainment" -> "cat_food"
        else -> rawId.trim().ifBlank { "cat_food" }
    }

    fun displayNameForCategory(cat: CategoryEntity): String = when (cat.id) {
        "cat_subscription", "cat_bills" -> "Langganan"
        else -> cat.name
    }

    fun activeExpenseCategories(categories: List<CategoryEntity>): List<CategoryEntity> {
        return categories
            .filter { it.type == TxType.EXPENSE && it.id !in REMOVED_CATEGORY_IDS }
            .map { cat ->
                if (cat.id == "cat_subscription") cat.copy(name = "Langganan") else cat
            }
    }

    fun quickDescriptionsForCategory(categoryId: String): List<String> = when (normalizeCategoryId(categoryId)) {
        "cat_food" -> listOf("Sarapan", "Makan Siang", "Makan Malam", "Kopi / Minum", "Jajan / Snack")
        "cat_transport" -> listOf("Gojek / Grab", "Bensin", "Parkir", "Tol", "Transport Umum")
        "cat_subscription" -> listOf("Listrik / Air", "Internet / WiFi", "Pulsa / Data", "Streaming / Cloud", "Langganan App")
        "cat_laundry" -> listOf("Laundry", "Sabun / Kebersihan")
        "cat_personal_care" -> listOf("Potong Rambut", "Skincare / Mandi", "Perawatan Diri")
        "cat_health" -> listOf("Gym / Suplemen", "Obat / Vitamin", "Dokter / Klinik")
        "cat_housing" -> listOf("Bayar Kos", "Keperluan Kos")
        "cat_education" -> listOf("Buku / Kursus", "Keperluan Kerja")
        "cat_social" -> listOf("Hadiah", "Traktir / Donasi")
        "cat_investment" -> listOf("Tabungan", "Investasi")
        "cat_income" -> listOf("Gaji", "Bonus / Freelance", "Cashback / Refund")
        else -> listOf("Sarapan", "Makan Siang", "Gojek / Grab", "Bensin", "Langganan")
    }

    fun encodePendingReason(txType: String, suggestedCategoryId: String, sourceLabel: String = "NOTIF"): String {
        val normCat = normalizeCategoryId(suggestedCategoryId)
        return "$PENDING_PREFIX$txType|$normCat|$sourceLabel"
    }

    fun isPendingConfirmation(item: SkippedNotificationEntity): Boolean =
        item.reason.startsWith(PENDING_PREFIX)

    data class PendingMeta(
        val txType: String,
        val suggestedCategoryId: String,
        val sourceLabel: String
    )

    fun parsePendingMeta(item: SkippedNotificationEntity): PendingMeta {
        val parts = item.reason.removePrefix(PENDING_PREFIX).split('|')
        return PendingMeta(
            txType = parts.getOrElse(0) { TxType.EXPENSE }.ifBlank { TxType.EXPENSE },
            suggestedCategoryId = normalizeCategoryId(parts.getOrElse(1) { "cat_food" }),
            sourceLabel = parts.getOrElse(2) { "NOTIF" }
        )
    }
}
