package com.personal.lifeos.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VaultSecurityTest {
    @Test fun reportsReuseWithoutFoldingCaseOrWhitespace() {
        val sandi = "Sandi akun contoh 123"
        val entries = listOf(sandi, sandi, sandi.lowercase(), "$sandi ")
            .map { Login("Uji", "contoh", it) }

        assertEquals(
            listOf(setOf(PasswordWarning.REUSED), setOf(PasswordWarning.REUSED), emptySet(), emptySet()),
            checkPasswords(entries)
        )
    }

    @Test fun reportsCommonLongPasswordAndShortPasswordSeparately() {
        val entries = listOf("PASSWORDPASSWORD", "tes").map { Login("Uji", "contoh", it) }
        assertEquals(listOf(setOf(PasswordWarning.COMMON), setOf(PasswordWarning.SHORT)), checkPasswords(entries))
    }

    @Test fun totpMatchesRfc6238Sha1Vectors() {
        val seed = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ"
        assertEquals("94287082", totp(seed, 59, 8))
        assertEquals("07081804", totp(seed, 1_111_111_109, 8))
        assertEquals("65353130", totp(seed, 20_000_000_000, 8))
        assertEquals("287082", totp(seed, 59))
    }

    @Test fun seedNormalizationRejectsInvalidCharactersAndTrailingBits() {
        assertEquals("JBSWY3DPEHPK3PXP", normalizeTotpSeed("jbsw y3dp ehpk 3pxp"))
        assertNull(normalizeTotpSeed("JBSWY3DPEHPK3PX!"))
        assertNull(normalizeTotpSeed("JBSWY3DPEHPK3PXPAB"))
    }
}
