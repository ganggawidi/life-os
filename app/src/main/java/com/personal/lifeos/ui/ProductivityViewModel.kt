package com.personal.lifeos.ui

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.personal.lifeos.LifeOsApp
import com.personal.lifeos.calendar.DeviceCalendarEvent
import com.personal.lifeos.calendar.GoogleCalendarBridge
import com.personal.lifeos.calendar.WritableCalendarAccount
import com.personal.lifeos.data.FinanceRepository
import com.personal.lifeos.data.ProductivityRepository
import com.personal.lifeos.data.local.NoteEntity
import com.personal.lifeos.data.local.Recurrence
import com.personal.lifeos.data.local.ReminderEntity
import com.personal.lifeos.data.local.SubtaskItem
import com.personal.lifeos.data.local.TodoEntity
import com.personal.lifeos.data.local.TxSource
import com.personal.lifeos.data.local.TxType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

enum class TodoSection { TODAY, UPCOMING, INBOX, COMPLETED }

data class HabitUiItem(
    val id: String,
    val title: String,
    val isDoneToday: Boolean,
    val streakDays: Int
)

data class ProductivityUiState(
    val allTodos: List<TodoEntity> = emptyList(),
    val visibleTodos: List<TodoEntity> = emptyList(),
    val todoSection: TodoSection = TodoSection.TODAY,
    val selectedProject: String = "ALL",
    val availableProjects: List<String> = listOf("Pribadi", "Kerja", "Keuangan", "Kesehatan"),
    val allReminders: List<ReminderEntity> = emptyList(),
    val activeReminders: List<ReminderEntity> = emptyList(),
    val activeBills: List<ReminderEntity> = emptyList(),
    val selectedMonth: YearMonth = YearMonth.now(),
    val selectedDate: LocalDate = LocalDate.now(),
    val monthCalendarEvents: List<DeviceCalendarEvent> = emptyList(),
    val writableCalendars: List<WritableCalendarAccount> = emptyList(),
    val hasCalendarPermission: Boolean = false,
    val allNotes: List<NoteEntity> = emptyList(),
    val visibleNotes: List<NoteEntity> = emptyList(),
    val noteFolderFilter: String = "ALL",
    val noteSearchQuery: String = "",
    val habits: List<HabitUiItem> = emptyList(),
    val focusTaskTitle: String? = null,
    val focusRemainingSeconds: Int = 0,
    val feedbackMessage: String? = null
)

private data class ProdFilter(
    val section: TodoSection = TodoSection.TODAY,
    val project: String = "ALL",
    val month: YearMonth = YearMonth.now(),
    val date: LocalDate = LocalDate.now(),
    val events: List<DeviceCalendarEvent> = emptyList(),
    val calendars: List<WritableCalendarAccount> = emptyList(),
    val hasCalPerm: Boolean = false,
    val noteFolder: String = "ALL",
    val noteQuery: String = "",
    val focusTitle: String? = null,
    val focusSeconds: Int = 0,
    val feedback: String? = null
)

