package com.kiyori.feature.documents

import android.content.Context
import android.text.InputType
import android.text.Selection
import android.view.KeyEvent
import android.view.KeyCharacterMap
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

/** 只持有输入法尚未确认的组合文字，正文和编辑队列仍由 Workspace/Engine 持有。 */
internal class DocumentOfficeInputView(context: Context) : View(context) {
    var onText: (String) -> Boolean = { false }
    var onCommand: (String) -> Boolean = { false }
    var onComposingChanged: (String) -> Unit = {}
    var requestVersion = 0
    private var activeInput: InputConnection? = null
    init { isFocusable = true; isFocusableInTouchMode = true }
    override fun onCheckIsTextEditor() = true
    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection {
        outAttrs.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        outAttrs.initialSelStart = 0
        outAttrs.initialSelEnd = 0
        return object : BaseInputConnection(this, true) {
            private fun notifyComposing() {
                onComposingChanged(editable?.toString().orEmpty())
            }
            override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean {
                return super.setComposingText(text, newCursorPosition).also { notifyComposing() }
            }
            override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
                val confirmed = text?.toString().orEmpty()
                if (confirmed.isNotEmpty() && !onText(confirmed)) {
                    super.setComposingText(confirmed, newCursorPosition)
                    notifyComposing()
                    return false
                }
                // 确认时整段提交一次；本地组合缓冲不得再次经过 finishComposingText 写入正文。
                requireNotNull(editable).clear()
                notifyComposing()
                return true
            }
            override fun finishComposingText(): Boolean {
                val confirmed = requireNotNull(editable).toString()
                if (confirmed.isNotEmpty() && !onText(confirmed)) return false
                requireNotNull(editable).clear()
                notifyComposing()
                return super.finishComposingText()
            }
            override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
                if (beforeLength < 0 || afterLength < 0 || beforeLength.toLong() + afterLength > 64) return false
                val buffer = requireNotNull(editable)
                if (buffer.isNotEmpty()) {
                    val start = Selection.getSelectionStart(buffer).coerceIn(0, buffer.length)
                    val end = Selection.getSelectionEnd(buffer).coerceIn(start, buffer.length)
                    var left = (start - beforeLength).coerceAtLeast(0)
                    var right = (end + afterLength).coerceAtMost(buffer.length)
                    if (left > 0 && left < buffer.length && Character.isLowSurrogate(buffer[left]) && Character.isHighSurrogate(buffer[left - 1])) left--
                    if (right > 0 && right < buffer.length && Character.isHighSurrogate(buffer[right - 1]) && Character.isLowSurrogate(buffer[right])) right++
                    buffer.delete(end, right)
                    buffer.delete(left, start)
                    Selection.setSelection(buffer, left)
                    notifyComposing()
                    return true
                }
                repeat(beforeLength) { if (!onCommand(".uno:SwBackspace")) return false }
                repeat(afterLength) { if (!onCommand(".uno:Delete")) return false }
                return true
            }
            override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int): Boolean {
                if (beforeLength < 0 || afterLength < 0 || beforeLength.toLong() + afterLength > 64) return false
                val buffer = requireNotNull(editable)
                if (buffer.isEmpty()) return deleteSurroundingText(beforeLength, afterLength)
                val start = Selection.getSelectionStart(buffer).coerceIn(0, buffer.length)
                val end = Selection.getSelectionEnd(buffer).coerceIn(start, buffer.length)
                val left = Character.offsetByCodePoints(buffer, start, -minOf(beforeLength, Character.codePointCount(buffer, 0, start)))
                val right = Character.offsetByCodePoints(buffer, end, minOf(afterLength, Character.codePointCount(buffer, end, buffer.length)))
                buffer.delete(end, right); buffer.delete(left, start); Selection.setSelection(buffer, left)
                notifyComposing()
                return true
            }
            private var accent = 0
            override fun sendKeyEvent(event: KeyEvent): Boolean {
                if (event.action != KeyEvent.ACTION_DOWN) return event.action == KeyEvent.ACTION_UP
                if (event.isCtrlPressed) return when (event.keyCode) {
                    KeyEvent.KEYCODE_Z -> onCommand(if (event.isShiftPressed) ".uno:Redo" else ".uno:Undo")
                    KeyEvent.KEYCODE_Y -> onCommand(".uno:Redo")
                    KeyEvent.KEYCODE_A -> onCommand(".uno:SelectAll")
                    KeyEvent.KEYCODE_B -> onCommand(".uno:Bold")
                    KeyEvent.KEYCODE_I -> onCommand(".uno:Italic")
                    KeyEvent.KEYCODE_U -> onCommand(".uno:Underline")
                    else -> false
                }
                return when (event.keyCode) {
                    KeyEvent.KEYCODE_DEL -> deleteSurroundingText(1, 0)
                    KeyEvent.KEYCODE_FORWARD_DEL -> deleteSurroundingText(0, 1)
                    KeyEvent.KEYCODE_ENTER -> if (event.isShiftPressed) onCommand(".uno:InsertLinebreak") else commitText("\n", 1)
                    KeyEvent.KEYCODE_TAB -> commitText("\t", 1)
                    else -> {
                        val code = event.unicodeChar
                        if (code and KeyCharacterMap.COMBINING_ACCENT != 0) { accent = code and KeyCharacterMap.COMBINING_ACCENT_MASK; return true }
                        if (code !in 1..0x10FFFF || code in 0xD800..0xDFFF) return false
                        val previous = accent; accent = 0
                        val combined = if (previous != 0) KeyCharacterMap.getDeadChar(previous, code) else code
                        val text = if (combined != 0) String(Character.toChars(combined)) else String(Character.toChars(previous)) + String(Character.toChars(code))
                        commitText(text, 1)
                    }
                }
            }
        }.also { activeInput = it }
    }
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean = activeInput?.sendKeyEvent(event) == true || super.onKeyDown(keyCode, event)
    fun showKeyboard() {
        requestFocus()
        post { (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(this, InputMethodManager.SHOW_IMPLICIT) }
    }
}

@Composable
internal fun DocumentOfficeInput(
    request: Int,
    onText: (String) -> Boolean,
    onCommand: (String) -> Boolean,
    onComposingChanged: (String) -> Unit = {},
) {
    val text = rememberUpdatedState(onText)
    val command = rememberUpdatedState(onCommand)
    val composing = rememberUpdatedState(onComposingChanged)
    AndroidView(factory = { DocumentOfficeInputView(it) }, modifier = Modifier.size(1.dp), update = { view ->
        view.onText = { text.value(it) }
        view.onCommand = { command.value(it) }
        view.onComposingChanged = { composing.value(it) }
        if (request > view.requestVersion) { view.requestVersion = request; view.showKeyboard() }
    }, onRelease = {
        it.onComposingChanged("")
        it.clearFocus()
    })
}
