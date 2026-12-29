package com.personal.lifeos.vault

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonalVcWalletTest {

    @Test
    fun maskIdentifierFollowsWalletPrivacyDisplayFormat() {
        assertEquals("3671 •••• •••• 0004", PersonalVcWallet.maskIdentifier("3671011707010004"))
        assertEquals("1980 •••• •••• 0002", PersonalVcWallet.maskIdentifier("198005122006041002"))
        assertEquals("•••• ••••", PersonalVcWallet.maskIdentifier("   "))
    }

    @Test
    fun signAndVerifyDetectsTampering() {
        val rawVc = PersonalVerifiableCredential(
            template = VcCardTemplate.KTP,
            cardTitle = "KTP Pribadi",
            issuerName = "Ditjen Dukcapil (Arsip Pribadi)",
            issuerDid = "did:key:zDnaLocal",
            holderDid = "did:key:zDnaLocal",
            validFromIso = "2026-01-01",
            validUntilIso = "",
            claims = listOf(
                VcClaim("nik", "NIK", "3671011707010004", sensitive = true),
                VcClaim("nama", "Nama Lengkap", "Gangga Widi", sensitive = false),
                VcClaim("gol_darah", "Golongan Darah", "O", sensitive = false)
            ),
            photoJpegBase64 = "ZmFrZS1lbmNyeXB0ZWQtanBlZy1ieXRlcw=="
        )

        val signed = PersonalVcWallet.signCredential(rawVc)
        assertTrue(signed.proofValueB64.isNotBlank())
        assertTrue(PersonalVcWallet.verifyCredentialIntegrity(signed))

        // Manipulasi satu karakter pada NIK atau foto -> integritas wajib GAGAL
        val tamperedClaim = signed.copy(
            claims = signed.claims.map {
                if (it.key == "nik") it.copy(value = "3671011707019999") else it
            }
        )
        assertFalse(PersonalVcWallet.verifyCredentialIntegrity(tamperedClaim))

        val tamperedPhoto = signed.copy(photoJpegBase64 = "dGFtcGVyZWQtcGhvdG8=")
        assertFalse(PersonalVcWallet.verifyCredentialIntegrity(tamperedPhoto))
    }

    @Test
    fun importsExternalW3cVerifiableCredentialJsonSlide22Format() {
        val w3cAsnJson = """
            {
              "@context": ["https://www.w3.org/ns/credentials/v2"],
              "type": ["VerifiableCredential", "KartuPegawaiASN"],
              "issuer": "did:web:bkn.go.id",
              "validFrom": "2026-04-08T00:00:00Z",
              "credentialSubject": {
                "id": "did:example:pegawai123",
                "nama": "Agus Sukripto",
                "nip": "198005122006041002",
                "jabatan": "Analis Kebijakan Ahli Muda"
              }
            }
        """.trimIndent()

        val parsed = PersonalVcWallet.parseStandardOrInternalVcJson(w3cAsnJson)
        assertEquals(VcCardTemplate.KARTU_ASN, parsed.template)
        assertEquals("did:web:bkn.go.id", parsed.issuerDid)
        assertEquals("Agus Sukripto", parsed.claims.first { it.key == "nama" }.value)
        val nipClaim = parsed.claims.first { it.key == "nip" }
        assertEquals("198005122006041002", nipClaim.value)
        assertTrue(nipClaim.sensitive)
    }

    @Test
    fun selectiveDisclosureExposesOnlyCheckedClaimsAndBlindsSensitiveOnes() {
        val signed = PersonalVcWallet.signCredential(
            PersonalVerifiableCredential(
                template = VcCardTemplate.KARTU_ASN,
                cardTitle = "Kartu Pegawai ASN Digital",
                issuerName = "BKN",
                issuerDid = "did:web:bkn.go.id",
                holderDid = "did:key:zDnaHolder",
                validFromIso = "2026-04-08",
                validUntilIso = "2031-04-08",
                claims = listOf(
                    VcClaim("nip", "NIP", "198005122006041002", sensitive = true),
                    VcClaim("nama", "Nama Lengkap", "Agus Sukripto", sensitive = false),
                    VcClaim("jabatan", "Jabatan", "Analis Kebijakan Ahli Muda", sensitive = false)
                )
            )
        )

        val vpJson = PersonalVcWallet.buildSelectivePresentationJson(
            vc = signed,
            selectedKeys = setOf("nama", "jabatan"),
            verifierOrPurpose = "Registrasi Tamu Gedung"
        )

        // NIP rahasia TIDAK BOLEH bocor sama sekali di dalam JSON Verifiable Presentation!
        assertFalse(vpJson.contains("198005122006041002"))
        val obj = JSONObject(vpJson)
        assertEquals(1, obj.getInt("undisclosedCount"))
        assertEquals(1, obj.getJSONArray("_sd_blinded").length())
        val disclosed = obj.getJSONObject("disclosedAttributes")
        assertEquals("Agus Sukripto", disclosed.getString("Nama Lengkap"))
        assertEquals("Analis Kebijakan Ahli Muda", disclosed.getString("Jabatan"))
        assertFalse(disclosed.has("NIP"))
    }

    @Test
    fun vaultStoreAndEmergencyKitRoundTripPreservesVcIdentityAndEncryptedPhoto() {
        val vc = PersonalVcWallet.signCredential(
            PersonalVerifiableCredential(
                template = VcCardTemplate.BPJS_KIS,
                cardTitle = "Kartu Indonesia Sehat",
                issuerName = "BPJS Kesehatan",
                issuerDid = "did:key:zDnaLocal",
                holderDid = "did:key:zDnaLocal",
                validFromIso = "2026-01-01",
                validUntilIso = "",
                claims = listOf(
                    VcClaim("no_kartu", "Nomor Kartu", "0001264982711", sensitive = true),
                    VcClaim("nama", "Nama Peserta", "Gangga Widi", sensitive = false)
                ),
                photoJpegBase64 = "cGhvdG8tYmFzZTY0LWencrypted",
                auditTrail = listOf(
                    VcAuditLog(1700000000000L, "CREATED", "Arsip dibuat", emptyList())
                )
            )
        )
        val loginItem = PersonalVcWallet.toVaultLogin(vc)
        val encodedBytes = encodeLogins(listOf(loginItem))
        val decodedLogins = decodeLogins(encodedBytes)

        assertEquals(1, decodedLogins.size)
        val restoredVc = PersonalVcWallet.decodeFromJsonOrMigrateLegacy(decodedLogins[0])
        assertEquals(VcCardTemplate.BPJS_KIS, restoredVc.template)
        assertEquals("0001264982711", restoredVc.claims.first { it.key == "no_kartu" }.value)
        assertEquals("cGhvdG8tYmFzZTY0LWencrypted", restoredVc.photoJpegBase64)
        assertEquals(1, restoredVc.auditTrail.size)
        assertTrue(PersonalVcWallet.verifyCredentialIntegrity(restoredVc))
    }
}
