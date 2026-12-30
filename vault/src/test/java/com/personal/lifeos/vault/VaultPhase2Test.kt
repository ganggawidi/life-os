package com.personal.lifeos.vault

import java.security.GeneralSecurityException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class VaultPhase2Test {

    @Test
    fun emergencyKitLov2RoundTripAndWrongKeyRejection() {
        val sample = listOf(
            Login("GitHub", "dev@example.com", "StrongPass!2026#99", url = "https://github.com", totpSeed = "JBSWY3DPEHPK3PXP")
        )
        val master = "MasterPasswordKuat2026!"
        val kit = VaultRecoveryKit.exportWithMasterAndSecretKey(sample, master)

        assertTrue(VaultRecoveryKit.isLov2Backup(kit.fileBytes))
        assertTrue(kit.secretKey.startsWith("LO-"))
        // Emergency Kit document must NEVER contain the master password!
        assertFalse(kit.emergencyKitText.contains(master))
        assertTrue(kit.emergencyKitText.contains(kit.secretKey))

        val restored = VaultRecoveryKit.importWithMasterAndSecretKey(kit.fileBytes, master, kit.secretKey)
        assertEquals(sample, restored)

        assertThrows(GeneralSecurityException::class.java) {
            VaultRecoveryKit.importWithMasterAndSecretKey(kit.fileBytes, "WrongMasterPass!", kit.secretKey)
        }
        assertThrows(GeneralSecurityException::class.java) {
            VaultRecoveryKit.importWithMasterAndSecretKey(kit.fileBytes, master, VaultRecoveryKit.generateSecretKey())
        }
    }

    @Test
    fun passwordOnlyLov3RoundTripAndWrongPasswordRejection() {
        val sample = listOf(
            Login("Zimbra", "user@bssn.go.id", "PasswordVaultKuat#2026", url = "https://mail.bssn.go.id")
        )
        val pw = "PasswordBrankasUtama99!"
        val encrypted = VaultRecoveryKit.exportWithPasswordOnly(sample, pw)

        assertTrue(VaultRecoveryKit.isLov3Backup(encrypted))
        assertFalse(VaultRecoveryKit.isLov2Backup(encrypted))

        val restored = VaultRecoveryKit.importWithPasswordOnly(encrypted, pw)
        assertEquals(sample, restored)

        assertThrows(GeneralSecurityException::class.java) {
            VaultRecoveryKit.importWithPasswordOnly(encrypted, "PasswordSalah123!")
        }
    }

    @Test
    fun browserWebDomainMatchingSupportsSubdomainsAndRejectsSpoofing() {
        val logins = listOf(
            Login("Google", "a@gmail.com", "pass1234567890123", url = "https://accounts.google.com/signin"),
            Login("Tokopedia", "b@mail.com", "pass1234567890123", url = "https://www.tokopedia.com"),
            Login("Note", "", "", itemType = VaultItemType.NOTE, url = "https://google.com")
        )

        val googleMatches = loginsForWebDomain(logins, "mail.google.com")
        assertEquals(1, googleMatches.size)
        assertEquals("Google", googleMatches[0].label)

        val spoofedMatches = loginsForWebDomain(logins, "evil-google.com")
        assertTrue(spoofedMatches.isEmpty())

        val tokpedMatches = loginsForWebDomain(logins, "m.tokopedia.com")
        assertEquals(1, tokpedMatches.size)
        assertEquals("Tokopedia", tokpedMatches[0].label)
    }

    @Test
    fun hibpKAnonymityParsesSuffixMatchAccurately() {
        val sha1 = BreachChecker.sha1HexUpper("password")
        // SHA-1("password") = 5BAA61E4C9B93F3F0682250B6CF8331B7EE68FD8
        assertEquals("5BAA6", sha1.substring(0, 5))
        val suffix = sha1.substring(5)
        val mockResponse = """
            0018A45C4D1DEF81644B54AB7F969B88D65:1
            $suffix:9545824
            00D4F6E8FA6EECAD2A3AA415EEC418D38EC:2
        """.trimIndent()

        assertEquals(9545824, BreachChecker.parseRangeResponse(mockResponse, suffix))
        assertEquals(0, BreachChecker.parseRangeResponse(mockResponse, "FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFF"))
    }
}
