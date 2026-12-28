package com.personal.lifeos.work

import com.personal.lifeos.LifeOsApp
import com.personal.lifeos.ui.util.Formatters
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class NotionSyncSummary(
    val pulledTasks: Int,
    val pushedTasks: Int,
    val pulledNotes: Int,
    val pushedNotes: Int,
    val pushedReminders: Int,
    val message: String
)

object NotionSyncManager {

    private const val NOTION_API_BASE = "https://api.notion.com/v1"
    private const val NOTION_VERSION = "2022-06-28"

    private data class NotionDbSchema(
        val titleProp: String,
        val checkboxProp: String?,
        val dateProp: String?
    )

    suspend fun syncAll(app: LifeOsApp): Result<NotionSyncSummary> = withContext(Dispatchers.IO) {
        runCatching {
            val prefs = app.preferences
            val token = prefs.getNotionToken().trim()
            val tasksDbId = prefs.getNotionTasksDbId().trim()
            val notesDbId = prefs.getNotionNotesDbId().trim()

            require(token.isNotBlank()) {
                "Token Integrasi Notion belum diisi. Buka Pengaturan Work OS untuk menempelkan Internal Integration Secret (ntn_...)."
            }
            require(tasksDbId.isNotBlank() || notesDbId.isNotBlank()) {
                "Isi minimal satu Database ID Notion (Database Tugas atau Database Catatan)."
            }

            val workDao = app.database.workDao()
            val prodDao = app.database.productivityDao()
            var pulledTasks = 0
            var pushedTasks = 0
            var pulledNotes = 0
            var pushedNotes = 0
            var pushedReminders = 0

            // 1. Sinkronisasi 2-Arah: To-Do List & Reminder <-> Notion Tasks Database
            if (tasksDbId.isNotBlank()) {
                val schema = inspectDatabaseSchema(token, tasksDbId)
                val pages = queryDatabasePages(token, tasksDbId)
                val existingLinks = workDao.getAllNotionLinksSnapshot().associateBy { it.id }.toMutableMap()
                val linkByPage = existingLinks.values.associateBy { it.notionPageId }.toMutableMap()

                // A. Pull dari Notion ke lokal
                for (page in pages) {
                    val pageId = page.optString("id").replace("-", "")
                    if (pageId.isBlank()) continue
                    val props = page.optJSONObject("properties") ?: continue
                    val title = extractTitleText(props.optJSONObject(schema.titleProp)).trim()
                    if (title.isBlank() || title.startsWith("[Reminder]")) continue

                    val isDone = schema.checkboxProp?.let {
                        props.optJSONObject(it)?.optBoolean("checkbox", false)
                    } ?: false
                    val dueMs = schema.dateProp?.let {
                        parseNotionIsoDate(props.optJSONObject(it)?.optJSONObject("date")?.optString("start"))
                    }

                    val existingLink = linkByPage[pageId]
                    if (existingLink == null) {
                        val saved = app.productivityRepository.saveTodo(
                            title = title,
                            project = "Notion",
                            dueDateEpochMs = dueMs
                        )
                        if (isDone) {
                            app.productivityRepository.toggleTodoCompleted(saved)
                        }
                        val link = NotionSyncLinkEntity(
                            id = "todos:${saved.id}",
                            localTable = "todos",
                            localId = saved.id,
                            notionPageId = pageId
                        )
                        workDao.upsertNotionLink(link)
                        existingLinks[link.id] = link
                        linkByPage[pageId] = link
                        pulledTasks++
                    } else if (existingLink.localTable == "todos") {
                        val localTodo = prodDao.getTodoById(existingLink.localId)
                        if (localTodo != null && (localTodo.title != title || localTodo.isCompleted != isDone)) {
                            prodDao.upsertTodo(
                                localTodo.copy(
                                    title = title,
                                    isCompleted = isDone,
                                    dueDateEpochMs = dueMs ?: localTodo.dueDateEpochMs
                                )
                            )
                        }
                    }
                }

                // B. Push To-Do lokal yang belum ada di Notion / berubah status
                val allTodos = prodDao.getAllTodosSnapshot()
                for (todo in allTodos) {
                    val linkKey = "todos:${todo.id}"
                    val link = existingLinks[linkKey]
                    val propsPayload = buildTaskProperties(
                        schema = schema,
                        title = todo.title,
                        isCompleted = todo.isCompleted,
                        dueEpochMs = todo.dueDateEpochMs
                    )
                    if (link == null) {
                        val createdPageId = createDatabasePage(token, tasksDbId, propsPayload, emptyList())
                        if (createdPageId.isNotBlank()) {
                            workDao.upsertNotionLink(
                                NotionSyncLinkEntity(
                                    id = linkKey,
                                    localTable = "todos",
                                    localId = todo.id,
                                    notionPageId = createdPageId.replace("-", "")
                                )
                            )
                            pushedTasks++
                        }
                    } else if (todo.createdAt > link.lastSyncedAtMs || (todo.completedAt ?: 0L) > link.lastSyncedAtMs) {
                        runCatching {
                            patchPageProperties(token, link.notionPageId, propsPayload)
                            workDao.upsertNotionLink(link.copy(lastSyncedAtMs = System.currentTimeMillis()))
                            pushedTasks++
                        }
                    }
                }

                // C. Push Reminder Kerja (non-tagihan pribadi) ke Notion Tasks Database
                val workReminders = prodDao.getAllRemindersSnapshot().filter { !it.isBill }
                for (rem in workReminders) {
                    val linkKey = "reminders:${rem.id}"
                    if (existingLinks.containsKey(linkKey)) continue
                    val propsPayload = buildTaskProperties(
                        schema = schema,
                        title = "[Reminder] ${rem.title}",
                        isCompleted = rem.isCompleted,
                        dueEpochMs = rem.triggerAtEpochMs
                    )
                    val createdPageId = createDatabasePage(token, tasksDbId, propsPayload, listOf(rem.notes).filter { it.isNotBlank() })
                    if (createdPageId.isNotBlank()) {
                        workDao.upsertNotionLink(
                            NotionSyncLinkEntity(
                                id = linkKey,
                                localTable = "reminders",
                                localId = rem.id,
                                notionPageId = createdPageId.replace("-", "")
                            )
                        )
                        pushedReminders++
                    }
                }
            }

            // 2. Sinkronisasi 2-Arah: Note Taker <-> Notion Notes Database
            if (notesDbId.isNotBlank()) {
                val schema = inspectDatabaseSchema(token, notesDbId)
                val pages = queryDatabasePages(token, notesDbId)
                val existingLinks = workDao.getAllNotionLinksSnapshot().associateBy { it.id }.toMutableMap()
                val linkByPage = existingLinks.values.associateBy { it.notionPageId }.toMutableMap()

                for (page in pages) {
                    val rawPageId = page.optString("id")
                    val pageId = rawPageId.replace("-", "")
                    if (pageId.isBlank() || linkByPage.containsKey(pageId)) continue

                    val props = page.optJSONObject("properties") ?: continue
                    val title = extractTitleText(props.optJSONObject(schema.titleProp)).trim()
                    if (title.isBlank()) continue

                    val content = fetchPageBlocksMarkdown(token, rawPageId).ifBlank { "(Catatan dari Notion)" }
                    val savedNote = app.productivityRepository.saveNote(
                        title = title,
                        content = content,
                        folder = "Kerjaan"
                    )
                    val link = NotionSyncLinkEntity(
                        id = "notes:${savedNote.id}",
                        localTable = "notes",
                        localId = savedNote.id,
                        notionPageId = pageId
                    )
                    workDao.upsertNotionLink(link)
                    existingLinks[link.id] = link
                    linkByPage[pageId] = link
                    pulledNotes++
                }

                val allNotes = prodDao.getAllNotesSnapshot()
                for (note in allNotes) {
                    val linkKey = "notes:${note.id}"
                    if (existingLinks.containsKey(linkKey)) continue
                    val propsPayload = JSONObject().put(
                        schema.titleProp,
                        JSONObject().put(
                            "title",
                            JSONArray().put(
                                JSONObject().put("text", JSONObject().put("content", note.title.take(180)))
                            )
                        )
                    )
                    val paragraphs = note.content.chunked(1800).take(20)
                    val createdPageId = createDatabasePage(token, notesDbId, propsPayload, paragraphs)
                    if (createdPageId.isNotBlank()) {
                        workDao.upsertNotionLink(
                            NotionSyncLinkEntity(
                                id = linkKey,
                                localTable = "notes",
                                localId = note.id,
                                notionPageId = createdPageId.replace("-", "")
                            )
                        )
                        pushedNotes++
                    }
                }
            }

            val stamp = Formatters.timeOnly(System.currentTimeMillis())
            val msg = "Sinkron Notion ($stamp): Tarik $pulledTasks tugas/$pulledNotes note · Kirim $pushedTasks tugas, $pushedNotes note, $pushedReminders reminder."
            prefs.setLastNotionSyncStatus(msg)
            NotionSyncSummary(
                pulledTasks = pulledTasks,
                pushedTasks = pushedTasks,
                pulledNotes = pulledNotes,
                pushedNotes = pushedNotes,
                pushedReminders = pushedReminders,
                message = msg
            )
        }
    }

