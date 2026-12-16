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

sealed class BankNotifResult {
    data class Matched(val parsed: ParsedBankNotification) : BankNotifResult()
    data class SkippedForInbox(
        val packageName: String,
        val walletId: String,
        val walletDisplayName: String,
        val title: String,
        val body: String,
        val detectedAmount: Long?,
        val reason: String,
        val receivedAtMs: Long
    ) : BankNotifResult()
    data object Ignored : BankNotifResult()
}

object BankNotificationParser {

    data class WalletMapping(val walletId: String, val displayName: String)

    // 8 Aplikasi Bank & E-Wallet Resmi (+ alias paket resmi di Play Store)
    private val WHITELISTED_PACKAGES_LOWER: Map<String, WalletMapping> = mapOf(
        "ovo.id" to WalletMapping("ovo", "OVO"),
        "com.gojek.gopay" to WalletMapping("gopay", "GoPay"),
        "com.gojek.app" to WalletMapping("gopay", "GoPay"),
        "com.jago.digitalbanking" to WalletMapping("jago", "Bank Jago"),
        "id.co.bankbkemobile.digitalbank" to WalletMapping("seabank", "SeaBank"),
        "id.co.seabank.app" to WalletMapping("seabank", "SeaBank"),
        "id.dana" to WalletMapping("dana", "DANA"),
        "com.bca.mybca.omni.android" to WalletMapping("mybca", "myBCA"),
        "com.bca" to WalletMapping("mybca", "myBCA"),
        "id.co.bri.brimo" to WalletMapping("brimo", "BRImo"),
        "id.bni.wondr" to WalletMapping("wondr", "wondr"),
        "src.com.bni" to WalletMapping("wondr", "wondr")
    )

    fun resolveWallet(packageName: String): WalletMapping? {
        return WHITELISTED_PACKAGES_LOWER[packageName.trim().lowercase()]
    }

    // Lapis Keamanan: blokir 100% pesan OTP/PIN/Password (tidak pernah disimpan bahkan ke kotak dilewati)
    private val SENSITIVE_REGEX = Regex(
        pattern = "\\b(otp|pin|cvv|cvc|token|passcode|password|sandi|kode\\s+rahasia|kode\\s+verifikasi|kode\\s+keamanan|jangan\\s+berikan|verifikasi\\s+login)\\b",
        option = RegexOption.IGNORE_CASE
    )

    // Lapis 1 Blacklist Promo: menolak notifikasi marketing/iklan yang mencantumkan nominal Rp
    private val PROMO_REGEX = Regex(
        pattern = "\\b(promo|diskon|voucher|kupon|cashback\\s+hingga|cashback\\s+s/d|hemat\\s+hingga|hemat\\s+s/d|buruan|klaim\\s+sekarang|klaim\\s+voucher|undian|menangkan|ajukan\\s+sekarang|limit\\s+hingga|bunga\\s+mulai|cicilan\\s+0%|khusus\\s+hari\\s+ini|spesial\\s+buat|penawaran|gratis\\s+ongkir|cek\\s+sekarang|jangan\\s+lewatkan)\\b",
        option = RegexOption.IGNORE_CASE
    )

    // Penanda transaksi pasti (menang terhadap kata promo jika transaksi nyata kebetulan dapat cashback)
    private val CONFIRMED_TX_REGEX = Regex(
        pattern = "\\b(pengeluaran|pemasukan|berhasil|sukses|terpotong|diterima|mutasi|pembayaran\\s+berhasil|transaksi\\s+berhasil|transfer\\s+berhasil|top\\s*up\\s+berhasil)\\b",
        option = RegexOption.IGNORE_CASE
    )

    private val AMOUNT_REGEX = Regex(
        pattern = "(?:Rp\\.?|IDR)\\s*([0-9][0-9.,]*)",
        option = RegexOption.IGNORE_CASE
    )

    private val INCOME_REGEX = Regex(
        pattern = "\\b(pemasukan|diterima|uang\\s+masuk|dana\\s+masuk|transfer\\s+masuk|saldo\\s+masuk|berhasil\\s+masuk|telah\\s+masuk|masuk\\s+ke\\s+rekening|dikreditkan|saldo\\s+bertambah|mutasi\\s+kredit|top\\s*up\\s+berhasil|isi\\s+saldo\\s+berhasil|terima\\s+uang|terima\\s+dana|setoran|pencairan|kredit|cr\\b|cashback\\s+diterima|refund|pengembalian\\s+dana|bunga\\s+tabungan)\\b",
        option = RegexOption.IGNORE_CASE
    )

    private val MYBCA_CATEGORY_REGEX = Regex(
        pattern = "\\bdi\\s+kategori\\s+([A-Za-z0-9\\s&/-]{2,35}?)(?:[.,!\\n]|$)",
        option = RegexOption.IGNORE_CASE
    )

    private val MERCHANT_REGEX = Regex(
        pattern = "\\b(?:ke|di|pada|merchant|kepada)\\s+([A-Za-z0-9\\s&.'/_-]{2,40}?)(?:\\s+(?:berhasil|sukses|senilai|sebesar|pada|dengan|via|rp|idr|ref|no\\.)|[.,!\\n]|$)",
        option = RegexOption.IGNORE_CASE
    )

