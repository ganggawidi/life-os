package com.personal.lifeos.notification

import com.personal.lifeos.data.local.TxType

data class ParsedBankNotification(
    val packageName: String,
    val walletId: String,
    val walletDisplayName: String,
    val amount: Long,
    val type: String, // EXPENSE or INCOME
    val categoryId: String,
    val merchant: String,
    val rawText: String,
    val receivedAtMs: Long
)

object BankNotificationParser {

    data class WalletMapping(val walletId: String, val displayName: String)

    // 8 Aplikasi Bank & E-Wallet Resmi yang Dipantau
    val WHITELISTED_PACKAGES: Map<String, WalletMapping> = mapOf(
        "ovo.id" to WalletMapping("ovo", "OVO"),
        "com.gojek.gopay" to WalletMapping("gopay", "GoPay"),
        "com.gojek.app" to WalletMapping("gopay", "GoPay"),
        "com.jago.digitalBanking" to WalletMapping("jago", "Bank Jago"),
        "id.co.bankbkemobile.digitalbank" to WalletMapping("seabank", "SeaBank"),
        "id.dana" to WalletMapping("dana", "DANA"),
        "com.bca.mybca.omni.android" to WalletMapping("mybca", "myBCA"),
        "id.co.bri.brimo" to WalletMapping("brimo", "BRImo"),
        "id.bni.wondr" to WalletMapping("wondr", "wondr")
    )

    private val SENSITIVE_REGEX = Regex(
        pattern = "\\b(otp|pin|cvv|cvc|token|passcode|password|sandi|kode\\s+rahasia|kode\\s+verifikasi|kode\\s+keamanan|jangan\\s+berikan|verifikasi\\s+login)\\b",
        option = RegexOption.IGNORE_CASE
    )

    private val AMOUNT_REGEX = Regex(
        pattern = "(?:Rp\\.?|IDR)\\s*([0-9][0-9.,]*)",
        option = RegexOption.IGNORE_CASE
    )

    private val INCOME_REGEX = Regex(
        pattern = "\\b(diterima|uang\\s+masuk|dana\\s+masuk|transfer\\s+masuk|saldo\\s+masuk|top\\s*up\\s+berhasil|isi\\s+saldo\\s+berhasil|terima\\s+uang|terima\\s+dana|kredit|cr\\b|cashback|refund|pengembalian\\s+dana|bunga\\s+tabungan)\\b",
        option = RegexOption.IGNORE_CASE
    )

    private val EXPENSE_REGEX = Regex(
        pattern = "\\b(berhasil|pembayaran|bayar|transaksi|transfer\\s+ke|kirim\\s+uang|qris|debit|db\\b|keluar|pembelian|tagihan|tarik\\s+tunai|autodebet)\\b",
        option = RegexOption.IGNORE_CASE
    )

    private val MERCHANT_REGEX = Regex(
        pattern = "\\b(?:ke|di|pada|merchant|kepada)\\s+([A-Za-z0-9\\s&.'/_-]{2,40}?)(?:\\s+(?:berhasil|sukses|senilai|sebesar|pada|dengan|via|rp|idr|ref|no\\.)|[.,!\\n]|$)",
        option = RegexOption.IGNORE_CASE
    )

    fun parse(
        packageName: String,
        title: String,
        body: String,
        receivedAtMs: Long = System.currentTimeMillis()
    ): ParsedBankNotification? {
        val wallet = WHITELISTED_PACKAGES[packageName] ?: return null
        val combined = "$title $body".replace(Regex("\\s+"), " ").trim()
        if (combined.isBlank()) return null

        // 1. Blokir ketat lokal semua pesan OTP / PIN / Password / Kode Verifikasi
        if (SENSITIVE_REGEX.containsMatchIn(combined)) return null

        // 2. Ekstrak nominal Rupiah
        val amountMatch = AMOUNT_REGEX.find(combined) ?: return null
        val amount = parseRupiahToLong(amountMatch.groupValues[1]) ?: return null
        if (amount <= 0L) return null

        // 3. Klasifikasi arah transaksi (Pemasukan vs Pengeluaran)
        val isIncome = INCOME_REGEX.containsMatchIn(combined)
        val isExpense = EXPENSE_REGEX.containsMatchIn(combined)
        if (!isIncome && !isExpense) return null

        // Jika mengandung kata spesifik pemasukan ("uang masuk", "top up berhasil", "diterima"), prioritaskan INCOME
        val type = if (isIncome && !combined.lowercase().contains("transfer ke") && !combined.lowercase().contains("pembayaran")) {
            TxType.INCOME
        } else {
            TxType.EXPENSE
        }

        val merchant = MERCHANT_REGEX.find(combined)
            ?.groupValues
            ?.getOrNull(1)
            ?.trim()
            ?.takeIf { it.length >= 2 }
            ?: if (type == TxType.INCOME) "Dana Masuk (${wallet.displayName})" else "Transaksi ${wallet.displayName}"

        val categoryId = guessCategoryId(combined, type)

        return ParsedBankNotification(
            packageName = packageName,
            walletId = wallet.walletId,
            walletDisplayName = wallet.displayName,
            amount = amount,
            type = type,
            categoryId = categoryId,
            merchant = merchant,
            rawText = combined,
            receivedAtMs = receivedAtMs
        )
    }

