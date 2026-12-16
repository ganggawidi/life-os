package com.personal.lifeos

import com.personal.lifeos.data.local.Recurrence
import com.personal.lifeos.data.local.SubtaskCodec
import com.personal.lifeos.data.local.SubtaskItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

class ProductivityLogicTest {

    @Test
    fun encodesAndDecodesSubtasksCleanly() {
        val items = listOf(
            SubtaskItem("Siapkan dokumen", true),
            SubtaskItem("Kirim email konfirmasi", false)
        )
        val encoded = SubtaskCodec.encode(items)
        val decoded = SubtaskCodec.decode(encoded)

        assertEquals(2, decoded.size)
        assertEquals("Siapkan dokumen", decoded[0].title)
        assertEquals(true, decoded[0].isDone)
        assertEquals("Kirim email konfirmasi", decoded[1].title)
        assertEquals(false, decoded[1].isDone)
    }

    @Test
    fun computesNextRecurrenceAccurately() {
        val zone = ZoneId.systemDefault()
        val start = LocalDateTime.of(2026, 12, 16, 9, 30).atZone(zone).toInstant().toEpochMilli()

        assertNull(Recurrence.nextOccurrence(start, Recurrence.NONE))

        val nextMonthMs = Recurrence.nextOccurrence(start, Recurrence.MONTHLY)
        assertNotNull(nextMonthMs)
        val nextMonthDate = Instant.ofEpochMilli(nextMonthMs!!).atZone(zone).toLocalDateTime()
        assertEquals(2027, nextMonthDate.year)
        assertEquals(1, nextMonthDate.monthValue)
        assertEquals(16, nextMonthDate.dayOfMonth)
        assertEquals(9, nextMonthDate.hour)
    }
}
