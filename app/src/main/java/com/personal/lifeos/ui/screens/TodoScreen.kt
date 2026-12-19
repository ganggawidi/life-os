package com.personal.lifeos.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.personal.lifeos.data.local.Recurrence
import com.personal.lifeos.data.local.SubtaskCodec
import com.personal.lifeos.data.local.SubtaskItem
import com.personal.lifeos.data.local.TodoEntity
import com.personal.lifeos.ui.ProductivityUiState
import com.personal.lifeos.ui.TodoSection
import com.personal.lifeos.ui.components.CleanCard
import com.personal.lifeos.ui.components.CleanDatePickerModal
import com.personal.lifeos.ui.components.CleanTimePickerModal
import com.personal.lifeos.ui.components.combineLocalDateTimeToEpochMs
import com.personal.lifeos.ui.util.Formatters
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TodoScreen(
    state: ProductivityUiState,
    onSelectSection: (TodoSection) -> Unit,
    onSelectProject: (String) -> Unit,
    onToggleTodo: (TodoEntity) -> Unit,
    onToggleSubtask: (TodoEntity, Int) -> Unit,
    onEditTodo: (TodoEntity) -> Unit,
    onToggleHabit: (String) -> Unit = {},
    onAddHabit: (String) -> Unit = {},
    onStartFocus: (String) -> Unit = {},
    onStopFocus: () -> Unit = {}
) {
    var showAddHabitDialog by remember { mutableStateOf(false) }

    if (showAddHabitDialog) {
        var habitTitle by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddHabitDialog = false },
            title = { Text("Tambah Kebiasaan Harian") },
            text = {
                OutlinedTextField(
                    value = habitTitle,
                    onValueChange = { habitTitle = it },
                    label = { Text("Nama Kebiasaan (misal: Olahraga 20m)") },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (habitTitle.isNotBlank()) {
                            onAddHabit(habitTitle)
                            showAddHabitDialog = false
                        }
                    }
                ) { Text("Simpan") }
            },
            dismissButton = {
                TextButton(onClick = { showAddHabitDialog = false }) { Text("Batal") }
            }
        )
    }
    Column(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            val sections = listOf(
                TodoSection.TODAY to "Hari Ini",
                TodoSection.UPCOMING to "Mendatang",
                TodoSection.INBOX to "Inbox",
                TodoSection.COMPLETED to "Selesai"
            )
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                sections.forEachIndexed { idx, (sec, label) ->
                    SegmentedButton(
                        selected = state.todoSection == sec,
                        onClick = { onSelectSection(sec) },
                        shape = SegmentedButtonDefaults.itemShape(idx, sections.size)
                    ) {
                        Text(label, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(
                        selected = state.selectedProject == "ALL",
                        onClick = { onSelectProject("ALL") },
                        label = { Text("Semua Area") }
                    )
                }
                items(state.availableProjects) { proj ->
                    FilterChip(
                        selected = state.selectedProject.equals(proj, ignoreCase = true),
                        onClick = { onSelectProject(proj) },
                        label = { Text(proj) }
                    )
                }
            }

            // Active Focus / Pomodoro Timer Banner
            if (state.focusTaskTitle != null && state.focusRemainingSeconds > 0) {
                Spacer(Modifier.height(6.dp))
                val mm = state.focusRemainingSeconds / 60
                val ss = state.focusRemainingSeconds % 60
                CleanCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Mode Fokus · %02d:%02d".format(mm, ss),
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                            )
                            Text(
                                text = state.focusTaskTitle,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        OutlinedButton(onClick = onStopFocus) {
                            Text("Selesai")
                        }
                    }
                }
            }

            // Habit Tracker Harian Ringkas
            if (state.habits.isNotEmpty() && state.todoSection == TodoSection.TODAY) {
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(state.habits, key = { it.id }) { hab ->
                        val streakSuffix = if (hab.streakDays > 0) " · ${hab.streakDays}h" else ""
                        FilterChip(
                            selected = hab.isDoneToday,
                            onClick = { onToggleHabit(hab.id) },
                            label = { Text("${hab.title}$streakSuffix") }
                        )
                    }
                    item {
                        FilterChip(
                            selected = false,
                            onClick = { showAddHabitDialog = true },
                            label = { Text("+ Habit") }
                        )
                    }
                }
            }
        }

        if (state.visibleTodos.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "Belum ada tugas pada tampilan ini.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(state.visibleTodos, key = { it.id }) { todo ->
                    TodoCardItem(
                        todo = todo,
                        onToggle = { onToggleTodo(todo) },
                        onToggleSubtask = { idx -> onToggleSubtask(todo, idx) },
                        onStartFocus = { onStartFocus(todo.title) },
                        onClick = { onEditTodo(todo) }
                    )
                }
            }
        }
    }
}

