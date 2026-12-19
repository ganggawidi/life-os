package com.personal.lifeos.calendar

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import java.util.TimeZone

data class DeviceCalendarEvent(
    val eventId: Long,
    val title: String,
    val description: String,
    val location: String,
    val startMs: Long,
    val endMs: Long,
    val allDay: Boolean,
    val calendarName: String,
    val accountName: String
)

data class WritableCalendarAccount(
    val calendarId: Long,
    val displayName: String,
    val accountName: String,
    val isGoogle: Boolean,
    val isPrimary: Boolean
)

object GoogleCalendarBridge {

    fun hasReadPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) ==
            PackageManager.PERMISSION_GRANTED

    fun hasWritePermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALENDAR) ==
            PackageManager.PERMISSION_GRANTED

    fun queryEventsInRange(context: Context, startMs: Long, endMs: Long): List<DeviceCalendarEvent> {
        if (!hasReadPermission(context)) return emptyList()

        val builder = CalendarContract.Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(builder, startMs)
        ContentUris.appendId(builder, endMs)

        val projection = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.DESCRIPTION,
            CalendarContract.Instances.EVENT_LOCATION,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY,
            CalendarContract.Instances.CALENDAR_DISPLAY_NAME,
            CalendarContract.Calendars.ACCOUNT_NAME
        )

        val selection = "${CalendarContract.Instances.VISIBLE} = 1"
        val sortOrder = "${CalendarContract.Instances.BEGIN} ASC"
        val results = mutableListOf<DeviceCalendarEvent>()

        runCatching {
            context.contentResolver.query(
                builder.build(),
                projection,
                selection,
                null,
                sortOrder
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val eventId = cursor.getLong(0)
                    val title = cursor.getString(1)?.trim().orEmpty().ifBlank { "(Tanpa Judul)" }
                    val desc = cursor.getString(2)?.trim().orEmpty()
                    val loc = cursor.getString(3)?.trim().orEmpty()
                    val begin = cursor.getLong(4)
                    val end = cursor.getLong(5).takeIf { it > begin } ?: (begin + 3_600_000L)
                    val allDay = cursor.getInt(6) == 1
                    val calName = cursor.getString(7)?.trim().orEmpty()
                    val accName = cursor.getString(8)?.trim().orEmpty()

                    results.add(
                        DeviceCalendarEvent(
                            eventId = eventId,
                            title = title,
                            description = desc,
                            location = loc,
                            startMs = begin,
                            endMs = end,
                            allDay = allDay,
                            calendarName = calName,
                            accountName = accName
                        )
                    )
                }
            }
        }
        return results
    }

    fun getWritableCalendars(context: Context): List<WritableCalendarAccount> {
        if (!hasReadPermission(context)) return emptyList()
        val projection = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
            CalendarContract.Calendars.ACCOUNT_NAME,
            CalendarContract.Calendars.ACCOUNT_TYPE,
            CalendarContract.Calendars.IS_PRIMARY,
            CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL
        )
        val selection = "${CalendarContract.Calendars.VISIBLE} = 1 AND " +
            "${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ${CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR}"

        val accounts = mutableListOf<WritableCalendarAccount>()
        runCatching {
            context.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                projection,
                selection,
                null,
                null
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(0)
                    val name = cursor.getString(1).orEmpty()
                    val accName = cursor.getString(2).orEmpty()
                    val accType = cursor.getString(3).orEmpty()
                    val primary = cursor.getInt(4) == 1 || name.equals(accName, ignoreCase = true)
                    accounts.add(
                        WritableCalendarAccount(
                            calendarId = id,
                            displayName = name.ifBlank { accName },
                            accountName = accName,
                            isGoogle = accType.equals("com.google", ignoreCase = true),
                            isPrimary = primary
                        )
                    )
                }
            }
        }
        // Prioritaskan Google Calendar utama pengguna
        return accounts.sortedWith(
            compareByDescending<WritableCalendarAccount> { it.isGoogle && it.isPrimary }
                .thenByDescending { it.isGoogle }
                .thenByDescending { it.isPrimary }
        )
    }

    fun insertEvent(
        context: Context,
        title: String,
        description: String,
        location: String,
        startMs: Long,
        endMs: Long,
        preferredCalendarId: Long? = null
    ): Result<Long> = runCatching {
        if (!hasWritePermission(context)) {
            throw IllegalStateException("Izin tulis kalender belum diberikan.")
        }
        val targetCalId = preferredCalendarId
            ?: getWritableCalendars(context).firstOrNull()?.calendarId
            ?: throw IllegalStateException("Tidak ditemukan akun Google Calendar / Kalender perangkat yang aktif.")

        val values = ContentValues().apply {
            put(CalendarContract.Events.CALENDAR_ID, targetCalId)
            put(CalendarContract.Events.TITLE, title.trim())
            put(CalendarContract.Events.DESCRIPTION, description.trim())
            put(CalendarContract.Events.EVENT_LOCATION, location.trim())
            put(CalendarContract.Events.DTSTART, startMs)
            put(CalendarContract.Events.DTEND, endMs.coerceAtLeast(startMs + 900_000L))
            put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().id)
        }
        val uri = context.contentResolver.insert(CalendarContract.Events.CONTENT_URI, values)
            ?: throw IllegalStateException("Gagal menyimpan event ke Google Calendar.")
        ContentUris.parseId(uri)
    }

    fun deleteEvent(context: Context, eventId: Long): Result<Int> = runCatching {
        if (!hasWritePermission(context)) {
            throw IllegalStateException("Izin tulis kalender belum diberikan.")
        }
        val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId)
        context.contentResolver.delete(uri, null, null)
    }

    fun updateEvent(
        context: Context,
        eventId: Long,
        title: String,
        description: String,
        location: String,
        startMs: Long,
        endMs: Long
    ): Result<Int> = runCatching {
        if (!hasWritePermission(context)) {
            throw IllegalStateException("Izin tulis kalender belum diberikan.")
        }
        val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId)
        val values = ContentValues().apply {
            put(CalendarContract.Events.TITLE, title.trim())
            put(CalendarContract.Events.DESCRIPTION, description.trim())
            put(CalendarContract.Events.EVENT_LOCATION, location.trim())
            put(CalendarContract.Events.DTSTART, startMs)
            put(CalendarContract.Events.DTEND, endMs.coerceAtLeast(startMs + 900_000L))
        }
        context.contentResolver.update(uri, values, null, null)
    }
}