    fun evaluate(
        packageName: String,
        title: String,
        body: String,
        receivedAtMs: Long = System.currentTimeMillis()
    ): BankNotifResult {
        val wallet = resolveWallet(packageName) ?: return BankNotifResult.Ignored
        val combined = "$title $body".replace(Regex("\\s+"), " ").trim()
        if (combined.isBlank()) return BankNotifResult.Ignored

        // 1. Blokir ketat OTP / PIN / Password -> langsung buang total
        if (SENSITIVE_REGEX.containsMatchIn(combined)) return BankNotifResult.Ignored

        // 2. Cari nominal Rupiah / IDR
        val amountMatch = AMOUNT_REGEX.find(combined) ?: return BankNotifResult.Ignored
        val amount = parseRupiahToLong(amountMatch.groupValues[1]) ?: return BankNotifResult.Ignored
        if (amount <= 0L) return BankNotifResult.Ignored

        // 3. Lapis 1 Blacklist Promo: jika tampak seperti promo & bukan konfirmasi mutasi -> masuk Kotak Dilewati (Lapis 3)
        val looksLikePromo = PROMO_REGEX.containsMatchIn(combined)
        val hasConfirmedTx = CONFIRMED_TX_REGEX.containsMatchIn(combined)
        if (looksLikePromo && !hasConfirmedTx) {
            return BankNotifResult.SkippedForInbox(
                packageName = packageName,
                walletId = wallet.walletId,
                walletDisplayName = wallet.displayName,
                title = title.ifBlank { wallet.displayName },
                body = body.ifBlank { combined },
                detectedAmount = amount,
                reason = "Diduga promo / penawaran",
                receivedAtMs = receivedAtMs
            )
        }

        // 4. Tangkap Fleksibel: semua notifikasi dari 8 bank yang punya nominal & bukan promo/OTP langsung dicatat!
        val lower = combined.lowercase()
        val hasExplicitExpense = lower.contains("pengeluaran") ||
            lower.contains("pembayaran") ||
            lower.contains("pembelian") ||
            lower.contains("terpotong") ||
            lower.contains("debet") ||
            lower.contains("debit")
        val isIncome = INCOME_REGEX.containsMatchIn(combined)

        val type = if (isIncome && !hasExplicitExpense) {
            TxType.INCOME
        } else {
            TxType.EXPENSE
        }

        val myBcaCategory = MYBCA_CATEGORY_REGEX.find(combined)?.groupValues?.getOrNull(1)?.trim()

        val rawMerchant = if (myBcaCategory != null) {
            "$myBcaCategory (${wallet.displayName})"
        } else {
            MERCHANT_REGEX.find(combined)
                ?.groupValues
                ?.getOrNull(1)
                ?.trim()
                ?.removePrefix("kategori ")
                ?.removePrefix("Kategori ")
                ?.takeIf { it.length >= 2 }
        }

        val merchant = rawMerchant
            ?: if (type == TxType.INCOME) "Dana Masuk (${wallet.displayName})" else "Transaksi ${wallet.displayName}"

        val categoryId = guessCategoryId(myBcaCategory ?: combined, type)

        return BankNotifResult.Matched(
            ParsedBankNotification(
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
        )
    }

    fun parse(
        packageName: String,
        title: String,
        body: String,
        receivedAtMs: Long = System.currentTimeMillis()
    ): ParsedBankNotification? {
        return (evaluate(packageName, title, body, receivedAtMs) as? BankNotifResult.Matched)?.parsed
    }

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
            listOf("makanan", "minuman", "food", "kopi", "coffee", "fore", "kenangan", "janji jiwa", "resto", "makan", "gofood", "grabfood", "shopeefood", "kfc", "mcd", "hokben", "warteg", "cafe", "bakery", "roti", "mie").any { lower.contains(it) } -> "cat_food"
            listOf("transport", "goride", "gocar", "grab", "maxim", "bluebird", "pertamina", "mypertamina", "shell", "spbu", "bensin", "parkir", "tol", "flazz", "emoney", "krl", "mrt", "kai", "whoosh").any { lower.contains(it) } -> "cat_transport"
            listOf("tagihan", "utilitas", "pln", "listrik", "token listrik", "pdam", "telkomsel", "indosat", "xl", "by.u", "indihome", "biznet", "first media", "pulsa", "paket data", "kuota", "bpjs", "pajak").any { lower.contains(it) } -> "cat_bills"
            listOf("belanja", "shopping", "indomaret", "alfamart", "alfamidi", "superindo", "hypermart", "transmart", "tokopedia", "shopee", "lazada", "tiktok", "blibli", "ikea", "uniqlo", "miniso").any { lower.contains(it) } -> "cat_shopping"
            listOf("laundry", "wash", "dry clean", "kebersihan").any { lower.contains(it) } -> "cat_laundry"
            listOf("barber", "cukur", "salon", "potong rambut", "skincare", "perawatan").any { lower.contains(it) } -> "cat_personal_care"
            listOf("kesehatan", "gym", "fitness", "ftlw", "anytime", "apotek", "kimia farma", "k24", "century", "guardian", "watsons", "halodoc", "klinik", "rumah sakit").any { lower.contains(it) } -> "cat_health"
            listOf("hiburan", "netflix", "spotify", "youtube", "cinema", "xxi", "cgv", "steam", "playstation", "valorant", "bioskop").any { lower.contains(it) } -> "cat_entertainment"
            else -> "cat_other"
        }
    }
}
