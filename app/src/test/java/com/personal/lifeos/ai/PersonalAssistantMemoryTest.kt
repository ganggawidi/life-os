package com.personal.lifeos.ai

import com.personal.lifeos.data.local.AiMemoryEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonalAssistantMemoryTest {

    @Test
    fun encodeDecode_preservesTierTypeKeyMeaningContextAndAliases() {
        val raw = PersonalAssistantMemory.encode(
            tier = AssistantMemoryTier.HOT,
            type = AssistantMemoryType.PEOPLE,
            key = "Mas Budi",
            meaning = "Budi Santoso, Lead Finance",
            context = "Biasa transfer via myBCA",
            aliases = listOf("budi", "pak budi")
        )
        val decoded = PersonalAssistantMemory.decode(AiMemoryEntity(id = "m1", fact = raw))
        assertEquals(AssistantMemoryTier.HOT, decoded.tier)
        assertEquals(AssistantMemoryType.PEOPLE, decoded.type)
        assertEquals("Mas Budi", decoded.key)
        assertEquals("Budi Santoso, Lead Finance", decoded.meaning)
        assertEquals("Biasa transfer via myBCA", decoded.context)
        assertEquals(listOf("budi", "pak budi"), decoded.aliases)
    }

    @Test
    fun decodeShorthandMatches_catchesTier1AndTier2NicknamesAndAcronyms() {
        val entities = listOf(
            AiMemoryEntity(
                id = "m1",
                fact = PersonalAssistantMemory.encode(
                    tier = AssistantMemoryTier.HOT,
                    type = AssistantMemoryType.PEOPLE,
                    key = "Mas Budi",
                    meaning = "Budi Santoso",
                    aliases = listOf("budi")
                )
            ),
            AiMemoryEntity(
                id = "m2",
                fact = PersonalAssistantMemory.encode(
                    tier = AssistantMemoryTier.DEEP,
                    type = AssistantMemoryType.TERM,
                    key = "LPJ",
                    meaning = "Laporan Pertanggungjawaban Bulanan"
                )
            ),
            AiMemoryEntity(
                id = "m3",
                fact = "Suka kopi tanpa gula"
            )
        )

        val matches = PersonalAssistantMemory.decodeShorthandMatches(
            "Tolong ingatkan budi soal LPJ besok pagi",
            entities
        )
        val keys = matches.map { it.key }.toSet()
        assertTrue(keys.contains("Mas Budi"))
        assertTrue(keys.contains("LPJ"))
    }

    @Test
    fun buildHotWorkingMemoryPrompt_summarizesHotAndCountsDeep() {
        val entities = listOf(
            AiMemoryEntity(
                id = "h1",
                fact = PersonalAssistantMemory.encode(
                    tier = AssistantMemoryTier.HOT,
                    type = AssistantMemoryType.TERM,
                    key = "PSR",
                    meaning = "Pipeline Status Report"
                )
            ),
            AiMemoryEntity(
                id = "d1",
                fact = PersonalAssistantMemory.encode(
                    tier = AssistantMemoryTier.DEEP,
                    type = AssistantMemoryType.PROJECT,
                    key = "Phoenix",
                    meaning = "Migrasi Database Q2"
                )
            )
        )

        val prompt = PersonalAssistantMemory.buildHotWorkingMemoryPrompt(entities)
        assertTrue(prompt.contains("PSR = Pipeline Status Report"))
        assertTrue(prompt.contains("1 entri tambahan di Tier-2 Deep Glossary"))
    }
}
