package com.personal.lifeos.nfc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class NfcCardParserTest {

    @Test
    fun parsesMandiriEmoneyBalanceAndCardNumber() {
        // Rp 125.000 = 0x0001E848 -> little-endian: 48 E8 01 00 + padding + 90 00
        val balResp = NfcCardParser.hexToBytes("48E801000000000000009000")
        assertEquals(125_000L, NfcCardParser.parseMandiriBalance(balResp))

        val infoResp = NfcCardParser.hexToBytes("603298401234567800009000")
        assertEquals("6032984012345678", NfcCardParser.parseMandiriCardNumber(infoResp))
        assertEquals("6032 •••• •••• 5678", NfcCardParser.maskCardNumber("6032984012345678"))
    }

    @Test
    fun parsesBniTapCashCepasPurse() {
        // Balance Rp 75.500 = 0x0126EC in bytes 2..4, CAN in bytes 8..15
        val resp = NfcCardParser.hexToBytes("01000126EC000000754612345678901200009000")
        val parsed = NfcCardParser.parseTapCashPurse(resp)
        assertNotNull(parsed)
        assertEquals(75_500L, parsed!!.first)
        assertEquals("7546123456789012", parsed.second)
    }

    @Test
    fun parsesEmvBerTlvTrack2AndDetectsNetwork() {
        // Constructed 70 (27 bytes = 0x1B) containing 57 (18 bytes) and 5F20 (9 bytes)
        val tlvBytes = NfcCardParser.hexToBytes(
            "701B" +
                "57104111222233334444D29082010000000F" +
                "5F200647414E474741" +
                "9000"
        )
        val tlv = NfcCardParser.parseBerTlv(tlvBytes)
        val (pan, expiry, holder) = NfcCardParser.extractEmvCardDetails(tlv)
        assertEquals("4111222233334444", pan)
        assertEquals("08/29", expiry)
        assertEquals("GANGGA", holder)
        assertEquals("Visa", NfcCardParser.detectCardNetwork("A0000000031010", pan, "VISA DEBIT"))
        assertEquals("GPN (Indonesia)", NfcCardParser.detectCardNetwork("A0000006021010", "5321000011112222", "NSICCS"))
    }

    @Test
    fun computesPdolTotalLengthAccurately() {
        // 9F66 (4 bytes) + 9F02 (6 bytes) + 9F37 (4 bytes) = 14 bytes
        val pdol = NfcCardParser.hexToBytes("9F66049F02069F3704")
        assertEquals(14, NfcCardParser.computePdolTotalLength(pdol))
    }

    @Test
    fun computesNfcBalanceDeltaForSpendTopUpAndUnchanged() {
        val spent = NfcBalanceDeltaCalculator.compute(100_000L, 85_000L)
        assertNotNull(spent)
        assertEquals(NfcBalanceDeltaKind.SPENT, spent!!.kind)
        assertEquals(15_000L, spent.absoluteDelta)

        val topUp = NfcBalanceDeltaCalculator.compute(85_000L, 185_000L)
        assertNotNull(topUp)
        assertEquals(NfcBalanceDeltaKind.TOP_UP, topUp!!.kind)
        assertEquals(100_000L, topUp.absoluteDelta)

        val same = NfcBalanceDeltaCalculator.compute(50_000L, 50_000L)
        assertNotNull(same)
        assertEquals(NfcBalanceDeltaKind.UNCHANGED, same!!.kind)
        assertEquals(0L, same.absoluteDelta)
    }
}
