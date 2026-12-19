package com.personal.lifeos.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface ProductivityDao {

    // To-Dos
    @Query("SELECT * FROM todos ORDER BY isCompleted ASC, priority DESC, COALESCE(dueDateEpochMs, 9223372036854775807) ASC, createdAt DESC")
    fun observeTodos(): Flow<List<TodoEntity>>

    @Query("SELECT * FROM todos WHERE id = :id LIMIT 1")
    suspend fun getTodoById(id: String): TodoEntity?

    @Query("SELECT * FROM todos")
    suspend fun getAllTodosSnapshot(): List<TodoEntity>

    @Query("SELECT * FROM todos WHERE isDirtyForSync = 1")
    suspend fun getDirtyTodos(): List<TodoEntity>

    @Query("UPDATE todos SET isDirtyForSync = 0 WHERE id IN (:ids)")
    suspend fun markTodosSynced(ids: List<String>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTodo(todo: TodoEntity)

    @Query("DELETE FROM todos WHERE id = :id")
    suspend fun deleteTodoById(id: String)

    // Reminders
    @Query("SELECT * FROM reminders ORDER BY isCompleted ASC, triggerAtEpochMs ASC")
    fun observeReminders(): Flow<List<ReminderEntity>>

    @Query("SELECT * FROM reminders WHERE isCompleted = 0 ORDER BY triggerAtEpochMs ASC")
    suspend fun getActiveRemindersSnapshot(): List<ReminderEntity>

    @Query("SELECT * FROM reminders WHERE id = :id LIMIT 1")
    suspend fun getReminderById(id: String): ReminderEntity?

    @Query("SELECT * FROM reminders")
    suspend fun getAllRemindersSnapshot(): List<ReminderEntity>

    @Query("SELECT * FROM reminders WHERE isDirtyForSync = 1")
    suspend fun getDirtyReminders(): List<ReminderEntity>

    @Query("UPDATE reminders SET isDirtyForSync = 0 WHERE id IN (:ids)")
    suspend fun markRemindersSynced(ids: List<String>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertReminder(reminder: ReminderEntity)

    @Query("DELETE FROM reminders WHERE id = :id")
    suspend fun deleteReminderById(id: String)

    // Quick Notes & Second Brain
    @Query("SELECT * FROM notes ORDER BY isPinned DESC, updatedAtEpochMs DESC")
    fun observeNotes(): Flow<List<NoteEntity>>

    @Query("SELECT * FROM notes ORDER BY isPinned DESC, updatedAtEpochMs DESC")
    suspend fun getAllNotesSnapshot(): List<NoteEntity>

    @Query("SELECT * FROM notes WHERE id = :id LIMIT 1")
    suspend fun getNoteById(id: String): NoteEntity?

    @Query("SELECT * FROM notes WHERE isDirtyForSync = 1")
    suspend fun getDirtyNotes(): List<NoteEntity>

    @Query("UPDATE notes SET isDirtyForSync = 0 WHERE id IN (:ids)")
    suspend fun markNotesSynced(ids: List<String>)

    @Upsert
    suspend fun upsertNote(note: NoteEntity)

    @Query("DELETE FROM notes WHERE id = :id")
    suspend fun deleteNoteById(id: String)

    // Habit Tracker Harian
    @Query("SELECT * FROM habits ORDER BY sortOrder ASC, createdAtEpochMs ASC")
    fun observeHabits(): Flow<List<HabitEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertHabitsIgnore(habits: List<HabitEntity>)

    @Upsert
    suspend fun upsertHabit(habit: HabitEntity)

    @Query("DELETE FROM habits WHERE id = :id")
    suspend fun deleteHabitById(id: String)

    @Query("SELECT * FROM habit_completions ORDER BY dateIso DESC")
    fun observeHabitCompletions(): Flow<List<HabitCompletionEntity>>

    @Query("SELECT * FROM habit_completions WHERE id = :id LIMIT 1")
    suspend fun getHabitCompletionById(id: String): HabitCompletionEntity?

    @Upsert
    suspend fun upsertHabitCompletion(item: HabitCompletionEntity)

    @Query("DELETE FROM habit_completions WHERE id = :id")
    suspend fun deleteHabitCompletionById(id: String)

    @Query("DELETE FROM habit_completions WHERE habitId = :habitId")
    suspend fun deleteCompletionsForHabit(habitId: String)
}
