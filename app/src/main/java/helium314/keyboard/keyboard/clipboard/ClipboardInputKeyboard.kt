// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.keyboard.clipboard

import android.content.Context
import android.text.InputType
import android.view.inputmethod.EditorInfo
import helium314.keyboard.keyboard.KeyboardActionListener
import helium314.keyboard.keyboard.KeyboardLayoutSet
import helium314.keyboard.keyboard.MainKeyboardView
import helium314.keyboard.keyboard.PointerTracker
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.common.Constants
import helium314.keyboard.latin.common.StringUtils
import helium314.keyboard.event.HapticEvent
import helium314.keyboard.keyboard.KeyboardElement

/**
 * The normal keyboard (letters, symbols, popups), shown in the clipboard panel to type folder names and the search text.
 * Input methods can not get text input focus for an EditText in their own window, so the keys are handled here
 * and the typed text is given to [onText], [onDelete] and [onEnter]. The shift and symbols state is kept here too,
 * the state of the main keyboard is not changed.
 */
class ClipboardInputKeyboard(private val context: Context, val view: MainKeyboardView) : KeyboardActionListener.Adapter() {

    var onText: ((String) -> Unit)? = null
    var onDelete: (() -> Unit)? = null
    var onEnter: (() -> Unit)? = null

    /** the listener of the main keyboard, only used for the sound and vibration of the keys */
    var feedbackListener: KeyboardActionListener? = null

    private var layoutSet: KeyboardLayoutSet? = null
    private var symbols = false
    private var shifted = false
    private var shiftLocked = false

    /** shows the letters, [shift] makes the first letter upper case */
    fun start(shift: Boolean) {
        layoutSet = build()
        symbols = false
        shifted = shift
        shiftLocked = false
        view.setKeyboardActionListener(this)
        PointerTracker.switchTo(view)
        showKeyboard()
    }

    private fun build(): KeyboardLayoutSet {
        val editorInfo = EditorInfo().apply {
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_ACTION_DONE
        }
        return KeyboardLayoutSet.Builder.buildClipboardInput(context, editorInfo)
    }

    private fun showKeyboard() {
        val element = when {
            symbols && shifted -> KeyboardElement.SYMBOLS_SHIFTED
            symbols -> KeyboardElement.SYMBOLS
            shiftLocked -> KeyboardElement.ALPHABET_SHIFT_LOCKED
            shifted -> KeyboardElement.ALPHABET_MANUAL_SHIFTED
            else -> KeyboardElement.ALPHABET
        }
        val keyboard = layoutSet?.getKeyboard(element) ?: return
        view.setKeyboard(keyboard)
    }

    override fun onPressKey(primaryCode: Int, repeatCount: Int, pointerCount: Int, hapticEvent: HapticEvent) {
        // not the real code: the main keyboard would change its shift state
        feedbackListener?.onPressKey(KeyCode.NOT_SPECIFIED, repeatCount, pointerCount, hapticEvent)
    }

    override fun onLongPressKey(primaryCode: Int) {
        feedbackListener?.onLongPressKey(KeyCode.NOT_SPECIFIED)
    }

    override fun onCodeInput(primaryCode: Int, x: Int, y: Int, isKeyRepeat: Boolean) {
        when (primaryCode) {
            KeyCode.DELETE -> onDelete?.invoke()
            KeyCode.SHIFT -> {
                if (symbols) shifted = !shifted
                else if (shiftLocked) { shiftLocked = false; shifted = false }
                else shifted = !shifted
                showKeyboard()
            }
            KeyCode.CAPS_LOCK -> {
                symbols = false
                shiftLocked = !shiftLocked
                shifted = shiftLocked
                showKeyboard()
            }
            KeyCode.SYMBOL_ALPHA -> { symbols = !symbols; shifted = false; shiftLocked = false; showKeyboard() }
            KeyCode.SYMBOL -> { symbols = true; shifted = false; shiftLocked = false; showKeyboard() }
            KeyCode.ALPHA -> { symbols = false; shifted = false; shiftLocked = false; showKeyboard() }
            Constants.CODE_ENTER, KeyCode.SHIFT_ENTER -> onEnter?.invoke()
            KeyCode.TAB -> type(" ")
            else -> if (primaryCode > 0) type(StringUtils.newSingleCodePointString(primaryCode))
            // other function keys (emoji, language switch, settings, ...) do nothing here
        }
    }

    override fun onTextInput(text: String) {
        type(text)
    }

    private fun type(text: String) {
        if (text.isEmpty()) return
        onText?.invoke(text)
        if (shifted && !shiftLocked && !symbols) { // shift is for one letter
            shifted = false
            showKeyboard()
        }
    }
}
