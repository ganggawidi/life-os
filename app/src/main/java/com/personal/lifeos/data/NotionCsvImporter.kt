package com.personal.lifeos.data

import com.personal.lifeos.data.local.TransactionEntity
import com.personal.lifeos.data.local.TxSource
import com.personal.lifeos.data.local.TxType
import com.personal.lifeos.data.local.WalletEntity
import com.personal.lifeos.notification.BankNotificationParser
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

data class CsvImportSummary(
    val imported: List<TransactionEntity>,
    val skippedRows: Int
)

object NotionCsvImporter {

    fun parseCsv(
        rawContent: String,
        availableWallets: List<WalletEntity>,
        fallbackWalletId: String = "cash"
    ): CsvImportSummary {
        val cleaned = rawContent.removePrefix("\uFEFF").replace("\r\n", "\n").replace("\r", "\n")
        val rows = parseRfc4180Rows(cleaned)
        if (rows.size < 2) return CsvImportSummary(emptyList(), 0)

        val headers = rows.first().map { it.trim().lowercase() }
        fun colIdx(candidates: List<String>): Int {
            for (c in candidates) {
                val idx = headers.indexOfFirst { it == c || it.contains(c) }
                if (idx >= 0) return idx
            }
            return -1
        }

        val dateIdx = colIdx(listOf("tanggal", "date", "waktu", "created"))
        val amountIdx = colIdx(listOf("nominal", "amount", "jumlah", "harga", "total"))
        val typeIdx = colIdx(listOf("tipe", "type", "jenis", "arus"))
        val catIdx = colIdx(listOf("kategori", "category", "tag"))
        val walletIdx = colIdx(listOf("dompet", "wallet", "rekening", "bank", "sumber", "metode", "akun"))
        val merchantIdx = colIdx(listOf("transaksi", "nama", "name", "merchant", "deskripsi", "judul", "item", "keperluan"))
        val noteIdx = colIdx(listOf("catatan", "note", "keterangan"))

        if (amountIdx == -1) return CsvImportSummary(emptyList(), rows.size - 1)

        val imported = mutableListOf<TransactionEntity>()
        var skipped = 0

        for (i in 1 until rows.size) {
            val row = rows[i]
            if (row.all { it.isBlank() }) continue
            fun cell(idx: Int): String = if (idx in row.indices) row[idx].trim() else ""

            val rawAmount = cell(amountIdx)
            val amount = BankNotificationParser.parseRupiahToLong(rawAmount)
            if (amount == null || amount <= 0L) {
                skipped++
                continue
            }

            val wallet = matchWallet(cell(walletIdx), availableWallets, fallbackWalletId)
            val type = inferType(cell(typeIdx), rawAmount)
            val categoryId = mapCategoryId(cell(catIdx), cell(merchantIdx), type)
            val occurredAt = parseFlexibleDate(cell(dateIdx)) ?: System.currentTimeMillis()
            val merchant = cell(merchantIdx).ifBlank { cell(catIdx).ifBlank { "Import Notion" } }

            imported.add(
                TransactionEntity(
                    id = UUID.randomUUID().toString(),
                    walletId = wallet.id,
                    categoryId = categoryId,
                    amount = amount,
                    type = type,
                    merchant = merchant,
                    note = cell(noteIdx),
                    source = TxSource.NOTION_IMPORT,
                    occurredAt = occurredAt
                )
            )
        }

        return CsvImportSummary(imported, skipped)
    }

