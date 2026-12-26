package com.personal.lifeos.notification

import java.util.Locale

data class ParsedBankEmail(
    val parsed: ParsedBankNotification,
    val referenceNumber: String?,
    val uniqueSourceTag: String
)

object BankEmailParser {

    val EMAIL_APP_PACKAGES: Set<String> = setOf(
        "com.google.android.gm",
        "com.samsung.android.email.provider",
        "com.microsoft.office.outlook",
        "com.yahoo.mobile.client.android.mail",
        "me.bluemail.mail",
        "com.fsck.k9",
        "ch.protonmail.android"
    )

    private data class BankEmailSignature(
        val canonicalPackage: String,
        val walletId: String,
        val senderHints: List<String>,
        val keywordHints: List<String>
    )

    private val BANK_SIGNATURES = listOf(
        BankEmailSignature(
            canonicalPackage = "com.bca.mybca.omni.android",
            walletId = "mybca",
            senderHints = listOf("bca.co.id", "mybca", "klikbca", "halo bca"),
            keywordHints = listOf("mybca", "klikbca", "m-bca", "bca mobile", "rekening bca", "qris bca")
        ),
        BankEmailSignature(
            canonicalPackage = "id.co.bri.brimo",
            walletId = "brimo",
            senderHints = listOf("bri.co.id", "brimo"),
            keywordHints = listOf("brimo", "bank bri", "rekening bri", "qris bri")
        ),
        BankEmailSignature(
            canonicalPackage = "com.jago.digitalbanking",
            walletId = "jago",
            senderHints = listOf("jago.com", "bank jago"),
            keywordHints = listOf("bank jago", "kantong jago", "jago")
        ),
        BankEmailSignature(
            canonicalPackage = "id.co.seabank.app",
            walletId = "seabank",
            senderHints = listOf("seabank.co.id", "seabank"),
            keywordHints = listOf("seabank", "sea bank")
        ),
        BankEmailSignature(
            canonicalPackage = "id.bni.wondr",
            walletId = "wondr",
            senderHints = listOf("bni.co.id", "wondr"),
            keywordHints = listOf("wondr", "bni mobile", "bank bni")
        ),
        BankEmailSignature(
            canonicalPackage = "com.gojek.gopay",
            walletId = "gopay",
            senderHints = listOf("gopay.co.id", "gojek.com", "gopay"),
            keywordHints = listOf("gopay", "go-pay")
        ),
        BankEmailSignature(
            canonicalPackage = "ovo.id",
            walletId = "ovo",
            senderHints = listOf("ovo.id"),
            keywordHints = listOf("ovo cash", "ovo points", "pembayaran ovo", "transaksi ovo")
        ),
        BankEmailSignature(
            canonicalPackage = "id.dana",
            walletId = "dana",
            senderHints = listOf("dana.id"),
            keywordHints = listOf("transaksi dana", "saldo dana", "pembayaran dana")
        )
    )

    private val REF_REGEX = Regex(
        pattern = "(?:no\\.?\\s*ref(?:erensi)?|ref(?:erence)?\\s*(?:no|id)?|id\\s*transaksi|trx\\s*id)\\s*[:#]?\\s*([A-Za-z0-9-]{6,32})",
        option = RegexOption.IGNORE_CASE
    )

    fun isEmailAppPackage(packageName: String): Boolean =
        packageName.trim().lowercase(Locale.ROOT) in EMAIL_APP_PACKAGES

    fun extractReferenceNumber(text: String): String? =
        REF_REGEX.find(text)?.groupValues?.getOrNull(1)?.trim()

    fun parseEmail(
        fromHeader: String,
        subject: String,
        body: String,
        receivedAtMs: Long,
        uniqueSourceTag: String
    ): ParsedBankEmail? {
        val fromLower = fromHeader.lowercase(Locale.ROOT)
        val combinedLower = "$fromHeader $subject $body".lowercase(Locale.ROOT)

        val matchedSig = BANK_SIGNATURES.firstOrNull { sig ->
            sig.senderHints.any { fromLower.contains(it) }
        } ?: BANK_SIGNATURES.firstOrNull { sig ->
            sig.keywordHints.any { combinedLower.contains(it) }
        } ?: return null

        val eval = BankNotificationParser.evaluate(
            packageName = matchedSig.canonicalPackage,
            title = subject.ifBlank { fromHeader },
            body = "$subject\n$body",
            receivedAtMs = receivedAtMs
        )

        val matched = (eval as? BankNotifResult.Matched)?.parsed ?: return null
        val refNum = extractReferenceNumber("$subject $body")
        val enrichedRaw = buildString {
            append("[EMAIL] ")
            if (uniqueSourceTag.isNotBlank()) append("[$uniqueSourceTag] ")
            if (!refNum.isNullOrBlank()) append("[REF:$refNum] ")
            append(matched.rawText)
        }.take(450)

        return ParsedBankEmail(
            parsed = matched.copy(rawText = enrichedRaw),
            referenceNumber = refNum,
            uniqueSourceTag = uniqueSourceTag
        )
    }
}
