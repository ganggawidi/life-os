package com.personal.lifeos.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.personal.lifeos.data.local.GymCalculator
import com.personal.lifeos.data.local.TemplateExerciseCodec
import com.personal.lifeos.data.local.TemplateExerciseItem
import com.personal.lifeos.data.local.WorkoutSessionEntity
import com.personal.lifeos.data.local.WorkoutTemplateEntity
import com.personal.lifeos.health.StravaSyncManager
import com.personal.lifeos.ui.ActiveWorkoutState
import com.personal.lifeos.ui.GymUiState
import com.personal.lifeos.ui.GymViewModel
import com.personal.lifeos.ui.components.CleanCard
import com.personal.lifeos.ui.components.ExerciseGuideDialog
import com.personal.lifeos.ui.components.ExerciseIllustrationThumbnail
import com.personal.lifeos.ui.util.Formatters

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GymScreen(
    state: GymUiState,
    viewModel: GymViewModel,
    onOpenHuaweiHealthScanner: () -> Unit
) {
    var subTab by rememberSaveable { mutableIntStateOf(0) } // 0=Latihan, 1=Progres & PR, 2=Tubuh & Target
    var editingTemplate by remember { mutableStateOf<WorkoutTemplateEntity?>(null) }
    var showNewTemplateSheet by remember { mutableStateOf(false) }
    var showLogWeightDialog by remember { mutableStateOf(false) }
    var showNewGoalDialog by remember { mutableStateOf(false) }
    var showAddExerciseDialog by remember { mutableStateOf(false) }
    var showStravaConnectSheet by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        val tabs = listOf("Latihan", "Progres & PR", "Tubuh & Target")
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
        ) {
            tabs.forEachIndexed { idx, label ->
                SegmentedButton(
                    selected = subTab == idx,
                    onClick = { subTab = idx },
                    shape = SegmentedButtonDefaults.itemShape(idx, tabs.size)
                ) {
                    Text(label, style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        when (subTab) {
            0 -> WorkoutSubScreen(
                state = state,
                viewModel = viewModel,
                onNewTemplate = { showNewTemplateSheet = true },
                onEditTemplate = { editingTemplate = it },
                onAddActiveExercise = { showAddExerciseDialog = true },
                onOpenHuaweiScan = onOpenHuaweiHealthScanner
            )
            1 -> OverloadProgressSubScreen(
                state = state,
                onSelectExercise = viewModel::selectExerciseForChart
            )
            2 -> BodyAndGoalsSubScreen(
                state = state,
                onAddWeightClick = { showLogWeightDialog = true },
                onAddGoalClick = { showNewGoalDialog = true },
                onDeleteGoal = viewModel::deleteGoal,
                onDeleteMetric = viewModel::deleteBodyMetric,
                onAddNutrition = viewModel::addNutritionLog,
                onDeleteNutrition = viewModel::deleteNutritionLog
            )
        }
    }

    if (showNewTemplateSheet || editingTemplate != null) {
        TemplateEditorSheet(
            existing = editingTemplate,
            onDismiss = {
                showNewTemplateSheet = false
                editingTemplate = null
            },
            onSave = viewModel::saveTemplate,
            onDelete = viewModel::deleteTemplate
        )
    }

    if (showAddExerciseDialog) {
        var exName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddExerciseDialog = false },
            title = { Text("Tambah Gerakan") },
            text = {
                OutlinedTextField(
                    value = exName,
                    onValueChange = { exName = it },
                    label = { Text("Nama Gerakan (misal: Dumbbell Fly)") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (exName.isNotBlank()) {
                            viewModel.addExerciseToActiveWorkout(exName)
                            showAddExerciseDialog = false
                        }
                    }
                ) { Text("Tambah") }
            },
            dismissButton = {
                TextButton(onClick = { showAddExerciseDialog = false }) { Text("Batal") }
            }
        )
    }

    if (showLogWeightDialog) {
        var weightStr by remember { mutableStateOf(state.bodyMetrics.firstOrNull()?.weightKg?.let { GymViewModel.formatKg(it) } ?: "") }
        var bodyFatStr by remember { mutableStateOf("") }
        var noteStr by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showLogWeightDialog = false },
            title = { Text("Catat Berat Badan") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = weightStr,
                        onValueChange = { weightStr = it.filter { c -> c.isDigit() || c == '.' || c == ',' } },
                        label = { Text("Berat Badan (kg)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = bodyFatStr,
                        onValueChange = { bodyFatStr = it.filter { c -> c.isDigit() || c == '.' || c == ',' } },
                        label = { Text("Body Fat % (Opsional)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = noteStr,
                        onValueChange = { noteStr = it },
                        label = { Text("Catatan (Opsional)") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val w = weightStr.replace(',', '.').toDoubleOrNull()
                        if (w != null && w > 0.0) {
                            val bf = bodyFatStr.replace(',', '.').toDoubleOrNull()
                            viewModel.logBodyWeight(w, bf, noteStr)
                            showLogWeightDialog = false
                        }
                    }
                ) { Text("Simpan") }
            },
            dismissButton = {
                TextButton(onClick = { showLogWeightDialog = false }) { Text("Batal") }
            }
        )
    }

    if (showNewGoalDialog) {
        NewGymGoalDialog(
            trackedExercises = state.trackedExerciseNames,
            latestBodyWeight = state.bodyMetrics.firstOrNull()?.weightKg,
            onDismiss = { showNewGoalDialog = false },
            onSave = { title, cat, exKey, start, current, target ->
                viewModel.saveGoal(title, cat, exKey, start, current, target)
                showNewGoalDialog = false
            }
        )
    }

    if (showStravaConnectSheet) {
        StravaConnectSheet(
            initialClientId = state.savedStravaClientId,
            initialClientSecret = state.savedStravaClientSecret,
            isConnected = state.isStravaConnected,
            onDismiss = { showStravaConnectSheet = false },
            onSaveAndAuthorize = { cid, csec, rtok ->
                viewModel.saveStravaConfig(cid, csec, rtok)
                showStravaConnectSheet = false
            },
            onDisconnect = {
                viewModel.disconnectStrava()
                showStravaConnectSheet = false
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WorkoutSubScreen(
    state: GymUiState,
    viewModel: GymViewModel,
    onNewTemplate: () -> Unit,
    onEditTemplate: (WorkoutTemplateEntity) -> Unit,
    onAddActiveExercise: () -> Unit,
    onOpenHuaweiScan: () -> Unit
) {
    val active = state.activeWorkout
    if (active != null) {
        ActiveWorkoutContent(
            active = active,
            viewModel = viewModel,
            onAddExercise = onAddActiveExercise
        )
        return
    }

    var showEditHealthDialog by remember { mutableStateOf(false) }
    var selectedSessionDetail by remember { mutableStateOf<WorkoutSessionEntity?>(null) }
    var guideExercise by remember { mutableStateOf<Pair<String, String>?>(null) }
    var aiFocus by rememberSaveable { mutableStateOf("Auto (Rotasi & Recovery)") }
    var aiDuration by rememberSaveable { mutableIntStateOf(45) }
    var aiEquipment by rememberSaveable { mutableStateOf("Full Gym") }
    var aiConditionNote by rememberSaveable { mutableStateOf("") }

    if (showEditHealthDialog) {
        val h = state.todayHealth
        var stepsStr by remember { mutableStateOf(h?.steps?.takeIf { it > 0 }?.toString().orEmpty()) }
        var calStr by remember { mutableStateOf(h?.caloriesKcal?.takeIf { it > 0 }?.toString().orEmpty()) }
        var distStr by remember { mutableStateOf(h?.distanceKm?.takeIf { it > 0.0 }?.toString().orEmpty()) }
        var sleepHStr by remember { mutableStateOf(h?.sleepMinutes?.takeIf { it > 0 }?.let { (it / 60).toString() }.orEmpty()) }
        var sleepMStr by remember { mutableStateOf(h?.sleepMinutes?.takeIf { it > 0 }?.let { (it % 60).toString() }.orEmpty()) }
        var sleepScoreStr by remember { mutableStateOf(h?.sleepScore?.takeIf { it > 0 }?.toString().orEmpty()) }
        var restHrStr by remember { mutableStateOf(h?.restingHrBpm?.takeIf { it > 0 }?.toString().orEmpty()) }
        var spo2Str by remember { mutableStateOf(h?.spo2Percent?.takeIf { it > 0 }?.toString().orEmpty()) }
        var stressStr by remember { mutableStateOf(h?.stressScore?.takeIf { it > 0 }?.toString().orEmpty()) }

        AlertDialog(
            onDismissRequest = { showEditHealthDialog = false },
            title = { Text("Data Huawei Health Hari Ini") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = stepsStr,
                            onValueChange = { stepsStr = it.filter(Char::isDigit) },
                            label = { Text("Langkah") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = calStr,
                            onValueChange = { calStr = it.filter(Char::isDigit) },
                            label = { Text("Kalori (kkal)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = sleepHStr,
                            onValueChange = { sleepHStr = it.filter(Char::isDigit) },
                            label = { Text("Tidur (Jam)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = sleepMStr,
                            onValueChange = { sleepMStr = it.filter(Char::isDigit) },
                            label = { Text("Tidur (Mnt)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = sleepScoreStr,
                            onValueChange = { sleepScoreStr = it.filter(Char::isDigit) },
                            label = { Text("Skor") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(0.9f)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = restHrStr,
                            onValueChange = { restHrStr = it.filter(Char::isDigit) },
                            label = { Text("HR (bpm)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = spo2Str,
                            onValueChange = { spo2Str = it.filter(Char::isDigit) },
                            label = { Text("SpO2 (%)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = stressStr,
                            onValueChange = { stressStr = it.filter(Char::isDigit) },
                            label = { Text("Stres") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    OutlinedTextField(
                        value = distStr,
                        onValueChange = { distStr = it.filter { c -> c.isDigit() || c == '.' || c == ',' } },
                        label = { Text("Jarak (km)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val sh = sleepHStr.toIntOrNull() ?: 0
                        val sm = sleepMStr.toIntOrNull() ?: 0
                        val totalSleep = (sh * 60 + sm).takeIf { it > 0 }
                        viewModel.saveManualHuaweiMetrics(
                            steps = stepsStr.toIntOrNull(),
                            caloriesKcal = calStr.toIntOrNull(),
                            distanceKm = distStr.replace(',', '.').toDoubleOrNull(),
                            sleepMinutes = totalSleep,
                            sleepScore = sleepScoreStr.toIntOrNull(),
                            restingHrBpm = restHrStr.toIntOrNull(),
                            spo2Percent = spo2Str.toIntOrNull(),
                            stressScore = stressStr.toIntOrNull()
                        )
                        showEditHealthDialog = false
                    }
                ) { Text("Simpan") }
            },
            dismissButton = {
                TextButton(onClick = { showEditHealthDialog = false }) { Text("Batal") }
            }
        )
    }

    val dayNames = mapOf(1 to "Sen", 2 to "Sel", 3 to "Rab", 4 to "Kam", 5 to "Jum", 6 to "Sab", 7 to "Min")

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 0. Kartu Multi-Metrik Huawei Health & Watch Fit 4 (Selalu Tampilkan Semua 6 Metrik Kesehatan)
        item {
            val h = state.todayHealth
            val stepVal = h?.steps ?: 0
            val calVal = h?.caloriesKcal ?: 0
            val distVal = h?.distanceKm ?: 0.0
            val sleepMins = h?.sleepMinutes ?: 0
            val sleepScore = h?.sleepScore ?: 0
            val hrVal = when {
                (h?.restingHrBpm ?: 0) > 0 -> h!!.restingHrBpm
                (h?.avgHrBpm ?: 0) > 0 -> h!!.avgHrBpm
                else -> 0
            }
            val spo2Val = h?.spo2Percent ?: 0
            val stressVal = h?.stressScore ?: 0

            CleanCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Huawei Health & Watch Fit 4",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                        )
                        Text(
                            text = "Langkah, kalori, jarak, tidur, detak jantung, SpO2 & stres",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TextButton(onClick = { showEditHealthDialog = true }) {
                        Text("Edit")
                    }
                }

                Spacer(Modifier.height(10.dp))

                // Progress Langkah Harian
                val stepTarget = 10_000
                val stepProgress = (stepVal.toFloat() / stepTarget.toFloat()).coerceIn(0f, 1f)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom
                ) {
                    Text(
                        text = "${"%,d".format(java.util.Locale("id", "ID"), stepVal)} langkah",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                    )
                    Text(
                        text = "Target ${"%,d".format(java.util.Locale("id", "ID"), stepTarget)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { stepProgress },
                    modifier = Modifier.fillMaxWidth().height(5.dp),
                    strokeCap = StrokeCap.Round
                )

                Spacer(Modifier.height(12.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(Modifier.height(10.dp))

                // Grid 2x3 Metrik Kesehatan Lengkap (selalu tampil agar semua fitur Huawei Health terlihat & bisa diketuk)
                val sleepText = if (sleepMins > 0) {
                    "${sleepMins / 60}j ${sleepMins % 60}m" + if (sleepScore > 0) " ($sleepScore)" else ""
                } else "—"
                val hrText = if (hrVal > 0) "$hrVal bpm" else "—"
                val calText = if (calVal > 0) "$calVal kkal" else "—"
                val distText = if (distVal > 0.0) "${"%.2f".format(java.util.Locale.US, distVal)} km" else "—"
                val spo2Text = if (spo2Val > 0) "$spo2Val%" else "—"
                val stressText = if (stressVal > 0) "$stressVal" else "—"

                Row(
                    modifier = Modifier.fillMaxWidth().clickable { showEditHealthDialog = true },
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Kalori Aktif", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(calText, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Jarak", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(distText, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Tidur", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(sleepText, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold))
                    }
                }

                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth().clickable { showEditHealthDialog = true },
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Detak Jantung", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(hrText, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text("SpO2", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(spo2Text, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Stres", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(stressText, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold))
                    }
                }

                if (sleepMins == 0 && hrVal == 0 && spo2Val == 0 && stressVal == 0) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Info: Notifikasi bar Huawei hanya mengirim langkah & kalori. Ketuk 'Scan Dashboard' pada screenshot beranda Huawei Health untuk membaca Tidur, HR, SpO2 & Stres sekaligus.",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { viewModel.rescanHuaweiHealthNotification() },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Sinkron Notif")
                    }
                    Button(
                        onClick = onOpenHuaweiScan,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Scan Dashboard")
                    }
                }
            }
        }

        // 0b. Materi Latihan Dinamis Berbasis AI & Recovery
        item {
            CleanCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Materi Latihan Dinamis (AI Coach)",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "Menyusun variasi gerakan & target beban otomatis mengikuti histori sesi terakhir serta recovery Huawei Health Anda.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))

                val focusOptions = listOf(
                    "Auto (Rotasi & Recovery)",
                    "Push",
                    "Pull",
                    "Legs & Core",
                    "Upper Body",
                    "Full Body"
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(focusOptions) { opt ->
                        FilterChip(
                            selected = aiFocus == opt,
                            onClick = { aiFocus = opt },
                            label = { Text(opt) }
                        )
                    }
                }

                Spacer(Modifier.height(4.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(listOf(30, 45, 60)) { mins ->
                        FilterChip(
                            selected = aiDuration == mins,
                            onClick = { aiDuration = mins },
                            label = { Text("$mins mnt") }
                        )
                    }
                    items(listOf("Full Gym", "Dumbbell", "Bodyweight")) { eq ->
                        FilterChip(
                            selected = aiEquipment == eq,
                            onClick = { aiEquipment = eq },
                            label = { Text(eq) }
                        )
                    }
                }

                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = aiConditionNote,
                    onValueChange = { aiConditionNote = it },
                    label = { Text("Kondisi / request khusus hari ini (opsional)") },
                    placeholder = { Text("Misal: bahu agak pegal / fokus dada atas") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(Modifier.height(10.dp))
                Button(
                    enabled = !state.isGeneratingDynamicPlan,
                    onClick = {
                        viewModel.generateDynamicWorkoutPlan(
                            focus = aiFocus,
                            durationMinutes = aiDuration,
                            equipment = aiEquipment,
                            conditionNote = aiConditionNote
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        if (state.isGeneratingDynamicPlan) {
                            "Menyusun Materi Dinamis..."
                        } else if (state.dynamicPlan == null) {
                            "Susun Materi Hari Ini (AI)"
                        } else {
                            "Acak / Susun Variasi Baru"
                        }
                    )
                }

                if (state.isGeneratingDynamicPlan) {
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }

                val plan = state.dynamicPlan
                if (plan != null && !state.isGeneratingDynamicPlan) {
                    Spacer(Modifier.height(12.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Spacer(Modifier.height(10.dp))

                    Text(
                        text = plan.routineTitle,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                    )
                    Text(
                        text = plan.coachSummary,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))

                    plan.exercises.forEachIndexed { idx, ex ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ExerciseIllustrationThumbnail(
                                exerciseName = ex.name,
                                size = 54.dp,
                                onClick = { guideExercise = ex.name to ex.coachingCue }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                val wTxt = if (ex.recommendedWeightKg > 0.0) {
                                    " · Target ${GymViewModel.formatKg(ex.recommendedWeightKg)} kg"
                                } else ""
                                Text(
                                    text = "${idx + 1}. ${ex.name}",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                                )
                                Text(
                                    text = "${ex.sets} set × ${ex.targetReps} reps$wTxt",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                if (ex.coachingCue.isNotBlank()) {
                                    Text(
                                        text = ex.coachingCue,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            TextButton(onClick = { viewModel.swapDynamicExerciseAt(idx) }) {
                                Text("Tukar")
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = { viewModel.startWorkoutFromDynamicPlan(plan) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Mulai Sesi Dinamis Ini")
                    }
                }
            }
        }

        // Bento Streak & Target Mingguan
        item {
            Row(
                modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                CleanCard(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    Text(
                        text = "Sesi Minggu Ini",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "${state.sessionsThisWeek} / ${state.weeklyTargetSessions} Sesi",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                    )
                    Spacer(Modifier.height(8.dp))
                    val ratio = (state.sessionsThisWeek.toFloat() / state.weeklyTargetSessions.coerceAtLeast(1).toFloat())
                        .coerceIn(0f, 1f)
                    LinearProgressIndicator(
                        progress = { ratio },
                        modifier = Modifier.fillMaxWidth().height(5.dp),
                        strokeCap = StrokeCap.Round
                    )
                }

                CleanCard(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    Text(
                        text = "Streak Konsistensi",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "${state.consecutiveWeekStreak} Minggu",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Total ${state.sessions.size} sesi selesai",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Jadwal Latihan Hari Ini
        if (state.todayTemplates.isNotEmpty()) {
            item {
                val todayTpl = state.todayTemplates.first()
                CleanCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "Jadwal Hari Ini",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = todayTpl.name,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = { viewModel.startWorkoutFromTemplate(todayTpl) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Mulai Latihan Hari Ini")
                    }
                }
            }
        }

        // Daftar Program Latihan
        item {
            CleanCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Program Latihan", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = { viewModel.startQuickEmptyWorkout() }) {
                            Text("Bebas")
                        }
                        Button(onClick = onNewTemplate) {
                            Text("+ Program")
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                state.templates.forEachIndexed { idx, tpl ->
                    val daysLabel = TemplateExerciseCodec.parseScheduledDays(tpl.scheduledDaysCsv)
                        .sorted()
                        .mapNotNull { dayNames[it] }
                        .joinToString(", ")
                        .ifEmpty { "Fleksibel" }
                    val exCount = TemplateExerciseCodec.decode(tpl.exercisesEncoded).size

                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(tpl.name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "$daysLabel · $exCount gerakan",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            TextButton(onClick = { onEditTemplate(tpl) }) {
                                Text("Edit")
                            }
                            OutlinedButton(onClick = { viewModel.startWorkoutFromTemplate(tpl) }) {
                                Text("Mulai")
                            }
                        }
                    }
                    if (idx < state.templates.lastIndex) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
        }

        // Aktivitas Terkini dari Huawei Watch Fit 4 (via Strava)
        if (state.wearableActivities.isNotEmpty()) {
            item {
                CleanCard(modifier = Modifier.fillMaxWidth()) {
                    Text("Rekaman Huawei Watch Fit 4", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    state.wearableActivities.take(8).forEachIndexed { idx, act ->
                        val mins = (act.durationSeconds / 60).coerceAtLeast(1)
                        val distPart = if (act.distanceMeters >= 100.0) {
                            " · ${String.format(java.util.Locale.US, "%.2f", act.distanceMeters / 1000.0)} km"
                        } else ""
                        val hrPart = act.avgHeartRateBpm?.let { avg ->
                            val maxStr = act.maxHeartRateBpm?.let { "/$it" }.orEmpty()
                            " · HR $avg$maxStr bpm"
                        }.orEmpty()

                        Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                            Text(act.title, style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "${Formatters.dateTime(act.startedAtEpochMs)} · ${mins}m$distPart · ${act.caloriesKcal} kkal$hrPart",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (idx < state.wearableActivities.take(8).lastIndex) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }
        }

        // Riwayat Latihan (Klik untuk lihat rincian set & beban)
        if (state.sessions.isNotEmpty()) {
            item {
                CleanCard(modifier = Modifier.fillMaxWidth()) {
                    Text("Riwayat Sesi Terakhir (Ketuk untuk rincian set)", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    state.sessions.take(8).forEachIndexed { idx, s ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedSessionDetail = s }
                                .padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                val prText = if (s.prCount > 0) " · ${s.prCount} PR" else ""
                                Text(s.routineName, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = "${Formatters.dateTime(s.performedAtEpochMs)} · ${s.durationMinutes}m · ${s.totalSets} set · Vol ${s.totalVolumeKg.toInt()} kg$prText",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { viewModel.deleteSession(s.id) }) {
                                Icon(
                                    Icons.Outlined.DeleteOutline,
                                    contentDescription = "Hapus Sesi",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (idx < state.sessions.take(8).lastIndex) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }
        }
    }

    selectedSessionDetail?.let { sess ->
        val sessionSets = remember(sess.id, state.allSets) {
            state.allSets.filter { it.sessionId == sess.id }.sortedBy { it.setNumber }
        }
        val groupedExercises = remember(sessionSets) {
            sessionSets.groupBy { it.exerciseName }
        }
        AlertDialog(
            onDismissRequest = { selectedSessionDetail = null },
            title = { Text(sess.routineName) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "${Formatters.dateTime(sess.performedAtEpochMs)} · ${sess.durationMinutes} menit · Volume ${sess.totalVolumeKg.toInt()} kg",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (groupedExercises.isEmpty()) {
                        Text("Rincian set tidak tersedia untuk sesi ini.", style = MaterialTheme.typography.bodyMedium)
                    } else {
                        groupedExercises.forEach { (exName, exSets) ->
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                ExerciseIllustrationThumbnail(
                                    exerciseName = exName,
                                    size = 40.dp,
                                    onClick = { guideExercise = exName to "" }
                                )
                                Text(
                                    text = exName,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                                )
                            }
                            exSets.forEach { st ->
                                val prBadge = if (st.isPersonalRecord) " [PR]" else ""
                                Text(
                                    text = "Set ${st.setNumber}: ${GymViewModel.formatKg(st.weightKg)} kg × ${st.reps} reps · 1RM ${GymViewModel.formatKg(st.estimatedOneRmKg)} kg$prBadge",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { selectedSessionDetail = null }) {
                    Text("Tutup")
                }
            }
        )
    }

    guideExercise?.let { (name, cue) ->
        ExerciseGuideDialog(
            exerciseName = name,
            coachingCue = cue,
            onDismiss = { guideExercise = null }
        )
    }
}

@Composable
private fun ActiveWorkoutContent(
    active: ActiveWorkoutState,
    viewModel: GymViewModel,
    onAddExercise: () -> Unit
) {
    var activeGuideExercise by remember { mutableStateOf<String?>(null) }
    val mins = active.elapsedSeconds / 60
    val secs = active.elapsedSeconds % 60
    val restM = active.restSecondsRemaining / 60
    val restS = active.restSecondsRemaining % 60

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Sticky Control & Rest Timer Card
        item {
            CleanCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(active.routineName, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
                        Text(
                            text = "Durasi %02d:%02d".format(mins, secs),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = viewModel::cancelActiveWorkout) {
                            Text("Batal", color = MaterialTheme.colorScheme.error)
                        }
                        Button(onClick = viewModel::finishActiveWorkout) {
                            Text("Selesai")
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(Modifier.height(10.dp))

                // Rest Timer Strip
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "Rest Timer",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = if (active.restSecondsRemaining > 0) {
                                "%02d:%02d".format(restM, restS)
                            } else {
                                "Siap Set Berikutnya"
                            },
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (active.restSecondsRemaining > 0) {
                            OutlinedButton(onClick = { viewModel.adjustRestTimer(30) }) {
                                Text("+30d")
                            }
                            OutlinedButton(onClick = viewModel::skipRestTimer) {
                                Text("Skip")
                            }
                        } else {
                            listOf(60, 90, 120).forEach { preset ->
                                FilterChip(
                                    selected = active.defaultRestSeconds == preset,
                                    onClick = { viewModel.setDefaultRestDuration(preset) },
                                    label = { Text("${preset}d") }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Daftar Gerakan & Input Set × Kg × Reps
        active.exercises.forEachIndexed { exIndex, ex ->
            item(key = "${ex.name}_$exIndex") {
                CleanCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        ExerciseIllustrationThumbnail(
                            exerciseName = ex.name,
                            size = 58.dp,
                            onClick = { activeGuideExercise = ex.name }
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = ex.name,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                            )
                            Text(
                                text = "${ex.previousHint} · Target ${ex.targetRepsLabel} reps",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "Ketuk gambar untuk panduan form",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFF059669)
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))

                    ex.sets.forEachIndexed { setIndex, setDraft ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "#${setDraft.setNumber}",
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.width(24.dp)
                            )
                            OutlinedTextField(
                                value = setDraft.weightText,
                                onValueChange = { w ->
                                    viewModel.updateActiveSetInput(
                                        exIndex,
                                        setIndex,
                                        weightText = w.filter { it.isDigit() || it == '.' || it == ',' }
                                    )
                                },
                                label = { Text("Kg") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = setDraft.repsText,
                                onValueChange = { r ->
                                    viewModel.updateActiveSetInput(
                                        exIndex,
                                        setIndex,
                                        repsText = r.filter { it.isDigit() }
                                    )
                                },
                                label = { Text("Reps") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            Checkbox(
                                checked = setDraft.isDone,
                                onCheckedChange = { viewModel.toggleActiveSetDone(exIndex, setIndex) }
                            )
                        }
                    }

                    Spacer(Modifier.height(6.dp))
                    TextButton(onClick = { viewModel.addSetToActiveExercise(exIndex) }) {
                        Text("+ Tambah Set")
                    }
                }
            }
        }

        item {
            OutlinedButton(
                onClick = onAddExercise,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("+ Tambah Gerakan Lain")
            }
        }
    }

    activeGuideExercise?.let { exName ->
        ExerciseGuideDialog(
            exerciseName = exName,
            onDismiss = { activeGuideExercise = null }
        )
    }
}

@Composable
private fun OverloadProgressSubScreen(
    state: GymUiState,
    onSelectExercise: (String) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (state.trackedExerciseNames.isEmpty()) {
            item {
                CleanCard(modifier = Modifier.fillMaxWidth()) {
                    Text("Belum Ada Data Progres", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Selesaikan minimal 1 sesi latihan di tab Latihan untuk melihat grafik Progressive Overload dan rekor PR per gerakan.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(state.trackedExerciseNames) { name ->
                        FilterChip(
                            selected = state.selectedExerciseForChart.equals(name, ignoreCase = true),
                            onClick = { onSelectExercise(name) },
                            label = { Text(name) }
                        )
                    }
                }
            }

            val pts = state.selectedExercisePoints
            val prWeight = pts.maxOfOrNull { it.maxWeightKg } ?: 0.0
            val prOneRm = pts.maxOfOrNull { it.bestOneRmKg } ?: 0.0

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CleanCard(modifier = Modifier.weight(1f)) {
                        Text("PR Beban Terberat", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "${GymViewModel.formatKg(prWeight)} kg",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                        )
                    }
                    CleanCard(modifier = Modifier.weight(1f)) {
                        Text("Estimasi 1RM Terbaik", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "${GymViewModel.formatKg(prOneRm)} kg",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                        )
                    }
                }
            }

            item {
                CleanCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "Grafik Progressive Overload (${state.selectedExerciseForChart})",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Perkembangan beban maksimum (kg) dari sesi ke sesi",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(14.dp))
                    CleanTrendLineChart(
                        values = pts.map { it.maxWeightKg },
                        unit = "kg",
                        lineColor = MaterialTheme.colorScheme.primary
                    )
                }
            }

            item {
                CleanCard(modifier = Modifier.fillMaxWidth()) {
                    Text("Riwayat Angkatan", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    pts.reversed().take(10).forEachIndexed { idx, p ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = Formatters.dayHeader(p.dateEpochMs),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "Maks ${GymViewModel.formatKg(p.maxWeightKg)} kg · 1RM ${GymViewModel.formatKg(p.bestOneRmKg)} kg",
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold)
                            )
                        }
                        if (idx < pts.take(10).lastIndex) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BodyAndGoalsSubScreen(
    state: GymUiState,
    onAddWeightClick: () -> Unit,
    onAddGoalClick: () -> Unit,
    onDeleteGoal: (String) -> Unit,
    onDeleteMetric: (String) -> Unit,
    onAddNutrition: (foodName: String, caloriesKcal: Int, proteinGrams: Int) -> Unit = { _, _, _ -> },
    onDeleteNutrition: (String) -> Unit = {}
) {
    var showAddFoodDialog by remember { mutableStateOf(false) }
    val latestWeight = state.bodyMetrics.firstOrNull()?.weightKg
    val earliestWeight = state.bodyMetrics.lastOrNull()?.weightKg
    val weightDiff = if (latestWeight != null && earliestWeight != null) latestWeight - earliestWeight else null

    if (showAddFoodDialog) {
        var foodStr by remember { mutableStateOf("") }
        var proteinStr by remember { mutableStateOf("") }
        var calStr by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddFoodDialog = false },
            title = { Text("Catat Makanan & Protein") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = foodStr,
                        onValueChange = { foodStr = it },
                        label = { Text("Nama Makanan / Minuman") },
                        placeholder = { Text("Misal: Dada Ayam Bakar + Nasi") },
                        singleLine = true
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = proteinStr,
                            onValueChange = { proteinStr = it.filter(Char::isDigit) },
                            label = { Text("Protein (g)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = calStr,
                            onValueChange = { calStr = it.filter(Char::isDigit) },
                            label = { Text("Kalori (kkal)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (foodStr.isNotBlank()) {
                            onAddNutrition(
                                foodStr,
                                calStr.toIntOrNull() ?: 0,
                                proteinStr.toIntOrNull() ?: 0
                            )
                            showAddFoodDialog = false
                        }
                    }
                ) { Text("Simpan") }
            },
            dismissButton = {
                TextButton(onClick = { showAddFoodDialog = false }) { Text("Batal") }
            }
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 0. Pelacak Protein & Kalori Harian Cepat
        item {
            val protRatio = (state.todayProteinGrams.toFloat() / state.dailyProteinTargetGrams.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
            CleanCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Protein & Kalori Hari Ini", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "${state.todayProteinGrams} / ${state.dailyProteinTargetGrams} g protein · ${state.todayCaloriesIntake} kkal",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(onClick = { showAddFoodDialog = true }) {
                        Text("+ Makan")
                    }
                }
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { protRatio },
                    modifier = Modifier.fillMaxWidth().height(6.dp),
                    strokeCap = StrokeCap.Round
                )
                Spacer(Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf(
                        Triple("+ Dada Ayam (30g)", 220, 30),
                        Triple("+ 2 Telur (12g)", 150, 12),
                        Triple("+ Whey Shake (25g)", 130, 25),
                        Triple("+ Tempe/Tahu (14g)", 180, 14)
                    ).forEach { (label, kcal, prot) ->
                        FilterChip(
                            selected = false,
                            onClick = { onAddNutrition(label.removePrefix("+ "), kcal, prot) },
                            label = { Text(label) }
                        )
                    }
                }

                if (state.todayNutritionLogs.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    state.todayNutritionLogs.take(5).forEach { log ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${log.foodName} (${log.proteinGrams}g · ${log.caloriesKcal} kkal)",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = { onDeleteNutrition(log.id) }) {
                                Text("Hapus")
                            }
                        }
                    }
                }
            }
        }

        // 1. Gym Goals Card
        item {
            CleanCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Gym Goals", style = MaterialTheme.typography.titleMedium)
                    Button(onClick = onAddGoalClick) {
                        Text("+ Target")
                    }
                }
                Spacer(Modifier.height(6.dp))
                if (state.goals.isEmpty()) {
                    Text(
                        text = "Belum ada target. Tambahkan target seperti 'Bench Press 80 kg' atau 'Berat Badan 68 kg' — progresnya akan ter-update otomatis saat latihan!",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    state.goals.forEachIndexed { idx, g ->
                        val progress = GymCalculator.computeGoalProgress(g.startValue, g.currentValue, g.targetValue)
                        val pct = (progress * 100).toInt()
                        Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (g.isAchieved) "${g.title} (Tercapai)" else g.title,
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                                    )
                                    Text(
                                        text = "Saat ini ${GymViewModel.formatKg(g.currentValue)} ${g.unit} -> Target ${GymViewModel.formatKg(g.targetValue)} ${g.unit} ($pct%)",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(onClick = { onDeleteGoal(g.id) }) {
                                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Hapus Target")
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier.fillMaxWidth().height(6.dp),
                                strokeCap = StrokeCap.Round
                            )
                        }
                        if (idx < state.goals.lastIndex) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }
        }

        // 2. Tren Multi-Metrik Huawei Health (Langkah, Tidur, Detak Jantung)
        if (state.dailyHealthHistory.size >= 2) {
            item {
                CleanCard(modifier = Modifier.fillMaxWidth()) {
                    Text("Tren Langkah Harian (Huawei Health)", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(10.dp))
                    CleanTrendLineChart(
                        values = state.dailyHealthHistory.take(14).reversed().map { it.steps.toDouble() },
                        unit = "langkah",
                        lineColor = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
        val sleepHistory = state.dailyHealthHistory.filter { it.sleepMinutes > 0 }.take(14).reversed()
        if (sleepHistory.size >= 2) {
            item {
                CleanCard(modifier = Modifier.fillMaxWidth()) {
                    Text("Tren Durasi Tidur (Huawei Health)", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(10.dp))
                    CleanTrendLineChart(
                        values = sleepHistory.map { it.sleepMinutes / 60.0 },
                        unit = "jam",
                        lineColor = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
        val hrHistory = state.dailyHealthHistory.filter { it.restingHrBpm > 0 || it.avgHrBpm > 0 }.take(14).reversed()
        if (hrHistory.size >= 2) {
            item {
                CleanCard(modifier = Modifier.fillMaxWidth()) {
                    Text("Tren Detak Jantung (Huawei Health)", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(10.dp))
                    CleanTrendLineChart(
                        values = hrHistory.map { (if (it.restingHrBpm > 0) it.restingHrBpm else it.avgHrBpm).toDouble() },
                        unit = "bpm",
                        lineColor = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        item {
            CleanCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Berat Badan", style = MaterialTheme.typography.titleMedium)
                        if (latestWeight != null) {
                            val diffText = weightDiff?.let { d ->
                                val sign = if (d > 0) "+" else ""
                                " ($sign${"%.1f".format(d)} kg dari awal)"
                            }.orEmpty()
                            Text(
                                text = "${GymViewModel.formatKg(latestWeight)} kg$diffText",
                                style = MaterialTheme.typography.headlineLarge.copy(fontSize = 26.sp)
                            )
                        }
                    }
                    OutlinedButton(onClick = onAddWeightClick) {
                        Text("+ Catat Berat")
                    }
                }

                if (state.bodyMetrics.size >= 2) {
                    Spacer(Modifier.height(12.dp))
                    CleanTrendLineChart(
                        values = state.bodyMetrics.reversed().map { it.weightKg },
                        unit = "kg",
                        lineColor = MaterialTheme.colorScheme.primary
                    )
                }

                if (state.bodyMetrics.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    state.bodyMetrics.take(6).forEachIndexed { idx, m ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val bfLabel = m.bodyFatPercent?.let { " · BF ${GymViewModel.formatKg(it)}%" }.orEmpty()
                            Text(
                                text = "${Formatters.dayHeader(m.recordedAtEpochMs)} · ${GymViewModel.formatKg(m.weightKg)} kg$bfLabel",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            IconButton(onClick = { onDeleteMetric(m.id) }, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Outlined.Close, contentDescription = "Hapus", modifier = Modifier.size(16.dp))
                            }
                        }
                        if (idx < state.bodyMetrics.take(6).lastIndex) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CleanTrendLineChart(
    values: List<Double>,
    unit: String,
    lineColor: Color
) {
    if (values.isEmpty()) return
    val minV = values.minOrNull() ?: 0.0
    val maxV = values.maxOrNull() ?: 0.0
    val span = (maxV - minV).takeIf { it > 0.01 } ?: 1.0
    val gridColor = MaterialTheme.colorScheme.outlineVariant

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Maks: ${GymViewModel.formatKg(maxV)} $unit",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "Min: ${GymViewModel.formatKg(minV)} $unit",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(6.dp))
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(130.dp)
                .padding(horizontal = 6.dp, vertical = 8.dp)
        ) {
            val w = size.width
            val h = size.height

            // Garis bantu atas, tengah, bawah
            listOf(0f, 0.5f, 1f).forEach { frac ->
                drawLine(
                    color = gridColor,
                    start = Offset(0f, h * frac),
                    end = Offset(w, h * frac),
                    strokeWidth = 1.dp.toPx()
                )
            }

            if (values.size == 1) {
                drawCircle(color = lineColor, radius = 5.dp.toPx(), center = Offset(w / 2f, h / 2f))
                return@Canvas
            }

            val path = Path()
            val points = values.mapIndexed { index, v ->
                val x = (index.toFloat() / (values.size - 1).toFloat()) * w
                val normY = ((v - minV) / span).toFloat()
                val y = h - (normY * h)
                Offset(x, y)
            }

            points.forEachIndexed { idx, pt ->
                if (idx == 0) path.moveTo(pt.x, pt.y) else path.lineTo(pt.x, pt.y)
            }

            drawPath(
                path = path,
                color = lineColor,
                style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
            )

            points.forEach { pt ->
                drawCircle(color = lineColor, radius = 4.dp.toPx(), center = pt)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun TemplateEditorSheet(
    existing: WorkoutTemplateEntity?,
    onDismiss: () -> Unit,
    onSave: (existingId: String?, name: String, scheduledDays: Set<Int>, exercises: List<TemplateExerciseItem>) -> Unit,
    onDelete: (String) -> Unit
) {
    var name by remember(existing) { mutableStateOf(existing?.name ?: "") }
    val selectedDays = remember(existing) {
        mutableStateListOf<Int>().apply {
            addAll(existing?.let { TemplateExerciseCodec.parseScheduledDays(it.scheduledDaysCsv) } ?: emptySet())
        }
    }
    val exercises = remember(existing) {
        mutableStateListOf<TemplateExerciseItem>().apply {
            addAll(existing?.let { TemplateExerciseCodec.decode(it.exercisesEncoded) } ?: emptyList())
        }
    }
    var newExName by remember { mutableStateOf("") }
    var newExSets by remember { mutableStateOf("3") }
    var newExReps by remember { mutableStateOf("8-12") }

    val dayOptions = listOf(1 to "Sen", 2 to "Sel", 3 to "Rab", 4 to "Kam", 5 to "Jum", 6 to "Sab", 7 to "Min")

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
                text = if (existing == null) "Program Latihan Baru" else "Edit Program Latihan",
                style = MaterialTheme.typography.titleLarge
            )
            Spacer(Modifier.height(12.dp))

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Nama Program (misal: Upper Body)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(10.dp))

            Text("Hari Jadwal Latihan (Tampil otomatis di Kalender)", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                dayOptions.forEach { (dow, label) ->
                    val isSel = selectedDays.contains(dow)
                    FilterChip(
                        selected = isSel,
                        onClick = { if (isSel) selectedDays.remove(dow) else selectedDays.add(dow) },
                        label = { Text(label) }
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            Text("Daftar Gerakan", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            exercises.forEachIndexed { idx, item ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("${item.name} (${item.targetSets} × ${item.targetReps})", modifier = Modifier.weight(1f))
                    IconButton(onClick = { exercises.removeAt(idx) }) {
                        Icon(Icons.Outlined.Close, contentDescription = "Hapus")
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedTextField(
                    value = newExName,
                    onValueChange = { newExName = it },
                    label = { Text("Gerakan") },
                    singleLine = true,
                    modifier = Modifier.weight(1.6f)
                )
                OutlinedTextField(
                    value = newExSets,
                    onValueChange = { newExSets = it.filter { c -> c.isDigit() } },
                    label = { Text("Set") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(0.7f)
                )
                OutlinedTextField(
                    value = newExReps,
                    onValueChange = { newExReps = it },
                    label = { Text("Reps") },
                    singleLine = true,
                    modifier = Modifier.weight(0.9f)
                )
                IconButton(
                    onClick = {
                        if (newExName.isNotBlank()) {
                            exercises.add(
                                TemplateExerciseItem(
                                    name = newExName.trim(),
                                    targetSets = newExSets.toIntOrNull() ?: 3,
                                    targetReps = newExReps.ifBlank { "10" }
                                )
                            )
                            newExName = ""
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
                    TextButton(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text("Batal") }
                }

                Button(
                    enabled = name.isNotBlank(),
                    onClick = {
                        val finalEx = exercises.toMutableList().apply {
                            if (newExName.isNotBlank()) {
                                add(TemplateExerciseItem(newExName.trim(), newExSets.toIntOrNull() ?: 3, newExReps))
                            }
                        }
                        onSave(existing?.id, name, selectedDays.toSet(), finalEx)
                        onDismiss()
                    },
                    modifier = Modifier.weight(1.4f)
                ) {
                    Text("Simpan Program")
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun NewGymGoalDialog(
    trackedExercises: List<String>,
    latestBodyWeight: Double?,
    onDismiss: () -> Unit,
    onSave: (title: String, category: String, exerciseKey: String, start: Double, current: Double, target: Double) -> Unit
) {
    var category by remember { mutableStateOf("STRENGTH") }
    var title by remember { mutableStateOf("") }
    var exerciseKey by remember { mutableStateOf(trackedExercises.firstOrNull().orEmpty()) }
    var startStr by remember { mutableStateOf("") }
    var targetStr by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Target Gym Baru") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = category == "STRENGTH",
                        onClick = { category = "STRENGTH" },
                        shape = SegmentedButtonDefaults.itemShape(0, 2)
                    ) { Text("Angkat Beban") }
                    SegmentedButton(
                        selected = category == "BODY",
                        onClick = {
                            category = "BODY"
                            if (latestBodyWeight != null && startStr.isBlank()) {
                                startStr = GymViewModel.formatKg(latestBodyWeight)
                            }
                        },
                        shape = SegmentedButtonDefaults.itemShape(1, 2)
                    ) { Text("Berat Badan") }
                }

                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(if (category == "STRENGTH") "Judul (misal: Bench Press 80 kg)" else "Judul (misal: Cutting 68 kg)") },
                    singleLine = true
                )

                if (category == "STRENGTH") {
                    OutlinedTextField(
                        value = exerciseKey,
                        onValueChange = { exerciseKey = it },
                        label = { Text("Nama Gerakan Acuan Auto-Sync") },
                        placeholder = { Text("Bench Press") },
                        singleLine = true
                    )
                    if (trackedExercises.isNotEmpty()) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            trackedExercises.take(4).forEach { ex ->
                                FilterChip(
                                    selected = exerciseKey.equals(ex, ignoreCase = true),
                                    onClick = {
                                        exerciseKey = ex
                                        if (title.isBlank()) title = "Target $ex"
                                    },
                                    label = { Text(ex) }
                                )
                            }
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = startStr,
                        onValueChange = { startStr = it.filter { c -> c.isDigit() || c == '.' || c == ',' } },
                        label = { Text("Awal (kg)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = targetStr,
                        onValueChange = { targetStr = it.filter { c -> c.isDigit() || c == '.' || c == ',' } },
                        label = { Text("Target (kg)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val s = startStr.replace(',', '.').toDoubleOrNull()
                    val t = targetStr.replace(',', '.').toDoubleOrNull()
                    if (title.isNotBlank() && s != null && t != null) {
                        onSave(title, category, if (category == "STRENGTH") exerciseKey else "", s, s, t)
                    }
                }
            ) { Text("Simpan") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Batal") }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StravaConnectSheet(
    initialClientId: String,
    initialClientSecret: String,
    isConnected: Boolean,
    onDismiss: () -> Unit,
    onSaveAndAuthorize: (clientId: String, clientSecret: String, optionalRefreshToken: String) -> Unit,
    onDisconnect: () -> Unit
) {
    val context = LocalContext.current
    var clientId by remember { mutableStateOf(initialClientId) }
    var clientSecret by remember { mutableStateOf(initialClientSecret) }
    var manualRefreshToken by remember { mutableStateOf("") }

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
                .imePadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Hubungkan Watch Fit 4 via Strava", style = MaterialTheme.typography.titleLarge)
            Text(
                text = "Karena Huawei Health Anda sudah tertaut ke Strava, Life OS menarik otomatis seluruh latihan, detak jantung (BPM), kalori, dan jarak dari akun Strava Anda:\n" +
                    "1. Buka strava.com/settings/api di browser.\n" +
                    "2. Isi Authorization Callback Domain dengan: lifeos.local\n" +
                    "3. Salin Client ID & Client Secret ke bawah ini, lalu ketuk Otorisasi Strava.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            OutlinedButton(
                onClick = {
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse("https://www.strava.com/settings/api"))
                    )
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Buka strava.com/settings/api")
            }

            OutlinedTextField(
                value = clientId,
                onValueChange = { clientId = it.trim() },
                label = { Text("Strava Client ID") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = clientSecret,
                onValueChange = { clientSecret = it.trim() },
                label = { Text("Strava Client Secret") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = manualRefreshToken,
                onValueChange = { manualRefreshToken = it.trim() },
                label = { Text("Refresh Token (Opsional jika tanpa OAuth browser)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(6.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                if (isConnected) {
                    OutlinedButton(onClick = onDisconnect, modifier = Modifier.weight(1f)) {
                        Text("Putuskan", color = MaterialTheme.colorScheme.error)
                    }
                } else {
                    TextButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                        Text("Batal")
                    }
                }

                Button(
                    enabled = clientId.isNotBlank() && clientSecret.isNotBlank(),
                    onClick = {
                        onSaveAndAuthorize(clientId, clientSecret, manualRefreshToken)
                        if (manualRefreshToken.isBlank()) {
                            val authUrl = StravaSyncManager.buildAuthorizeUrl(clientId)
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(authUrl)))
                        }
                    },
                    modifier = Modifier.weight(1.5f)
                ) {
                    Text(if (manualRefreshToken.isNotBlank()) "Simpan & Sinkron" else "Otorisasi Strava")
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}
