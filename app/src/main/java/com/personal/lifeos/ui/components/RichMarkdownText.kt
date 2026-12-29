package com.personal.lifeos.ui.components

import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Merender teks output AI berformat Markdown (heading ###, **bold**, *italic*, `code`,
 * dan bullet - / *) menjadi teks Material 3 yang bersih tanpa tanda bintang mentah.
 */
@Composable
fun RichMarkdownText(
    markdown: String,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.onSurface,
    style: TextStyle = LocalTextStyle.current
) {
    val codeBg = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
    val annotated = remember(markdown, color, codeBg) {
        parseMarkdownToAnnotatedString(markdown, codeBg)
    }
    Text(
        text = annotated,
        color = color,
        style = style,
        modifier = modifier
    )
}

internal fun parseMarkdownToAnnotatedString(
    raw: String,
    codeBg: Color = Color(0x22808080)
): AnnotatedString = buildAnnotatedString {
    val lines = raw.replace("\r\n", "\n").split('\n')
    lines.forEachIndexed { lineIdx, rawLine ->
        val trimmedStart = rawLine.trimStart()
        val isHeading = trimmedStart.startsWith("#")
        val cleanLine = when {
            trimmedStart.startsWith("#### ") -> trimmedStart.removePrefix("#### ")
            trimmedStart.startsWith("### ") -> trimmedStart.removePrefix("### ")
            trimmedStart.startsWith("## ") -> trimmedStart.removePrefix("## ")
            trimmedStart.startsWith("# ") -> trimmedStart.removePrefix("# ")
            trimmedStart.startsWith("- ") -> "• " + trimmedStart.removePrefix("- ")
            trimmedStart.startsWith("* ") -> "• " + trimmedStart.removePrefix("* ")
            trimmedStart.matches(Regex("^---+$|^\\*\\*\\*+$")) -> "──────────"
            else -> rawLine
        }

        if (isHeading) {
            pushStyle(SpanStyle(fontWeight = FontWeight.Bold, fontSize = 15.sp))
            appendInlineMarkdown(cleanLine, codeBg)
            pop()
        } else {
            appendInlineMarkdown(cleanLine, codeBg)
        }

        if (lineIdx < lines.lastIndex) {
            append('\n')
        }
    }
}

private fun AnnotatedString.Builder.appendInlineMarkdown(text: String, codeBg: Color) {
    var i = 0
    val n = text.length
    while (i < n) {
        // Bold: **text**
        if (i + 1 < n && text[i] == '*' && text[i + 1] == '*') {
            val end = text.indexOf("**", startIndex = i + 2)
            if (end > i + 2) {
                pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
                append(text.substring(i + 2, end))
                pop()
                i = end + 2
                continue
            }
        }
        // Inline code: `code`
        if (text[i] == '`') {
            val end = text.indexOf('`', startIndex = i + 1)
            if (end > i + 1) {
                pushStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBg))
                append(text.substring(i + 1, end))
                pop()
                i = end + 1
                continue
            }
        }
        // Italic: *text* (pastikan bukan spasi setelah *)
        if (text[i] == '*' && i + 1 < n && text[i + 1] != ' ' && text[i + 1] != '*') {
            val end = text.indexOf('*', startIndex = i + 1)
            if (end > i + 1 && text[end - 1] != ' ') {
                pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
                append(text.substring(i + 1, end))
                pop()
                i = end + 1
                continue
            }
        }
        append(text[i])
        i++
    }
}
