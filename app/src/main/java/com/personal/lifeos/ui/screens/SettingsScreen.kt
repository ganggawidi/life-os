package com.personal.lifeos.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.personal.lifeos.data.local.ThemeModePref
import com.personal.lifeos.ui.FinanceUiState
import com.personal.lifeos.ui.components.CleanCard

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    state: FinanceUiState,
    isNotificationListenerActive: Boolean,
    isPostNotificationsGranted: Boolean,
    onOpenNotificationAccessSettings: () -> Unit,
    onRequestPostNotificationPermission: () -> Unit,
    onSimulateAutoNotification: () -> Unit,
    onImportNotionCsvClick: () -> Unit,
    onExportBackupCsvClick: () -> Unit,
    onThemeChange: (ThemeModePref) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Auto-Notification Engine Setup
        item {
            CleanCard(modifier = Modifier.fillMaxWidth()) {
                Text("Auto-Notifikasi 8 Bank & E-Wallet", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Status Akses Notifikasi: ${if (isNotificationListenerActive) "Aktif" else "Belum Aktif"}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Panduan Samsung (Android 13+): Jika tombol izin berwarna abu-abu, buka Pengaturan HP -> Aplikasi -> Life OS -> ketuk titik tiga di pojok kanan atas -> pilih 'Izinkan pengaturan yang dibatasi', lalu aktifkan Akses Notifikasi.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = onOpenNotificationAccessSettings,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (isNotificationListenerActive) "Pengaturan Izin" else "Aktifkan Izin")
                    }
                    OutlinedButton(
                        onClick = onSimulateAutoNotification,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Uji Simulasi")
                    }
                }
                if (!isPostNotificationsGranted) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = onRequestPostNotificationPermission,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Izinkan Notifikasi Konfirmasi Life OS")
                    }
                }
            }
        }

        // 2. Data Notion & Backup CSV
        item {
            CleanCard(modifier = Modifier.fillMaxWidth()) {
                Text("Migrasi Notion & Cadangan Data", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Seluruh data disimpan secara Offline-First di database SQLite HP Anda (${state.allTransactions.size} transaksi tersimpan).",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = onImportNotionCsvClick,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Import CSV Notion")
                    }
                    OutlinedButton(
                        onClick = onExportBackupCsvClick,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Export CSV")
                    }
                }
            }
        }

        // 3. Appearance / Theme
        item {
            CleanCard(modifier = Modifier.fillMaxWidth()) {
                Text("Tampilan", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Mengikuti tema sistem HP secara default.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                val modes = listOf(
                    ThemeModePref.SYSTEM to "Sistem",
                    ThemeModePref.LIGHT to "Terang",
                    ThemeModePref.DARK to "Gelap"
                )
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    modes.forEachIndexed { index, (mode, label) ->
                        SegmentedButton(
                            selected = state.themeMode == mode,
                            onClick = { onThemeChange(mode) },
                            shape = SegmentedButtonDefaults.itemShape(index, modes.size)
                        ) {
                            Text(label)
                        }
                    }
                }
            }
        }

        // 4. Milestone Status
        item {
            CleanCard(modifier = Modifier.fillMaxWidth()) {
                Text("Life OS · Milestone 1 (Fondasi & Keuangan)", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Milestone berikutnya yang telah terjadwal di Blueprint:\n• Milestone 2: Kalender (2-Arah Google Calendar), Reminder & To-Do List\n• Milestone 3: Gym Goals (Workout, Progressive Overload & Body Tracker)\n• Milestone 4: Scanner Struk (Pecah Item) & Personal AI\n• Milestone 5: Sinkronisasi Cloud Supabase & Web Dashboard",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
