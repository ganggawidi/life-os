package com.personal.lifeos.ui.util

import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

object Formatters {
    private val idLocale = Locale("id", "ID")
    private val dateHeaderFormatter = DateTimeFormatter.ofPattern("EEEE, d MMM yyyy", idLocale)
    private val shortTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", idLocale)
    private val fullDateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy · HH:mm", idLocale)

    fun rupiah(amount: Long, hide: Boolean = false): String {
        if (hide) return "Rp •••••••"
        val nf = NumberFormat.getNumberInstance(idLocale)
        val prefix = if (amount < 0L) "-Rp " else "Rp "
        return prefix + nf.format(abs(amount))
    }

    fun dayHeader(epochMs: Long): String {
        val zone = ZoneId.systemDefault()
        val date = Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDate()
        val today = LocalDate.now(zone)
        return when (date) {
            today -> "Hari Ini"
            today.minusDays(1) -> "Kemarin"
            else -> date.format(dateHeaderFormatter)
        }
    }

    fun timeOnly(epochMs: Long): String {
        return Instant.ofEpochMilli(epochMs)
            .atZone(ZoneId.systemDefault())
            .format(shortTimeFormatter)
    }

    fun dateTime(epochMs: Long): String {
        return Instant.ofEpochMilli(epochMs)
            .atZone(ZoneId.systemDefault())
            .format(fullDateTimeFormatter)
    }
}
