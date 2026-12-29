package com.personal.lifeos.ai

import android.content.Context
import com.personal.lifeos.data.local.AiMessageEntity
import java.io.File
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

data class AiChatRoom(
    val id: String,
    val title: String,
    val updatedAtMs: Long,
    val messages: List<AiMessageEntity>
)

/**
 * Penyimpanan Multi-Room Chat AI lokal berbasis JSON file di `filesDir`
 * sehingga pengguna dapat membuat, mengganti, dan menghapus room chat seperti ChatGPT/Gemini
 * tanpa perlu mengubah skema Room Database.
 */
object AiChatRoomStore {

    private const val FILE_NAME = "lifeos_ai_chat_rooms_v1.json"
    private const val DEFAULT_ROOM_ID = "room_default"

    fun loadRooms(context: Context, legacyMessages: List<AiMessageEntity> = emptyList()): List<AiChatRoom> {
        val file = File(context.applicationContext.filesDir, FILE_NAME)
        if (!file.exists()) {
            val initial = listOf(
                AiChatRoom(
                    id = DEFAULT_ROOM_ID,
                    title = legacyMessages.firstOrNull { it.isUser }?.content?.take(34) ?: "Obrolan Utama",
                    updatedAtMs = legacyMessages.lastOrNull()?.createdAtEpochMs ?: System.currentTimeMillis(),
                    messages = legacyMessages
                )
            )
            saveRooms(context, initial)
            return initial
        }
        return runCatching {
            val arr = JSONArray(file.readText(Charsets.UTF_8))
            val parsed = buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val msgsArr = o.optJSONArray("messages") ?: JSONArray()
                    val msgs = buildList {
                        for (j in 0 until msgsArr.length()) {
                            val m = msgsArr.optJSONObject(j) ?: continue
                            add(
                                AiMessageEntity(
                                    id = m.optString("id", UUID.randomUUID().toString()),
                                    isUser = m.optBoolean("isUser", false),
                                    content = m.optString("content", ""),
                                    actionSummary = m.optString("actionSummary", ""),
                                    createdAtEpochMs = m.optLong("createdAtEpochMs", System.currentTimeMillis())
                                )
                            )
                        }
                    }
                    add(
                        AiChatRoom(
                            id = o.optString("id", UUID.randomUUID().toString()),
                            title = o.optString("title", "Obrolan Baru").ifBlank { "Obrolan Baru" },
                            updatedAtMs = o.optLong("updatedAtMs", System.currentTimeMillis()),
                            messages = msgs
                        )
                    )
                }
            }
            if (parsed.isEmpty()) {
                listOf(AiChatRoom(DEFAULT_ROOM_ID, "Obrolan Utama", System.currentTimeMillis(), emptyList()))
            } else {
                parsed.sortedByDescending { it.updatedAtMs }
            }
        }.getOrElse {
            listOf(AiChatRoom(DEFAULT_ROOM_ID, "Obrolan Utama", System.currentTimeMillis(), legacyMessages))
        }
    }

    fun saveRooms(context: Context, rooms: List<AiChatRoom>) {
        runCatching {
            val arr = JSONArray()
            rooms.take(25).forEach { room ->
                val msgsArr = JSONArray()
                room.messages.takeLast(80).forEach { m ->
                    msgsArr.put(
                        JSONObject()
                            .put("id", m.id)
                            .put("isUser", m.isUser)
                            .put("content", m.content)
                            .put("actionSummary", m.actionSummary)
                            .put("createdAtEpochMs", m.createdAtEpochMs)
                    )
                }
                arr.put(
                    JSONObject()
                        .put("id", room.id)
                        .put("title", room.title)
                        .put("updatedAtMs", room.updatedAtMs)
                        .put("messages", msgsArr)
                )
            }
            val file = File(context.applicationContext.filesDir, FILE_NAME)
            file.writeText(arr.toString(), Charsets.UTF_8)
        }
    }

    fun createNewRoom(title: String = "Obrolan Baru"): AiChatRoom = AiChatRoom(
        id = "room_${UUID.randomUUID().toString().take(8)}",
        title = title,
        updatedAtMs = System.currentTimeMillis(),
        messages = emptyList()
    )
}
