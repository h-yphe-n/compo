package app.taskdav.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp

private val CHECK_RE = Regex("""^(\s*)[-*+]\s+\[([ xX])\]\s?(.*)$""")
private val BULLET_RE = Regex("""^(\s*)[-*+]\s+(.*)$""")
private val NUMBER_RE = Regex("""^(\s*)(\d+)[.)]\s+(.*)$""")
private val HEADING_RE = Regex("""^(#{1,6})\s+(.*)$""")
private val INLINE_RE = Regex("""\*\*(.+?)\*\*|__(.+?)__|~~(.+?)~~|`(.+?)`|\*(.+?)\*|(?<![A-Za-z0-9])_(.+?)_(?![A-Za-z0-9])""")

/** Toggles "- [ ]" / "- [x]" on one line of markdown text. */
fun toggleChecklistLine(text: String, lineIndex: Int): String {
    val lines = text.split("\n").toMutableList()
    if (lineIndex !in lines.indices) return text
    val m = CHECK_RE.matchEntire(lines[lineIndex]) ?: return text
    val checked = m.groupValues[2].isNotBlank()
    lines[lineIndex] = "${m.groupValues[1]}- [${if (checked) " " else "x"}] ${m.groupValues[3]}"
    return lines.joinToString("\n")
}

private fun inlineStyled(text: String, codeBackground: androidx.compose.ui.graphics.Color): AnnotatedString =
    buildAnnotatedString {
        var last = 0
        for (m in INLINE_RE.findAll(text)) {
            if (m.range.first > last) append(text.substring(last, m.range.first))
            val g = m.groups
            when {
                g[1] != null -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(g[1]!!.value) }
                g[2] != null -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(g[2]!!.value) }
                g[3] != null -> withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) { append(g[3]!!.value) }
                g[4] != null -> withStyle(
                    SpanStyle(fontFamily = FontFamily.Monospace, background = codeBackground),
                ) { append(g[4]!!.value) }
                g[5] != null -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(g[5]!!.value) }
                g[6] != null -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(g[6]!!.value) }
            }
            last = m.range.last + 1
        }
        if (last < text.length) append(text.substring(last))
    }

/**
 * Small markdown renderer: headings, bold / italic / strikethrough / code, bullet and numbered lists,
 * quotes, rules and checklists (tap a box to tick it).
 */
@Composable
fun MarkdownView(
    text: String,
    onToggleCheckbox: (lineIndex: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val codeBg = MaterialTheme.colorScheme.surfaceContainerHigh
    val lines = text.split("\n")
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        lines.forEachIndexed { index, raw ->
            val line = raw.trimEnd('\r')
            val check = CHECK_RE.matchEntire(line)
            val heading = HEADING_RE.matchEntire(line)
            val bullet = BULLET_RE.matchEntire(line)
            val number = NUMBER_RE.matchEntire(line)
            when {
                line.isBlank() -> Spacer(Modifier.height(6.dp))
                heading != null -> {
                    val level = heading.groupValues[1].length
                    val style = when (level) {
                        1 -> MaterialTheme.typography.headlineMedium
                        2 -> MaterialTheme.typography.headlineSmall
                        else -> MaterialTheme.typography.titleLarge
                    }
                    Text(
                        inlineStyled(heading.groupValues[2], codeBg),
                        style = style,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                check != null -> {
                    val checked = check.groupValues[2].isNotBlank()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = (check.groupValues[1].length * 6).dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = checked, onCheckedChange = { onToggleCheckbox(index) })
                        Text(
                            inlineStyled(check.groupValues[3], codeBg),
                            style = MaterialTheme.typography.bodyLarge,
                            textDecoration = if (checked) TextDecoration.LineThrough else null,
                            color = if (checked) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                        )
                    }
                }
                bullet != null && !line.trim().matches(Regex("""[-*_]{3,}""")) -> Row(
                    modifier = Modifier.padding(start = (8 + bullet.groupValues[1].length * 6).dp),
                ) {
                    Text("•  ", style = MaterialTheme.typography.bodyLarge)
                    Text(inlineStyled(bullet.groupValues[2], codeBg), style = MaterialTheme.typography.bodyLarge)
                }
                number != null -> Row(modifier = Modifier.padding(start = 8.dp)) {
                    Text("${number.groupValues[2]}.  ", style = MaterialTheme.typography.bodyLarge)
                    Text(inlineStyled(number.groupValues[3], codeBg), style = MaterialTheme.typography.bodyLarge)
                }
                line.trim().matches(Regex("""[-*_]{3,}""")) -> HorizontalDivider(
                    modifier = Modifier.padding(vertical = 6.dp),
                )
                line.startsWith(">") -> Text(
                    inlineStyled(line.removePrefix(">").trim(), codeBg),
                    style = MaterialTheme.typography.bodyLarge,
                    fontStyle = FontStyle.Italic,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 12.dp),
                )
                else -> Text(inlineStyled(line, codeBg), style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}
