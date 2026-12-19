package com.personal.lifeos.sync

import android.content.Context
import android.content.SharedPreferences

data class PendingDeletion(
    val table: String,
    val recordId: String,
    val deletedAtMs: Long
) {
    fun encode(): String = "$table|$recordId|$deletedAtMs"

    companion object {
        fun decode(raw: String): PendingDeletion? {
            val parts = raw.split('|')
            if (parts.size != 3) return null
            val ts = parts[2].toLongOrNull() ?: return null
            if (parts[0].isBlank() || parts[1].isBlank()) return null
            return PendingDeletion(table = parts[0], recordId = parts[1], deletedAtMs = ts)
        }
    }
}

object SyncTombstoneTracker {
    private const val PREF_FILE = "life_os_sync_tombstones"
    private const val KEY_SET = "pending_deletions"

    @Volatile
    private var appContext: Context? = null

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    private fun prefs(): SharedPreferences? {
        return appContext?.getSharedPreferences(PREF_FILE, Context.MODE_PRIVATE)
    }

    @Synchronized
    fun recordDeletion(table: String, recordId: String, deletedAtMs: Long = System.currentTimeMillis()) {
        val p = prefs() ?: return
        val existing = p.getStringSet(KEY_SET, emptySet()).orEmpty()
            .filterNot { it.startsWith("$table|$recordId|") }
            .toMutableSet()
        existing.add(PendingDeletion(table, recordId, deletedAtMs).encode())
        p.edit().putStringSet(KEY_SET, existing).apply()
        triggerBackgroundSync()
    }

    fun notifyMutation() {
        triggerBackgroundSync()
    }

    private fun triggerBackgroundSync() {
        val ctx = appContext ?: return
        SupabaseSyncWorker.enqueueDebouncedOneShot(ctx)
        com.personal.lifeos.widget.LifeOsWidgetProvider.refreshAll(ctx)
    }

    @Synchronized
    fun getPendingDeletions(): List<PendingDeletion> {
        val p = prefs() ?: return emptyList()
        return p.getStringSet(KEY_SET, emptySet()).orEmpty()
            .mapNotNull { PendingDeletion.decode(it) }
            .sortedBy { it.deletedAtMs }
    }

    @Synchronized
    fun removeCompleted(item: PendingDeletion) {
        val p = prefs() ?: return
        val next = p.getStringSet(KEY_SET, emptySet()).orEmpty()
            .filterNot { it.startsWith("${item.table}|${item.recordId}|") }
            .toSet()
        p.edit().putStringSet(KEY_SET, next).apply()
    }
}
