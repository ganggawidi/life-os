package com.personal.lifeos.data

import android.content.Context
import com.personal.lifeos.data.local.HabitCompletionEntity
import com.personal.lifeos.data.local.HabitEntity
import com.personal.lifeos.data.local.NoteEntity
import com.personal.lifeos.data.local.ProductivityDao
import com.personal.lifeos.data.local.Recurrence
import com.personal.lifeos.data.local.ReminderEntity
import com.personal.lifeos.data.local.SubtaskCodec
import com.personal.lifeos.data.local.SubtaskItem
import com.personal.lifeos.data.local.TodoEntity
import com.personal.lifeos.reminder.ReminderScheduler
import com.personal.lifeos.sync.SyncTombstoneTracker
import kotlinx.coroutines.flow.Flow
import java.util.UUID

class ProductivityRepository(
    private val dao: ProductivityDao,
    private val appContext: Context
) {
    val todos: Flow<List<TodoEntity>> = dao.observeTodos()
    val reminders: Flow<List<ReminderEntity>> = dao.observeReminders()
    val notes: Flow<List<NoteEntity>> = dao.observeNotes()
    val habits: Flow<List<HabitEntity>> = dao.observeHabits()
    val habitCompletions: Flow<List<HabitCompletionEntity>> = dao.observeHabitCompletions()

    suspend fun ensureHabitsSeeded() {
        val defaults = listOf(
            HabitEntity(id = "hab_water", title = "Minum Air 2.5L", sortOrder = 1),
            HabitEntity(id = "hab_supp", title = "Vitamin / Creatine", sortOrder = 2),
            HabitEntity(id = "hab_read", title = "Baca / Belajar 15m", sortOrder = 3),
            HabitEntity(id = "hab_sleep", title = "Tidur < 23:00", sortOrder = 4)
        )
        dao.insertHabitsIgnore(defaults)
    }

    suspend fun saveTodo(
        existingId: String? = null,
        title: String,
        notes: String = "",
        project: String = "Pribadi",
        priority: Int = 0,
        dueDateEpochMs: Long? = null,
        timeBlockStartEpochMs: Long? = null,
        timeBlockDurationMinutes: Int = 60,
        subtasks: List<SubtaskItem> = emptyList(),
        recurrence: String = Recurrence.NONE
    ): TodoEntity {
        val prev = existingId?.let { dao.getTodoById(it) }
        val entity = TodoEntity(
            id = prev?.id ?: UUID.randomUUID().toString(),
            title = title.trim(),
            notes = notes.trim(),
            project = project.trim().ifBlank { "Pribadi" },
            priority = priority,
            dueDateEpochMs = dueDateEpochMs,
            timeBlockStartEpochMs = timeBlockStartEpochMs,
            timeBlockDurationMinutes = timeBlockDurationMinutes.coerceIn(15, 720),
            subtasksJson = SubtaskCodec.encode(subtasks),
            recurrence = recurrence,
            isCompleted = prev?.isCompleted ?: false,
            completedAt = prev?.completedAt,
            createdAt = prev?.createdAt ?: System.currentTimeMillis(),
            isDirtyForSync = true
        )
        dao.upsertTodo(entity)
        SyncTombstoneTracker.notifyMutation()
        return entity
    }

    suspend fun toggleTodoCompleted(todo: TodoEntity) {
        val nowCompleted = !todo.isCompleted
        dao.upsertTodo(
            todo.copy(
                isCompleted = nowCompleted,
                completedAt = if (nowCompleted) System.currentTimeMillis() else null,
                isDirtyForSync = true
            )
        )
        // Jika berulang dan baru diselesaikan, jadwalkan kemunculan berikutnya otomatis
        if (nowCompleted && todo.recurrence != Recurrence.NONE) {
            val baseDate = todo.dueDateEpochMs ?: System.currentTimeMillis()
            val nextDue = Recurrence.nextOccurrence(baseDate, todo.recurrence)
            val nextBlock = todo.timeBlockStartEpochMs?.let { Recurrence.nextOccurrence(it, todo.recurrence) }
            val resetSubtasks = SubtaskCodec.decode(todo.subtasksJson).map { it.copy(isDone = false) }
            if (nextDue != null) {
                dao.upsertTodo(
                    todo.copy(
                        id = UUID.randomUUID().toString(),
                        dueDateEpochMs = nextDue,
                        timeBlockStartEpochMs = nextBlock,
                        subtasksJson = SubtaskCodec.encode(resetSubtasks),
                        isCompleted = false,
                        completedAt = null,
                        createdAt = System.currentTimeMillis(),
                        isDirtyForSync = true
                    )
                )
            }
        }
    }

    suspend fun toggleSubtask(todo: TodoEntity, subtaskIndex: Int) {
        val items = SubtaskCodec.decode(todo.subtasksJson).toMutableList()
        if (subtaskIndex !in items.indices) return
        items[subtaskIndex] = items[subtaskIndex].copy(isDone = !items[subtaskIndex].isDone)
        dao.upsertTodo(todo.copy(subtasksJson = SubtaskCodec.encode(items), isDirtyForSync = true))
        SyncTombstoneTracker.notifyMutation()
    }

    suspend fun deleteTodo(id: String) {
        dao.deleteTodoById(id)
        SyncTombstoneTracker.recordDeletion("todos", id)
    }

    // Reminders
    suspend fun saveReminder(
        existingId: String? = null,
        title: String,
        notes: String = "",
        triggerAtEpochMs: Long,
        recurrence: String = Recurrence.NONE,
        isHighPriorityAlarm: Boolean = false,
        isBill: Boolean = false,
        billAmount: Long? = null,
        billWalletId: String? = null
    ): ReminderEntity {
        val prev = existingId?.let { dao.getReminderById(it) }
        val entity = ReminderEntity(
            id = prev?.id ?: UUID.randomUUID().toString(),
            title = title.trim(),
            notes = notes.trim(),
            triggerAtEpochMs = triggerAtEpochMs,
            recurrence = recurrence,
            isHighPriorityAlarm = isHighPriorityAlarm,
            isBill = isBill,
            billAmount = if (isBill) billAmount else null,
            billWalletId = if (isBill) billWalletId else null,
            isCompleted = false,
            createdAt = prev?.createdAt ?: System.currentTimeMillis(),
            isDirtyForSync = true
        )
        dao.upsertReminder(entity)
        ReminderScheduler.schedule(appContext, entity)
        SyncTombstoneTracker.notifyMutation()
        return entity
    }

    suspend fun completeOrAdvanceReminder(reminderId: String) {
        val r = dao.getReminderById(reminderId) ?: return
        ReminderScheduler.cancel(appContext, r.id)
        val nextTime = Recurrence.nextOccurrence(r.triggerAtEpochMs, r.recurrence)
        if (nextTime != null) {
            // Untuk pengingat/tagihan berulang, majukan ke periode berikutnya
            val advanced = r.copy(triggerAtEpochMs = nextTime, isCompleted = false, isDirtyForSync = true)
            dao.upsertReminder(advanced)
            ReminderScheduler.schedule(appContext, advanced)
        } else {
            dao.upsertReminder(r.copy(isCompleted = true, isDirtyForSync = true))
        }
    }

    suspend fun snoozeReminder(reminderId: String, minutes: Int) {
        val r = dao.getReminderById(reminderId) ?: return
        val snoozedTime = System.currentTimeMillis() + minutes * 60_000L
        val updated = r.copy(triggerAtEpochMs = snoozedTime, isCompleted = false, isDirtyForSync = true)
        dao.upsertReminder(updated)
        ReminderScheduler.schedule(appContext, updated)
    }

    suspend fun deleteReminder(id: String) {
        ReminderScheduler.cancel(appContext, id)
        dao.deleteReminderById(id)
        SyncTombstoneTracker.recordDeletion("reminders", id)
    }

    suspend fun rescheduleAllActive() {
        val active = dao.getActiveRemindersSnapshot()
        val now = System.currentTimeMillis()
        for (r in active) {
            if (r.triggerAtEpochMs > now - 60_000L) {
                ReminderScheduler.schedule(appContext, r)
            }
        }
    }

    // Quick Notes & Second Brain
    suspend fun saveNote(
        existingId: String? = null,
        title: String,
        content: String,
        folder: String = "Pribadi",
        isPinned: Boolean = false
    ): NoteEntity {
        val now = System.currentTimeMillis()
        val prev = existingId?.let { dao.getNoteById(it) }
        val cleanTitle = title.trim().ifBlank {
            content.lineSequence().firstOrNull { it.isNotBlank() }?.take(48)?.trim() ?: "Catatan Tanpa Judul"
        }
        val entity = NoteEntity(
            id = prev?.id ?: UUID.randomUUID().toString(),
            title = cleanTitle,
            content = content.trim(),
            folder = folder.trim().ifBlank { "Pribadi" },
            isPinned = isPinned,
            updatedAtEpochMs = now,
            createdAtEpochMs = prev?.createdAtEpochMs ?: now,
            isDirtyForSync = true
        )
        dao.upsertNote(entity)
        SyncTombstoneTracker.notifyMutation()
        return entity
    }

    suspend fun toggleNotePin(note: NoteEntity) {
        dao.upsertNote(
            note.copy(
                isPinned = !note.isPinned,
                updatedAtEpochMs = System.currentTimeMillis(),
                isDirtyForSync = true
            )
        )
        SyncTombstoneTracker.notifyMutation()
    }

    suspend fun deleteNote(id: String) {
        dao.deleteNoteById(id)
        SyncTombstoneTracker.recordDeletion("notes", id)
    }

    suspend fun toggleNoteChecklistLine(note: NoteEntity, lineIndex: Int) {
        val lines = note.content.lines().toMutableList()
        if (lineIndex !in lines.indices) return
        val raw = lines[lineIndex]
        val trimmed = raw.trimStart()
        lines[lineIndex] = when {
            trimmed.startsWith("- [ ] ") -> raw.replaceFirst("- [ ] ", "- [x] ")
            trimmed.startsWith("- [x] ", ignoreCase = true) -> raw.replaceFirst(Regex("- \\[[xX]\\] "), "- [ ] ")
            trimmed.startsWith("[ ] ") -> raw.replaceFirst("[ ] ", "[x] ")
            trimmed.startsWith("[x] ", ignoreCase = true) -> raw.replaceFirst(Regex("\\[[xX]\\] "), "[ ] ")
            else -> return
        }
        dao.upsertNote(
            note.copy(
                content = lines.joinToString("\n"),
                updatedAtEpochMs = System.currentTimeMillis(),
                isDirtyForSync = true
            )
        )
        SyncTombstoneTracker.notifyMutation()
    }

    // Habit Tracker Harian
    suspend fun toggleHabitToday(habitId: String, dateIso: String) {
        val key = "${habitId}_$dateIso"
        val existing = dao.getHabitCompletionById(key)
        if (existing != null) {
            dao.deleteHabitCompletionById(key)
        } else {
            dao.upsertHabitCompletion(
                HabitCompletionEntity(
                    id = key,
                    habitId = habitId,
                    dateIso = dateIso
                )
            )
        }
    }

    suspend fun addHabit(title: String) {
        val clean = title.trim()
        if (clean.isEmpty()) return
        dao.upsertHabit(
            HabitEntity(
                id = "hab_" + UUID.randomUUID().toString().take(8),
                title = clean,
                sortOrder = 50
            )
        )
    }

    suspend fun deleteHabit(habitId: String) {
        dao.deleteHabitById(habitId)
        dao.deleteCompletionsForHabit(habitId)
    }
}
