package com.jossephus.chuchu.ui.terminal

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.text.Editable
import android.text.InputType
import android.text.Selection
import android.util.Log
import android.view.InputDevice
import android.view.KeyEvent
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.view.inputmethod.SurroundingText
import android.view.inputmethod.TextAttribute
import android.widget.EditText
import androidx.annotation.RequiresApi
import kotlin.math.abs

fun terminalImeInputType(disableAutocorrect: Boolean): Int {
    // TYPE_NULL matches Termux's default and prevents keyboards from treating terminal input as prose.
    if (disableAutocorrect) return InputType.TYPE_NULL

    return InputType.TYPE_CLASS_TEXT or
        InputType.TYPE_TEXT_FLAG_MULTI_LINE or
        InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
}

/**
 * True when a Back key event came from a hardware typing keyboard, the only Back that
 * "back key sends esc" turns into ESC.
 *
 * Some keyboards report their Esc key as Back: HyperOS turns the Xiaomi Focus Touch
 * Keyboard's KEY_ESC into KEYCODE_BACK but keeps the keyboard as the event's device.
 * Every other Back must keep navigating:
 * - the nav bar and back gesture, injected on the virtual keyboard device with
 *   [KeyEvent.FLAG_VIRTUAL_HARD_KEY]
 * - accessibility "go back", injected on the virtual keyboard device
 * - mice, gamepads and phone Back buttons, which are real devices but not
 *   alphabetic keyboards
 */
fun isKeyboardBackKey(keyCode: Int, flags: Int, fromTypingKeyboard: Boolean): Boolean =
    keyCode == KeyEvent.KEYCODE_BACK &&
        fromTypingKeyboard &&
        (flags and KeyEvent.FLAG_VIRTUAL_HARD_KEY) == 0

/** True for a real (non-virtual) alphabetic keyboard. */
fun isTypingKeyboard(device: InputDevice?): Boolean =
    device != null && !device.isVirtual && device.keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC

class TerminalInputView(context: Context) : EditText(context) {

    companion object {
        private const val LOG_TAG = "TerminalInput"
        private const val DEBUG_INPUT_LOGS = false
        private const val SUPPRESSION_CLEANUP_WINDOW_MS = 120L
        private const val CARET_PAD_CHARS = 1024
        private val CARET_PAD = "\n".repeat(CARET_PAD_CHARS * 2)
    }

    var onTerminalText: ((String) -> Unit)? = null
    var onTerminalKey: ((Int, Int, Int, Int, Int) -> Unit)? = null

    /**
     * When true, suppress IME text input. Used to prevent double-sends
     * when accessory-bar virtual keys like Tab are tapped: we send the
     * key directly via [onTerminalKey], then ignore the IME's follow-up
     * cleanup edits within [SUPPRESSION_CLEANUP_WINDOW_MS].
     */
    @Volatile
    var suppressInput = false

    @Volatile
    private var suppressionEpoch = 0L

    @Volatile
    private var suppressionSnapshot = ""

    @Volatile
    private var suppressionDeadlineUptimeMs = 0L

    /** Active input connection, used for IME mirror resets. */
    private var activeInputConnection: TerminalInputConnection? = null

    /** Cached InputMethodManager for IME restarts. */
    private var inputMethodManager: InputMethodManager? = null

    var disableAutocorrect = false
        set(value) {
            if (field == value) return
            field = value
            inputType = terminalImeInputType(value)
            inputMethodManager?.restartInput(this)
        }

    /**
     * When true, a Back key from a hardware keyboard is sent to the terminal as ESC
     * instead of navigating. For keyboards (e.g. Xiaomi's) whose Esc key reports Back.
     */
    var backKeySendsEscape = false

    /**
     * Whether a key event came from a hardware typing keyboard. Replaceable only so
     * tests can stand in for the device: Robolectric can't build an alphabetic
     * [InputDevice].
     */
    internal var isFromTypingKeyboard: (KeyEvent) -> Boolean = { event -> isTypingKeyboard(event.device) }

    private fun logInput(message: String) {
        if (!DEBUG_INPUT_LOGS) return
        Log.d(LOG_TAG, message)
    }

