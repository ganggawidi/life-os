package com.personal.lifeos.notification

import com.personal.lifeos.data.local.TransactionEntity
import com.personal.lifeos.data.local.TxType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BankEmailAndDedupTest {

    @Test
    fun parseEmail_bcaQrisExpense_extractsAmountAndReference() {
        val result = BankEmailParser.parseEmail(
            fromHeader = "Bank BCA <bca@bca.co.id>",
            subject = "Notifikasi Transaksi QRIS myBCA",
            body = "Pembayaran QRIS berhasil sebesar Rp 45.000 di Kopi Kenangan. No. Ref: BCA99887766",
            receivedAtMs = 1_700_000_000_000L,
            uniqueSourceTag = "IMAP_UID:101"
        )
        assertNotNull(result)
        assertEquals("mybca", result!!.parsed.walletId)
        assertEquals(45_000L, result.parsed.amount)
        assertEquals(TxType.EXPENSE, result.parsed.type)
        assertEquals("BCA99887766", result.referenceNumber)
        assertTrue(result.parsed.rawText.contains("IMAP_UID:101"))
        assertTrue(result.parsed.rawText.contains("REF:BCA99887766"))
    }

    @Test
    fun parseEmail_brimoIncome_detectsIncomeAndWallet() {
        val result = BankEmailParser.parseEmail(
            fromHeader = "BRI <notifikasi@bri.co.id>",
            subject = "Dana Masuk BRImo",
            body = "Anda menerima transfer masuk sebesar Rp 1.250.000 dari Budi. Ref ID: BRI20261226",
            receivedAtMs = 1_700_000_100_000L,
            uniqueSourceTag = "IMAP_UID:102"
        )
        assertNotNull(result)
        assertEquals("brimo", result!!.parsed.walletId)
        assertEquals(1_250_000L, result.parsed.amount)
        assertEquals(TxType.INCOME, result.parsed.type)
        assertEquals("BRI20261226", result.referenceNumber)
    }

    @Test
    fun parseEmail_ignoresNonBankAndOtpEmails() {
        val promo = BankEmailParser.parseEmail(
            fromHeader = "Newsletter <promo@tokopedia.com>",
            subject = "Diskon Rp 50.000 Hari Ini!",
            body = "Belanja sekarang dan dapatkan cashback.",
            receivedAtMs = 1_700_000_200_000L,
            uniqueSourceTag = "IMAP_UID:103"
        )
        assertNull(promo)

        val otp = BankEmailParser.parseEmail(
            fromHeader = "Bank BCA <bca@bca.co.id>",
            subject = "Kode OTP myBCA",
            body = "Kode OTP Anda adalah 123456. Jangan berikan ke siapapun.",
            receivedAtMs = 1_700_000_300_000L,
            uniqueSourceTag = "IMAP_UID:104"
        )
        assertNull(otp)
    }

    @Test
    fun deduplicator_blocksExactImapUid() {
        val existing = listOf(
            TransactionEntity(
                id = "tx-1",
                walletId = "mybca",
                categoryId = "makan",
                amount = 45_000L,
                type = TxType.EXPENSE,
                merchant = "Kopi Kenangan",
                rawNotification = "[EMAIL] [IMAP_UID:555] Pembayaran QRIS Rp 45.000",
                occurredAt = 1_700_000_000_000L
            )
        )
        val decision = TransactionDeduplicator.evaluateRedundancy(
            existingTransactions = existing,
            candidateWalletId = "mybca",
            candidateAmount = 45_000L,
            candidateType = TxType.EXPENSE,
            candidateMerchant = "Kopi Kenangan",
            candidateTimeMs = 1_700_005_000_000L, // even hours later
            uniqueSourceTag = "IMAP_UID:555"
        )
        assertTrue(decision.isRedundant)
        assertEquals("tx-1", decision.matchedTxId)
    }

    @Test
    fun deduplicator_blocksSameReferenceNumberEvenOutsideTimeWindow() {
        val existing = listOf(
            TransactionEntity(
                id = "tx-ref",
                walletId = "brimo",
                categoryId = "belanja",
                amount = 150_000L,
                type = TxType.EXPENSE,
                merchant = "Indomaret",
                rawNotification = "BRImo Pembayaran berhasil Rp 150.000 No Ref: TRX990011",
                occurredAt = 1_700_000_000_000L
            )
        )
        val decision = TransactionDeduplicator.evaluateRedundancy(
            existingTransactions = existing,
            candidateWalletId = "brimo",
            candidateAmount = 150_000L,
            candidateType = TxType.EXPENSE,
            candidateMerchant = "Indomaret",
            candidateTimeMs = 1_700_003_600_000L, // 1 hour later
            referenceNumber = "TRX990011"
        )
        assertTrue(decision.isRedundant)
        assertEquals("tx-ref", decision.matchedTxId)
    }

    @Test
    fun deduplicator_blocksPushNotifFollowedByDelayedBankEmail() {
        val baseTime = 1_700_000_000_000L
        val existing = listOf(
            TransactionEntity(
                id = "tx-notif",
                walletId = "mybca",
                categoryId = "makan",
                amount = 65_000L,
                type = TxType.EXPENSE,
                merchant = "Starbucks",
                rawNotification = "myBCA Pembayaran QRIS Rp 65.000 di Starbucks",
                occurredAt = baseTime
            )
        )
        // Email arrives 8 minutes later with same wallet & amount
        val decision = TransactionDeduplicator.evaluateRedundancy(
            existingTransactions = existing,
            candidateWalletId = "mybca",
            candidateAmount = 65_000L,
            candidateType = TxType.EXPENSE,
            candidateMerchant = "Notifikasi Transaksi myBCA",
            candidateTimeMs = baseTime + 8 * 60_000L,
            uniqueSourceTag = "IMAP_UID:888"
        )
        assertTrue(decision.isRedundant)
        assertEquals("tx-notif", decision.matchedTxId)
    }

    @Test
    fun deduplicator_allowsDistinctTransactions() {
        val baseTime = 1_700_000_000_000L
        val existing = listOf(
            TransactionEntity(
                id = "tx-1",
                walletId = "mybca",
                categoryId = "makan",
                amount = 25_000L,
                type = TxType.EXPENSE,
                merchant = "Warteg Bahari",
                occurredAt = baseTime
            )
        )
        // Different amount 5 mins later -> not redundant
        val diffAmount = TransactionDeduplicator.evaluateRedundancy(
            existingTransactions = existing,
            candidateWalletId = "mybca",
            candidateAmount = 30_000L,
            candidateType = TxType.EXPENSE,
            candidateMerchant = "Warteg Bahari",
            candidateTimeMs = baseTime + 5 * 60_000L
        )
        assertFalse(diffAmount.isRedundant)

        // Same amount 45 mins later -> not redundant
        val diffTime = TransactionDeduplicator.evaluateRedundancy(
            existingTransactions = existing,
            candidateWalletId = "mybca",
            candidateAmount = 25_000L,
            candidateType = TxType.EXPENSE,
            candidateMerchant = "Kopi Susu",
            candidateTimeMs = baseTime + 45 * 60_000L
        )
        assertFalse(diffTime.isRedundant)
    }

    @Test
    fun decodeMimeWord_decodesBase64AndQuotedPrintable() {
        val b64 = "=?UTF-8?B?Tm90aWZpa2FzaSBUcmFuc2Frc2k=?="
        assertEquals("Notifikasi Transaksi", BankEmailImapSync.decodeMimeWord(b64))

        val qp = "=?UTF-8?Q?Pembayaran_Berhasil=21?="
        assertEquals("Pembayaran Berhasil!", BankEmailImapSync.decodeMimeWord(qp))
    }
}