    private fun inspectDatabaseSchema(token: String, dbId: String): NotionDbSchema {
        val obj = requestNotion(token, "GET", "/databases/${formatUuidIf32(dbId)}", null)
        val props = obj.optJSONObject("properties") ?: error("Properti database Notion tidak ditemukan.")
        var titleProp = "Name"
        var checkboxProp: String? = null
        var dateProp: String? = null

        val keys = props.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val p = props.optJSONObject(k) ?: continue
            when (p.optString("type")) {
                "title" -> titleProp = k
                "checkbox" -> if (checkboxProp == null) checkboxProp = k
                "date" -> if (dateProp == null) dateProp = k
            }
        }
        return NotionDbSchema(titleProp, checkboxProp, dateProp)
    }

    private fun queryDatabasePages(token: String, dbId: String): List<JSONObject> {
        val body = JSONObject().put("page_size", 40)
        val resp = requestNotion(token, "POST", "/databases/${formatUuidIf32(dbId)}/query", body)
        val arr = resp.optJSONArray("results") ?: JSONArray()
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
    }

    private fun fetchPageBlocksMarkdown(token: String, pageId: String): String {
        val resp = runCatching {
            requestNotion(token, "GET", "/blocks/${formatUuidIf32(pageId)}/children?page_size=50", null)
        }.getOrNull() ?: return ""
        val arr = resp.optJSONArray("results") ?: return ""
        val lines = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val blk = arr.optJSONObject(i) ?: continue
            val type = blk.optString("type")
            val contentObj = blk.optJSONObject(type) ?: continue
            val rich = contentObj.optJSONArray("rich_text") ?: continue
            val txt = buildString {
                for (j in 0 until rich.length()) {
                    append(rich.optJSONObject(j)?.optString("plain_text", "").orEmpty())
                }
            }.trim()
            if (txt.isEmpty()) continue
            val prefix = when (type) {
                "to_do" -> if (contentObj.optBoolean("checked")) "- [x] " else "- [ ] "
                "bulleted_list_item" -> "- "
                "numbered_list_item" -> "${i + 1}. "
                "heading_1", "heading_2", "heading_3" -> "## "
                else -> ""
            }
            lines.add("$prefix$txt")
        }
        return lines.joinToString("\n")
    }

    private fun createDatabasePage(
        token: String,
        dbId: String,
        properties: JSONObject,
        paragraphChunks: List<String>
    ): String {
        val children = JSONArray()
        paragraphChunks.filter { it.isNotBlank() }.forEach { chunk ->
            children.put(
                JSONObject()
                    .put("object", "block")
                    .put("type", "paragraph")
                    .put(
                        "paragraph",
                        JSONObject().put(
                            "rich_text",
                            JSONArray().put(
                                JSONObject().put("type", "text").put("text", JSONObject().put("content", chunk))
                            )
                        )
                    )
            )
        }
        val body = JSONObject()
            .put("parent", JSONObject().put("database_id", formatUuidIf32(dbId)))
            .put("properties", properties)
        if (children.length() > 0) {
            body.put("children", children)
        }
        val resp = requestNotion(token, "POST", "/pages", body)
        return resp.optString("id", "")
    }

    private fun patchPageProperties(token: String, pageId: String, properties: JSONObject) {
        val body = JSONObject().put("properties", properties)
        requestNotion(token, "PATCH", "/pages/${formatUuidIf32(pageId)}", body)
    }

    private fun buildTaskProperties(
        schema: NotionDbSchema,
        title: String,
        isCompleted: Boolean,
        dueEpochMs: Long?
    ): JSONObject {
        val props = JSONObject()
        props.put(
            schema.titleProp,
            JSONObject().put(
                "title",
                JSONArray().put(
                    JSONObject().put("text", JSONObject().put("content", title.take(180)))
                )
            )
        )
        schema.checkboxProp?.let { cb ->
            props.put(cb, JSONObject().put("checkbox", isCompleted))
        }
        if (schema.dateProp != null && dueEpochMs != null && dueEpochMs > 0L) {
            val isoDate = Instant.ofEpochMilli(dueEpochMs)
                .atZone(ZoneId.systemDefault())
                .toLocalDate()
                .format(DateTimeFormatter.ISO_LOCAL_DATE)
            props.put(schema.dateProp, JSONObject().put("date", JSONObject().put("start", isoDate)))
        }
        return props
    }

    private fun extractTitleText(titlePropObj: JSONObject?): String {
        val arr = titlePropObj?.optJSONArray("title") ?: return ""
        return buildString {
            for (i in 0 until arr.length()) {
                append(arr.optJSONObject(i)?.optString("plain_text", "").orEmpty())
            }
        }
    }

    private fun parseNotionIsoDate(iso: String?): Long? {
        if (iso.isNullOrBlank()) return null
        return runCatching {
            val d = LocalDate.parse(iso.take(10))
            d.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        }.getOrNull()
    }

    internal fun formatUuidIf32(raw: String): String {
        val clean = raw.trim().replace("-", "")
        if (clean.length != 32) return raw.trim()
        return "${clean.substring(0, 8)}-${clean.substring(8, 12)}-${clean.substring(12, 16)}-${clean.substring(16, 20)}-${clean.substring(20, 32)}"
    }

    private fun requestNotion(
        token: String,
        method: String,
        path: String,
        body: JSONObject?
    ): JSONObject {
        val conn = (URL("$NOTION_API_BASE$path").openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15_000
            readTimeout = 20_000
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Notion-Version", NOTION_VERSION)
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            if (body != null) doOutput = true
        }
        try {
            if (body != null) {
                conn.outputStream.use { it.write(body.toString().toByteArray(StandardCharsets.UTF_8)) }
            }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader(StandardCharsets.UTF_8)
                ?.use { it.readText() }
                .orEmpty()
            if (code !in 200..299) {
                val msg = runCatching { JSONObject(text).optString("message") }.getOrNull().orEmpty()
                error("Notion API ($code): ${msg.ifBlank { text.take(160) }}")
            }
            return if (text.isBlank()) JSONObject() else JSONObject(text)
        } finally {
            conn.disconnect()
        }
    }
}