    private fun describeText(text: String): String = buildString {
        text.forEach { char ->
            when (char) {
                '\u001b' -> append("<ESC>")
                '\t' -> append("<TAB>")
                '\r' -> append("<CR>")
                '\n' -> append("<LF>")
                '\u007f' -> append("<BS>")
                else -> append(char)
            }
        }
    }

    /**
     * Keys that should drop the IME mirror buffer when delivered as
     * hardware/Ghostty key events. The terminal handles cursor motion
     * and line editing itself, so the mirror would only get out of sync.
     */
    private fun shouldInvalidateImeMirrorForKey(keyCode: Int): Boolean =
        keyCode == KeyEvent.KEYCODE_DEL ||
            keyCode == KeyEvent.KEYCODE_FORWARD_DEL ||
            keyCode == KeyEvent.KEYCODE_ENTER ||
            keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER ||
            keyCode == KeyEvent.KEYCODE_TAB ||
            keyCode == KeyEvent.KEYCODE_DPAD_UP ||
            keyCode == KeyEvent.KEYCODE_DPAD_DOWN ||
            keyCode == KeyEvent.KEYCODE_DPAD_LEFT ||
            keyCode == KeyEvent.KEYCODE_DPAD_RIGHT ||
            keyCode == KeyEvent.KEYCODE_MOVE_HOME ||
            keyCode == KeyEvent.KEYCODE_MOVE_END ||
            keyCode == KeyEvent.KEYCODE_PAGE_UP ||
            keyCode == KeyEvent.KEYCODE_PAGE_DOWN ||
            keyCode == KeyEvent.KEYCODE_INSERT ||
            keyCode == KeyEvent.KEYCODE_ESCAPE

    private fun shouldRestartImeAfterMirrorInvalidate(keyCode: Int): Boolean =
        keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER

    private fun emitTerminalText(source: String, text: String) {
        logInput("emit source=$source text=${describeText(text)}")
        onTerminalText?.invoke(text)
    }

    private fun emitBackspaceText(source: String) {
        logInput("emit source=$source text=<BS>")
        onTerminalText?.invoke("\u007f")
    }

    fun armInputSuppression(reason: String) {
        suppressInput = true
        suppressionSnapshot = editableText.toString()
        suppressionDeadlineUptimeMs = SystemClock.uptimeMillis() + SUPPRESSION_CLEANUP_WINDOW_MS
        val epoch = suppressionEpoch + 1
        suppressionEpoch = epoch
        logInput(
            "armSuppression reason=$reason epoch=$epoch snapshot=${describeText(suppressionSnapshot)}",
        )
        activeInputConnection?.armSuppression()
        inputMethodManager?.let { imm ->
            post {
                if (suppressInput && suppressionEpoch == epoch) {
                    logInput("armSuppression.restartInput epoch=$epoch")
                    imm.restartInput(this)
                }
            }
        }
    }

    private fun clearSuppression(reason: String) {
        if (!suppressInput && suppressionSnapshot.isEmpty()) return
        if (suppressInput) {
            logInput("clearSuppression reason=$reason")
        }
        suppressInput = false
        suppressionSnapshot = ""
        suppressionDeadlineUptimeMs = 0L
    }

    private fun isSuppressionCleanupWindowActive(): Boolean =
        suppressInput && SystemClock.uptimeMillis() <= suppressionDeadlineUptimeMs

    private fun hasImeComposition(): Boolean = BaseInputConnection.getComposingSpanStart(editableText) >= 0

    init {
        setBackgroundColor(android.graphics.Color.TRANSPARENT)
        setTextColor(android.graphics.Color.TRANSPARENT)
        isCursorVisible = false
        isFocusableInTouchMode = true
        isFocusable = true
        setSingleLine(false)
        imeOptions =
            EditorInfo.IME_FLAG_NO_EXTRACT_UI or
                EditorInfo.IME_ACTION_NONE
        inputType = terminalImeInputType(disableAutocorrect)
    }

    override fun onCheckIsTextEditor(): Boolean = true