    fun exportToCsv(transactions: List<TransactionEntity>, wallets: Map<String, String>, categories: Map<String, String>): String {
        val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault())
        val sb = StringBuilder()
        sb.appendLine("Tanggal,Nama,Nominal,Tipe,Kategori,Dompet,Dompet Tujuan,Sumber,Catatan")
        for (tx in transactions) {
            fun esc(s: String): String =
                if (s.contains(',') || s.contains('"') || s.contains('\n')) "\"${s.replace("\"", "\"\"")}\"" else s

            sb.appendLine(
                listOf(
                    fmt.format(Instant.ofEpochMilli(tx.occurredAt)),
                    esc(tx.merchant),
                    tx.amount.toString(),
                    tx.type,
                    esc(categories[tx.categoryId] ?: tx.categoryId),
                    esc(wallets[tx.walletId] ?: tx.walletId),
                    esc(tx.targetWalletId?.let { wallets[it] ?: it } ?: ""),
                    tx.source,
                    esc(tx.note)
                ).joinToString(",")
            )
        }
        return sb.toString()
    }

    private fun matchWallet(raw: String, wallets: List<WalletEntity>, fallbackWalletId: String): WalletEntity {
        val fallback = wallets.firstOrNull { it.id == fallbackWalletId } ?: wallets.first()
        if (raw.isBlank()) return fallback
        val lower = raw.trim().lowercase()
        val matched = wallets.firstOrNull { w ->
            val wn = w.name.lowercase()
            lower.contains(wn) ||
                (lower.contains("bri") && w.id == "brimo") ||
                (lower.contains("bca") && w.id == "mybca") ||
                (lower.contains("jago") && w.id == "jago") ||
                (lower.contains("sea") && w.id == "seabank") ||
                ((lower.contains("wondr") || lower.contains("bni")) && w.id == "wondr") ||
                (lower.contains("gopay") && w.id == "gopay") ||
                (lower.contains("ovo") && w.id == "ovo") ||
                (lower.contains("dana") && w.id == "dana") ||
                ((lower.contains("cash") || lower.contains("tunai")) && w.id == "cash")
        }
        return matched ?: fallback
    }

    private fun inferType(rawType: String, rawAmount: String): String {
        val lower = rawType.lowercase()
        return when {
            listOf("masuk", "income", "gaji", "credit", "pemasukan").any { lower.contains(it) } -> TxType.INCOME
            listOf("transfer", "pindah").any { lower.contains(it) } -> TxType.TRANSFER
            rawAmount.trim().startsWith("-") -> TxType.EXPENSE
            else -> TxType.EXPENSE
        }
    }

    private fun mapCategoryId(rawCat: String, merchant: String, type: String): String {
        if (type == TxType.INCOME) return "cat_income"
        if (type == TxType.TRANSFER) return "cat_transfer"
        val combined = "$rawCat $merchant".lowercase()
        return when {
            listOf("laundry", "kebersihan", "cuci pakaian").any { combined.contains(it) } -> "cat_laundry"
            listOf("perawatan diri", "cukur", "barber", "salon", "skincare").any { combined.contains(it) } -> "cat_personal_care"
            listOf("makan", "minum", "food", "drink", "kopi", "jajan", "sarapan").any { combined.contains(it) } -> "cat_food"
            listOf("transport", "bensin", "ojol", "parkir", "gosend", "cuci mobil").any { combined.contains(it) } -> "cat_transport"
            listOf("tagihan", "bill", "listrik", "utilitas", "kuota", "internet").any { combined.contains(it) } -> "cat_bills"
            listOf("belanja", "shop").any { combined.contains(it) } -> "cat_shopping"
            listOf("sehat", "gym", "olahraga", "health", "obat").any { combined.contains(it) } -> "cat_health"
            listOf("hibur", "entertain", "nonton", "game").any { combined.contains(it) } -> "cat_entertainment"
            listOf("lainnya", "other").any { combined.contains(it) } -> "cat_other"
            else -> BankNotificationParser.guessCategoryId(combined, type)
        }
    }

    private fun parseFlexibleDate(raw: String): Long? {
        if (raw.isBlank()) return null
        val zone = ZoneId.systemDefault()
        val patterns = listOf(
            "yyyy-MM-dd",
            "dd/MM/yyyy",
            "d/M/yyyy",
            "dd-MM-yyyy",
            "MMMM d, yyyy",
            "MMM d, yyyy",
            "d MMMM yyyy"
        )
        for (p in patterns) {
            for (loc in listOf(Locale.US, Locale("id", "ID"))) {
                runCatching {
                    val datePart = raw.substringBefore(" (").trim().take(24).trim()
                    val ld = LocalDate.parse(datePart.take(if (p.contains("MMM")) datePart.length else 10), DateTimeFormatter.ofPattern(p, loc))
                    return ld.atStartOfDay(zone).toInstant().toEpochMilli()
                }
            }
        }
        return runCatching { Instant.parse(raw).toEpochMilli() }.getOrNull()
    }

    /**
     * Parser RFC-4180 murni agar nilai ber-koma di dalam tanda kutip ("Rp 1,500,000") tidak pecah.
     */
    fun parseRfc4180Rows(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var currentRow = mutableListOf<String>()
        val currentField = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                inQuotes -> {
                    if (c == '"') {
                        if (i + 1 < text.length && text[i + 1] == '"') {
                            currentField.append('"')
                            i++
                        } else {
                            inQuotes = false
                        }
                    } else {
                        currentField.append(c)
                    }
                }
                c == '"' -> inQuotes = true
                c == ',' -> {
                    currentRow.add(currentField.toString())
                    currentField.clear()
                }
                c == '\n' -> {
                    currentRow.add(currentField.toString())
                    currentField.clear()
                    rows.add(currentRow)
                    currentRow = mutableListOf()
                }
                else -> currentField.append(c)
            }
            i++
        }
        if (currentField.isNotEmpty() || currentRow.isNotEmpty()) {
            currentRow.add(currentField.toString())
            rows.add(currentRow)
        }
        return rows
    }
}
