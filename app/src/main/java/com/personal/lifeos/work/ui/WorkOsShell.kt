package com.personal.lifeos.work.ui

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Gavel
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.WorkOutline
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.personal.lifeos.LifeOsApp
import com.personal.lifeos.data.local.NoteEntity
import com.personal.lifeos.data.local.ReminderEntity
import com.personal.lifeos.data.local.TodoEntity
import com.personal.lifeos.data.local.WalletEntity
import com.personal.lifeos.data.local.WearableActivityEntity
import com.personal.lifeos.data.local.WorkoutSessionEntity
import com.personal.lifeos.data.local.WorkoutTemplateEntity
import com.personal.lifeos.ui.ProductivityUiState
import com.personal.lifeos.ui.ProductivityViewModel
import com.personal.lifeos.ui.screens.CalendarScreen
import com.personal.lifeos.ui.screens.NotesScreen
import com.personal.lifeos.ui.screens.ReminderScreen
import com.personal.lifeos.ui.screens.TodoScreen
import com.personal.lifeos.ui.util.Formatters
import com.personal.lifeos.work.WorkOsUiState
import com.personal.lifeos.work.WorkOsViewModel

/**
 * WORK OS — Aplikasi Khusus Kerja di Dalam Life OS (App-in-App).
 * Menyembunyikan seluruh tab pribadi (Keuangan, Gym, dll.) dan menampilkan 5 modul kerja fokus:
 * 1. Agenda (Google Calendar & Reminder Kerja)
 * 2. Tugas & Note (To-Do List & Note Taker terintegrasi Notion 2-Arah)
 * 3. JDIH (Pustaka Hukum, Regulasi, SOP & Pencarian Pasal)
 * 4. Pegawai (Direktori Data Pegawai 8 Kolom + Impor CSV/Excel)
 * 5. Work AI (Bot AI Agent yang menguasai JDIH, Pegawai, Notion & Google Calendar)
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun WorkOsShell(
    workState: WorkOsUiState,
    workViewModel: WorkOsViewModel,
    prodState: ProductivityUiState,
    productivityViewModel: ProductivityViewModel,
    wallets: List<WalletEntity>,
    hideBalances: Boolean,
    workoutTemplates: List<WorkoutTemplateEntity>,
    workoutSessions: List<WorkoutSessionEntity>,
    wearableActivities: List<WearableActivityEntity>,
    canScheduleExactAlarms: Boolean,
    onOpenExactAlarmSettings: () -> Unit,
    onRequestCalendarPermissions: () -> Unit,
    onOpenAddCalendarEvent: () -> Unit,
    onOpenAddReminder: () -> Unit,
    onEditReminder: (ReminderEntity) -> Unit,
    onOpenAddTodo: () -> Unit,
    onEditTodo: (TodoEntity) -> Unit,
    onOpenAddNote: () -> Unit,
    onEditNote: (NoteEntity) -> Unit,
    onExitWorkOs: () -> Unit
) {
    val context = LocalContext.current
    val app = context.applicationContext as? LifeOsApp

    var workTab by rememberSaveable { mutableIntStateOf(0) } // 0=Agenda, 1=Tugas&Note, 2=JDIH, 3=Pegawai, 4=Work AI
    var agendaSubTab by rememberSaveable { mutableIntStateOf(0) } // 0=Google Calendar, 1=Reminder
    var taskSubTab by rememberSaveable { mutableIntStateOf(0) } // 0=To-Do, 1=Note Taker
    var showNotionSettings by remember { mutableStateOf(false) }
    var showWorkInfoDialog by remember { mutableStateOf(false) }
    var showWorkIntro by remember { mutableStateOf(true) }

    BackHandler {
        if (workTab != 0) {
            workTab = 0
        } else {
            onExitWorkOs()
        }
    }

    LaunchedEffect(workState.statusBanner) {
        val msg = workState.statusBanner ?: return@LaunchedEffect
        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
        workViewModel.dismissBanner()
    }

    // Intro Transisi App-in-App Saat Masuk ke Tab Kerja (Work OS)
    if (showWorkIntro) {
        var entered by remember { mutableStateOf(false) }
        val scale by animateFloatAsState(
            targetValue = if (entered) 1f else 0.9f,
            animationSpec = tween(durationMillis = 420),
            label = "workIntroScale"
        )
        val alpha by animateFloatAsState(
            targetValue = if (entered) 1f else 0f,
            animationSpec = tween(durationMillis = 420),
            label = "workIntroAlpha"
        )
        LaunchedEffect(Unit) {
            entered = true
            delay(950L)
            showWorkIntro = false
        }
        Surface(
            color = MaterialTheme.colorScheme.background,
            modifier = Modifier
                .fillMaxSize()
                .clickable { showWorkIntro = false }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp)
                    .scale(scale)
                    .alpha(alpha),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.primary,
                    shadowElevation = 6.dp,
                    modifier = Modifier.size(72.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Outlined.WorkOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(34.dp)
                        )
                    }
                }
                Spacer(Modifier.height(18.dp))
                Text(
                    text = "Work OS",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Jadwal · Tugas · JDIH · Pegawai · AI Kerja",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        return
    }

    if (showWorkInfoDialog) {
        AlertDialog(
            onDismissRequest = { showWorkInfoDialog = false },
            title = { Text("Tentang Work OS") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "• Ruang kerja khusus (aplikasi dalam aplikasi) yang fokus ke pekerjaan Anda dan terpisah dari tab pribadi.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        text = "• AI Kerja menguasai seluruh dokumen JDIH, peraturan kepegawaian, ${workState.employees.size} data pegawai, jadwal kalender, tugas, catatan rapat, serta integrasi Notion.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showWorkInfoDialog = false }) { Text("Mengerti") }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    TextButton(
                        onClick = onExitWorkOs,
                        modifier = Modifier.padding(start = 4.dp)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Kembali ke Life OS",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("Life OS", fontWeight = FontWeight.SemiBold)
                    }
                },
                title = {
                    Text(
                        text = when (workTab) {
                            0 -> "Jadwal Kerja"
                            1 -> "Tugas & Catatan"
                            2 -> "JDIH & Peraturan"
                            3 -> "Data Pegawai"
                            else -> "AI Kerja"
                        },
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                },
                actions = {
                    if (workTab == 4) {
                        IconButton(onClick = workViewModel::clearWorkAiChat) {
                            Icon(Icons.Outlined.DeleteSweep, contentDescription = "Bersihkan Chat")
                        }
                    }
                    IconButton(onClick = { showWorkInfoDialog = true }) {
                        Icon(
                            Icons.Outlined.Info,
                            contentDescription = "Info Work OS",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        enabled = !workState.isBusy,
                        onClick = {
                            if (workState.notionConfigured) {
                                workViewModel.syncNotionNow()
                            } else {
                                showNotionSettings = true
                            }
                        }
                    ) {
                        Icon(
                            Icons.Outlined.Sync,
                            contentDescription = "Sinkronisasi Notion",
                            tint = if (workState.notionConfigured) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = { showNotionSettings = true }) {
                        Icon(Icons.Outlined.Tune, contentDescription = "Pengaturan Work OS")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        floatingActionButton = {
            if (workTab == 0 || workTab == 1) {
                FloatingActionButton(
                    onClick = {
                        if (workTab == 0) {
                            if (agendaSubTab == 0) onOpenAddCalendarEvent() else onOpenAddReminder()
                        } else {
                            if (taskSubTab == 0) onOpenAddTodo() else onOpenAddNote()
                        }
                    },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = "Tambah Item Kerja")
                }
            }
        },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                NavigationBarItem(
                    selected = workTab == 0,
                    onClick = { workTab = 0 },
                    icon = { Icon(Icons.Outlined.CalendarMonth, contentDescription = null) },
                    label = { Text("Agenda") }
                )
                NavigationBarItem(
                    selected = workTab == 1,
                    onClick = { workTab = 1 },
                    icon = { Icon(Icons.Outlined.CheckBox, contentDescription = null) },
                    label = { Text("Tugas") }
                )
                NavigationBarItem(
                    selected = workTab == 2,
                    onClick = { workTab = 2 },
                    icon = { Icon(Icons.Outlined.Gavel, contentDescription = null) },
                    label = { Text("JDIH") }
                )
                NavigationBarItem(
                    selected = workTab == 3,
                    onClick = { workTab = 3 },
                    icon = { Icon(Icons.Outlined.Badge, contentDescription = null) },
                    label = { Text("Pegawai") }
                )
                NavigationBarItem(
                    selected = workTab == 4,
                    onClick = { workTab = 4 },
                    icon = { Icon(Icons.Rounded.AutoAwesome, contentDescription = null) },
                    label = { Text("Work AI") }
                )
            }
        }
    ) { innerPadding ->
        Box(modifier = Modifier.padding(innerPadding).fillMaxSize()) {
            when (workTab) {
                // 1. AGENDA & GOOGLE CALENDAR KERJA + REMINDER
                0 -> Column(modifier = Modifier.fillMaxSize()) {
                    // Ringkasan Cepat Work OS di atas Kalender
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { workTab = 4 },
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val activeTodosCount = prodState.allTodos.count { !it.isCompleted }
                            Text(
                                text = "$activeTodosCount Tugas · ${workState.jdihDocuments.size} JDIH · ${workState.employees.size} Pegawai",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Tanya AI Kerja →",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    SingleChoiceSegmentedButtonRow(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                    ) {
                        SegmentedButton(
                            selected = agendaSubTab == 0,
                            onClick = { agendaSubTab = 0 },
                            shape = SegmentedButtonDefaults.itemShape(0, 2)
                        ) { Text("Google Calendar") }
                        SegmentedButton(
                            selected = agendaSubTab == 1,
                            onClick = { agendaSubTab = 1 },
                            shape = SegmentedButtonDefaults.itemShape(1, 2)
                        ) { Text("Reminder Kerja") }
                    }

                    if (agendaSubTab == 0) {
                        CalendarScreen(
                            state = prodState,
                            workoutTemplates = workoutTemplates,
                            workoutSessions = workoutSessions,
                            wearableActivities = wearableActivities,
                            hideBalances = hideBalances,
                            onRequestCalendarPermissions = onRequestCalendarPermissions,
                            onPrevMonth = { productivityViewModel.changeCalendarMonth(-1) },
                            onNextMonth = { productivityViewModel.changeCalendarMonth(1) },
                            onSelectDate = productivityViewModel::selectCalendarDate,
                            onToggleTodo = productivityViewModel::toggleTodo,
                            onCompleteReminder = { productivityViewModel.completeReminder(it.id) },
                            onOpenGymTab = {},
                            onDeleteCalendarEvent = productivityViewModel::deleteGoogleCalendarEvent,
                            onUpdateCalendarEvent = productivityViewModel::updateGoogleCalendarEvent
                        )
                    } else {
                        ReminderScreen(
                            state = prodState,
                            wallets = wallets,
                            hideBalances = hideBalances,
                            canScheduleExactAlarms = canScheduleExactAlarms,
                            onOpenExactAlarmSettings = onOpenExactAlarmSettings,
                            onCompleteReminder = { productivityViewModel.completeReminder(it.id) },
                            onSnooze30m = { productivityViewModel.snoozeReminder(it.id, 30) },
                            onPayBill = { rem ->
                                val fallback = wallets.firstOrNull()?.id ?: "brimo"
                                productivityViewModel.payBillAndAdvance(rem, fallback)
                            },
                            onEditReminder = onEditReminder
                        )
                    }
                }

                // 2. TO-DO LIST & NOTE TAKER (TERINTEGRASI NOTION 2-ARAH)
                1 -> Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (workState.notionConfigured) workState.lastNotionStatus else "Notion belum dihubungkan",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            enabled = !workState.isBusy,
                            onClick = {
                                if (workState.notionConfigured) workViewModel.syncNotionNow()
                                else showNotionSettings = true
                            }
                        ) {
                            Text(if (workState.notionConfigured) "Sinkron Notion" else "Hubungkan Notion")
                        }
                    }

                    SingleChoiceSegmentedButtonRow(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp)
                    ) {
                        SegmentedButton(
                            selected = taskSubTab == 0,
                            onClick = { taskSubTab = 0 },
                            shape = SegmentedButtonDefaults.itemShape(0, 2)
                        ) { Text("To-Do List") }
                        SegmentedButton(
                            selected = taskSubTab == 1,
                            onClick = { taskSubTab = 1 },
                            shape = SegmentedButtonDefaults.itemShape(1, 2)
                        ) { Text("Note Taker") }
                    }

                    if (taskSubTab == 0) {
                        TodoScreen(
                            state = prodState,
                            onSelectSection = productivityViewModel::setTodoSection,
                            onSelectProject = productivityViewModel::setSelectedProject,
                            onToggleTodo = productivityViewModel::toggleTodo,
                            onToggleSubtask = productivityViewModel::toggleSubtask,
                            onEditTodo = onEditTodo,
                            onToggleHabit = productivityViewModel::toggleHabitToday,
                            onAddHabit = productivityViewModel::addHabit,
                            onStartFocus = { title -> productivityViewModel.startFocusTimer(title) },
                            onStopFocus = productivityViewModel::stopFocusTimer
                        )
                    } else {
                        NotesScreen(
                            state = prodState,
                            onSearchChange = productivityViewModel::setNoteSearchQuery,
                            onSelectFolder = productivityViewModel::setNoteFolderFilter,
                            onEditNote = onEditNote,
                            onTogglePin = productivityViewModel::toggleNotePin,
                            onConvertToTodo = productivityViewModel::convertNoteToTodo,
                            onToggleChecklistLine = productivityViewModel::toggleNoteChecklistLine
                        )
                    }
                }

                // 3. PUSTAKA JDIH MANDIRI
                2 -> WorkJdihScreen(
                    state = workState,
                    onExtractFile = { uri -> workViewModel.extractJdihFile(context, uri) },
                    onSearchChunks = workViewModel::searchJdihChunks,
                    onSaveDocument = workViewModel::saveJdihDocument,
                    onDeleteDocument = workViewModel::deleteJdihDocument
                )

                // 4. DIREKTORI DATA PEGAWAI (8 KOLOM)
                3 -> WorkEmployeesScreen(
                    state = workState,
                    onSaveEmployee = workViewModel::saveEmployee,
                    onDeleteEmployee = workViewModel::deleteEmployee,
                    onClearAllEmployees = workViewModel::clearAllEmployees,
                    onImportCsvUri = { uri, replace -> workViewModel.importEmployeesFromUri(context, uri, replace) },
                    onImportRawText = workViewModel::importEmployeesFromText
                )

                // 5. WORK AI AGENT (PENGETAHUAN PENUH JDIH + PEGAWAI + NOTION + GOOGLE CALENDAR)
                else -> WorkAiAgentScreen(
                    state = workState,
                    onSendPrompt = workViewModel::sendWorkAiPrompt
                )
            }
        }
    }

    // Dialog Pengaturan Integrasi Notion & Kalender Kerja
    if (showNotionSettings) {
        var tokenStr by remember { mutableStateOf(app?.preferences?.getNotionToken().orEmpty()) }
        var tasksDbStr by remember { mutableStateOf(app?.preferences?.getNotionTasksDbId().orEmpty()) }
        var notesDbStr by remember { mutableStateOf(app?.preferences?.getNotionNotesDbId().orEmpty()) }
        var calFilterStr by remember { mutableStateOf(workState.workCalendarFilter) }

        AlertDialog(
            onDismissRequest = { showNotionSettings = false },
            title = { Text("Pengaturan Work OS & Notion") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "1. Buka notion.so/profile/integrations -> buat Internal Integration -> salin Secret (ntn_...).\n2. Di halaman Database Tugas & Catatan Notion Anda, klik menu '...' -> Connections -> tambahkan integrasi Anda.\n3. Tempel URL atau ID Database Notion di bawah ini.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = tokenStr,
                        onValueChange = { tokenStr = it },
                        label = { Text("Notion Integration Token (ntn_...)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = tasksDbStr,
                        onValueChange = { tasksDbStr = it },
                        label = { Text("ID / URL Database Tugas & Reminder") },
                        placeholder = { Text("Tempel link database Notion...") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = notesDbStr,
                        onValueChange = { notesDbStr = it },
                        label = { Text("ID / URL Database Note Taker") },
                        placeholder = { Text("Tempel link database Notion...") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = calFilterStr,
                        onValueChange = { calFilterStr = it },
                        label = { Text("Filter Akun Google Calendar Kerja (opsional)") },
                        placeholder = { Text("Kosongkan untuk semua kalender") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        app?.preferences?.saveNotionConfig(tokenStr, tasksDbStr, notesDbStr)
                        app?.preferences?.setWorkCalendarFilter(calFilterStr)
                        showNotionSettings = false
                        if (tokenStr.isNotBlank() && (tasksDbStr.isNotBlank() || notesDbStr.isNotBlank())) {
                            workViewModel.syncNotionNow()
                        }
                    }
                ) { Text("Simpan & Sinkronkan") }
            },
            dismissButton = {
                Row {
                    if (workState.notionConfigured) {
                        TextButton(
                            onClick = {
                                app?.preferences?.clearNotionConfig()
                                showNotionSettings = false
                            }
                        ) { Text("Putuskan", color = MaterialTheme.colorScheme.error) }
                    }
                    TextButton(onClick = { showNotionSettings = false }) { Text("Batal") }
                }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WorkAiAgentScreen(
    state: WorkOsUiState,
    onSendPrompt: (String) -> Unit
) {
    val context = LocalContext.current
    var draft by remember { mutableStateOf("") }

    val speechLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val spoken = res.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
            if (!spoken.isNullOrBlank()) {
                onSendPrompt(spoken)
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
    ) {
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (state.aiMessages.isEmpty()) {
                item(key = "work_ai_welcome") {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "Work OS AI Agent",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Saya menguasai seluruh isi Tab Kerja Anda (${state.jdihDocuments.size} dokumen JDIH, ${state.employees.size} data pegawai, Google Calendar, To-Do, Note Taker, Reminder, & Notion) secara terisolasi dari keuangan pribadi.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                val starters = listOf(
                                    "Briefing agenda & tugas kerja hari ini",
                                    "Rekap jumlah pegawai per Kel Uker & Kategori",
                                    "Daftar dokumen JDIH yang berlaku",
                                    "Sinkronkan Notion sekarang"
                                )
                                starters.forEach { cmd ->
                                    SuggestionChip(
                                        onClick = { onSendPrompt(cmd) },
                                        label = { Text(cmd, style = MaterialTheme.typography.labelMedium) }
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                items(state.aiMessages, key = { it.id }) { msg ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (msg.isUser) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.surface
                        },
                        border = if (msg.isUser) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(
                                start = if (msg.isUser) 36.dp else 0.dp,
                                end = if (msg.isUser) 0.dp else 18.dp
                            )
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (msg.actionSummary.isNotBlank()) {
                                Text(
                                    text = "Aksi Agent: ${msg.actionSummary}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            if (msg.citationsSummary.isNotBlank()) {
                                Text(
                                    text = "Sumber JDIH: ${msg.citationsSummary}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.tertiary,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            if (msg.isUser) {
                                Text(
                                    text = msg.content,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            } else {
                                com.personal.lifeos.ui.components.RichMarkdownText(
                                    markdown = msg.content,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Text(
                                text = Formatters.timeOnly(msg.createdAtMs),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (msg.isUser) {
                                    MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.7f)
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    }
                }
            }

            if (state.isBusy) {
                item(key = "work_ai_busy") {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Text(state.busyLabel, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }

        // Input Bar Minimalis Pill
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 1.dp
        ) {
            Surface(
                shape = RoundedCornerShape(26.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "id-ID")
                                putExtra(RecognizerIntent.EXTRA_PROMPT, "Tanya JDIH, pegawai, atau jadwal kerja...")
                            }
                            runCatching { speechLauncher.launch(intent) }.onFailure {
                                Toast.makeText(context, "Input suara tidak tersedia.", Toast.LENGTH_SHORT).show()
                            }
                        }
                    ) {
                        Icon(Icons.Rounded.Mic, contentDescription = "Input Suara")
                    }
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        placeholder = { Text("Tanya aturan JDIH, pegawai, atau jadwal...") },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color.Transparent,
                            unfocusedBorderColor = Color.Transparent,
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent
                        ),
                        maxLines = 4,
                        modifier = Modifier.weight(1f)
                    )
                    Surface(
                        shape = CircleShape,
                        color = if (draft.isNotBlank() && !state.isBusy) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.size(38.dp)
                    ) {
                        IconButton(
                            enabled = draft.isNotBlank() && !state.isBusy,
                            onClick = {
                                val q = draft.trim()
                                draft = ""
                                onSendPrompt(q)
                            }
                        ) {
                            Icon(
                                Icons.AutoMirrored.Rounded.Send,
                                contentDescription = "Kirim",
                                tint = if (draft.isNotBlank() && !state.isBusy) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
