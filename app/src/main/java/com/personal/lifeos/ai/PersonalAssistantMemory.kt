package com.personal.lifeos.ai

import com.personal.lifeos.data.local.AiMemoryEntity
import java.util.Locale

enum class AssistantMemoryType(val tag: String, val label: String) {
    PEOPLE("PEOPLE", "Orang & Panggilan"),
    TERM("TERM", "Istilah & Singkatan"),
    PROJECT("PROJECT", "Proyek & Kode"),
    PREFERENCE("PREF", "Preferensi Pribadi"),
    FACT("FACT", "Fakta Umum");

    companion object {
        fun fromTag(raw: String): AssistantMemoryType =
            entries.firstOrNull { it.tag.equals(raw.trim(), ignoreCase = true) || it.name.equals(raw.trim(), ignoreCase = true) }
                ?: FACT
    }
}

enum class AssistantMemoryTier(val tag: String) {
    HOT("HOT"),   // Tier 1: Hot Working Memory (selalu dimuat di konteks utama, max ~30 item)
    DEEP("DEEP"); // Tier 2: Full Glossary / Deep Knowledge Base (dicari saat dibutuhkan)

    companion object {
        fun fromTag(raw: String): AssistantMemoryTier =
            if (raw.trim().equals("DEEP", ignoreCase = true)) DEEP else HOT
    }
}

data class StructuredMemoryEntry(
    val id: String,
    val tier: AssistantMemoryTier,
    val type: AssistantMemoryType,
    val key: String,
    val meaning: String,
    val context: String = "",
    val aliases: List<String> = emptyList()
)

/**
 * Implementasi sistem memori 2-lapis (Two-Tier Personal Assistant Memory):
 * - Tier 1 (Hot Working Memory): ~30 entri paling sering dipakai (Orang, Singkatan, Proyek, Preferensi)
 *   yang selalu disuntikkan ke System Prompt agar Agent langsung paham bahasa internal pengguna.
 * - Tier 2 (Deep Glossary): penyimpanan tak terbatas di Room yang dicari otomatis jika shorthand muncul.
 */
object PersonalAssistantMemory {

    private val HEADER_REGEX = Regex("^\\[(HOT|DEEP)\\|(PEOPLE|TERM|PROJECT|PREF|FACT)]\\s*(.+)$")

    fun encode(
        tier: AssistantMemoryTier,
        type: AssistantMemoryType,
        key: String,
        meaning: String,
        context: String = "",
        aliases: List<String> = emptyList()
    ): String {
        val cleanKey = key.trim().replace("::", "-")
        val cleanMeaning = meaning.trim().replace("::", "-")
        val cleanCtx = context.trim().replace("::", "-")
        val cleanAliases = aliases.map { it.trim().replace(",", " ") }.filter { it.isNotBlank() }.joinToString(",")
        return "[${tier.tag}|${type.tag}] $cleanKey :: $cleanMeaning :: $cleanCtx :: $cleanAliases"
    }

    fun decode(entity: AiMemoryEntity): StructuredMemoryEntry {
        val raw = entity.fact.trim()
        val match = HEADER_REGEX.matchEntire(raw)
        if (match != null) {
            val tier = AssistantMemoryTier.fromTag(match.groupValues[1])
            val type = AssistantMemoryType.fromTag(match.groupValues[2])
            val parts = match.groupValues[3].split(" :: ").map { it.trim() }
            val key = parts.getOrElse(0) { "" }
            val meaning = parts.getOrElse(1) { key }
            val ctx = parts.getOrElse(2) { "" }
            val aliases = parts.getOrElse(3) { "" }
                .split(',')
                .map { it.trim() }
                .filter { it.isNotBlank() }
            return StructuredMemoryEntry(
                id = entity.id,
                tier = tier,
                type = type,
                key = key,
                meaning = meaning,
                context = ctx,
                aliases = aliases
            )
        }
        // Backward-compatible dengan AiMemoryEntity lama (teks bebas)
        return StructuredMemoryEntry(
            id = entity.id,
            tier = AssistantMemoryTier.HOT,
            type = AssistantMemoryType.FACT,
            key = raw.take(32),
            meaning = raw
        )
    }

