package org.aeix.ime

import android.os.Build
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection

/** Editor operations never retain a connection or cache an editor's privacy policy. */
internal class EditorActions(private val punctuation: PairedPunctuationPrefs) {
    fun commitLiteral(connection: InputConnection, text: String, allowPairs: Boolean): Boolean {
        if (!allowPairs || !PairedPunctuation.needsEditorContext(text) ||
            !punctuation.enabled) return connection.commitText(text, 1)
        val extracted = connection.getExtractedText(ExtractedTextRequest(), 0) ?: return connection.commitText(text, 1)
        if (extracted.partialStartOffset >= 0) return connection.commitText(text, 1)
        val contents = extracted.text?.toString() ?: return connection.commitText(text, 1)
        val start = minOf(extracted.selectionStart, extracted.selectionEnd)
        val end = maxOf(extracted.selectionStart, extracted.selectionEnd)
        if (start !in 0..contents.length || end !in start..contents.length) return connection.commitText(text, 1)
        val edit = PairedPunctuation.plan(text, contents.substring(start, end), contents.substring(end, minOf(end + 2, contents.length)))
            ?: return connection.commitText(text, 1)
        val cursor = extracted.startOffset + start + edit.cursor
        connection.beginBatchEdit()
        try {
            if (edit.skip) return connection.setSelection(cursor, cursor)
            if (!connection.commitText(edit.text, 1)) return false
            connection.setSelection(cursor, cursor)
            return true
        } finally { connection.endBatchEdit() }
    }

    fun deleteCommittedText(connection: InputConnection, passwordEditor: Boolean, terminalEditor: Boolean) {
        if (terminalEditor) {
            sendKey(connection, KeyEvent.KEYCODE_DEL, extendSelection = false)
            return
        }
        if (!connection.getSelectedText(0).isNullOrEmpty()) {
            connection.commitText("", 1)
        } else if (!passwordEditor && punctuation.enabled &&
            PairedPunctuation.isEmptyPair(connection.getTextBeforeCursor(2, 0)?.toString().orEmpty(),
                connection.getTextAfterCursor(2, 0)?.toString().orEmpty())) {
            connection.deleteSurroundingText(1, 1)
        } else if (Build.VERSION.SDK_INT >= 24) {
            connection.deleteSurroundingTextInCodePoints(1, 0)
        } else {
            val before = connection.getTextBeforeCursor(2, 0)
            val count = if (before != null && before.length == 2 && Character.isSurrogatePair(before[0], before[1])) 2 else 1
            connection.deleteSurroundingText(count, 0)
        }
    }

    fun sendKey(connection: InputConnection, keyCode: Int, extendSelection: Boolean, control: Boolean = false) {
        val downTime = android.os.SystemClock.uptimeMillis()
        val modifiers = (if (extendSelection) KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON else 0) or
            (if (control) KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON else 0)
        fun send(action: Int, code: Int, meta: Int = 0) {
            connection.sendKeyEvent(KeyEvent(downTime, android.os.SystemClock.uptimeMillis(), action,
                code, 0, meta, KeyCharacterMap.VIRTUAL_KEYBOARD, 0,
                KeyEvent.FLAG_SOFT_KEYBOARD or KeyEvent.FLAG_KEEP_TOUCH_MODE))
        }
        // Android's text movement reads Shift from the editor's meta-key state.
        // The flag on an arrow event alone cannot enable selection in EditText.
        if (control) send(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_CTRL_LEFT)
        if (extendSelection) send(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SHIFT_LEFT)
        try {
            send(KeyEvent.ACTION_DOWN, keyCode, modifiers)
            send(KeyEvent.ACTION_UP, keyCode, modifiers)
        } finally {
            if (extendSelection) send(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_SHIFT_LEFT)
            if (control) send(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_CTRL_LEFT)
        }
    }
}
