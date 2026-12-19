package com.personal.lifeos.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.DeleteOutline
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.personal.lifeos.calendar.DeviceCalendarEvent
import com.personal.lifeos.calendar.WritableCalendarAccount
import com.personal.lifeos.data.local.ReminderEntity
import com.personal.lifeos.data.local.TemplateExerciseCodec
import com.personal.lifeos.data.local.TodoEntity
import com.personal.lifeos.data.local.WearableActivityEntity
import com.personal.lifeos.data.local.WorkoutSessionEntity
import com.personal.lifeos.data.local.WorkoutTemplateEntity
import com.personal.lifeos.ui.ProductivityUiState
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
fun CalendarScreen(
    state: ProductivityUiState,
    workoutTemplates: List<WorkoutTemplateEntity>,
    workoutSessions: List<WorkoutSessionEntity>,
    wearableActivities: List<WearableActivityEntity>,
    hideBalances: Boolean,
    onRequestCalendarPermissions: () -> Unit,
    onPrevMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onSelectDate: (LocalDate) -> Unit,
    onToggleTodo: (TodoEntity) -> Unit,
    onCompleteReminder: (ReminderEntity) -> Unit,
    onOpenGymTab: () -> Unit,
    onDeleteCalendarEvent: (Long) -> Unit,
    onUpdateCalendarEvent: (eventId: Long, title: String, description: String, location: String, startMs: Long, endMs: Long) -> Unit = { _, _, _, _, _, _ -> }
) {
    val zone = ZoneId.systemDefault()
    var showHourlyTimeline by remember { mutableStateOf(false) }
    var editingCalEvent by remember { mutableStateOf<DeviceCalendarEvent?>(null) }
    val monthFormatter = remember { DateTimeFormatter.ofPattern("MMMM yyyy", Locale("id", "ID")) }
    val selectedDayFormatter = remember { DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", Locale("id", "ID")) }

    val daysWithItems = remember(state.monthCalendarEvents, state.allTodos, state.activeReminders, workoutSessions, wearableActivities) {
        buildSet {
            state.monthCalendarEvents.forEach { ev ->
                add(Instant.ofEpochMilli(ev.startMs).atZone(zone).toLocalDate())
            }
            state.allTodos.filter { !it.isCompleted }.forEach { t ->
                val ms = t.timeBlockStartEpochMs ?: t.dueDateEpochMs
                if (ms != null) add(Instant.ofEpochMilli(ms).atZone(zone).toLocalDate())
            }
            state.activeReminders.forEach { r ->
                add(Instant.ofEpochMilli(r.triggerAtEpochMs).atZone(zone).toLocalDate())
            }
            workoutSessions.forEach { ws ->
                add(Instant.ofEpochMilli(ws.performedAtEpochMs).atZone(zone).toLocalDate())
            }
            wearableActivities.forEach { wa ->
                add(Instant.ofEpochMilli(wa.startedAtEpochMs).atZone(zone).toLocalDate())
            }
        }
    }

    val dayEvents = remember(state.monthCalendarEvents, state.selectedDate) {
        val dayStart = state.selectedDate.atStartOfDay(zone).toInstant().toEpochMilli()
        val dayEnd = state.selectedDate.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        state.monthCalendarEvents.filter { ev ->
            ev.startMs < dayEnd && ev.endMs > dayStart
        }
    }

    val dayTodos = remember(state.allTodos, state.selectedDate) {
        state.allTodos.filter { t ->
            val ms = t.timeBlockStartEpochMs ?: t.dueDateEpochMs ?: return@filter false
            Instant.ofEpochMilli(ms).atZone(zone).toLocalDate() == state.selectedDate
        }
    }

    val dayReminders = remember(state.activeReminders, state.selectedDate) {
        state.activeReminders.filter { r ->
            Instant.ofEpochMilli(r.triggerAtEpochMs).atZone(zone).toLocalDate() == state.selectedDate
        }
    }

    val dayScheduledWorkouts = remember(workoutTemplates, state.selectedDate) {
        val dow = state.selectedDate.dayOfWeek.value
        workoutTemplates.filter { TemplateExerciseCodec.parseScheduledDays(it.scheduledDaysCsv).contains(dow) }
    }

    val dayCompletedWorkouts = remember(workoutSessions, state.selectedDate) {
        workoutSessions.filter { s ->
            Instant.ofEpochMilli(s.performedAtEpochMs).atZone(zone).toLocalDate() == state.selectedDate
        }
    }

    val dayWatchWorkouts = remember(wearableActivities, state.selectedDate) {
        wearableActivities.filter { w ->
            Instant.ofEpochMilli(w.startedAtEpochMs).atZone(zone).toLocalDate() == state.selectedDate
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (!state.hasCalendarPermission) {
            item {
                CleanCard(modifier = Modifier.fillMaxWidth()) {
                    Text("Sinkronisasi 2-Arah Google Calendar", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Berikan izin Kalender agar Life OS menampilkan agenda Google Calendar di HP Anda dan bisa menambahkan jadwal langsung ke Google Calendar.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(onClick = onRequestCalendarPermissions) {
                        Text("Hubungkan Google Calendar")
                    }
                }
            }
        }

        // Month Grid Card
        item {
            CleanCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onPrevMonth) {
                        Icon(Icons.Outlined.ChevronLeft, contentDescription = "Bulan Sebelumnya")
                    }
                    Text(
                        text = state.selectedMonth.atDay(1).format(monthFormatter)
                            .replaceFirstChar { it.titlecase(Locale("id", "ID")) },
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { onSelectDate(LocalDate.now(zone)) }) {
                            Text("Hari Ini")
                        }
                        IconButton(onClick = onNextMonth) {
                            Icon(Icons.Outlined.ChevronRight, contentDescription = "Bulan Berikutnya")
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))

                val weekDays = listOf("Sen", "Sel", "Rab", "Kam", "Jum", "Sab", "Min")
                Row(modifier = Modifier.fillMaxWidth()) {
                    weekDays.forEach { d ->
                        Text(
                            text = d,
                            modifier = Modifier.weight(1f),
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(Modifier.height(6.dp))

                val firstDay = state.selectedMonth.atDay(1)
                // Monday = 1 -> offset 0 .. Sunday = 7 -> offset 6
                val leadingEmpty = firstDay.dayOfWeek.value - 1
                val totalDays = state.selectedMonth.lengthOfMonth()
                val totalCells = ((leadingEmpty + totalDays + 6) / 7) * 7
                val today = LocalDate.now(zone)

                for (week in 0 until (totalCells / 7)) {
                    Row(modifier = Modifier.fillMaxWidth()) {
                        for (dow in 0 until 7) {
                            val cellIdx = week * 7 + dow
                            val dayNum = cellIdx - leadingEmpty + 1
                            if (dayNum !in 1..totalDays) {
                                Spacer(modifier = Modifier.weight(1f).aspectRatio(1f))
                            } else {
                                val cellDate = state.selectedMonth.atDay(dayNum)
                                val isSelected = cellDate == state.selectedDate
                                val isToday = cellDate == today
                                val hasDot = daysWithItems.contains(cellDate)

                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .aspectRatio(1f)
                                        .padding(2.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(
                                            if (isSelected) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.surface
                                        )
                                        .then(
                                            if (isToday && !isSelected) {
                                                Modifier.border(
                                                    1.dp,
                                                    MaterialTheme.colorScheme.outline,
                                                    RoundedCornerShape(10.dp)
                                                )
                                            } else Modifier
                                        )
                                        .clickable { onSelectDate(cellDate) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(
                                            text = dayNum.toString(),
                                            style = MaterialTheme.typography.bodyMedium.copy(
                                                fontWeight = if (isSelected || isToday) FontWeight.SemiBold else FontWeight.Normal
                                            ),
                                            color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                        )
                                        if (hasDot) {
                                            Spacer(Modifier.height(2.dp))
                                            Box(
                                                modifier = Modifier
                                                    .size(4.dp)
                                                    .clip(CircleShape)
                                                    .background(
                                                        if (isSelected) MaterialTheme.colorScheme.onPrimary
                                                        else MaterialTheme.colorScheme.primary
                                                    )
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Unified Daily Timeline
        item {
            CleanCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = state.selectedDate.format(selectedDayFormatter)
                            .replaceFirstChar { it.titlecase(Locale("id", "ID")) },
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f)
                    )
                    SingleChoiceSegmentedButtonRow {
                        SegmentedButton(
                            selected = !showHourlyTimeline,
                            onClick = { showHourlyTimeline = false },
                            shape = SegmentedButtonDefaults.itemShape(0, 2)
                        ) { Text("Daftar", style = MaterialTheme.typography.labelSmall) }
                        SegmentedButton(
                            selected = showHourlyTimeline,
                            onClick = { showHourlyTimeline = true },
                            shape = SegmentedButtonDefaults.itemShape(1, 2)
                        ) { Text("Timeline Jam", style = MaterialTheme.typography.labelSmall) }
                    }
                }
                Spacer(Modifier.height(8.dp))

                if (showHourlyTimeline) {
                    val allDayEvents = dayEvents.filter { it.allDay }
                    allDayEvents.forEach { ev ->
                        Text(
                            text = "[Seharian] ${ev.title}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { editingCalEvent = ev }
                                .padding(vertical = 4.dp)
                        )
                    }
                    (6..22).forEach { hr ->
                        val slotEvents = dayEvents.filter { !it.allDay && Instant.ofEpochMilli(it.startMs).atZone(zone).hour == hr }
                        val slotTodos = dayTodos.filter { t ->
                            t.timeBlockStartEpochMs != null && Instant.ofEpochMilli(t.timeBlockStartEpochMs).atZone(zone).hour == hr
                        }
                        val slotRems = dayReminders.filter { r ->
                            Instant.ofEpochMilli(r.triggerAtEpochMs).atZone(zone).hour == hr
                        }
                        val hasItems = slotEvents.isNotEmpty() || slotTodos.isNotEmpty() || slotRems.isNotEmpty()
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Text(
                                text = "%02d:00".format(hr),
                                style = MaterialTheme.typography.labelMedium,
                                color = if (hasItems) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(end = 10.dp, top = 2.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                if (!hasItems) {
                                    HorizontalDivider(
                                        modifier = Modifier.padding(top = 8.dp),
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                    )
                                } else {
                                    slotEvents.forEach { ev ->
                                        Text(
                                            text = "${Formatters.timeOnly(ev.startMs)}–${Formatters.timeOnly(ev.endMs)} · ${ev.title} (Kalender)",
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                            modifier = Modifier.clickable { editingCalEvent = ev }.padding(vertical = 2.dp)
                                        )
                                    }
                                    slotTodos.forEach { td ->
                                        Text(
                                            text = "${Formatters.timeOnly(td.timeBlockStartEpochMs!!)} (${td.timeBlockDurationMinutes}m) · [To-Do] ${td.title}",
                                            style = MaterialTheme.typography.bodyMedium,
                                            modifier = Modifier.padding(vertical = 2.dp)
                                        )
                                    }
                                    slotRems.forEach { rm ->
                                        Text(
                                            text = "${Formatters.timeOnly(rm.triggerAtEpochMs)} · [Reminder] ${rm.title}",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else if (dayEvents.isEmpty() && dayTodos.isEmpty() && dayReminders.isEmpty() && dayScheduledWorkouts.isEmpty() && dayCompletedWorkouts.isEmpty() && dayWatchWorkouts.isEmpty()) {
                    Text(
                        text = "Tidak ada agenda, time-block To-Do, pengingat, atau jadwal Gym pada tanggal ini.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    // 0. Rekaman Watch Fit 4 & Sesi Gym
                    dayWatchWorkouts.forEach { wa ->
                        val mins = (wa.durationSeconds / 60).coerceAtLeast(1)
                        val hrText = wa.avgHeartRateBpm?.let { " · HR $it bpm" }.orEmpty()
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Watch Fit 4: ${wa.title}", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = "${mins}m · ${wa.caloriesKcal} kkal$hrText",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                    dayCompletedWorkouts.forEach { ws ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Selesai Gym: ${ws.routineName}", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = "${ws.durationMinutes}m · ${ws.totalSets} set · Vol ${ws.totalVolumeKg.toInt()} kg",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }

                    if (dayCompletedWorkouts.isEmpty()) {
                        dayScheduledWorkouts.forEach { tpl ->
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(tpl.name, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        text = "Jadwal Program Latihan",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                OutlinedButton(onClick = onOpenGymTab) {
                                    Text("Buka Gym")
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                    // 1. Google Calendar Events (Ketuk untuk Edit)
                    dayEvents.forEach { ev ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { editingCalEvent = ev }
                                .padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                val timeRange = if (ev.allDay) {
                                    "Seharian"
                                } else {
                                    "${Formatters.timeOnly(ev.startMs)} – ${Formatters.timeOnly(ev.endMs)}"
                                }
                                Text(ev.title, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = "$timeRange · ${ev.calendarName.ifBlank { "Google Calendar" }}" +
                                        if (ev.location.isNotBlank()) " · ${ev.location}" else "",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { onDeleteCalendarEvent(ev.eventId) }) {
                                Icon(
                                    Icons.Outlined.DeleteOutline,
                                    contentDescription = "Hapus Event",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }

                    // 2. Time-Blocked & Scheduled To-Dos
                    dayTodos.forEach { todo ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = todo.isCompleted,
                                onCheckedChange = { onToggleTodo(todo) }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                val blockInfo = todo.timeBlockStartEpochMs?.let { s ->
                                    "${Formatters.timeOnly(s)} – ${Formatters.timeOnly(s + todo.timeBlockDurationMinutes * 60_000L)} · "
                                } ?: ""
                                Text(todo.title, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = "${blockInfo}To-Do · ${todo.project}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }

                    // 3. Reminders & Bills
                    dayReminders.forEach { rem ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(rem.title, style = MaterialTheme.typography.titleMedium)
                                val billTag = if (rem.isBill && rem.billAmount != null) {
                                    " · Tagihan ${Formatters.rupiah(rem.billAmount, hide = hideBalances)}"
                                } else ""
                                Text(
                                    text = "${Formatters.timeOnly(rem.triggerAtEpochMs)} · Reminder$billTag",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            OutlinedButton(onClick = { onCompleteReminder(rem) }) {
                                Text("Selesai")
                            }
                        }
                    }
                }
            }
        }
    }

    editingCalEvent?.let { ev ->
        val initStart = Instant.ofEpochMilli(ev.startMs).atZone(zone)
        val initEnd = Instant.ofEpochMilli(ev.endMs).atZone(zone)
        var titleStr by remember(ev) { mutableStateOf(ev.title) }
        var locStr by remember(ev) { mutableStateOf(ev.location) }
        var descStr by remember(ev) { mutableStateOf(ev.description) }
        var evDate by remember(ev) { mutableStateOf(initStart.toLocalDate()) }
        var startTime by remember(ev) { mutableStateOf(initStart.toLocalTime()) }
        var endTime by remember(ev) { mutableStateOf(initEnd.toLocalTime()) }
        var showDateModal by remember { mutableStateOf(false) }
        var showStartModal by remember { mutableStateOf(false) }
        var showEndModal by remember { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { editingCalEvent = null },
            title = { Text("Edit Jadwal Google Calendar") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = titleStr,
                        onValueChange = { titleStr = it },
                        label = { Text("Judul Acara") },
                        singleLine = true
                    )
                    OutlinedButton(onClick = { showDateModal = true }, modifier = Modifier.fillMaxWidth()) {
                        Text("Tanggal: $evDate")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { showStartModal = true }, modifier = Modifier.weight(1f)) {
                            Text("Mulai %02d:%02d".format(startTime.hour, startTime.minute))
                        }
                        OutlinedButton(onClick = { showEndModal = true }, modifier = Modifier.weight(1f)) {
                            Text("Selesai %02d:%02d".format(endTime.hour, endTime.minute))
                        }
                    }
                    OutlinedTextField(
                        value = locStr,
                        onValueChange = { locStr = it },
                        label = { Text("Lokasi (Opsional)") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = descStr,
                        onValueChange = { descStr = it },
                        label = { Text("Catatan / Deskripsi") },
                        maxLines = 3
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (titleStr.isNotBlank()) {
                            val sMs = combineLocalDateTimeToEpochMs(evDate, startTime)
                            val eMs = combineLocalDateTimeToEpochMs(evDate, endTime).coerceAtLeast(sMs + 1_800_000L)
                            onUpdateCalendarEvent(ev.eventId, titleStr, descStr, locStr, sMs, eMs)
                            editingCalEvent = null
                        }
                    }
                ) { Text("Simpan ke Google") }
            },
            dismissButton = {
                TextButton(onClick = { editingCalEvent = null }) { Text("Batal") }
            }
        )

        if (showDateModal) {
            CleanDatePickerModal(initialDate = evDate, onDismiss = { showDateModal = false }, onDateSelected = { evDate = it })
        }
        if (showStartModal) {
            CleanTimePickerModal(initialTime = startTime, onDismiss = { showStartModal = false }, onTimeSelected = { startTime = it })
        }
        if (showEndModal) {
            CleanTimePickerModal(initialTime = endTime, onDismiss = { showEndModal = false }, onTimeSelected = { endTime = it })
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CalendarEventCreatorSheet(
    initialDate: LocalDate,
    writableCalendars: List<WritableCalendarAccount>,
    onDismiss: () -> Unit,
    onCreateEvent: (
        title: String,
        description: String,
        location: String,
        startMs: Long,
        endMs: Long,
        calendarId: Long?
    ) -> Unit
) {
    val dateFmt = remember { DateTimeFormatter.ofPattern("d MMM yyyy", Locale("id", "ID")) }

    var title by remember { mutableStateOf("") }
    var location by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var eventDate by remember(initialDate) { mutableStateOf(initialDate) }
    var startTime by remember { mutableStateOf(LocalTime.of(9, 0)) }
    var durationMin by remember { mutableIntStateOf(60) }
    var selectedCalendarId by remember(writableCalendars) {
        mutableStateOf(writableCalendars.firstOrNull()?.calendarId)
    }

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
            Text("Event Baru (Google Calendar)", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(12.dp))

            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Judul Agenda") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(10.dp))

            if (writableCalendars.isNotEmpty()) {
                Text("Kalender Tujuan", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    writableCalendars.take(4).forEach { cal ->
                        FilterChip(
                            selected = selectedCalendarId == cal.calendarId,
                            onClick = { selectedCalendarId = cal.calendarId },
                            label = { Text(cal.displayName) }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = { showDatePicker = true }, modifier = Modifier.weight(1f)) {
                    Text(eventDate.format(dateFmt))
                }
                OutlinedButton(onClick = { showTimePicker = true }, modifier = Modifier.weight(1f)) {
                    Text("%02d:%02d WIB".format(startTime.hour, startTime.minute))
                }
            }

            Spacer(Modifier.height(8.dp))

            Text("Durasi", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(30 to "30m", 60 to "1 Jam", 90 to "1.5 Jam", 120 to "2 Jam").forEach { (m, lab) ->
                    FilterChip(
                        selected = durationMin == m,
                        onClick = { durationMin = m },
                        label = { Text(lab) }
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            OutlinedTextField(
                value = location,
                onValueChange = { location = it },
                label = { Text("Lokasi (Opsional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(10.dp))

            OutlinedTextField(
                value = description,
                onValueChange = { description = it },
                label = { Text("Catatan Agenda (Opsional)") },
                maxLines = 3,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(18.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                TextButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                    Text("Batal")
                }
                Button(
                    enabled = title.isNotBlank(),
                    onClick = {
                        val startMs = combineLocalDateTimeToEpochMs(eventDate, startTime)
                        val endMs = startMs + durationMin * 60_000L
                        onCreateEvent(title, description, location, startMs, endMs, selectedCalendarId)
                        onDismiss()
                    },
                    modifier = Modifier.weight(1.4f)
                ) {
                    Text("Simpan ke Kalender")
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }

    if (showDatePicker) {
        CleanDatePickerModal(
            initialDate = eventDate,
            onDismiss = { showDatePicker = false },
            onDateSelected = { eventDate = it }
        )
    }

    if (showTimePicker) {
        CleanTimePickerModal(
            initialTime = startTime,
            onDismiss = { showTimePicker = false },
            onTimeSelected = { startTime = it }
        )
    }
}