@Composable
private fun TodoCardItem(
    todo: TodoEntity,
    onToggle: () -> Unit,
    onToggleSubtask: (Int) -> Unit,
    onStartFocus: () -> Unit = {},
    onClick: () -> Unit
) {
    val subtasks = remember(todo.subtasksJson) { SubtaskCodec.decode(todo.subtasksJson) }
    val priorityLabel = when (todo.priority) {
        2 -> "Mendesak · "
        1 -> "Penting · "
        else -> ""
    }
    val dateStr = todo.dueDateEpochMs?.let { Formatters.dayHeader(it) } ?: "Inbox"
    val timeBlockStr = todo.timeBlockStartEpochMs?.let { start ->
        val end = start + todo.timeBlockDurationMinutes * 60_000L
        " · ${Formatters.timeOnly(start)}–${Formatters.timeOnly(end)}"
    } ?: ""

    CleanCard(modifier = Modifier.fillMaxWidth(), onClick = onClick) {
        Row(verticalAlignment = Alignment.Top) {
            Checkbox(
                checked = todo.isCompleted,
                onCheckedChange = { onToggle() },
                modifier = Modifier.padding(end = 4.dp)
            )
            Column(modifier = Modifier.weight(1f).padding(top = 8.dp)) {
                Text(
                    text = todo.title,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        textDecoration = if (todo.isCompleted) TextDecoration.LineThrough else null
                    ),
                    color = if (todo.isCompleted) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (todo.timeBlockStartEpochMs != null) {
                        Icon(
                            imageVector = Icons.Outlined.Schedule,
                            contentDescription = null,
                            modifier = Modifier.size(13.dp).padding(end = 3.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = "$priorityLabel${todo.project} · $dateStr$timeBlockStr",
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (todo.priority == 2 && !todo.isCompleted) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }

                if (todo.notes.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = todo.notes,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (subtasks.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Spacer(Modifier.height(4.dp))
                    subtasks.forEachIndexed { idx, sub ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onToggleSubtask(idx) }
                                .padding(vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = sub.isDone,
                                onCheckedChange = { onToggleSubtask(idx) },
                                modifier = Modifier.size(28.dp)
                            )
                            Text(
                                text = sub.title,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    textDecoration = if (sub.isDone) TextDecoration.LineThrough else null
                                ),
                                color = if (sub.isDone) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(start = 6.dp)
                            )
                        }
                    }
                }
            }
            if (!todo.isCompleted) {
                TextButton(onClick = onStartFocus) {
                    Text("Fokus")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TodoEditorSheet(
    existing: TodoEntity?,
    availableProjects: List<String>,
    onDismiss: () -> Unit,
    onSave: (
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
    ) -> Unit,
    onDelete: (String) -> Unit
) {
    val zone = ZoneId.systemDefault()
    val dateFmt = remember { DateTimeFormatter.ofPattern("d MMM yyyy", Locale("id", "ID")) }

    var title by remember(existing) { mutableStateOf(existing?.title ?: "") }
    var notes by remember(existing) { mutableStateOf(existing?.notes ?: "") }
    var project by remember(existing) { mutableStateOf(existing?.project ?: "Pribadi") }
    var priority by remember(existing) { mutableIntStateOf(existing?.priority ?: 0) }
    var recurrence by remember(existing) { mutableStateOf(existing?.recurrence ?: Recurrence.NONE) }

    var hasDueDate by remember(existing) { mutableStateOf(existing == null || existing.dueDateEpochMs != null) }
    var selectedDate by remember(existing) {
        val d = existing?.dueDateEpochMs?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
            ?: LocalDate.now(zone)
        mutableStateOf(d)
    }

    var enableTimeBlock by remember(existing) { mutableStateOf(existing?.timeBlockStartEpochMs != null) }
    var blockStartTime by remember(existing) {
        val t = existing?.timeBlockStartEpochMs?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalTime() }
            ?: LocalTime.of(9, 0)
        mutableStateOf(t)
    }
    var blockDurationMin by remember(existing) { mutableIntStateOf(existing?.timeBlockDurationMinutes ?: 60) }

    val subtasks = remember(existing) {
        mutableStateListOf<SubtaskItem>().apply {
            addAll(existing?.let { SubtaskCodec.decode(it.subtasksJson) } ?: emptyList())
        }
    }
    var newSubtaskTitle by remember { mutableStateOf("") }

    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .imePadding()
        ) {
            Text(
                text = if (existing == null) "Tugas Baru" else "Edit Tugas",
                style = MaterialTheme.typography.titleLarge
            )
            Spacer(Modifier.height(12.dp))

            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Judul Tugas") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(10.dp))

            OutlinedTextField(
                value = notes,
                onValueChange = { notes = it },
                label = { Text("Catatan (Opsional)") },
                maxLines = 3,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(10.dp))

            Text("Area / Proyek", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                availableProjects.forEach { p ->
                    FilterChip(
                        selected = project.equals(p, ignoreCase = true),
                        onClick = { project = p },
                        label = { Text(p) }
                    )
                }
            }
            OutlinedTextField(
                value = project,
                onValueChange = { project = it },
                label = { Text("Nama Area / Proyek") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(10.dp))

            Text("Prioritas", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            val priorities = listOf(0 to "Normal", 1 to "Penting", 2 to "Mendesak")
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                priorities.forEachIndexed { i, (pVal, pLab) ->
                    SegmentedButton(
                        selected = priority == pVal,
                        onClick = { priority = pVal },
                        shape = SegmentedButtonDefaults.itemShape(i, priorities.size)
                    ) { Text(pLab) }
                }
            }

            Spacer(Modifier.height(12.dp))

            Text("Jadwal", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = !hasDueDate,
                    onClick = {
                        hasDueDate = false
                        enableTimeBlock = false
                    },
                    label = { Text("Inbox (Tanpa Tanggal)") }
                )
                FilterChip(
                    selected = hasDueDate && selectedDate == LocalDate.now(zone),
                    onClick = {
                        hasDueDate = true
                        selectedDate = LocalDate.now(zone)
                    },
                    label = { Text("Hari Ini") }
                )
                FilterChip(
                    selected = hasDueDate && selectedDate == LocalDate.now(zone).plusDays(1),
                    onClick = {
                        hasDueDate = true
                        selectedDate = LocalDate.now(zone).plusDays(1)
                    },
                    label = { Text("Besok") }
                )
                OutlinedButton(
                    onClick = {
                        hasDueDate = true
                        showDatePicker = true
                    }
                ) {
                    Text(if (hasDueDate) selectedDate.format(dateFmt) else "Pilih Tanggal")
                }
            }

            if (hasDueDate) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Time-Blocking ke Kalender", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Tampilkan sebagai blok jadwal di layar Kalender",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = enableTimeBlock, onCheckedChange = { enableTimeBlock = it })
                }

                if (enableTimeBlock) {
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { showTimePicker = true }) {
                            Text("Mulai %02d:%02d".format(blockStartTime.hour, blockStartTime.minute))
                        }
                        listOf(30, 60, 90, 120).forEach { mins ->
                            FilterChip(
                                selected = blockDurationMin == mins,
                                onClick = { blockDurationMin = mins },
                                label = { Text("${mins}m") }
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            Text("Pengulangan", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    Recurrence.NONE to "Sekali",
                    Recurrence.DAILY to "Harian",
                    Recurrence.WEEKLY to "Mingguan",
                    Recurrence.MONTHLY to "Bulanan"
                ).forEach { (rec, label) ->
                    FilterChip(
                        selected = recurrence == rec,
                        onClick = { recurrence = rec },
                        label = { Text(label) }
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            Text("Sub-tugas (Checklist)", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            subtasks.forEachIndexed { index, item ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = item.isDone,
                        onCheckedChange = { subtasks[index] = item.copy(isDone = it) }
                    )
                    Text(item.title, modifier = Modifier.weight(1f))
                    IconButton(onClick = { subtasks.removeAt(index) }) {
                        Icon(Icons.Outlined.Close, contentDescription = "Hapus Sub-tugas")
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = newSubtaskTitle,
                    onValueChange = { newSubtaskTitle = it },
                    placeholder = { Text("Tambah sub-tugas...") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = {
                        if (newSubtaskTitle.isNotBlank()) {
                            subtasks.add(SubtaskItem(newSubtaskTitle.trim(), false))
                            newSubtaskTitle = ""
                        }
                    }
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = "Tambah")
                }
            }

            Spacer(Modifier.height(18.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                if (existing != null) {
                    OutlinedButton(
                        onClick = {
                            onDelete(existing.id)
                            onDismiss()
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Hapus", color = MaterialTheme.colorScheme.error)
                    }
                } else {
                    TextButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                        Text("Batal")
                    }
                }

                Button(
                    enabled = title.isNotBlank(),
                    onClick = {
                        val finalSubtasks = subtasks.toMutableList().apply {
                            if (newSubtaskTitle.isNotBlank()) add(SubtaskItem(newSubtaskTitle.trim(), false))
                        }
                        val dueMs = if (hasDueDate) {
                            selectedDate.atStartOfDay(zone).toInstant().toEpochMilli()
                        } else null
                        val blockMs = if (hasDueDate && enableTimeBlock) {
                            combineLocalDateTimeToEpochMs(selectedDate, blockStartTime)
                        } else null

                        onSave(
                            existing?.id,
                            title,
                            notes,
                            project,
                            priority,
                            dueMs,
                            blockMs,
                            blockDurationMin,
                            finalSubtasks,
                            recurrence
                        )
                        onDismiss()
                    },
                    modifier = Modifier.weight(1.4f)
                ) {
                    Text("Simpan Tugas")
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }

    if (showDatePicker) {
        CleanDatePickerModal(
            initialDate = selectedDate,
            onDismiss = { showDatePicker = false },
            onDateSelected = { selectedDate = it }
        )
    }

    if (showTimePicker) {
        CleanTimePickerModal(
            initialTime = blockStartTime,
            onDismiss = { showTimePicker = false },
            onTimeSelected = { blockStartTime = it }
        )
    }
}
