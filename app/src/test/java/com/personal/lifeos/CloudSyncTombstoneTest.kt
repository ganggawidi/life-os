package com.personal.lifeos

import com.personal.lifeos.sync.PendingDeletion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CloudSyncTombstoneTest {

    @Test
    fun encodeAndDecodePendingDeletionRoundTrip() {
        val original = PendingDeletion(
            table = "transactions",
            recordId = "tx_12345",
            deletedAtMs = 1797430000000L
        )
        val encoded = original.encode()
        assertEquals("transactions|tx_12345|1797430000000", encoded)

        val decoded = PendingDeletion.decode(encoded)
        assertEquals(original, decoded)
    }

    @Test
    fun decodeRejectsMalformedInput() {
        assertNull(PendingDeletion.decode(""))
        assertNull(PendingDeletion.decode("transactions|only_two"))
        assertNull(PendingDeletion.decode("transactions|tx_1|not_a_number"))
        assertNull(PendingDeletion.decode("|tx_1|1000"))
    }
}
