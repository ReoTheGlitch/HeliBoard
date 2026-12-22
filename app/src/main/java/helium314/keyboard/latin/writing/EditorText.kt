// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection

/**
 * Reads and changes the text in the app for the writing tools: the selection, or the word before the cursor.
 * Positions are absolute when the app tells them (extracted text), else changes are made around the cursor.
 */
class EditorText(private val ic: InputConnection) {
    /** the text a tool works on */
    class Target(val text: String, val isSelection: Boolean, val start: Int?)

    private fun extracted() = try {
        ic.getExtractedText(ExtractedTextRequest().apply { hintMaxChars = 100_000 }, 0)
    } catch (e: Exception) {
        null
    }

    /** the whole text of the field (or as much as the app gives), and where it starts */
    fun allText(): Pair<String, Int>? {
        val e = extracted()
        if (e?.text != null) return e.text.toString() to e.startOffset
        val before = ic.getTextBeforeCursor(4000, 0)?.toString() ?: return null
        val selected = ic.getSelectedText(0)?.toString().orEmpty()
        val after = ic.getTextAfterCursor(2000, 0)?.toString().orEmpty()
        return before + selected + after to -1
    }

    /** the selection, else the word before the cursor ([paragraph]: the paragraph before the cursor) */
    fun target(paragraph: Boolean = false): Target? {
        ic.finishComposingText()
        val selected = ic.getSelectedText(0)?.toString()
        if (!selected.isNullOrEmpty()) {
            // the whole text (up to 100k characters) is only needed for the position of a selection
            val start = extracted()?.let { it.startOffset + minOf(it.selectionStart, it.selectionEnd) }
            return Target(selected, true, start)
        }
        val before = ic.getTextBeforeCursor(if (paragraph) 3000 else 100, 0)?.toString() ?: return null
        val text = if (paragraph) before.substringAfterLast('\n').trimStart()
            else WORD_BEFORE_CURSOR.find(before)?.value ?: return null
        if (text.isBlank()) return null
        return Target(text, false, null)
    }

    /** replaces the target; a selection stays selected so the tool can be used again */
    fun replace(target: Target, replacement: String) {
        if (replacement == target.text) return
        ic.beginBatchEdit()
        try {
            if (target.isSelection) {
                ic.commitText(replacement, 1)
                if (target.start != null) ic.setSelection(target.start, target.start + replacement.length)
            } else {
                ic.deleteSurroundingText(target.text.length, 0)
                ic.commitText(replacement, 1)
            }
        } finally {
            ic.endBatchEdit()
        }
    }

    /** inserts text at the cursor, with a space before it when needed */
    fun insert(text: String) {
        ic.finishComposingText()
        val before = ic.getTextBeforeCursor(1000, 0)?.toString().orEmpty().substringAfterLast('\n')
        val space = if (before.isNotEmpty() && !before.last().isWhitespace() && !isOpen(before)) " " else ""
        ic.commitText(space + text, 1)
    }

    /** an empty pair like ** with the cursor in the middle */
    fun insertPair(open: String, close: String) {
        ic.finishComposingText()
        ic.beginBatchEdit()
        ic.commitText(open + close, 1)
        val e = extracted()
        if (e != null) {
            val cursor = e.startOffset + e.selectionStart
            ic.setSelection(cursor - close.length, cursor - close.length)
        }
        ic.endBatchEdit()
    }

    /** replaces the range [start, end) of the full text, positions as from [allText] with its offset */
    fun replaceRange(start: Int, end: Int, replacement: String) {
        ic.finishComposingText()
        ic.beginBatchEdit()
        ic.setSelection(start, end)
        ic.commitText(replacement, 1)
        ic.endBatchEdit()
    }

    private companion object {
        /** whether [line] ends with a mark that opens something: "*" but not "*blushes*", "~~" but not "ahh~" */
        fun isOpen(line: String): Boolean = when (val mark = line.last()) {
            '(' -> true
            '"' -> line.count { it == mark } % 2 == 1
            '*', '_' -> line.indices.count { line[it] == mark && line.getOrNull(it - 1) != mark } % 2 == 1
            '~' -> line.trimEnd(mark).let { it.isEmpty() || it.last().isWhitespace() }
            else -> false
        }

        val WORD_BEFORE_CURSOR = Regex("[\\p{L}\\p{N}'’*~_\"(\\-!?.…–—]+\\s?$")
    }
}
