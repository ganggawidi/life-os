package com.personal.lifeos

import com.personal.lifeos.data.local.TxType
import com.personal.lifeos.notification.BankNotifResult
import com.personal.lifeos.notification.BankNotificationParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BankNotificationParserTest {

    @Test
    fun parsesAllEightWhitelistedBanksAndEwallets() {
        val cases = listOf(
            Triple("ovo.id", "ovo", "Pembayaran Rp 25.000 di Kopi Kenangan berhasil"),
            Triple("com.gojek.gopay", "gopay", "Pembayaran QRIS Rp32.500 ke GoRide berhasil"),
            Triple("com.jago.digitalBanking", "jago", "Transaksi keluar sebesar Rp 150.000 ke Indomaret berhasil"),
            Triple("id.co.bankbkemobile.digitalbank", "seabank", "Transfer masuk Rp 2.500.000 diterima ke rekening Anda"),
            Triple("id.dana", "dana", "Pembayaran Rp 18.000 di Alfamart berhasil"),
            Triple("com.bca.mybca.omni.android", "mybca", "Transaksi QRIS IDR 75,000.00 di HokBen berhasil"),
            Triple("id.co.bri.brimo", "brimo", "Pembayaran tagihan PLN sebesar Rp 450.000,00 berhasil"),
            Triple("id.bni.wondr", "wondr", "Top up berhasil Rp 500.000 diterima")
        )

        for ((pkg, expectedWalletId, body) in cases) {
            val res = BankNotificationParser.parse(pkg, "Notifikasi", body)
            assertNotNull("Expected $pkg to parse", res)
            assertEquals(expectedWalletId, res!!.walletId)
        }
    }

    @Test
    fun accuratelyClassifiesIncomeAndExpenseAmounts() {
        val seabankIn = BankNotificationParser.parse(
            "id.co.bankbkemobile.digitalbank",
            "SeaBank",
            "Transfer masuk Rp 2.500.000,00 diterima"
        )!!
        assertEquals(2_500_000L, seabankIn.amount)
        assertEquals(TxType.INCOME, seabankIn.type)

        val myBcaOut = BankNotificationParser.parse(
            "com.bca.mybca.omni.android",
            "myBCA",
            "Pembayaran QRIS IDR 75,000.00 di HokBen berhasil"
        )!!
        assertEquals(75_000L, myBcaOut.amount)
        assertEquals(TxType.EXPENSE, myBcaOut.type)
        assertEquals("cat_food", myBcaOut.categoryId)

        // Exact real-world myBCA Catatan Finansial notification from user's Samsung phone
        val myBcaCatatanFinansial = BankNotificationParser.parse(
            "com.bca.mybca.omni.android",
            "Catatan Finansial",
            "Pengeluaran sebesar IDR 11,000.00 di kategori Belanja."
        )
        assertNotNull(myBcaCatatanFinansial)
        assertEquals("mybca", myBcaCatatanFinansial!!.walletId)
        assertEquals(11_000L, myBcaCatatanFinansial.amount)
        assertEquals(TxType.EXPENSE, myBcaCatatanFinansial.type)
        assertEquals("cat_shopping", myBcaCatatanFinansial.categoryId)
        assertEquals("Belanja (myBCA)", myBcaCatatanFinansial.merchant)
    }

    @Test
    fun blocksOtpPinAndSensitiveMessagesStrictly() {
        val otpSamples = listOf(
            "Kode OTP Anda 883920 untuk transaksi Rp 1.000.000. Jangan berikan ke siapapun.",
            "Verifikasi login myBCA dengan PIN rahasia Rp 500.000",
            "Kode verifikasi DANA 1293 untuk pembayaran Rp 50.000"
        )
        for (sample in otpSamples) {
            assertNull(BankNotificationParser.parse("id.co.bri.brimo", "BRImo", sample))
        }
    }

    @Test
    fun rejectsNonWhitelistedPackages() {
        val wa = BankNotificationParser.parse(
            "com.whatsapp",
            "Teman",
            "Sudah transfer Rp 100.000 berhasil ya"
        )
        assertNull(wa)
    }

    @Test
    fun capturesUnusualBankWordingFlexiblyViaLayer1() {
        val unusual = BankNotificationParser.evaluate(
            "id.bni.wondr",
            "wondr",
            "Saldo Anda berkurang Rp 45.000 di Warteg Bahari"
        )
        assertTrue(unusual is BankNotifResult.Matched)
        val parsed = (unusual as BankNotifResult.Matched).parsed
        assertEquals(45_000L, parsed.amount)
        assertEquals(TxType.EXPENSE, parsed.type)
        assertEquals("wondr", parsed.walletId)
    }

    @Test
    fun routesPromosToSkippedInboxInsteadOfRecording() {
        val promo = BankNotificationParser.evaluate(
            "id.dana",
            "DANA",
            "Promo khusus hari ini! Diskon Rp 50.000 klaim voucher sekarang."
        )
        assertTrue(promo is BankNotifResult.SkippedForInbox)
        val skipped = promo as BankNotifResult.SkippedForInbox
        assertEquals(50_000L, skipped.detectedAmount)
        assertEquals("dana", skipped.walletId)
    }

    @Test
    fun otpIsStrictlyIgnoredAndNeverSavedToSkippedInbox() {
        val otp = BankNotificationParser.evaluate(
            "id.co.bri.brimo",
            "BRImo",
            "Kode OTP 123456 untuk transaksi Rp 200.000"
        )
        assertTrue(otp is BankNotifResult.Ignored)
    }

    @Test
    fun brimoIncomingTransferIntoOwnAccountClassifiesAsIncome() {
        val brimoIn = BankNotificationParser.parse(
            "id.co.bri.brimo",
            "BRImo",
            "Transfer masuk ke rekening 037801060797501 sebesar Rp 3.000.000 berhasil."
        )
        assertNotNull(brimoIn)
        assertEquals("brimo", brimoIn!!.walletId)
        assertEquals(3_000_000L, brimoIn.amount)
        assertEquals(TxType.INCOME, brimoIn.type)
    }

    @Test
    fun qrisIncomingPaymentIsClassifiedAsIncomeNotExpense() {
        val qrisIn1 = BankNotificationParser.parse(
            "com.bca.mybca.omni.android",
            "myBCA",
            "Pembayaran QRIS sebesar Rp 75.000 telah diterima di rekening Anda."
        )
        assertNotNull(qrisIn1)
        assertEquals(75_000L, qrisIn1!!.amount)
        assertEquals(TxType.INCOME, qrisIn1.type)

        val qrisIn2 = BankNotificationParser.parse(
            "id.dana",
            "DANA",
            "Kamu menerima pembayaran QRIS Rp 50.000 berhasil masuk ke saldo."
        )
        assertNotNull(qrisIn2)
        assertEquals(50_000L, qrisIn2!!.amount)
        assertEquals(TxType.INCOME, qrisIn2.type)
    }

    @Test
    fun selfTopUpToAnotherOwnedWalletIsClassifiedAsTransfer() {
        val topUp = BankNotificationParser.parse(
            "com.bca.mybca.omni.android",
            "myBCA",
            "Top up GoPay sebesar Rp 200.000 berhasil."
        )
        assertNotNull(topUp)
        assertEquals("mybca", topUp!!.walletId)
        assertEquals(200_000L, topUp.amount)
        assertEquals(TxType.TRANSFER, topUp.type)
        assertEquals("gopay", topUp.suggestedTargetWalletId)
    }
}