class ProductivityViewModel(
    private val prodRepo: ProductivityRepository,
    private val financeRepo: FinanceRepository,
    private val appContext: Context
) : ViewModel() {

    private val filter = MutableStateFlow(
        ProdFilter(hasCalPerm = GoogleCalendarBridge.hasReadPermission(appContext))
    )

    private var focusJob: Job? = null

    val uiState: StateFlow<ProductivityUiState> = combine(
        prodRepo.todos,
        prodRepo.reminders,
        prodRepo.notes,
        combine(prodRepo.habits, prodRepo.habitCompletions) { h, c -> h to c },
        filter
    ) { todos, reminders, notesList, habitsPair, f ->
        val (habitEntities, completionEntities) = habitsPair
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val todayIso = today.toString()
        val completedKeys = completionEntities.map { "${it.habitId}_${it.dateIso}" }.toHashSet()
        val habitUiList = habitEntities.map { h ->
            val doneToday = completedKeys.contains("${h.id}_$todayIso")
            var streak = 0
            var cursor = if (doneToday) today else today.minusDays(1)
            while (completedKeys.contains("${h.id}_$cursor")) {
                streak++
                cursor = cursor.minusDays(1)
            }
            HabitUiItem(id = h.id, title = h.title, isDoneToday = doneToday, streakDays = streak)
        }

        val defaultProjects = setOf("Pribadi", "Kerja", "Keuangan", "Kesehatan")
        val allProjects = (defaultProjects + todos.map { it.project }).filter { it.isNotBlank() }.sorted()

        val bySection = todos.filter { t ->
            val matchesProj = f.project == "ALL" || t.project.equals(f.project, ignoreCase = true)
            if (!matchesProj) return@filter false

            when (f.section) {
                TodoSection.COMPLETED -> t.isCompleted
                TodoSection.INBOX -> !t.isCompleted && t.dueDateEpochMs == null
                TodoSection.TODAY -> {
                    if (t.isCompleted) false
                    else if (t.dueDateEpochMs == null) false
                    else {
                        val d = Instant.ofEpochMilli(t.dueDateEpochMs).atZone(zone).toLocalDate()
                        !d.isAfter(today) // termasuk tugas hari ini & yang lewat jatuh tempo
                    }
                }
                TodoSection.UPCOMING -> {
                    if (t.isCompleted || t.dueDateEpochMs == null) false
                    else {
                        val d = Instant.ofEpochMilli(t.dueDateEpochMs).atZone(zone).toLocalDate()
                        d.isAfter(today)
                    }
                }
            }
        }

        val activeRems = reminders.filter { !it.isCompleted }
        val bills = activeRems.filter { it.isBill }

        val nq = f.noteQuery.trim().lowercase()
        val filteredNotes = notesList.filter { n ->
            val matchFolder = when (f.noteFolder) {
                "ALL" -> true
                "PINNED" -> n.isPinned
                else -> n.folder.equals(f.noteFolder, ignoreCase = true)
            }
            val matchQuery = nq.isEmpty() ||
                n.title.lowercase().contains(nq) ||
                n.content.lowercase().contains(nq) ||
                n.folder.lowercase().contains(nq)
            matchFolder && matchQuery
        }

        ProductivityUiState(
            allTodos = todos,
            visibleTodos = bySection,
            todoSection = f.section,
            selectedProject = f.project,
            availableProjects = allProjects,
            allReminders = reminders,
            activeReminders = activeRems,
            activeBills = bills,
            selectedMonth = f.month,
            selectedDate = f.date,
            monthCalendarEvents = f.events,
            writableCalendars = f.calendars,
            hasCalendarPermission = f.hasCalPerm,
            allNotes = notesList,
            visibleNotes = filteredNotes,
            noteFolderFilter = f.noteFolder,
            noteSearchQuery = f.noteQuery,
            habits = habitUiList,
            focusTaskTitle = f.focusTitle,
            focusRemainingSeconds = f.focusSeconds,
            feedbackMessage = f.feedback
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ProductivityUiState())

    init {
        refreshCalendarEvents()
        viewModelScope.launch { prodRepo.ensureHabitsSeeded() }
    }

    fun clearFeedback() {
        filter.value = filter.value.copy(feedback = null)
    }

    fun setTodoSection(sec: TodoSection) {
        filter.value = filter.value.copy(section = sec)
    }

    fun setSelectedProject(proj: String) {
        filter.value = filter.value.copy(project = proj)
    }

    fun selectCalendarDate(date: LocalDate) {
        val prevMonth = filter.value.month
        val newMonth = YearMonth.from(date)
        filter.value = filter.value.copy(date = date, month = newMonth)
        if (newMonth != prevMonth) {
            refreshCalendarEvents()
        }
    }

    fun changeCalendarMonth(deltaMonths: Long) {
        val nextMonth = filter.value.month.plusMonths(deltaMonths)
        val nextDate = if (YearMonth.from(filter.value.date) == nextMonth) {
            filter.value.date
        } else {
            nextMonth.atDay(1)
        }
        filter.value = filter.value.copy(month = nextMonth, date = nextDate)
        refreshCalendarEvents()
    }

    fun onCalendarPermissionChanged() {
        refreshCalendarEvents()
    }

    fun refreshCalendarEvents() {
        val hasPerm = GoogleCalendarBridge.hasReadPermission(appContext)
        if (!hasPerm) {
            filter.value = filter.value.copy(hasCalPerm = false, events = emptyList(), calendars = emptyList())
            return
        }
        val ym = filter.value.month
        val zone = ZoneId.systemDefault()
        val startMs = ym.minusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val endMs = ym.plusMonths(2).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()

        viewModelScope.launch {
            val (events, cals) = withContext(Dispatchers.IO) {
                val ev = GoogleCalendarBridge.queryEventsInRange(appContext, startMs, endMs)
                val cl = GoogleCalendarBridge.getWritableCalendars(appContext)
                ev to cl
            }
            filter.value = filter.value.copy(
                hasCalPerm = true,
                events = events,
                calendars = cals
            )
        }
    }

    fun createGoogleCalendarEvent(
        title: String,
        description: String,
        location: String,
        startMs: Long,
        endMs: Long,
        calendarId: Long?
    ) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                GoogleCalendarBridge.insertEvent(
                    context = appContext,
                    title = title,
                    description = description,
                    location = location,
                    startMs = startMs,
                    endMs = endMs,
                    preferredCalendarId = calendarId
                )
            }
            res.onSuccess {
                filter.value = filter.value.copy(feedback = "Event berhasil disimpan ke Google Calendar.")
                refreshCalendarEvents()
            }.onFailure { err ->
                filter.value = filter.value.copy(feedback = err.message ?: "Gagal menyimpan event.")
            }
        }
    }

    fun deleteGoogleCalendarEvent(eventId: Long) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                GoogleCalendarBridge.deleteEvent(appContext, eventId)
            }
            res.onSuccess {
                filter.value = filter.value.copy(feedback = "Event dihapus dari Google Calendar.")
                refreshCalendarEvents()
            }.onFailure { err ->
                filter.value = filter.value.copy(feedback = err.message ?: "Gagal menghapus event.")
            }
        }
    }

    fun updateGoogleCalendarEvent(
        eventId: Long,
        title: String,
        description: String,
        location: String,
        startMs: Long,
        endMs: Long
    ) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                GoogleCalendarBridge.updateEvent(appContext, eventId, title, description, location, startMs, endMs)
            }
            res.onSuccess {
                filter.value = filter.value.copy(feedback = "Jadwal Google Calendar diperbarui.")
                refreshCalendarEvents()
            }.onFailure { err ->
                filter.value = filter.value.copy(feedback = err.message ?: "Gagal mengedit event.")
            }
        }
    }

    // To-Do mutations
    fun saveTodo(
        existingId: String?,
        title: String,
        notes: String,
        project: String,
        priority: Int,
        dueDateEpochMs: Long?,
        timeBlockStartEpochMs: Long?,
        timeBlockDurationMinutes: Int,
        subtasks: List<SubtaskItem>,
        recurrence: String
    ) {
        viewModelScope.launch {
            prodRepo.saveTodo(
                existingId = existingId,
                title = title,
                notes = notes,
                project = project,
                priority = priority,
                dueDateEpochMs = dueDateEpochMs,
                timeBlockStartEpochMs = timeBlockStartEpochMs,
                timeBlockDurationMinutes = timeBlockDurationMinutes,
                subtasks = subtasks,
                recurrence = recurrence
            )
        }
    }

    fun toggleTodo(todo: TodoEntity) {
        viewModelScope.launch { prodRepo.toggleTodoCompleted(todo) }
    }

    fun toggleSubtask(todo: TodoEntity, idx: Int) {
        viewModelScope.launch { prodRepo.toggleSubtask(todo, idx) }
    }

    fun deleteTodo(id: String) {
        viewModelScope.launch { prodRepo.deleteTodo(id) }
    }

    // Reminder & Bill Radar mutations
    fun saveReminder(
        existingId: String?,
        title: String,
        notes: String,
        triggerAtEpochMs: Long,
        recurrence: String,
        isHighPriorityAlarm: Boolean,
        isBill: Boolean,
        billAmount: Long?,
        billWalletId: String?
    ) {
        viewModelScope.launch {
            prodRepo.saveReminder(
                existingId = existingId,
                title = title,
                notes = notes,
                triggerAtEpochMs = triggerAtEpochMs,
                recurrence = recurrence,
                isHighPriorityAlarm = isHighPriorityAlarm,
                isBill = isBill,
                billAmount = billAmount,
                billWalletId = billWalletId
            )
            filter.value = filter.value.copy(
                feedback = if (isHighPriorityAlarm) "Alarm penting terjadwal." else "Pengingat terjadwal."
            )
        }
    }

    fun completeReminder(id: String) {
        viewModelScope.launch { prodRepo.completeOrAdvanceReminder(id) }
    }

    fun snoozeReminder(id: String, minutes: Int) {
        viewModelScope.launch {
            prodRepo.snoozeReminder(id, minutes)
            filter.value = filter.value.copy(feedback = "Ditunda $minutes menit.")
        }
    }

    fun deleteReminder(id: String) {
        viewModelScope.launch { prodRepo.deleteReminder(id) }
    }

    /**
     * 1-Klik Bayar Tagihan dari Bill Radar: langsung mencatat pengeluaran di dompet terkait
     * sekaligus menandai selesai / memajukan jadwal tagihan ke bulan berikutnya!
     */
    fun payBillAndAdvance(reminder: ReminderEntity, fallbackWalletId: String) {
        val amount = reminder.billAmount ?: return
        val walletId = reminder.billWalletId ?: fallbackWalletId
        viewModelScope.launch {
            financeRepo.addTransaction(
                walletId = walletId,
                categoryId = "cat_bills",
                amount = amount,
                type = TxType.EXPENSE,
                merchant = reminder.title,
                note = "Dibayar dari Bill Radar",
                source = TxSource.MANUAL
            )
            prodRepo.completeOrAdvanceReminder(reminder.id)
            filter.value = filter.value.copy(
                feedback = if (reminder.recurrence != Recurrence.NONE) {
                    "Tagihan tercatat di Keuangan & jadwal bulan depan otomatis diperbarui."
                } else {
                    "Tagihan tercatat di Keuangan & ditandai selesai."
                }
            )
        }
    }

    // Quick Notes & Second Brain Actions
    fun setNoteFolderFilter(folder: String) {
        filter.value = filter.value.copy(noteFolder = folder)
    }

    fun setNoteSearchQuery(q: String) {
        filter.value = filter.value.copy(noteQuery = q)
    }

    fun saveNote(
        existingId: String?,
        title: String,
        content: String,
        folder: String,
        isPinned: Boolean
    ) {
        viewModelScope.launch {
            prodRepo.saveNote(existingId, title, content, folder, isPinned)
            filter.value = filter.value.copy(feedback = "Catatan tersimpan.")
        }
    }

    fun toggleNotePin(note: NoteEntity) {
        viewModelScope.launch {
            prodRepo.toggleNotePin(note)
        }
    }

    fun deleteNote(id: String) {
        viewModelScope.launch {
            prodRepo.deleteNote(id)
            filter.value = filter.value.copy(feedback = "Catatan dihapus.")
        }
    }

    fun convertNoteToTodo(note: NoteEntity) {
        viewModelScope.launch {
            val todayMs = LocalDate.now(ZoneId.systemDefault())
                .atStartOfDay(ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli()
            prodRepo.saveTodo(
                title = note.title,
                notes = note.content.take(300),
                project = if (note.folder == "Kerjaan" || note.folder == "Rapat") "Kerja" else "Pribadi",
                dueDateEpochMs = todayMs
            )
            filter.value = filter.value.copy(feedback = "Catatan '${note.title}' dijadikan To-Do Hari Ini.")
        }
    }

    fun toggleNoteChecklistLine(note: NoteEntity, lineIndex: Int) {
        viewModelScope.launch {
            prodRepo.toggleNoteChecklistLine(note, lineIndex)
        }
    }

    // Habit Tracker & Focus Pomodoro Timer
    fun toggleHabitToday(habitId: String) {
        viewModelScope.launch {
            val todayIso = LocalDate.now(ZoneId.systemDefault()).toString()
            prodRepo.toggleHabitToday(habitId, todayIso)
        }
    }

    fun addHabit(title: String) {
        viewModelScope.launch {
            prodRepo.addHabit(title)
        }
    }

    fun deleteHabit(habitId: String) {
        viewModelScope.launch {
            prodRepo.deleteHabit(habitId)
        }
    }

    fun startFocusTimer(taskTitle: String, minutes: Int = 25) {
        focusJob?.cancel()
        filter.value = filter.value.copy(
            focusTitle = taskTitle,
            focusSeconds = minutes * 60
        )
        focusJob = viewModelScope.launch {
            while (true) {
                delay(1_000L)
                val rem = filter.value.focusSeconds - 1
                if (rem <= 0) {
                    filter.value = filter.value.copy(
                        focusTitle = null,
                        focusSeconds = 0,
                        feedback = "Sesi Fokus selesai untuk: $taskTitle"
                    )
                    break
                } else {
                    filter.value = filter.value.copy(focusSeconds = rem)
                }
            }
        }
    }

    fun stopFocusTimer() {
        focusJob?.cancel()
        filter.value = filter.value.copy(focusTitle = null, focusSeconds = 0)
    }

    class Factory(private val app: LifeOsApp) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ProductivityViewModel(
                app.productivityRepository,
                app.repository,
                app.applicationContext
            ) as T
        }
    }
}
