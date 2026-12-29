package com.personal.lifeos.ai

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HybridDocumentOcrEngineTest {

    @Test
    fun parsesIndonesianKtpOfflineTextAccurately() {
        val ktpOcr = """
            PROVINSI BANTEN
            KOTA TANGERANG
            NIK : 3671011707010004
            Nama : GANGGA WIDI AGUNG
            Tempat/Tgl Lahir : TANGERANG, 17-07-2001
            Gol. Darah : O
            Alamat : JL MERDEKA NO 12
            Kecamatan : KARAWACI
            Pekerjaan : PEGAWAI NEGERI SIPIL
            Berlaku Hingga : SEUMUR HIDUP
        """.trimIndent()

        val parsed = HybridDocumentOcrEngine.parseIdCardFromOcrText(ktpOcr, "/cache/id.jpg")
        assertEquals("KTP", parsed.templateCode)
        assertEquals("", parsed.validUntilIso)
        assertEquals("/cache/id.jpg", parsed.photoCachePath)
        val map = parsed.claims.toMap()
        assertEquals("3671011707010004", map["nik"])
        assertEquals("GANGGA WIDI AGUNG", map["nama"])
        assertEquals("O", map["gol_darah"])
        assertEquals("JL MERDEKA NO 12", map["alamat"])
        assertEquals("PEGAWAI NEGERI SIPIL", map["pekerjaan"])
    }

    @Test
    fun parsesIndonesianSimFieldsAccurately() {
        val simOcr = """
            KEPOLISIAN NEGARA REPUBLIK INDONESIA
            SURAT IZIN MENGEMUDI
            SIM C
            1234-5678-901234
            Nama : GANGGA WIDI
            Tempat/Tgl Lahir : TANGERANG, 17-07-2001
            Gol. Darah : O
            Alamat : JL MERDEKA 12
            Pekerjaan : ASN
            POLDA METRO JAYA
            Berlaku s/d 17-07-2029
        """.trimIndent()

        val parsed = HybridDocumentOcrEngine.parseIdCardFromOcrText(simOcr)
        assertEquals("SIM", parsed.templateCode)
        assertEquals("2029-07-17", parsed.validUntilIso)
        val map = parsed.claims.toMap()
        assertEquals("1234-5678-901234", map["no_sim"])
        assertEquals("C", map["gol_sim"])
        assertEquals("GANGGA WIDI", map["nama"])
        assertEquals("POLDA METRO JAYA", map["polda"])
    }

    @Test
    fun parsesKartuAsnOfflineTextAccurately() {
        val asnOcr = """
            KARTU PEGAWAI APARATUR SIPIL NEGARA
            BADAN KEPEGAWAIAN NEGARA
            Nama : AGUS SUKRIPTO
            NIP : 198005122006041002
            Jabatan : Analis Kebijakan Ahli Muda
            Instansi : BSSN
            Berlaku s/d 08-04-2031
        """.trimIndent()

        val parsed = HybridDocumentOcrEngine.parseIdCardFromOcrText(asnOcr)
        assertEquals("KARTU_ASN", parsed.templateCode)
        assertEquals("2031-04-08", parsed.validUntilIso)
        val map = parsed.claims.toMap()
        assertEquals("198005122006041002", map["nip"])
        assertEquals("AGUS SUKRIPTO", map["nama"])
        assertEquals("Analis Kebijakan Ahli Muda", map["jabatan"])
    }

    @Test
    fun parsesBankAtmCardWithLuhnValidationAndBankDetection() {
        // Test Visa number passing Luhn check (4532 0151 1283 0366)
        val atmOcr = """
            BCA
            PASPOR DEBIT
            4532 0151 1283 0366
            VALID THRU 09/29
            GANGGA WIDI AGUNG
            VISA
        """.trimIndent()

        val parsed = HybridDocumentOcrEngine.parseBankCardFromOcrText(atmOcr)
        assertEquals("BCA", parsed.bankName)
        assertEquals("Visa", parsed.cardNetwork)
        assertEquals("4532 0151 1283 0366", parsed.cardNumber)
        assertEquals("09/29", parsed.expiryMmYy)
        assertEquals("GANGGA WIDI AGUNG", parsed.holderName)
        assertTrue(parsed.luhnValid)
    }

    @Test
    fun rejectsInvalidLuhnNumberFlag() {
        assertFalse(HybridDocumentOcrEngine.isValidLuhn("4532015112830367"))
        assertTrue(HybridDocumentOcrEngine.isValidLuhn("4532015112830366"))
    }

    @Test
    fun encodesClaimsToJsonForVaultIntentHandoff() {
        val json = HybridDocumentOcrEngine.encodeClaimsToJson(
            listOf("nik" to "3671011707010004", "nama" to "Gangga", "" to "ignored")
        )
        val arr = JSONArray(json)
        assertEquals(2, arr.length())
        assertEquals("nik", arr.getJSONObject(0).getString("key"))
        assertEquals("3671011707010004", arr.getJSONObject(0).getString("value"))
    }
}
