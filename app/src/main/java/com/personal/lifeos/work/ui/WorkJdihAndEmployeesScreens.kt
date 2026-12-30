package com.personal.lifeos.work.ui

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.GridOn
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.personal.lifeos.ui.components.CleanCard
import com.personal.lifeos.work.ExtractedJdihFile
import com.personal.lifeos.work.JdihDocumentEntity
import com.personal.lifeos.work.JdihDocumentProcessor
import com.personal.lifeos.work.ScoredJdihChunk
import com.personal.lifeos.work.WorkEmployeeEntity
import com.personal.lifeos.work.WorkOsUiState
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun WorkJdihScreen(
    state: WorkOsUiState,
    onExtractFile: suspend (Uri) -> Result<ExtractedJdihFile>,
    onSearchChunks: suspend (String) -> List<ScoredJdihChunk>,
    onSaveDocument: (
        existingId: String?,
        docType: String,
        docNumber: String,
        docYear: Int,
        title: String,
        status: String,
        tags: String,
        fileName: String,
        fullText: String
    ) -> Unit,
    onDeleteDocument: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var query by remember { mutableStateOf("") }
    var selectedType by remember { mutableStateOf("ALL") }
    var chunkHits by remember { mutableStateOf<List<ScoredJdihChunk>>(emptyList()) }

    var viewingDoc by remember { mutableStateOf<JdihDocumentEntity?>(null) }
    var showEditorSheet by remember { mutableStateOf(false) }
    var editingDoc by remember { mutableStateOf<JdihDocumentEntity?>(null) }
    var importedDraft by remember { mutableStateOf<ExtractedJdihFile?>(null) }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                val res = onExtractFile(uri)
                res.onSuccess { extracted ->
                    importedDraft = extracted
                    editingDoc = null
                    showEditorSheet = true
                }.onFailure { err ->
                    Toast.makeText(context, err.message ?: "Gagal membaca file dokumen.", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    LaunchedEffect(query, state.jdihDocuments) {
        chunkHits = if (query.trim().length >= 2) {
            onSearchChunks(query)
        } else {
            emptyList()
        }
    }

    val filteredDocs = remember(state.jdihDocuments, query, selectedType) {
        val q = query.trim().lowercase()
        state.jdihDocuments.filter { d ->
            val typeOk = selectedType == "ALL" || d.docType == selectedType
            val qOk = q.isEmpty() ||
                d.title.lowercase().contains(q) ||
                d.docNumber.lowercase().contains(q) ||
                d.tags.lowercase().contains(q) ||
                d.fullText.lowercase().contains(q)
            typeOk && qOk
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    enabled = !state.isBusy,
                    onClick = { filePicker.launch("*/*") },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Outlined.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Impor PDF/DOCX/Foto")
                }
                Button(
                    onClick = {
                        importedDraft = null
                        editingDoc = null
                        showEditorSheet = true
                    },
                    modifier = Modifier.weight(0.85f)
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Input Aturan")
                }
            }

            if (state.isBusy) {
                Spacer(Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text(state.busyLabel, style = MaterialTheme.typography.bodySmall)
                }
            }

            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Cari nomor peraturan, judul, atau isi pasal...") },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Outlined.Clear, contentDescription = "Bersihkan")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(
                        selected = selectedType == "ALL",
                        onClick = { selectedType = "ALL" },
                        label = { Text("Semua (${state.jdihDocuments.size})") }
                    )
                }
                items(JdihDocumentProcessor.DOC_TYPES) { t ->
                    FilterChip(
                        selected = selectedType == t,
                        onClick = { selectedType = t },
                        label = { Text(t) }
                    )
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (chunkHits.isNotEmpty()) {
                item(key = "pasal_hits_card") {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "Kutipan Pasal / Bagian Cocok (${chunkHits.size})",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            chunkHits.take(5).forEach { hit ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { viewingDoc = hit.document }
                                ) {
                                    Column(modifier = Modifier.padding(10.dp)) {
                                        Text(
                                            text = "${hit.document.docType} No. ${hit.document.docNumber}/${hit.document.docYear} · ${hit.chunk.heading}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = hit.chunk.content.take(220),
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 4,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (filteredDocs.isEmpty()) {
                item(key = "empty_jdih") {
                    CleanCard(modifier = Modifier.fillMaxWidth()) {
                        Text("Pustaka JDIH Masih Kosong", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Masukkan UU, PP, Perpres, Permen/Perban, SK, Surat Edaran, atau SOP kerja Anda lewat tombol Impor PDF/DOCX/Foto atau Input Aturan. Seluruh isi pasal otomatis terindeks dan langsung dikuasai oleh Work AI Agent.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                items(filteredDocs, key = { it.id }) { doc ->
                    val statusColor = when (doc.status) {
                        "Berlaku" -> Color(0xFF059669)
                        "Diubah" -> Color(0xFFD97706)
                        else -> Color(0xFFDC2626)
                    }
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .clickable { viewingDoc = doc }
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = buildString {
                                        append(doc.docType)
                                        if (doc.docNumber.isNotBlank()) append(" No. ${doc.docNumber}")
                                        append(" Tahun ${doc.docYear}")
                                    },
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = statusColor.copy(alpha = 0.14f)
                                ) {
                                    Text(
                                        text = doc.status,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = statusColor,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = doc.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            if (doc.tags.isNotBlank() || doc.fileName.isNotBlank()) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = listOfNotNull(
                                        doc.fileName.takeIf { it.isNotBlank() },
                                        doc.tags.takeIf { it.isNotBlank() }
                                    ).joinToString(" · "),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = doc.fullText.replace('\n', ' ').take(150),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }

    // Pembaca Dokumen JDIH Penuh
    viewingDoc?.let { doc ->
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { viewingDoc = null },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${doc.docType} No. ${doc.docNumber} Tahun ${doc.docYear}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Row {
                        TextButton(
                            onClick = {
                                editingDoc = doc
                                importedDraft = null
                                viewingDoc = null
                                showEditorSheet = true
                            }
                        ) { Text("Edit") }
                        TextButton(
                            onClick = {
                                onDeleteDocument(doc.id)
                                viewingDoc = null
                            }
                        ) { Text("Hapus", color = MaterialTheme.colorScheme.error) }
                    }
                }
                Text(doc.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(
                    text = "Status: ${doc.status}${if (doc.fileName.isNotBlank()) " · Berkas: ${doc.fileName}" else ""}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(doc.fullText, style = MaterialTheme.typography.bodyMedium)
                }
                Spacer(Modifier.height(14.dp))
            }
        }
    }

    // Editor / Input Dokumen JDIH
    if (showEditorSheet) {
        val ex = editingDoc
        val draft = importedDraft
        var docType by remember(ex, draft) { mutableStateOf(ex?.docType ?: JdihDocumentProcessor.DOC_TYPES.first()) }
        var docNumber by remember(ex, draft) { mutableStateOf(ex?.docNumber ?: "") }
        var docYearStr by remember(ex, draft) { mutableStateOf((ex?.docYear ?: LocalDate.now().year).toString()) }
        var title by remember(ex, draft) { mutableStateOf(ex?.title ?: draft?.suggestedTitle ?: "") }
        var status by remember(ex, draft) { mutableStateOf(ex?.status ?: "Berlaku") }
        var tags by remember(ex, draft) { mutableStateOf(ex?.tags ?: "") }
        val fileName = ex?.fileName ?: draft?.fileName.orEmpty()
        var fullText by remember(ex, draft) { mutableStateOf(ex?.fullText ?: draft?.extractedText ?: "") }

        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showEditorSheet = false },
            sheetState = sheetState,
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
                Text(
                    text = if (ex == null) "Tambah Dokumen JDIH" else "Edit Dokumen JDIH",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
                if (fileName.isNotBlank()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Description, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Sumber berkas: $fileName", style = MaterialTheme.typography.labelMedium)
                    }
                }

                Text("Jenis Dokumen / Peraturan", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    JdihDocumentProcessor.DOC_TYPES.forEach { t ->
                        FilterChip(
                            selected = docType == t,
                            onClick = { docType = t },
                            label = { Text(t) }
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = docNumber,
                        onValueChange = { docNumber = it },
                        label = { Text("Nomor (misal: 12)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = docYearStr,
                        onValueChange = { docYearStr = it.filter(Char::isDigit).take(4) },
                        label = { Text("Tahun") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Tentang / Judul Peraturan") },
                    modifier = Modifier.fillMaxWidth()
                )

                Text("Status Keberlakuan", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    JdihDocumentProcessor.DOC_STATUSES.forEach { st ->
                        FilterChip(
                            selected = status == st,
                            onClick = { status = st },
                            label = { Text(st) }
                        )
                    }
                }

                OutlinedTextField(
                    value = tags,
                    onValueChange = { tags = it },
                    label = { Text("Tag Topik (misal: kepegawaian, cuti, siber)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = fullText,
                    onValueChange = { fullText = it },
                    label = { Text("Isi Lengkap Peraturan / Pasal-Pasal") },
                    minLines = 7,
                    maxLines = 14,
                    modifier = Modifier.fillMaxWidth()
                )

                Button(
                    enabled = title.isNotBlank() && fullText.isNotBlank(),
                    onClick = {
                        onSaveDocument(
                            ex?.id,
                            docType,
                            docNumber,
                            docYearStr.toIntOrNull() ?: LocalDate.now().year,
                            title,
                            status,
                            tags,
                            fileName,
                            fullText
                        )
                        showEditorSheet = false
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Simpan & Indeks ke JDIH")
                }
                Spacer(Modifier.height(10.dp))
            }
        }
    }
}

// ============================================================================
// DIREKTORI DATA PEGAWAI (8 KOLOM PERSIS: NO, NAMA, KEDUDUKAN, KATEGORI, RUMPUN, TINGKAT, KEL UKER, STATUS)
// ============================================================================
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WorkEmployeesScreen(
    state: WorkOsUiState,
    onSaveEmployee: (WorkEmployeeEntity) -> Unit,
    onDeleteEmployee: (String) -> Unit,
    onClearAllEmployees: () -> Unit,
    onImportCsvUri: (Uri, replaceExisting: Boolean) -> Unit,
    onImportRawText: (String, replaceExisting: Boolean) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var selectedKelUker by remember { mutableStateOf("ALL") }
    var selectedKategori by remember { mutableStateOf("ALL") }
    var tableViewMode by remember { mutableStateOf(true) } // Default tampilan tabel 8 kolom sesuai Excel

    var editingEmp by remember { mutableStateOf<WorkEmployeeEntity?>(null) }
    var showEditDialog by remember { mutableStateOf(false) }
    var showImportDialog by remember { mutableStateOf(false) }
    var showClearAllDialog by remember { mutableStateOf(false) }

    val ukerOptions = remember(state.employees) {
        state.employees.map { it.kelUker.trim() }.filter { it.isNotBlank() }.distinct().sorted()
    }
    val kategoriOptions = remember(state.employees) {
        state.employees.map { it.kategori.trim() }.filter { it.isNotBlank() }.distinct().sorted()
    }

    val filtered = remember(state.employees, query, selectedKelUker, selectedKategori) {
        val q = query.trim().lowercase()
        state.employees.filter { e ->
            val ukerOk = selectedKelUker == "ALL" || e.kelUker.equals(selectedKelUker, ignoreCase = true)
            val katOk = selectedKategori == "ALL" || e.kategori.equals(selectedKategori, ignoreCase = true)
            val qOk = q.isEmpty() ||
                e.nama.lowercase().contains(q) ||
                e.kedudukan.lowercase().contains(q) ||
                e.kategori.lowercase().contains(q) ||
                e.rumpun.lowercase().contains(q) ||
                e.tingkat.lowercase().contains(q) ||
                e.kelUker.lowercase().contains(q) ||
                e.status.lowercase().contains(q) ||
                e.extraInfo.lowercase().contains(q)
            ukerOk && katOk && qOk
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = { showImportDialog = true },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Outlined.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Impor CSV / Excel")
                }
                Button(
                    onClick = {
                        editingEmp = null
                        showEditDialog = true
                    },
                    modifier = Modifier.weight(0.85f)
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Pegawai")
                }
                IconButton(onClick = { tableViewMode = !tableViewMode }) {
                    Icon(
                        imageVector = if (tableViewMode) Icons.Outlined.ViewAgenda else Icons.Outlined.GridOn,
                        contentDescription = "Ganti Tampilan Tabel / Kartu"
                    )
                }
                if (state.employees.isNotEmpty()) {
                    IconButton(onClick = { showClearAllDialog = true }) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteSweep,
                            contentDescription = "Hapus Semua Pegawai",
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Cari Nama, Kedudukan, Rumpun, Kel Uker, Status...") },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Outlined.Clear, contentDescription = "Bersihkan")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )

            if (ukerOptions.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item {
                        FilterChip(
                            selected = selectedKelUker == "ALL",
                            onClick = { selectedKelUker = "ALL" },
                            label = { Text("Semua Uker (${state.employees.size})") }
                        )
                    }
                    items(ukerOptions) { uk ->
                        FilterChip(
                            selected = selectedKelUker == uk,
                            onClick = { selectedKelUker = uk },
                            label = { Text(uk) }
                        )
                    }
                }
            }
            if (kategoriOptions.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item {
                        FilterChip(
                            selected = selectedKategori == "ALL",
                            onClick = { selectedKategori = "ALL" },
                            label = { Text("Semua Kategori") }
                        )
                    }
                    items(kategoriOptions) { kat ->
                        FilterChip(
                            selected = selectedKategori == kat,
                            onClick = { selectedKategori = kat },
                            label = { Text(kat) }
                        )
                    }
                }
            }
        }

        if (filtered.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                contentAlignment = Alignment.TopCenter
            ) {
                CleanCard(modifier = Modifier.fillMaxWidth()) {
                    Text("Belum Ada Data Pegawai", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Ketuk 'Impor CSV / Excel' untuk mengunggah file CSV atau copy-paste langsung tabel Excel (NO, NAMA, KEDUDUKAN, KATEGORI, RUMPUN, TINGKAT, KEL UKER, STATUS).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else if (tableViewMode) {
            // Tampilan Tabel Spreadsheet 8 Kolom (Geser Horizontal + Ketuk Baris untuk Detail/Edit)
            val hScroll = rememberScrollState()
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp)
                    .horizontalScroll(hScroll)
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp)
                ) {
                    Row(modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp)) {
                        TableCell("NO", 48.dp, bold = true)
                        TableCell("NAMA", 210.dp, bold = true)
                        TableCell("KEDUDUKAN", 130.dp, bold = true)
                        TableCell("KATEGORI", 115.dp, bold = true)
                        TableCell("RUMPUN", 170.dp, bold = true)
                        TableCell("TINGKAT", 95.dp, bold = true)
                        TableCell("KEL UKER", 125.dp, bold = true)
                        TableCell("STATUS", 115.dp, bold = true)
                    }
                }
                LazyColumn(
                    contentPadding = PaddingValues(bottom = 96.dp)
                ) {
                    items(filtered, key = { it.id }) { emp ->
                        Column(
                            modifier = Modifier
                                .background(MaterialTheme.colorScheme.surface)
                                .clickable {
                                    editingEmp = emp
                                    showEditDialog = true
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TableCell(emp.orderNo.toString(), 48.dp)
                                TableCell(emp.nama, 210.dp, bold = true)
                                TableCell(emp.kedudukan.ifBlank { "-" }, 130.dp)
                                TableCell(emp.kategori.ifBlank { "-" }, 115.dp)
                                TableCell(emp.rumpun.ifBlank { "-" }, 170.dp)
                                TableCell(emp.tingkat.ifBlank { "-" }, 95.dp)
                                TableCell(emp.kelUker.ifBlank { "-" }, 125.dp)
                                TableCell(emp.status.ifBlank { "-" }, 115.dp)
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }
        } else {
            // Tampilan Kartu Mobile
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(filtered, key = { it.id }) { emp ->
                    CleanCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                editingEmp = emp
                                showEditDialog = true
                            }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${emp.orderNo}. ${emp.nama}",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f)
                            )
                            if (emp.status.isNotBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.secondaryContainer
                                ) {
                                    Text(
                                        text = emp.status,
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Kedudukan: ${emp.kedudukan.ifBlank { "-" }} · Kategori: ${emp.kategori.ifBlank { "-" }}",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            text = "Rumpun: ${emp.rumpun.ifBlank { "-" }} · Tingkat: ${emp.tingkat.ifBlank { "-" }} · Kel Uker: ${emp.kelUker.ifBlank { "-" }}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    // Dialog Tambah / Edit Pegawai (8 Kolom Persis)
    if (showEditDialog) {
        val ex = editingEmp
        var noStr by remember(ex) {
            mutableStateOf((ex?.orderNo ?: ((state.employees.maxOfOrNull { it.orderNo } ?: 0) + 1)).toString())
        }
        var nama by remember(ex) { mutableStateOf(ex?.nama ?: "") }
        var kedudukan by remember(ex) { mutableStateOf(ex?.kedudukan ?: "") }
        var kategori by remember(ex) { mutableStateOf(ex?.kategori ?: "") }
        var rumpun by remember(ex) { mutableStateOf(ex?.rumpun ?: "") }
        var tingkat by remember(ex) { mutableStateOf(ex?.tingkat ?: "") }
        var kelUker by remember(ex) { mutableStateOf(ex?.kelUker ?: "") }
        var status by remember(ex) { mutableStateOf(ex?.status ?: "") }
        var extraInfo by remember(ex) { mutableStateOf(ex?.extraInfo ?: "") }

        AlertDialog(
            onDismissRequest = { showEditDialog = false },
            title = { Text(if (ex == null) "Tambah Data Pegawai" else "Detail / Edit Pegawai") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = noStr,
                            onValueChange = { noStr = it.filter(Char::isDigit).take(6) },
                            label = { Text("NO") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(0.45f)
                        )
                        OutlinedTextField(
                            value = status,
                            onValueChange = { status = it },
                            label = { Text("STATUS") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    OutlinedTextField(value = nama, onValueChange = { nama = it }, label = { Text("NAMA") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = kedudukan, onValueChange = { kedudukan = it }, label = { Text("KEDUDUKAN") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = kategori, onValueChange = { kategori = it }, label = { Text("KATEGORI") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = tingkat, onValueChange = { tingkat = it }, label = { Text("TINGKAT") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    OutlinedTextField(value = rumpun, onValueChange = { rumpun = it }, label = { Text("RUMPUN") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = kelUker, onValueChange = { kelUker = it }, label = { Text("KEL UKER") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = extraInfo, onValueChange = { extraInfo = it }, label = { Text("Catatan / Info Tambahan (opsional)") }, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(
                    enabled = nama.isNotBlank(),
                    onClick = {
                        onSaveEmployee(
                            WorkEmployeeEntity(
                                id = ex?.id ?: UUID.randomUUID().toString(),
                                orderNo = noStr.toIntOrNull() ?: 1,
                                nama = nama.trim(),
                                kedudukan = kedudukan.trim(),
                                kategori = kategori.trim(),
                                rumpun = rumpun.trim(),
                                tingkat = tingkat.trim(),
                                kelUker = kelUker.trim(),
                                status = status.trim(),
                                extraInfo = extraInfo.trim()
                            )
                        )
                        showEditDialog = false
                    }
                ) { Text("Simpan") }
            },
            dismissButton = {
                Row {
                    if (ex != null) {
                        TextButton(
                            onClick = {
                                onDeleteEmployee(ex.id)
                                showEditDialog = false
                            }
                        ) { Text("Hapus", color = MaterialTheme.colorScheme.error) }
                    }
                    TextButton(onClick = { showEditDialog = false }) { Text("Batal") }
                }
            }
        )
    }

    // Dialog Konfirmasi Hapus Semua Pegawai
    if (showClearAllDialog) {
        AlertDialog(
            onDismissRequest = { showClearAllDialog = false },
            title = { Text("Hapus Semua Data Pegawai?") },
            text = {
                Text(
                    "Menghapus seluruh ${state.employees.size} baris data pegawai saat ini agar Anda dapat mengimpor ulang file Excel (.xlsx) atau CSV yang bersih."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onClearAllEmployees()
                        showClearAllDialog = false
                    }
                ) { Text("Hapus Semua") }
            },
            dismissButton = {
                TextButton(onClick = { showClearAllDialog = false }) { Text("Batal") }
            }
        )
    }

    // Dialog Impor Excel (.xlsx) / CSV atau Paste Tabel Excel Langsung
    if (showImportDialog) {
        var pastedText by remember { mutableStateOf("") }
        var replaceExisting by remember { mutableStateOf(state.employees.isNotEmpty()) }
        val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri != null) {
                onImportCsvUri(uri, replaceExisting)
                showImportDialog = false
            }
        }
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = { Text("Impor Data Pegawai (Excel / CSV)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Mendukung file Excel (.xlsx) maupun CSV langsung dari HP, atau copy-paste tabel Excel. Kolom otomatis: NO, NAMA, KEDUDUKAN, KATEGORI, RUMPUN, TINGKAT, KEL UKER, STATUS.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = replaceExisting, onCheckedChange = { replaceExisting = it })
                        Text("Ganti (timpa) seluruh daftar pegawai lama", style = MaterialTheme.typography.bodySmall)
                    }
                    OutlinedButton(
                        onClick = { filePicker.launch("*/*") },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Outlined.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Pilih File Excel (.xlsx) / CSV")
                    }
                    OutlinedTextField(
                        value = pastedText,
                        onValueChange = { pastedText = it },
                        label = { Text("Atau Paste Baris Tabel Excel di Sini") },
                        minLines = 4,
                        maxLines = 8,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = pastedText.isNotBlank(),
                    onClick = {
                        onImportRawText(pastedText, replaceExisting)
                        showImportDialog = false
                    }
                ) { Text("Impor Teks") }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false }) { Text("Tutup") }
            }
        )
    }
}

@Composable
private fun TableCell(text: String, width: Dp, bold: Boolean = false) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .width(width)
            .padding(horizontal = 6.dp)
    )
}
