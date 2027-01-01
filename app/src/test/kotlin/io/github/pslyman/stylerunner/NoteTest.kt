package io.github.pslyman.stylerunner

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.sp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NoteTest {
    @Test
    fun newFilesGetAMarkdownExtensionAndStayInTheSelectedDirectory() {
        assertEquals("Meeting notes.md", newMarkdownName(" Meeting notes "))
        assertEquals("Daily.MD", newMarkdownName("Daily.MD"))
        assertEquals("Daily.markdown", newMarkdownName("Daily.markdown"))
        assertNull(newMarkdownName(""))
        assertNull(newMarkdownName(".."))
        assertNull(newMarkdownName("../Daily"))
        assertNull(newMarkdownName("a\\b"))
        assertNull(newMarkdownName(".md"))
    }

    @Test
    fun onlyCompetingChangesNeedAChoice() {
        val base = noteRevision("original")
        assertEquals(NoteSyncAction.MATCH, noteSyncAction(base, "matched", "matched"))
        assertEquals(NoteSyncAction.USE_FILE, noteSyncAction(base, "original", "latest"))
        assertEquals(NoteSyncAction.WRITE_LOCAL, noteSyncAction(base, "draft", "original"))
        assertEquals(NoteSyncAction.CONFLICT, noteSyncAction(base, "draft", "latest"))
        assertEquals(NoteSyncAction.USE_FILE, noteSyncAction(null, "", "linked file"))
        assertEquals(NoteSyncAction.CONFLICT, noteSyncAction(null, "existing note", "linked file"))
    }

    @Test
    fun enterContinuesIndentedAndNumberedLists() {
        assertEquals("  - First\n  - ", enter("  - First").text)
        assertEquals("9. First\n10. ", enter("9. First").text)
        assertEquals("-\n- ", enter("-").text)
        assertEquals("1.\n2. ", enter("1.").text)
        val split = enter("- One and two", 5)
        assertEquals("- One\n-  and two", split.text)
        assertEquals(TextRange(8), split.selection)
    }

    @Test
    fun enterEndsAnEmptyListAndLeavesOrdinaryTextAlone() {
        assertEquals("- One\n", enter("- One\n- ").text)
        assertEquals("Plain note\n", enter("Plain note").text)
        val old = TextFieldValue("- One", TextRange(5))
        val pasted = TextFieldValue("- One\nraw\n", TextRange(10))
        assertEquals(pasted, continueNoteList(old, pasted))
    }

    @Test
    fun markdownPreviewFormatsTextWithoutShowingMarkers() {
        val rendered = renderNoteMarkdown(
            "# Heading\n\n- **Bold** and *italic*\n- `code`\n\n3. [link](https://example.com)\n",
            TextStyle(fontSize = 12.sp, color = Color.Black),
        )
        assertEquals("Heading\n• Bold and italic\n• code\n3. link", rendered.text)
        assertTrue(rendered.spanStyles.size >= 5)
    }

    private fun enter(text: String, caret: Int = text.length): TextFieldValue {
        val old = TextFieldValue(text, TextRange(caret))
        val updated = TextFieldValue(text.replaceRange(caret, caret, "\n"), TextRange(caret + 1))
        return continueNoteList(old, updated)
    }
}