    // Pre-IME so a visible soft keyboard doesn't take Back as "hide me", and the
    // Activity never sees it as navigation. Only the focused view gets this, so
    // Back still closes sheets and dialogs that hold focus.
    override fun onKeyPreIme(keyCode: Int, event: KeyEvent): Boolean {
        // Cheap checks first: this runs for every key, the device lookup only for Back.
        if (keyCode != KeyEvent.KEYCODE_BACK || !backKeySendsEscape) {
            return super.onKeyPreIme(keyCode, event)
        }
        if (!isKeyboardBackKey(keyCode, event.flags, isFromTypingKeyboard(event))) {
            return super.onKeyPreIme(keyCode, event)
        }
        logInput(
            "onKeyPreIme back->esc action=${event.action} device=${event.deviceId} flags=${event.flags} source=${event.source}",
        )
        return when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                // A real Esc reaches the IME first, which cancels an unfinished
                // composition. This one skips the IME, so restart it to drop the
                // composition; otherwise the IME's next edit re-sends the composed
                // text after ESC, e.g. as vim normal-mode commands.
                if (event.repeatCount == 0 && hasImeComposition()) {
                    activeInputConnection?.invalidateImeMirror(restartIme = true)
                }
                onKeyDown(KeyEvent.KEYCODE_ESCAPE, event)
            }
            KeyEvent.ACTION_UP -> onKeyUp(KeyEvent.KEYCODE_ESCAPE, event)
            else -> super.onKeyPreIme(keyCode, event)
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        logInput(
            "onKeyDown keyCode=$keyCode unicode=${event.unicodeChar} meta=${event.metaState} flags=${event.flags}",
        )
        val ghosttyAction = GhosttyKeyAction.fromAndroid(event.action, event.repeatCount)
        val mapped = KeyMapper.map(keyCode, event.unicodeChar, event.metaState)
        if (mapped != null && ghosttyAction != null) {
            clearSuppression("onKeyDown keyCode=$keyCode")
            if (ghosttyAction == GhosttyKeyAction.Press && shouldInvalidateImeMirrorForKey(keyCode)) {
                activeInputConnection?.invalidateImeMirror(
                    restartIme = shouldRestartImeAfterMirrorInvalidate(keyCode),
                )
            }
            if (ghosttyAction != GhosttyKeyAction.Release) activeInputConnection?.trackKeyCaretMove(keyCode)
            onTerminalKey?.invoke(mapped.key, mapped.codepoint, mapped.mods, ghosttyAction, mapped.charCode)
            return true
        }
        val unicodeChar = event.unicodeChar
        if (unicodeChar != 0) {
            clearSuppression("onKeyDown.unicode keyCode=$keyCode")
            emitTerminalText("onKeyDown.unicode", unicodeChar.toChar().toString())
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        logInput("onKeyUp keyCode=$keyCode flags=${event.flags}")
        val ghosttyAction = GhosttyKeyAction.fromAndroid(event.action, event.repeatCount)
        val mapped = KeyMapper.map(keyCode, event.unicodeChar, event.metaState)
        if (mapped != null && ghosttyAction != null) {
            onTerminalKey?.invoke(mapped.key, mapped.codepoint, mapped.mods, ghosttyAction, mapped.charCode)
            return true
        }
        if (event.unicodeChar != 0) return true
        return super.onKeyUp(keyCode, event)
    }

