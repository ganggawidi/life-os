package com.personal.lifeos.ui.components

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RichMarkdownTextTest {

    @Test
    fun stripsRawMarkdownStarsAndHeadingsIntoCleanFormattedText() {
        val raw = """
            ### Ringkasan Keuangan
            - **Total Pengeluaran:** Rp 450.000
            * Sisa target *mingguan* aman di `mybca`
        """.trimIndent()

        val rendered = parseMarkdownToAnnotatedString(raw)
        val plain = rendered.text
        assertFalse(plain.contains("###"))
        assertFalse(plain.contains("**"))
        assertFalse(plain.contains("`"))
        assertTrue(plain.contains("Ringkasan Keuangan"))
        assertTrue(plain.contains("• Total Pengeluaran: Rp 450.000"))
        assertTrue(plain.contains("• Sisa target mingguan aman di mybca"))
        assertTrue(rendered.spanStyles.isNotEmpty())
    }
}
