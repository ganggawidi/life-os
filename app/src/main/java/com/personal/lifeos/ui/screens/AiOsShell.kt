package com.personal.lifeos.ui.screens

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AddComment
import androidx.compose.material.icons.outlined.Badge
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.personal.lifeos.ai.AssistantMemoryType
import com.personal.lifeos.ai.PersonalAssistantMemory
import com.personal.lifeos.ai.ScanDocMode
import com.personal.lifeos.ui.AiAssistantViewModel
import com.personal.lifeos.ui.AiUiState
import com.personal.lifeos.ui.components.CleanCard
import com.personal.lifeos.ui.components.RichMarkdownText
import com.personal.lifeos.ui.util.Formatters

/**
 * LIFE OS AI CENTER — Aplikasi Khusus AI di Dalam Life OS (App-in-App via Tombol Tengah Bawah).
 * Menguasai seluruh ekosistem (Keuangan, Gym/Watch Fit 4, Work OS/JDIH/Pegawai/Notion/GCal, VPN, & Google Search)
 * dengan 3 tab mandiri: Agent Console, Otak Sistem (Continuous Learning), dan Misi & Otomasi.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AiOsShell(
    aiState: AiUiState,
    aiViewModel: AiAssistantViewModel,
    onOpenScanner: () -> Unit,
    onOpenScannerWithMode: (ScanDocMode) -> Unit = { onOpenScanner() },
    onExitAiOs: () -> Unit
) {
    var aiTab by rememberSaveable { mutableIntStateOf(0) } // 0=Agent, 1=Otak Sistem, 2=Misi & Otomasi
    var showAddMemoryDialog by remember { mutableStateOf(false) }
    var showRoomPickerSheet by remember { mutableStateOf(false) }
    var showAiInfoDialog by remember { mutableStateOf(false) }

    if (showAiInfoDialog) {
        AlertDialog(
            onDismissRequest = { showAiInfoDialog = false },
            title = { Text("Tentang Life OS AI") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("• Mesin aktif: ${aiState.activeProviderLabel}", style = MaterialTheme.typography.bodySmall)
                    Text(
                        text = "• Mengorkestrasi Keuangan, Antrean Konfirmasi, Work OS (JDIH & Pegawai), Olahraga, dan Quantum VPN dengan pengaman persetujuan untuk aksi sensitif.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showAiInfoDialog = false }) { Text("Mengerti") }
            }
        )
    }

    LaunchedEffect(Unit) {
        aiViewModel.refreshProactiveInsights()
    }

    BackHandler {
        if (aiTab != 0) aiTab = 0 else onExitAiOs()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    TextButton(
                        onClick = onExitAiOs,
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
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable(enabled = aiTab == 0) { showRoomPickerSheet = true }
                    ) {
                        Text(
                            text = if (aiTab == 0) aiState.activeRoomTitle else "Life OS AI",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (aiTab == 0) {
                            Spacer(Modifier.width(2.dp))
                            Icon(
                                Icons.Outlined.KeyboardArrowDown,
                                contentDescription = "Pilih Room",
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                actions = {
                    if (aiTab == 0) {
                        IconButton(onClick = aiViewModel::createNewRoom) {
                            Icon(Icons.Outlined.AddComment, contentDescription = "Chat Baru")
                        }
                    }
                    IconButton(onClick = { showAiInfoDialog = true }) {
                        Icon(
                            Icons.Outlined.Info,
                            contentDescription = "Info AI",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                NavigationBarItem(
                    selected = aiTab == 0,
                    onClick = { aiTab = 0 },
                    icon = { Icon(Icons.Rounded.AutoAwesome, contentDescription = null) },
                    label = { Text("Agent") }
                )
                NavigationBarItem(
                    selected = aiTab == 1,
                    onClick = { aiTab = 1 },
                    icon = { Icon(Icons.Outlined.Psychology, contentDescription = null) },
                    label = { Text("Otak Sistem") }
                )
                NavigationBarItem(
                    selected = aiTab == 2,
                    onClick = { aiTab = 2 },
                    icon = { Icon(Icons.Outlined.Bolt, contentDescription = null) },
                    label = { Text("Misi & Otomasi") }
                )
            }
        }
    ) { innerPadding ->
        Box(modifier = Modifier.padding(innerPadding).fillMaxSize()) {
            when (aiTab) {
                0 -> AiAgentConsoleTab(
                    aiState = aiState,
                    onSendPrompt = aiViewModel::sendUserPrompt,
                    onApproveAction = aiViewModel::approvePendingAction,
                    onRejectAction = aiViewModel::rejectPendingAction,
                    onOpenScanner = onOpenScanner,
                    onOpenScannerWithMode = onOpenScannerWithMode
                )
                1 -> AiSystemBrainTab(
                    aiState = aiState,
                    onAddMemoryClick = { showAddMemoryDialog = true },
                    onDeleteMemory = aiViewModel::deleteMemory,
                    onDeletePattern = aiViewModel::deleteLearnedPattern
                )
                else -> AiPlaybooksTab(
                    onRunMission = { prompt ->
                        aiTab = 0
                        aiViewModel.sendUserPrompt(prompt)
                    }
                )
            }
        }
    }

    // Sheet Daftar Room Chat (Multi-Session)
    if (showRoomPickerSheet) {
        ModalBottomSheet(
            onDismissRequest = { showRoomPickerSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Room Chat AI (${aiState.rooms.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Button(
                        onClick = {
                            aiViewModel.createNewRoom()
                            showRoomPickerSheet = false
                        }
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Room Baru")
                    }
                }
                HorizontalDivider()
                aiState.rooms.forEach { room ->
                    val isSelected = room.id == aiState.activeRoomId
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                        border = if (isSelected) BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                aiViewModel.switchRoom(room.id)
                                showRoomPickerSheet = false
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = room.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${room.messages.size} pesan · ${Formatters.dateTime(room.updatedAtMs)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (aiState.rooms.size > 1) {
                                IconButton(onClick = { aiViewModel.deleteRoom(room.id) }) {
                                    Icon(
                                        Icons.Outlined.DeleteOutline,
                                        contentDescription = "Hapus Room",
                                        modifier = Modifier.size(18.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    if (showAddMemoryDialog) {
        var selectedType by remember { mutableStateOf(AssistantMemoryType.PREFERENCE) }
        var keyStr by remember { mutableStateOf("") }
        var meaningStr by remember { mutableStateOf("") }
        var ctxStr by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { showAddMemoryDialog = false },
            title = { Text("Ajari Otak AI Baru") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        AssistantMemoryType.entries.forEach { t ->
                            FilterChip(
                                selected = selectedType == t,
                                onClick = { selectedType = t },
                                label = { Text(t.label) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = keyStr,
                        onValueChange = { keyStr = it },
                        label = { Text("Kata Kunci / Panggilan / Singkatan") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = meaningStr,
                        onValueChange = { meaningStr = it },
                        label = { Text("Arti / Aturan / Preferensi") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = ctxStr,
                        onValueChange = { ctxStr = it },
                        label = { Text("Konteks Tambahan (opsional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = keyStr.isNotBlank() && meaningStr.isNotBlank(),
                    onClick = {
                        aiViewModel.addManualMemory(selectedType, keyStr, meaningStr, ctxStr)
                        showAddMemoryDialog = false
                    }
                ) { Text("Simpan ke Otak AI") }
            },
            dismissButton = {
                TextButton(onClick = { showAddMemoryDialog = false }) { Text("Batal") }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AiAgentConsoleTab(
    aiState: AiUiState,
    onSendPrompt: (String) -> Unit,
    onApproveAction: () -> Unit,
    onRejectAction: () -> Unit,
    onOpenScanner: () -> Unit,
    onOpenScannerWithMode: (ScanDocMode) -> Unit
) {
    val context = LocalContext.current
    var draft by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(aiState.messages.size, aiState.streamingReply.length) {
        val total = aiState.messages.size + (if (aiState.isSending) 1 else 0)
        if (total > 0) {
            listState.animateScrollToItem((total - 1).coerceAtLeast(0))
        }
    }

    val speechLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            val spoken = res.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
            if (!spoken.isNullOrBlank()) onSendPrompt(spoken)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Kartu Guardrail Persetujuan Aksi Sensitif (jika ada)
            aiState.pendingApproval?.let { approval ->
                item(key = "pending_approval_${approval.id}") {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = approval.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(approval.detail, style = MaterialTheme.typography.bodySmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = onRejectAction, modifier = Modifier.weight(1f)) {
                                    Text("Batalkan")
                                }
                                Button(onClick = onApproveAction, modifier = Modifier.weight(1.2f)) {
                                    Text("Setujui Eksekusi")
                                }
                            }
                        }
                    }
                }
            }

            // Tampilan Sambutan Minimalis saat Chat Kosong
            if (aiState.messages.isEmpty()) {
                item(key = "ai_os_welcome") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 36.dp, bottom = 16.dp, start = 12.dp, end = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(52.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = "Ada yang bisa dibantu?",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Tanya data pribadi, kerjaan, atau minta AI mengeksekusi aksi.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                items(aiState.proactiveInsights, key = { it.title }) { card ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSendPrompt(card.suggestedPrompt) }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(card.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text(card.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Icon(Icons.Rounded.PlayArrow, contentDescription = "Jalankan", tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            } else {
                items(aiState.messages, key = { it.id }) { msg ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = if (msg.isUser) Arrangement.End else Arrangement.Start
                    ) {
                        Surface(
                            shape = RoundedCornerShape(
                                topStart = 16.dp,
                                topEnd = 16.dp,
                                bottomStart = if (msg.isUser) 16.dp else 4.dp,
                                bottomEnd = if (msg.isUser) 4.dp else 16.dp
                            ),
                            color = if (msg.isUser) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                            border = if (msg.isUser) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth(if (msg.isUser) 0.84f else 0.94f)
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 13.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (msg.actionSummary.isNotBlank()) {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                                    ) {
                                        Text(
                                            text = msg.actionSummary,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                                if (msg.isUser) {
                                    Text(
                                        text = msg.content,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                } else {
                                    RichMarkdownText(
                                        markdown = msg.content,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                Text(
                                    text = Formatters.timeOnly(msg.createdAtEpochMs),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (msg.isUser) {
                                        MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.72f)
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                        }
                    }
                }
            }

            if (aiState.isSending) {
                item(key = "ai_os_sending") {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth(0.94f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 13.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.padding(top = 2.dp).size(15.dp), strokeWidth = 2.dp)
                            RichMarkdownText(
                                markdown = aiState.streamingReply.ifBlank { "AI Agent sedang bekerja..." },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }

        // Input Bar Minimalis Pill (Hanya 1 tombol Scan tanpa duplikasi chip!)
        Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 1.dp) {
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
                    IconButton(onClick = onOpenScanner) {
                        Icon(
                            Icons.Outlined.DocumentScanner,
                            contentDescription = "Pindai Struk atau Kartu",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = {
                            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "id-ID")
                                putExtra(RecognizerIntent.EXTRA_PROMPT, "Perintahkan Life OS AI...")
                            }
                            runCatching { speechLauncher.launch(intent) }.onFailure {
                                Toast.makeText(context, "Input suara tidak tersedia.", Toast.LENGTH_SHORT).show()
                            }
                        }
                    ) {
                        Icon(
                            Icons.Rounded.Mic,
                            contentDescription = "Input Suara",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        placeholder = { Text("Tanya atau beri perintah...") },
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
                        color = if (draft.isNotBlank() && !aiState.isSending) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.size(38.dp)
                    ) {
                        IconButton(
                            enabled = draft.isNotBlank() && !aiState.isSending,
                            onClick = {
                                val q = draft.trim()
                                draft = ""
                                onSendPrompt(q)
                            }
                        ) {
                            Icon(
                                Icons.AutoMirrored.Rounded.Send,
                                contentDescription = "Kirim",
                                tint = if (draft.isNotBlank() && !aiState.isSending) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AiSystemBrainTab(
    aiState: AiUiState,
    onAddMemoryClick: () -> Unit,
    onDeleteMemory: (String) -> Unit,
    onDeletePattern: (String) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "patterns_card") {
            CleanCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Pola Kebiasaan Terpelajari (${aiState.learnedPatterns.size})",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "AI otomatis mempelajari pola Anda setiap kali Anda mengonfirmasi transaksi dan menggunakan sistem.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                if (aiState.learnedPatterns.isEmpty()) {
                    Text(
                        text = "Belum ada pola terekam. Konfirmasi beberapa transaksi di Keuangan agar AI mulai mengenali kebiasaan Anda.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    aiState.learnedPatterns.forEachIndexed { idx, p ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(p.learnedAction, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                Text(
                                    text = "${p.triggerSummary} · ${p.hitCount}x terkonfirmasi",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { onDeletePattern(p.id) }) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Hapus Pola", modifier = Modifier.size(18.dp))
                            }
                        }
                        if (idx < aiState.learnedPatterns.lastIndex) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }
        }

        item(key = "memory_card") {
            CleanCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Memori & Glosarium AI (${aiState.memories.size})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Orang, singkatan internal, proyek, dan preferensi pribadi.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(onClick = onAddMemoryClick) {
                        Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Ajari")
                    }
                }
                Spacer(Modifier.height(8.dp))
                if (aiState.memories.isEmpty()) {
                    Text(
                        text = "Belum ada memori tersimpan. Anda juga bisa bilang langsung di chat, misal: 'Ingat bahwa Mas Budi adalah atasan divisi'.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    aiState.memories.forEachIndexed { idx, ent ->
                        val dec = PersonalAssistantMemory.decode(ent)
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "[${dec.type.label}] ${dec.key}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(dec.meaning, style = MaterialTheme.typography.bodyMedium)
                                if (dec.context.isNotBlank()) {
                                    Text(dec.context, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            IconButton(onClick = { onDeleteMemory(ent.id) }) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Hapus Memori", modifier = Modifier.size(18.dp))
                            }
                        }
                        if (idx < aiState.memories.lastIndex) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AiPlaybooksTab(
    onRunMission: (String) -> Unit
) {
    val missions = listOf(
        Triple(
            "Briefing Gabungan Hari Ini",
            "Rangkum saldo, sisa budget minggu/bulan, agenda Google Calendar, To-Do prioritas, dan status Watch Fit 4.",
            "Susun briefing eksekutif gabungan hari ini meliputi keuangan, agenda Google Calendar, tugas prioritas, dan data kesehatan Watch Fit 4."
        ),
        Triple(
            "Bereskan Antrean Konfirmasi Keuangan",
            "Periksa pembayaran otomatis masuk & rekomendasikan kategori + keterangan berdasarkan pola kebiasaan saya.",
            "Cek semua item di antrean konfirmasi keuangan, lalu sarankan kategori dan keterangan pembelian untuk masing-masing item sesuai pola saya."
        ),
        Triple(
            "Audit Pengeluaran & Saran Hemat",
            "Bedah kategori paling boros bulan ini dan evaluasi aman tidaknya terhadap target bulanan.",
            "Lakukan audit mendalam pengeluaran bulan ini per kategori, identifikasi kebocoran terbesar, dan berikan 3 langkah penghematan konkret."
        ),
        Triple(
            "Sinkronisasi Penuh Ekosistem",
            "Jalankan Scan Email Bank IMAP, Sinkron Notion 2-Arah, dan Sinkron Supabase Cloud sekaligus.",
            "Jalankan scan email bank IMAP sekarang, lanjutkan sinkronisasi Notion Work OS, dan sinkronisasi Supabase Cloud lalu laporkan hasilnya."
        ),
        Triple(
            "Orkestrasi Jadwal Kerja + Gym Dinamis",
            "Cek bentrok agenda Google Calendar hari ini, evaluasi recovery tidur Watch Fit 4, lalu susun & jadwalkan latihan gym sore.",
            "Cek agenda Google Calendar saya hari ini, lihat skor tidur & recovery Watch Fit 4, lalu susun dan simpan jadwal latihan gym dinamis 45 menit yang paling pas untuk sore ini."
        ),
        Triple(
            "Cek JDIH & Rekap Data Pegawai",
            "Tampilkan ringkasan dokumen JDIH yang berlaku dan statistik Data Pegawai per Kel Uker & Kategori.",
            "Berikan ringkasan katalog dokumen JDIH yang tersimpan beserta rekap jumlah Data Pegawai di Work OS."
        ),
        Triple(
            "Riset Cepat Internet (OpenRouter Web)",
            "Cari berita atau informasi terbaru hari ini lewat pencarian web real-time OpenRouter.",
            "Cari di internet dan rangkum 3 perkembangan ekonomi serta teknologi terpenting di Indonesia minggu ini."
        )
    )

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "playbooks_header") {
            Text(
                text = "Misi 1-Ketuk AI Agent",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Ketuk salah satu misi di bawah agar AI langsung mengeksekusi rangkaian aksi lintas modul.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        items(missions, key = { it.first }) { (title, desc, prompt) ->
            CleanCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onRunMission(prompt) }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(2.dp))
                        Text(desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primary
                    ) {
                        Icon(
                            Icons.Rounded.PlayArrow,
                            contentDescription = "Jalankan Misi",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.padding(8.dp).size(18.dp)
                        )
                    }
                }
            }
        }
    }
}