    fun showKeyboard(imm: InputMethodManager?) {
        if (imm == null) return
        inputMethodManager = imm
        if (!hasFocus()) {
            requestFocus()
            requestFocusFromTouch()
        }
        post {
            logInput("showKeyboard.restartInput")
            imm.restartInput(this)
            imm.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection {
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or
            EditorInfo.IME_FLAG_NO_FULLSCREEN or
            EditorInfo.IME_ACTION_NONE
        outAttrs.inputType = terminalImeInputType(disableAutocorrect)
        outAttrs.initialSelStart = CARET_PAD_CHARS + selectionStart.coerceAtLeast(0)
        outAttrs.initialSelEnd = CARET_PAD_CHARS + selectionEnd.coerceAtLeast(0)

        val conn = TerminalInputConnection(this)
        activeInputConnection = conn
        logInput("onCreateInputConnection conn=${conn.connectionId}")
        return conn
    }

    private class TerminalInputConnection(
        private val view: TerminalInputView,
    ) : BaseInputConnection(view, true) {

        val connectionId: Int = System.identityHashCode(this)

        private val maxImeBufferChars = 1024

        private var batchEditDepth = 0
        private var outerBatchBeforeText: String? = null
        private var outerBatchHadDirectEmission = false
        private var directMutationDepth = 0
        private var caretOffset = 0
        private var imeSelectionDirty = false

        override fun getEditable(): Editable = view.editableText

        private fun logConn(message: String) {
            view.logInput("conn=$connectionId $message")
        }

        private fun imeOffset(): Int = CARET_PAD_CHARS + caretOffset

        private fun imeDocument(): String =
            CARET_PAD.substring(0, imeOffset()) +
                getEditable().toString() +
                CARET_PAD.substring(0, CARET_PAD_CHARS - caretOffset)

        private fun imeSelectionStart(): Int =
            imeOffset() + Selection.getSelectionStart(getEditable()).coerceAtLeast(0)

        private fun imeSelectionEnd(): Int =
            imeOffset() + Selection.getSelectionEnd(getEditable()).coerceAtLeast(0)

        private fun toMirror(imePosition: Int): Int =
            (imePosition - imeOffset()).coerceIn(0, getEditable().length)

        private fun moveImeCaret(delta: Int) {
            caretOffset += delta
            if (abs(caretOffset) > CARET_PAD_CHARS / 2) caretOffset = 0
            markImeSelectionChanged()
        }

        private fun markImeSelectionChanged() {
            if (batchEditDepth > 0) {
                imeSelectionDirty = true
                return
            }
            reportImeSelection()
        }

        private fun reportImeSelection() {
            imeSelectionDirty = false
            val editable = getEditable()
            val offset = imeOffset()
            val composingStart = BaseInputConnection.getComposingSpanStart(editable)
            val composingEnd = BaseInputConnection.getComposingSpanEnd(editable)
            val imm = view.inputMethodManager
                ?: view.context.getSystemService(InputMethodManager::class.java)
                ?: return
            imm.updateSelection(
                view,
                imeSelectionStart(),
                imeSelectionEnd(),
                if (composingStart < 0) -1 else offset + composingStart,
                if (composingEnd < 0) -1 else offset + composingEnd,
            )
        }

        private fun emitCaretMove(steps: Int) {
            if (steps == 0) return
            val keyCode = if (steps < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
            val mapped = KeyMapper.map(keyCode, 0, 0) ?: return
            if (view.suppressInput) view.clearSuppression("setSelection caret move")
            logConn("emitCaretMove steps=$steps")
            repeat(abs(steps)) {
                view.onTerminalKey?.invoke(mapped.key, mapped.codepoint, mapped.mods, GhosttyKeyAction.Press, mapped.charCode)
                view.onTerminalKey?.invoke(mapped.key, mapped.codepoint, mapped.mods, GhosttyKeyAction.Release, mapped.charCode)
            }
        }

        fun armSuppression() {
            logConn("armSuppression -> clearImeBuffer")
            clearImeBuffer(restart = false)
        }

        fun invalidateImeMirror(restartIme: Boolean = false) {
            logConn("invalidateImeMirror restartIme=$restartIme -> clearImeBuffer")
            clearImeBuffer(restart = restartIme)
        }

        fun trackKeyCaretMove(keyCode: Int) {
            val delta = when (keyCode) {
                KeyEvent.KEYCODE_DEL, KeyEvent.KEYCODE_DPAD_LEFT -> -1
                KeyEvent.KEYCODE_DPAD_RIGHT -> 1
                else -> return
            }
            moveImeCaret(delta)
        }

        private fun clearImeBuffer(restart: Boolean) {
            val editable = getEditable()
            val mirrorCaret = Selection.getSelectionEnd(editable).coerceAtLeast(0)
            BaseInputConnection.removeComposingSpans(editable)
            if (editable.isNotEmpty()) editable.clear()
            Selection.setSelection(editable, 0)
            moveImeCaret(mirrorCaret)
            logConn("clearImeBuffer restart=$restart")
            if (restart) {
                view.inputMethodManager?.restartInput(view)
            }
        }

        private fun emitTerminalTextWithNewlineMapping(source: String, text: String) {
            val parts = text.split('\n')
            parts.forEachIndexed { index, part ->
                if (part.isNotEmpty()) {
                    view.emitTerminalText("$source.part", part)
                }
                if (index < parts.lastIndex) {
                    view.emitTerminalText("$source.newline", "\r")
                }
            }
        }

        private fun emitDiff(source: String, before: String, after: String) {
            val commonLen = before.zip(after).takeWhile { it.first == it.second }.size
            val deletes = before.length - commonLen
            val inserted = after.substring(commonLen)
            logConn(
                "emitDiff source=$source before=${view.describeText(before)} after=${view.describeText(after)} del=$deletes ins=${view.describeText(inserted)}",
            )
            repeat(deletes) {
                view.emitBackspaceText("$source.diffDelete")
            }
            if (inserted.isNotEmpty()) {
                emitTerminalTextWithNewlineMapping(source, inserted)
            }
        }

        private fun consumeSuppressionIfCleanup(source: String, before: String, after: String): Boolean {
            if (!view.isSuppressionCleanupWindowActive()) return false

            val snapshot = view.suppressionSnapshot
            val isCleanupEvent =
                before == after ||
                    after.isEmpty() ||
                    after == snapshot ||
                    (snapshot.startsWith(after) && after.length <= snapshot.length)

            if (!isCleanupEvent) return false

            logConn(
                "consumeSuppressionIfCleanup source=$source before=${view.describeText(before)} after=${view.describeText(after)} snapshot=${view.describeText(snapshot)}",
            )
            clearImeBuffer(restart = false)
            view.clearSuppression("$source cleanup")
            return true
        }

        private fun reconcileAndEmitMutation(source: String, before: String, after: String) {
            if (consumeSuppressionIfCleanup(source, before, after)) {
                return
            }

            if (view.suppressInput) {
                view.clearSuppression("$source real input")
            }

            emitDiff(source, before, after)

            if (after.contains('\n') || after.contains('\r') || after.length > maxImeBufferChars) {
                clearImeBuffer(restart = true)
            }
        }

        private fun mutateEditableAndEmit(source: String, composing: Boolean, op: () -> Boolean): Boolean {
            val before = getEditable().toString()
            directMutationDepth += 1
            val ok = try {
                op()
            } finally {
                directMutationDepth -= 1
            }
            val after = getEditable().toString()

            logConn(
                "mutate source=$source composing=$composing ok=$ok before=${view.describeText(before)} after=${view.describeText(after)} suppress=${view.suppressInput}",
            )

            if (before != after) {
                outerBatchHadDirectEmission = true
            }

            reconcileAndEmitMutation(source, before, after)

            // Drop committed text from the mirror immediately; a long-lived
            // buffer let one backspace diff into many deletes. Keep only an
            // active composing region, until it's committed or finished.
            if (!composing && getEditable().isNotEmpty()) {
                clearMirrorSilently()
            }
            markImeSelectionChanged()
            return ok
        }

        // Clear the mirror and composing spans without emitting bytes, keeping
        // it empty between commits so a later delete can't over-emit backspaces.
        private fun clearMirrorSilently() {
            val editable = getEditable()
            val mirrorCaret = Selection.getSelectionEnd(editable).coerceAtLeast(0)
            BaseInputConnection.removeComposingSpans(editable)
            if (editable.isNotEmpty()) editable.clear()
            Selection.setSelection(editable, 0)
            moveImeCaret(mirrorCaret)
            logConn("clearMirrorSilently")
        }

        override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
            logConn(
                "commitText text=${view.describeText((text ?: "").toString())} cursor=$newCursorPosition",
            )
            return mutateEditableAndEmit("commitText", composing = false) {
                super.commitText(text ?: "", newCursorPosition)
            }
        }

        override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean {
            logConn(
                "setComposingText text=${view.describeText((text ?: "").toString())} cursor=$newCursorPosition",
            )
            // Empty composing text ends composition; treat as a commit so the
            // mirror is dropped instead of holding stale state.
            val stillComposing = !text.isNullOrEmpty()
            return mutateEditableAndEmit("setComposingText", composing = stillComposing) {
                super.setComposingText(text ?: "", newCursorPosition)
            }
        }

        override fun finishComposingText(): Boolean {
            logConn("finishComposingText")
            val ok = super.finishComposingText()
            // Composing region is committed; drop the mirror copy so a later
            // backspace can't mass-delete it.
            if (getEditable().isNotEmpty()) clearMirrorSilently()
            return ok
        }

        override fun setComposingRegion(start: Int, end: Int): Boolean {
            logConn("setComposingRegion start=$start end=$end")
            return super.setComposingRegion(toMirror(start), toMirror(end))
        }

        override fun setSelection(start: Int, end: Int): Boolean {
            logConn("setSelection start=$start end=$end")
            if (
                start != end ||
                getEditable().isNotEmpty() ||
                directMutationDepth > 0 ||
                view.isSuppressionCleanupWindowActive()
            ) {
                return super.setSelection(toMirror(start), toMirror(end))
            }
            val target = (start - CARET_PAD_CHARS).coerceIn(-CARET_PAD_CHARS, CARET_PAD_CHARS)
            val steps = target - caretOffset
            caretOffset = target
            if (batchEditDepth == 0) emitCaretMove(steps)
            markImeSelectionChanged()
            return true
        }

        override fun getTextBeforeCursor(n: Int, flags: Int): CharSequence {
            val end = imeSelectionStart()
            return imeDocument().substring((end - n).coerceAtLeast(0), end)
        }

        override fun getTextAfterCursor(n: Int, flags: Int): CharSequence {
            val document = imeDocument()
            val start = imeSelectionEnd()
            return document.substring(start, (start + n).coerceAtMost(document.length))
        }

        @RequiresApi(Build.VERSION_CODES.S)
        override fun getSurroundingText(beforeLength: Int, afterLength: Int, flags: Int): SurroundingText {
            val document = imeDocument()
            val selStart = imeSelectionStart()
            val selEnd = imeSelectionEnd()
            val start = (selStart - beforeLength).coerceAtLeast(0)
            val end = (selEnd + afterLength).coerceAtMost(document.length)
            return SurroundingText(document.substring(start, end), selStart - start, selEnd - start, start)
        }

        override fun getExtractedText(request: ExtractedTextRequest?, flags: Int): ExtractedText {
            val extracted = ExtractedText().apply {
                text = imeDocument()
                startOffset = 0
                partialStartOffset = -1
                partialEndOffset = -1
                selectionStart = imeSelectionStart()
                selectionEnd = imeSelectionEnd()
            }
            logConn(
                "getExtractedText flags=$flags text=${view.describeText(extracted.text.toString())} sel=${extracted.selectionStart}..${extracted.selectionEnd}",
            )
            return extracted
        }

        override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
            val mirrorWasEmpty = getEditable().isEmpty()
            val ok = deleteSurroundingTextAndEmit(beforeLength, afterLength)
            moveImeCaret(if (mirrorWasEmpty) -beforeLength.coerceAtLeast(0) else 0)
            return ok
        }

        private fun deleteSurroundingTextAndEmit(beforeLength: Int, afterLength: Int): Boolean {
            val before = getEditable().toString()
            val ok = super.deleteSurroundingText(beforeLength, afterLength)
            val after = getEditable().toString()
            logConn(
                "deleteSurroundingText beforeLen=$beforeLength afterLen=$afterLength ok=$ok before=${view.describeText(before)} after=${view.describeText(after)} suppress=${view.suppressInput}",
            )

            // Special case: in the suppression window, a delete that did
            // nothing (editable already empty) is the IME's cleanup. Swallow it.
            if (view.isSuppressionCleanupWindowActive() && before == after) {
                logConn("deleteSurroundingText cleanup swallowed")
                clearImeBuffer(restart = false)
                view.clearSuppression("deleteSurroundingText cleanup")
                return ok
            }

            if (view.suppressInput) {
                view.clearSuppression("deleteSurroundingText real input")
            }

            if (before != after) {
                emitDiff("deleteSurroundingText", before, after)
            } else {
                // Editable was already empty but the IME still wants
                // characters deleted on the terminal side.
                repeat(beforeLength) {
                    view.emitBackspaceText("deleteSurroundingText.before")
                }
                repeat(afterLength) {
                    view.emitTerminalText("deleteSurroundingText.after", "\u001b[3~")
                }
            }
            return ok
        }

        @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
        override fun replaceText(
            start: Int,
            end: Int,
            text: CharSequence,
            newCursorPosition: Int,
            textAttribute: TextAttribute?,
        ): Boolean {
            logConn("replaceText start=$start end=$end text=${view.describeText(text.toString())}")
            if (getEditable().isNotEmpty()) {
                return mutateEditableAndEmit("replaceText", composing = false) {
                    super.replaceText(toMirror(start), toMirror(end), text, newCursorPosition, textAttribute)
                }
            }
            val low = (minOf(start, end) - CARET_PAD_CHARS).coerceIn(-CARET_PAD_CHARS, CARET_PAD_CHARS)
            val high = (maxOf(start, end) - CARET_PAD_CHARS).coerceIn(-CARET_PAD_CHARS, CARET_PAD_CHARS)
            val replacement = text.toString().filterNot { it == '\n' || it == '\r' }
            emitCaretMove(high - caretOffset)
            repeat(high - low) { view.emitBackspaceText("replaceText") }
            if (replacement.isNotEmpty()) view.emitTerminalText("replaceText", replacement)
            caretOffset = low + replacement.length
            markImeSelectionChanged()
            return true
        }

        override fun beginBatchEdit(): Boolean {
            if (batchEditDepth == 0) {
                outerBatchBeforeText = getEditable().toString()
                outerBatchHadDirectEmission = false
            }
            batchEditDepth += 1
            logConn("beginBatchEdit depth=$batchEditDepth")
            return super.beginBatchEdit()
        }

        override fun endBatchEdit(): Boolean {
            val ok = super.endBatchEdit()
            val editableAfter = getEditable().toString()
            logConn("endBatchEdit ok=$ok depth=$batchEditDepth editable=${view.describeText(editableAfter)}")

            if (batchEditDepth > 0) {
                batchEditDepth -= 1
            }

            if (batchEditDepth == 0) {
                val batchBefore = outerBatchBeforeText
                outerBatchBeforeText = null
                val hadDirectEmission = outerBatchHadDirectEmission
                outerBatchHadDirectEmission = false

                if (directMutationDepth > 0 && batchBefore != editableAfter) {
                    // This outer batch is closing inside a direct mutation callback
                    // (commitText/setComposingText/delete). That callback will emit
                    // the diff once it regains control after super.* returns.
                    outerBatchHadDirectEmission = true
                }

                if (batchBefore != null && batchBefore != editableAfter && !hadDirectEmission && directMutationDepth == 0) {
                    logConn(
                        "endBatchEdit reconcile before=${view.describeText(batchBefore)} after=${view.describeText(editableAfter)}",
                    )
                    reconcileAndEmitMutation("endBatchEdit", batchBefore, editableAfter)
                }

                if (imeSelectionDirty) reportImeSelection()
            }

            return ok
        }

        override fun sendKeyEvent(event: KeyEvent): Boolean {
            logConn(
                "sendKeyEvent action=${event.action} keyCode=${event.keyCode} unicode=${event.unicodeChar} meta=${event.metaState} flags=${event.flags}",
            )
            val ghosttyAction = GhosttyKeyAction.fromAndroid(event.action, event.repeatCount)
            if (ghosttyAction != null) {
                val mapped = KeyMapper.map(event.keyCode, event.unicodeChar, event.metaState)
                if (mapped != null) {
                    if (ghosttyAction == GhosttyKeyAction.Press && view.shouldInvalidateImeMirrorForKey(event.keyCode)) {
                        invalidateImeMirror(
                            restartIme = view.shouldRestartImeAfterMirrorInvalidate(event.keyCode),
                        )
                    }
                    if (ghosttyAction != GhosttyKeyAction.Release) trackKeyCaretMove(event.keyCode)
                    view.onTerminalKey?.invoke(mapped.key, mapped.codepoint, mapped.mods, ghosttyAction, mapped.charCode)
                    return true
                }
            }
            return super.sendKeyEvent(event)
        }
    }
}
