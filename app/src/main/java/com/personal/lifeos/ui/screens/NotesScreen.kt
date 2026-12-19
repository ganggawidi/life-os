package com.personal.lifeos.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.personal.lifeos.data.local.NoteEntity
import com.personal.lifeos.ui.ProductivityUiState
import com.personal.lifeos.ui.components.CleanCard
import com.personal.lifeos.ui.util.Formatters

val DEFAULT_NOTE_FOLDERS = listOf("Pribadi", "Kerjaan", "Rapat", "Ide", "Data Penting")

@Composable
fun NotesScreen(
    state: ProductivityUiState,
    onSearchChange: (String) -> Unit,
    onSelectFolder: (String) -> Unit,
    onEditNote: (NoteEntity) -> Unit,
    onTogglePin: (NoteEntity) -> Unit,
    onConvertToTodo: (NoteEntity) -> Unit,
    onToggleChecklistLine: (NoteEntity, Int) -> Unit = { _, _ -> }
) {
    val context = LocalContext.current
    val folderChips = remember(state.allNotes) {
        val custom = state.allNotes.map { it.folder }.filter { it.isNotBlank() }
        listOf("ALL" to "Semua", "PINNED" to "Dipin") +
            (DEFAULT_NOTE_FOLDERS + custom).distinct().map { it to it }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
            OutlinedTextField(
                value = state.noteSearchQuery,
                onValueChange = onSearchChange,
                placeholder = { Text("Cari catatan rapat, ide, atau nomor penting...") },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                trailingIcon = {
                    if (state.noteSearchQuery.isNotEmpty()) {
                        IconButton(onClick = { onSearchChange("") }) {
                            Icon(Icons.Outlined.Clear, contentDescription = "Bersihkan")
                        }
                    }
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(folderChips) { (key, label) ->
                    FilterChip(
                        selected = state.noteFolderFilter == key,
                        onClick = { onSelectFolder(key) },
                        label = { Text(label) }
                    )
                }
            }
        }

        if (state.visibleNotes.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxSize().padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text("Belum Ada Catatan", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Ketuk tombol + di kanan bawah untuk menyimpan catatan rapat, ide, atau data penting (tersinkron ke Web).",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(state.visibleNotes, key = { it.id }) { note ->
                    CleanCard(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { onEditNote(note) }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = (if (note.isPinned) "[Pin] " else "") + note.title,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = { onTogglePin(note) }) {
                                Icon(
                                    imageVector = Icons.Outlined.PushPin,
                                    contentDescription = "Pin",
                                    tint = if (note.isPinned) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                        }

                        if (note.content.isNotBlank()) {
                            val noteLines = note.content.lines()
                            val hasChecklist = noteLines.any {
                                val t = it.trimStart()
                                t.startsWith("- [ ] ") || t.startsWith("- [x] ", ignoreCase = true) ||
                                    t.startsWith("[ ] ") || t.startsWith("[x] ", ignoreCase = true)
                            }
                            if (hasChecklist) {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    noteLines.take(6).forEachIndexed { lineIdx, line ->
                                        val tr = line.trimStart()
                                        val isUnchecked = tr.startsWith("- [ ] ") || tr.startsWith("[ ] ")
                                        val isChecked = tr.startsWith("- [x] ", ignoreCase = true) || tr.startsWith("[x] ", ignoreCase = true)
                                        if (isUnchecked || isChecked) {
                                            val labelText = tr
                                                .removePrefix("- [ ] ")
                                                .removePrefix("- [x] ")
                                                .removePrefix("- [X] ")
                                                .removePrefix("[ ] ")
                                                .removePrefix("[x] ")
                                                .removePrefix("[X] ")
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Checkbox(
                                                    checked = isChecked,
                                                    onCheckedChange = { onToggleChecklistLine(note, lineIdx) }
                                                )
                                                Text(
                                                    text = labelText,
                                                    style = MaterialTheme.typography.bodyMedium.copy(
                                                        textDecoration = if (isChecked) TextDecoration.LineThrough else null
                                                    ),
                                                    color = if (isChecked) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
                                                )
                                            }
                                        } else if (tr.isNotBlank()) {
                                            Text(
                                                text = tr,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            } else {
                                Text(
                                    text = note.content,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${note.folder} · ${Formatters.dateTime(note.updatedAtEpochMs)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    cm?.setPrimaryClip(ClipData.newPlainText(note.title, note.content.ifBlank { note.title }))
                                    Toast.makeText(context, "Isi catatan disalin", Toast.LENGTH_SHORT).show()
                                }
                            ) {
                                Text("Salin")
                            }
                            TextButton(onClick = { onConvertToTodo(note) }) {
                                Text("-> To-Do")
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun NoteEditorSheet(
    existing: NoteEntity?,
    onDismiss: () -> Unit,
    onSave: (existingId: String?, title: String, content: String, folder: String, isPinned: Boolean) -> Unit,
    onDelete: (String) -> Unit
) {
    var title by remember(existing) { mutableStateOf(existing?.title ?: "") }
    var content by remember(existing) { mutableStateOf(existing?.content ?: "") }
    var folder by remember(existing) { mutableStateOf(existing?.folder ?: "Pribadi") }
    var isPinned by remember(existing) { mutableStateOf(existing?.isPinned ?: false) }
    var confirmDelete by remember { mutableStateOf(false) }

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
            Text(
                text = if (existing == null) "Catatan Baru" else "Edit Catatan",
                style = MaterialTheme.typography.titleLarge
            )

            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Judul Catatan") },
                placeholder = { Text("Misal: Notulen Rapat / Nomor Dokumen") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Text(
                text = "Folder",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                DEFAULT_NOTE_FOLDERS.forEach { f ->
                    FilterChip(
                        selected = folder == f,
                        onClick = { folder = f },
                        label = { Text(f) }
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Sematkan di Paling Atas (Pin)", style = MaterialTheme.typography.bodyMedium)
                Switch(checked = isPinned, onCheckedChange = { isPinned = it })
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        val prefix = if (content.isEmpty() || content.endsWith("\n")) "- [ ] " else "\n- [ ] "
                        content += prefix
                    }
                ) {
                    Text("+ Checklist")
                }
                OutlinedButton(
                    onClick = {
                        val prefix = if (content.isEmpty() || content.endsWith("\n")) "• " else "\n• "
                        content += prefix
                    }
                ) {
                    Text("+ Poin Bullet")
                }
            }

            OutlinedTextField(
                value = content,
                onValueChange = { content = it },
                label = { Text("Isi Catatan") },
                minLines = 6,
                maxLines = 14,
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (existing != null) {
                    OutlinedButton(
                        onClick = {
                            if (!confirmDelete) {
                                confirmDelete = true
                            } else {
                                onDelete(existing.id)
                                onDismiss()
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = if (!confirmDelete) "Hapus" else "Yakin Hapus?",
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                } else {
                    TextButton(onClick = onDismiss, modifier = Modifier.weight(1f)) {
                        Text("Batal")
                    }
                }

                Button(
                    enabled = title.isNotBlank() || content.isNotBlank(),
                    onClick = {
                        onSave(existing?.id, title, content, folder, isPinned)
                        onDismiss()
                    },
                    modifier = Modifier.weight(1.4f)
                ) {
                    Text("Simpan Catatan")
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
