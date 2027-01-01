package io.github.pslyman.stylerunner

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.commonmark.node.BlockQuote
import org.commonmark.node.BulletList
import org.commonmark.node.Code
import org.commonmark.node.Emphasis
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.HardLineBreak
import org.commonmark.node.Heading
import org.commonmark.node.HtmlBlock
import org.commonmark.node.HtmlInline
import org.commonmark.node.IndentedCodeBlock
import org.commonmark.node.Link
import org.commonmark.node.ListBlock
import org.commonmark.node.ListItem
import org.commonmark.node.Node
import org.commonmark.node.OrderedList
import org.commonmark.node.Paragraph
import org.commonmark.node.SoftLineBreak
import org.commonmark.node.StrongEmphasis
import org.commonmark.node.ThematicBreak
import org.commonmark.parser.Parser
import org.commonmark.node.Text as MarkdownText

private val markdownParser = Parser.builder().build()

@Composable
internal fun NoteMarkdown(text: String, style: TextStyle, modifier: Modifier = Modifier) {
    val preview by produceState(AnnotatedString(""), text, style) {
        value = withContext(Dispatchers.Default) { renderNoteMarkdown(text, style) }
    }
    Text(preview, modifier, style = style, overflow = TextOverflow.Ellipsis)
}

internal fun renderNoteMarkdown(text: String, style: TextStyle): AnnotatedString {
    val code = SpanStyle(fontFamily = FontFamily.Monospace, background = style.color.copy(alpha = 0.10f))
    return buildAnnotatedString {
        fun renderChildren(node: Node, render: (Node) -> Unit) {
            var child = node.firstChild
            while (child != null) {
                render(child)
                child = child.next
            }
        }

        var last = '\n'
        fun write(text: String) {
            if (text.isEmpty()) return
            append(text)
            last = text.last()
        }
        fun blockBreak() { if (last != '\n') write("\n") }

        fun render(node: Node, depth: Int = 0, indentation: Int = 0) {
            if (depth >= 64) return
            fun children() = renderChildren(node) { render(it, depth + 1, indentation) }

            when (node) {
                is MarkdownText -> write(node.literal)
                is HtmlInline -> write(node.literal)
                is HtmlBlock -> { blockBreak(); write(node.literal); blockBreak() }
                is SoftLineBreak, is HardLineBreak -> write("\n")
                is Heading -> {
                    blockBreak()
                    val scale = when (node.level) { 1 -> 1.45f; 2 -> 1.28f; else -> 1.12f }
                    withStyle(SpanStyle(fontSize = style.fontSize * scale, fontWeight = FontWeight.Bold)) { children() }
                    blockBreak()
                }
                is StrongEmphasis -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { children() }
                is Emphasis -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { children() }
                is Link -> withStyle(SpanStyle(textDecoration = TextDecoration.Underline)) { children() }
                is Code -> withStyle(code) { write(node.literal) }
                is FencedCodeBlock, is IndentedCodeBlock -> {
                    blockBreak()
                    val literal = if (node is FencedCodeBlock) node.literal else (node as IndentedCodeBlock).literal
                    withStyle(code) { write(literal.trimEnd('\n')) }
                    blockBreak()
                }
                is Paragraph -> { children(); blockBreak() }
                is ThematicBreak -> { blockBreak(); write("──────\n") }
                is BlockQuote -> {
                    blockBreak()
                    write("│ ")
                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { children() }
                    blockBreak()
                }
                is ListBlock -> {
                    blockBreak()
                    var number = (node as? OrderedList)?.markerStartNumber ?: 1
                    renderChildren(node) { item ->
                        if (item is ListItem) {
                            write("  ".repeat(indentation))
                            write(if (node is BulletList) "• " else "${number++}. ")
                            render(item, depth + 1, indentation + 1)
                            blockBreak()
                        }
                    }
                }
                else -> children()
            }
        }

        render(markdownParser.parse(text.removePrefix("\uFEFF")))
    }.let { it.subSequence(0, it.text.trimEnd().length) }
}

private val listPrefix = Regex("""^([ \t]*)([-+*]|\d{1,9}[.)])(?:([ \t]+)(.*))?$""")

internal fun continueNoteList(previous: TextFieldValue, changed: TextFieldValue): TextFieldValue {
    if (changed.composition != null || !changed.selection.collapsed) return changed
    val start = previous.selection.min
    val end = previous.selection.max
    if (changed.selection.start != start + 1 ||
        changed.text.length != previous.text.length - (end - start) + 1 ||
        changed.text.getOrNull(start) != '\n' ||
        !changed.text.regionMatches(0, previous.text, 0, start) ||
        !changed.text.regionMatches(start + 1, previous.text, end, previous.text.length - end)
    ) return changed
    val lineStart = previous.text.lastIndexOf('\n', start - 1) + 1
    val match = listPrefix.matchEntire(previous.text.substring(lineStart, start).trimEnd('\r')) ?: return changed
    val (indent, marker, spaces, content) = match.destructured
    val suffix = previous.text.substring(end).substringBefore('\n')
    if (spaces.isNotEmpty() && content.isBlank() && suffix.isBlank()) {
        // Enter on an empty list item ends the list, keeping its indentation.
        val cursor = lineStart + indent.length
        return TextFieldValue(changed.text.removeRange(cursor, start + 1), TextRange(cursor))
    }
    val number = marker.dropLast(1).toIntOrNull()
    val next = if (number == null) marker else "${number + 1}${marker.last()}"
    val prefix = "$indent$next "
    val cursor = start + 1
    return TextFieldValue(changed.text.replaceRange(cursor, cursor, prefix), TextRange(cursor + prefix.length))
}
