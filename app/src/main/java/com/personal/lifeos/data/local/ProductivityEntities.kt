package com.personal.lifeos.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "todos",
    indices = [Index("dueDateEpochMs"), Index("isCompleted"), Index("project")]
)
data class TodoEntity(
    @PrimaryKey val id: String,
    val title: String,
    val notes: String = "",
    val project: String = "Pribadi",
    val priority: Int = 0, // 0 = Normal, 1 = Tinggi, 2 = Mendesak
    val dueDateEpochMs: Long? = null, // null = Inbox
    val timeBlockStartEpochMs: Long? = null,
    val timeBlockDurationMinutes: Int = 60,
    val subtasksJson: String = "[]",
    val recurrence: String = Recurrence.NONE,
    val isCompleted: Boolean = false,
    val completedAt: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val isDirtyForSync: Boolean = true
)

data class SubtaskItem(
    val title: String,
    val isDone: Boolean
)

object SubtaskCodec {
    fun decode(raw: String): List<SubtaskItem> {
        if (raw.isBlank() || raw == "[]") return emptyList()
        return raw.lines().mapNotNull { line ->
            val sep = line.indexOf('\t')
            if (sep <= 0) null
            else {
                val done = line.substring(0, sep) == "1"
                val title = line.substring(sep + 1).trim()
                if (title.isEmpty()) null else SubtaskItem(title = title, isDone = done)
            }
        }
    }

    fun encode(items: List<SubtaskItem>): String {
        if (items.isEmpty()) return ""
        return items
            .filter { it.title.isNotBlank() }
            .joinToString("\n") { item ->
                val cleanTitle = item.title.replace('\n', ' ').replace('\t', ' ').trim()
                "${if (item.isDone) "1" else "0"}\t$cleanTitle"
            }
    }
}

@Entity(
    tableName = "reminders",
    indices = [Index("triggerAtEpochMs"), Index("isCompleted"), Index("isBill")]
)
data class ReminderEntity(
    @PrimaryKey val id: String,
    val title: String,
    val notes: String = "",
    val triggerAtEpochMs: Long,
    val recurrence: String = Recurrence.NONE,
    val isHighPriorityAlarm: Boolean = false,
    val isBill: Boolean = false,
    val billAmount: Long? = null,
    val billWalletId: String? = null,
    val isCompleted: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val isDirtyForSync: Boolean = true
)

object Recurrence {
    const val NONE = "NONE"
    const val DAILY = "DAILY"
    const val WEEKLY = "WEEKLY"
    const val MONTHLY = "MONTHLY"

    fun nextOccurrence(fromEpochMs: Long, recurrence: String): Long? {
        val zdt = java.time.Instant.ofEpochMilli(fromEpochMs)
            .atZone(java.time.ZoneId.systemDefault())
        val next = when (recurrence) {
            DAILY -> zdt.plusDays(1)
            WEEKLY -> zdt.plusWeeks(1)
            MONTHLY -> zdt.plusMonths(1)
            else -> return null
        }
        return next.toInstant().toEpochMilli()
    }
}

@Entity(
    tableName = "notes",
    indices = [Index("isPinned"), Index("folder"), Index("updatedAtEpochMs")]
)
data class NoteEntity(
    @PrimaryKey val id: String,
    val title: String,
    val content: String = "",
    val folder: String = "Pribadi",
    val isPinned: Boolean = false,
    val updatedAtEpochMs: Long = System.currentTimeMillis(),
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val isDirtyForSync: Boolean = true
)

@Entity(tableName = "habits")
data class HabitEntity(
    @PrimaryKey val id: String,
    val title: String,
    val sortOrder: Int = 0,
    val createdAtEpochMs: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "habit_completions",
    indices = [Index("habitId"), Index("dateIso")]
)
data class HabitCompletionEntity(
    @PrimaryKey val id: String, // "${habitId}_${dateIso}"
    val habitId: String,
    val dateIso: String, // yyyy-MM-dd
    val completedAtEpochMs: Long = System.currentTimeMillis()
)