    /**
     * Mengubah teks angka Rupiah ("35.000", "1.250.000,00", "50,000.00", "25000") menjadi Long utuh.
     */
    fun parseRupiahToLong(raw: String): Long? {
        val cleaned = raw
            .replace(Regex("(?i)rp\\.?|idr"), "")
            .replace(" ", "")
            .replace("+", "")
            .replace("-", "")
            .trim()
        if (cleaned.isEmpty()) return null

        val idThousands = Regex("^\\d{1,3}(\\.\\d{3})+(,\\d{1,2})?$")
        val usThousands = Regex("^\\d{1,3}(,\\d{3})+(\\.\\d{1,2})?$")
        val plainWithDecimalDot = Regex("^\\d+\\.\\d{1,2}$")
        val plainWithDecimalComma = Regex("^\\d+,\\d{1,2}$")

        val integerPart = when {
            idThousands.matches(cleaned) -> cleaned.substringBefore(',').replace(".", "")
            usThousands.matches(cleaned) -> cleaned.substringBefore('.').replace(",", "")
            plainWithDecimalDot.matches(cleaned) -> cleaned.substringBefore('.')
            plainWithDecimalComma.matches(cleaned) -> cleaned.substringBefore(',')
            else -> cleaned.replace(".", "").replace(",", "")
        }
        return integerPart.toLongOrNull()
    }

    fun guessCategoryId(text: String, type: String): String {
        if (type == TxType.INCOME) return "cat_income"
        val lower = text.lowercase()
        return when {
            listOf("kopi", "coffee", "fore", "kenangan", "janji jiwa", "resto", "makan", "gofood", "grabfood", "shopeefood", "kfc", "mcd", "hokben", "warteg", "cafe", "bakery", "roti", "mie").any { lower.contains(it) } -> "cat_food"
            listOf("goride", "gocar", "grab", "maxim", "bluebird", "pertamina", "mypertamina", "shell", "spbu", "bensin", "parkir", "tol", "flazz", "emoney", "krl", "mrt", "kai", "whoosh").any { lower.contains(it) } -> "cat_transport"
            listOf("pln", "listrik", "token listrik", "pdam", "air", "telkomsel", "indosat", "xl", "by.u", "indihome", "biznet", "first media", "pulsa", "paket data", "bpjs", "pajak").any { lower.contains(it) } -> "cat_bills"
            listOf("indomaret", "alfamart", "alfamidi", "superindo", "hypermart", "transmart", "tokopedia", "shopee", "lazada", "tiktok", "blibli", "ikea", "uniqlo", "miniso").any { lower.contains(it) } -> "cat_shopping"
            listOf("laundry", "wash", "dry clean", "kebersihan").any { lower.contains(it) } -> "cat_laundry"
            listOf("barber", "cukur", "salon", "potong rambut", "skincare", "perawatan").any { lower.contains(it) } -> "cat_personal_care"
            listOf("gym", "fitness", "ftlw", "anytime", "apotek", "kimia farma", "k24", "century", "guardian", "watsons", "halodoc", "klinik", "rumah sakit").any { lower.contains(it) } -> "cat_health"
            listOf("netflix", "spotify", "youtube", "cinema", "xxi", "cgv", "steam", "playstation", "valorant", "bioskop").any { lower.contains(it) } -> "cat_entertainment"
            else -> "cat_other"
        }
    }
}
