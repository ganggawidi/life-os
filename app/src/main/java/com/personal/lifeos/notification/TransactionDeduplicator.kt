package com.personal.lifeos.notification

import com.personal.lifeos.data.local.TransactionEntity
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class DeduplicationDecision(
    val isRedundant: Boolean,
    val reason: String = "",
    val matchedTxId: String? = null
)

object TransactionDeduplicator {

    private const val SAME_WALLET_WINDOW_MS = 20 * 60_000L // ±20 menit (email bank sering telat 1-10 menit dari notif app)
    private const val CROSS_WALLET_WINDOW_MS = 25 * 60_000L

    private val _redundantBlockedCount = MutableStateFlow(0)
    val redundantBlockedCount: StateFlow<Int> = _redundantBlockedCount.asStateFlow()

    fun incrementRedundantBlocked() {
        _redundantBlockedCount.value = _redundantBlockedCount.value + 1
    }

    fun evaluateRedundancy(
        existingTransactions: List<TransactionEntity>,
        candidateWalletId: String,
        candidateAmount: Long,
        candidateType: String,
        candidateMerchant: String,
        candidateTimeMs: Long,
        uniqueSourceTag: String? = null,
        referenceNumber: String? = null
    ): DeduplicationDecision {
        val cleanTag = uniqueSourceTag?.trim().orEmpty()
        val cleanRef = referenceNumber?.trim()?.lowercase(Locale.ROOT).orEmpty()
        val candTokens = tokenizeMerchant(candidateMerchant)

        for (tx in existingTransactions) {
            val rawLower = tx.rawNotification?.lowercase(Locale.ROOT).orEmpty()

            // 1. Exact IMAP UID / unique tag match
            if (cleanTag.isNotBlank() && rawLower.contains(cleanTag.lowercase(Locale.ROOT))) {
                return DeduplicationDecision(
                    isRedundant = true,
                    reason = "Email/sumber sudah pernah diproses ($cleanTag)",
                    matchedTxId = tx.id
                )
            }

            // 2. Exact bank reference number match with same amount
            if (cleanRef.length >= 6 && tx.amount == candidateAmount && rawLower.contains(cleanRef)) {
                return DeduplicationDecision(
                    isRedundant = true,
                    reason = "Nomor referensi transaksi sama ($cleanRef)",
                    matchedTxId = tx.id
                )
            }

            if (tx.amount != candidateAmount) continue
            val timeDiff = abs(tx.occurredAt - candidateTimeMs)

            // 3. Same wallet + exact same amount + compatible type within ±20 minutes
            val sameWallet = tx.walletId.equals(candidateWalletId, ignoreCase = true) ||
                tx.targetWalletId?.equals(candidateWalletId, ignoreCase = true) == true
            val compatibleType = tx.type == candidateType || tx.type == "TRANSFER" || candidateType == "TRANSFER"
            if (sameWallet && compatibleType && timeDiff <= SAME_WALLET_WINDOW_MS) {
                return DeduplicationDecision(
                    isRedundant = true,
                    reason = "Redundan: dompet & nominal sama dalam ${timeDiff / 60_000} menit",
                    matchedTxId = tx.id
                )
            }

            // 4. Cross-wallet exact same amount + overlapping merchant keywords within ±25 minutes
            if (timeDiff <= CROSS_WALLET_WINDOW_MS && candTokens.isNotEmpty()) {
                val existingTokens = tokenizeMerchant("${tx.merchant} ${tx.note}")
                val overlap = candTokens.intersect(existingTokens)
                if (overlap.isNotEmpty()) {
                    return DeduplicationDecision(
                        isRedundant = true,
                        reason = "Redundan: nominal & merchant (${overlap.first()}) sama",
                        matchedTxId = tx.id
                    )
                }
            }
        }

        return DeduplicationDecision(isRedundant = false)
    }

    private fun tokenizeMerchant(text: String): Set<String> {
        val stopWords = setOf(
            "transaksi", "pembayaran", "transfer", "berhasil", "sukses", "qris",
            "mybca", "brimo", "jago", "seabank", "wondr", "gopay", "ovo", "dana", "bank", "via"
        )
        return text.lowercase(Locale.ROOT)
            .split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 3 && it !in stopWords }
            .toSet()
    }
}
