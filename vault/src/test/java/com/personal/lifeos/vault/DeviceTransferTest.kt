package com.personal.lifeos.vault

import java.security.GeneralSecurityException
import java.security.Security
import org.conscrypt.Conscrypt
import org.junit.BeforeClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class DeviceTransferTest {
    companion object {
        @BeforeClass
        @JvmStatic
        fun installTestProvider() {
            Security.addProvider(Conscrypt.newProvider())
        }
    }

    private val logins = listOf(Login("Uji", "contoh", "sandi contoh"))

    @Test fun packageRoundTripsToIntendedDevice() {
        val receiver = TransferReceiver.create()
        val packet = encryptTransfer(receiver.request, transferCode(receiver.request), logins)
        assertEquals(logins, receiver.decrypt(packet, transferCode(packet)))
    }

    @Test fun mismatchedRequestOrPacketCodesAreRejected() {
        val receiver = TransferReceiver.create()
        val wrong = "0".repeat(32)
        assertThrows(IllegalArgumentException::class.java) {
            encryptTransfer(receiver.request, wrong, logins)
        }
        val packet = encryptTransfer(receiver.request, transferCode(receiver.request), logins)
        assertThrows(IllegalArgumentException::class.java) {
            receiver.decrypt(packet, wrong)
        }
    }

    @Test fun otherRecipientCannotDecryptPackage() {
        val receiver = TransferReceiver.create()
        val another = TransferReceiver.create()
        val packet = encryptTransfer(receiver.request, transferCode(receiver.request), logins)
        assertThrows(GeneralSecurityException::class.java) {
            another.decrypt(packet, transferCode(packet))
        }
    }
}