    /**
     * Membangun tabel ringkas Hot Working Memory (Tier 1, max 30 item) untuk System Prompt Agent.
     */
    fun buildHotWorkingMemoryPrompt(entities: List<AiMemoryEntity>): String {
        val entries = entities.map(::decode)
        val hot = entries.filter { it.tier == AssistantMemoryTier.HOT }.take(30)
        val deepCount = entries.count { it.tier == AssistantMemoryTier.DEEP }
        if (hot.isEmpty() && deepCount == 0) return ""

        val sb = StringBuilder()
        sb.appendLine("MEMORI KERJA ASISTEN PRIBADI (TIER-1 HOT CACHE):")
        val people = hot.filter { it.type == AssistantMemoryType.PEOPLE }
        val terms = hot.filter { it.type == AssistantMemoryType.TERM }
        val projects = hot.filter { it.type == AssistantMemoryType.PROJECT }
        val prefs = hot.filter { it.type == AssistantMemoryType.PREFERENCE }
        val facts = hot.filter { it.type == AssistantMemoryType.FACT }

        if (people.isNotEmpty()) {
            sb.appendLine("  [Orang & Panggilan]")
            people.forEach { e ->
                val aka = if (e.aliases.isNotEmpty()) " (alias: ${e.aliases.joinToString(", ")})" else ""
                val ctx = if (e.context.isNotBlank()) " — ${e.context}" else ""
                sb.appendLine("  * ${e.key}$aka -> ${e.meaning}$ctx")
            }
        }
        if (terms.isNotEmpty()) {
            sb.appendLine("  [Singkatan & Istilah Internal]")
            terms.forEach { e ->
                val ctx = if (e.context.isNotBlank()) " (${e.context})" else ""
                sb.appendLine("  * ${e.key} = ${e.meaning}$ctx")
            }
        }
        if (projects.isNotEmpty()) {
            sb.appendLine("  [Proyek Aktif]")
            projects.forEach { e ->
                val ctx = if (e.context.isNotBlank()) " — ${e.context}" else ""
                sb.appendLine("  * ${e.key}: ${e.meaning}$ctx")
            }
        }
        if (prefs.isNotEmpty()) {
            sb.appendLine("  [Preferensi Pengguna]")
            prefs.forEach { e ->
                sb.appendLine("  * ${e.key}: ${e.meaning}")
            }
        }
        if (facts.isNotEmpty()) {
            sb.appendLine("  [Fakta Pribadi]")
            facts.forEach { e ->
                sb.appendLine("  * ${e.meaning}")
            }
        }
        if (deepCount > 0) {
            sb.appendLine("  (Tersimpan juga $deepCount entri tambahan di Tier-2 Deep Glossary — panggil search_personal_memory jika ada istilah/nama lain).")
        }
        return sb.toString().trim()
    }

    /**
     * Decoder otomatis: memindai pesan pengguna terhadap SELURUH memori (Tier 1 + Tier 2)
     * untuk menemukan panggilan orang, akronim, atau nama proyek yang cocok dan menyertakan artinya!
     */
    fun decodeShorthandMatches(userMessage: String, entities: List<AiMemoryEntity>): List<StructuredMemoryEntry> {
        val lowerMsg = userMessage.lowercase(Locale.ROOT)
        if (lowerMsg.isBlank()) return emptyList()
        val entries = entities.map(::decode)
        return entries.filter { entry ->
            val triggers = (listOf(entry.key) + entry.aliases)
                .map { it.trim().lowercase(Locale.ROOT) }
                .filter { it.length >= 2 }
            triggers.any { token ->
                val escaped = Regex.escape(token)
                Regex("\\b$escaped\\b", RegexOption.IGNORE_CASE).containsMatchIn(lowerMsg)
            }
        }.take(8)
    }

    fun search(entities: List<AiMemoryEntity>, query: String): List<StructuredMemoryEntry> {
        val q = query.trim().lowercase(Locale.ROOT)
        val entries = entities.map(::decode)
        if (q.isBlank()) return entries.take(25)
        return entries.filter { e ->
            e.key.lowercase(Locale.ROOT).contains(q) ||
                e.meaning.lowercase(Locale.ROOT).contains(q) ||
                e.context.lowercase(Locale.ROOT).contains(q) ||
                e.aliases.any { it.lowercase(Locale.ROOT).contains(q) }
        }.take(20)
    }
}
