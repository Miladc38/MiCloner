package com.milad.micloner.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp

/** Small Markdown subset for release notes: #/##/### headings, dash, star and 1. lists, **bold**, *italic*, `code`, [links](url). */
object MiniMarkdown {
    sealed interface Block {
        data class Heading(val level: Int, val text: String) : Block
        data class Bullet(val text: String, val marker: String) : Block
        data class Para(val text: String) : Block
    }

    fun blocks(md: String): List<Block> {
        val out = ArrayList<Block>()
        val para = StringBuilder()
        fun flush() { if (para.isNotBlank()) out += Block.Para(para.toString().trim()); para.clear() }
        for (raw in md.replace("\r\n", "\n").lines()) {
            val l = raw.trimEnd()
            val t = l.trimStart()
            when {
                t.isEmpty() -> flush()
                t.startsWith("#") -> { flush(); val lvl = t.takeWhile { it == '#' }.length.coerceAtMost(3); out += Block.Heading(lvl, t.drop(lvl).trim()) }
                t.startsWith("- ") || t.startsWith("* ") || t.startsWith("+ ") -> { flush(); out += Block.Bullet(t.drop(2).trim(), "•") }
                Regex("""^\d+[.)] """).containsMatchIn(t) -> { flush(); val m = Regex("""^(\d+)[.)] """).find(t)!!; out += Block.Bullet(t.drop(m.value.length).trim(), m.groupValues[1] + ".") }
                else -> { if (para.isNotEmpty()) para.append(' '); para.append(t) }
            }
        }
        flush()
        return out
    }

    fun inline(s: String, link: Color, code: Color): AnnotatedString = buildAnnotatedString {
        var i = 0
        while (i < s.length) {
            when {
                s.startsWith("**", i) && s.indexOf("**", i + 2) > i -> { val e = s.indexOf("**", i + 2); withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(s.substring(i + 2, e)) }; i = e + 2 }
                s[i] == '`' && s.indexOf('`', i + 1) > i -> { val e = s.indexOf('`', i + 1); withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = code)) { append(s.substring(i + 1, e)) }; i = e + 1 }
                s[i] == '[' && s.indexOf("](", i) > i && s.indexOf(')', s.indexOf("](", i)) > 0 -> {
                    val mid = s.indexOf("](", i); val end = s.indexOf(')', mid)
                    val url = s.substring(mid + 2, end)
                    if (url.startsWith("https://")) withLink(LinkAnnotation.Url(url, TextLinkStyles(SpanStyle(color = link, fontWeight = FontWeight.Medium)))) { append(s.substring(i + 1, mid)) }
                    else append(s.substring(i + 1, mid))
                    i = end + 1
                }
                (s[i] == '*' || s[i] == '_') && i + 1 < s.length && s[i + 1] != ' ' && s.indexOf(s[i], i + 1) > i -> {
                    val e = s.indexOf(s[i], i + 1); withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(s.substring(i + 1, e)) }; i = e + 1
                }
                else -> { append(s[i]); i++ }
            }
        }
    }
}

@Composable
fun Markdown(md: String, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (b in MiniMarkdown.blocks(md)) when (b) {
            is MiniMarkdown.Block.Heading -> Text(
                MiniMarkdown.inline(b.text, c.primary, c.surfaceContainerHighest),
                style = when (b.level) { 1 -> MaterialTheme.typography.titleLarge; 2 -> MaterialTheme.typography.titleMedium; else -> MaterialTheme.typography.titleSmall },
                modifier = Modifier.padding(top = 6.dp),
            )
            is MiniMarkdown.Block.Bullet -> Row {
                Text(b.marker, color = c.primary, style = MaterialTheme.typography.bodyMedium)
                androidx.compose.foundation.layout.Spacer(Modifier.width(8.dp))
                Text(MiniMarkdown.inline(b.text, c.primary, c.surfaceContainerHighest), style = MaterialTheme.typography.bodyMedium)
            }
            is MiniMarkdown.Block.Para -> Text(MiniMarkdown.inline(b.text, c.primary, c.surfaceContainerHighest), style = MaterialTheme.typography.bodyMedium)
        }
    }
}
