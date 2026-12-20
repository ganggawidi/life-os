package com.personal.lifeos.vault

import java.io.ByteArrayInputStream
import java.security.GeneralSecurityException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class VaultBackupTest {
    private val sample = listOf(Login("Akun uji", "pengguna", "sandi palsu", AndroidTarget("com.example.login", "a".repeat(64)), "JBSWY3DPEHPK3PXP"))

    @Test fun roundTripPreservesLogins() {
        val backup = exportBackup(sample)
        val loaded = readBackup(ByteArrayInputStream(backup.file))
        assertEquals(sample, importBackup(loaded, backup.recoveryCode))
    }

    @Test fun unrelatedRecoveryCodeIsRejected() {
        val backup = exportBackup(sample)
        assertThrows(GeneralSecurityException::class.java) {
            importBackup(backup.file, exportBackup(sample).recoveryCode)
        }
    }

    @Test fun modifiedCiphertextIsRejected() {
        val backup = exportBackup(sample)
        val last = backup.file.lastIndex
        backup.file[last] = (backup.file[last].toInt() xor 1).toByte()
        assertThrows(GeneralSecurityException::class.java) {
            importBackup(backup.file, backup.recoveryCode)
        }
    }

    @Test fun oversizedInputIsRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            readBackup(ByteArrayInputStream(ByteArray(2 * 1024 * 1024 + 1)))
        }
    }
}
