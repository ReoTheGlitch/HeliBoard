// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.keyboard.emoji

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.text.TextUtils
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import helium314.keyboard.event.HapticEvent
import helium314.keyboard.keyboard.KeyboardActionListener
import helium314.keyboard.latin.AudioAndHapticFeedbackManager
import helium314.keyboard.keyboard.KeyboardTypeface
import helium314.keyboard.keyboard.MainKeyboardView
import helium314.keyboard.keyboard.clipboard.ClipboardInputKeyboard
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.common.Constants
import helium314.keyboard.latin.common.StringUtils
import helium314.keyboard.latin.settings.Settings

/**
 * The tabs that convert text (big letters like 🇷 🇪 🇴, runes, Galactic letters): text typed with the normal keyboard
 * is shown converted, ✓ or enter types it in the app. The texts made before are shown in a row, a tap types one again.
 */
internal class BigLettersPanel(context: Context, attrs: AttributeSet?) : LinearLayout(context, attrs) {
    private val density = resources.displayMetrics.density
    private val gap = (4 * density).toInt()
    private val padding = (12 * density).toInt()
    private val text = StringBuilder()
    var style = TextStyle.BIG_LETTERS
        private set
    private val styleRow = LinearLayout(context).apply { orientation = HORIZONTAL }
    private var listener: KeyboardActionListener = KeyboardActionListener.EMPTY_LISTENER
    private var textColor = Color.BLACK
    private val accentColor get() = Settings.getValues().mColors.get(ColorType.ACTION_KEY_BACKGROUND)
    private val onAccentColor get() = Settings.getValues().mColors.get(ColorType.ACTION_KEY_ICON)

    private val field = TextView(context).apply {
        setSingleLine(true)
        ellipsize = TextUtils.TruncateAt.START // the end is where the user types
        gravity = Gravity.CENTER_VERTICAL
        setPadding(padding, 0, padding, 0)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
    }
    private val insertButton = iconButton(R.drawable.sym_keyboard_done_lxx, R.string.big_letters_insert) { insert() }
    private val closeButton = iconButton(R.drawable.ic_close, R.string.big_letters_close) {
        listener.onCodeInput(KeyCode.ALPHA, Constants.NOT_A_COORDINATE, Constants.NOT_A_COORDINATE, false)
    }
    private val recentRow = LinearLayout(context).apply { orientation = HORIZONTAL }
    private val recentScroll = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        addView(recentRow)
    }
    lateinit var inputKeyboard: ClipboardInputKeyboard
        private set

    init {
        orientation = VERTICAL
        isClickable = true // the emoji pages below should not get touches
    }

    override fun onFinishInflate() {
        super.onFinishInflate()
        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            setPadding(gap, gap, gap, gap)
            addView(field, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply { marginEnd = gap })
            addView(insertButton, LayoutParams((44 * density).toInt(), LayoutParams.MATCH_PARENT))
            addView(closeButton, LayoutParams((44 * density).toInt(), LayoutParams.MATCH_PARENT))
        }
        addView(header, 0, LayoutParams(LayoutParams.MATCH_PARENT, (52 * density).toInt()))
        addView(styleRow, 1, LayoutParams(LayoutParams.MATCH_PARENT, (40 * density).toInt()).apply { marginStart = gap; marginEnd = gap })
        addView(recentScroll, 2, LayoutParams(LayoutParams.MATCH_PARENT, (44 * density).toInt()))
        inputKeyboard = ClipboardInputKeyboard(context, findViewById<MainKeyboardView>(R.id.big_letters_keyboard)).apply {
            onText = { text.append(it); showText() }
            onDelete = {
                // with nothing typed here it deletes in the app, to correct what was inserted
                if (text.isEmpty()) listener.onCodeInput(KeyCode.DELETE, Constants.NOT_A_COORDINATE, Constants.NOT_A_COORDINATE, false)
                else {
                    text.setLength(text.length - Character.charCount(Character.codePointBefore(text, text.length)))
                    showText()
                }
            }
            onEnter = {
                if (text.isEmpty()) listener.onCodeInput(Constants.CODE_ENTER, Constants.NOT_A_COORDINATE, Constants.NOT_A_COORDINATE, false)
                else insert()
            }
        }
    }

    /** shows the panel with the normal keyboard to type the text */
    fun start(listener: KeyboardActionListener) {
        this.listener = listener
        style = TextStyle.saved()
        textColor = Settings.getValues().mColors.get(ColorType.KEY_TEXT)
        field.setTextColor(textColor)
        field.setHintTextColor(ColorUtils.setAlphaComponent(textColor, 120))
        field.hint = context.getString(style.hintId)
        field.background = pill(ColorUtils.setAlphaComponent(textColor, 26))
        insertButton.setColorFilter(onAccentColor)
        insertButton.background = pill(accentColor)
        closeButton.setColorFilter(textColor)
        inputKeyboard.feedbackListener = listener
        inputKeyboard.start(shift = false)
        showStyles()
        showText()
        showRecents()
        isVisible = true
    }

    /** the typed text stays, so it can be seen in each style */
    fun selectStyle(newStyle: TextStyle) {
        if (newStyle == style) return
        style = newStyle
        TextStyle.save(newStyle)
        field.hint = context.getString(newStyle.hintId)
        showStyles()
        showText()
        showRecents()
    }

    private fun showStyles() {
        styleRow.removeAllViews()
        TextStyle.entries.forEach { s ->
            val selected = s == style
            styleRow.addView(TextView(context).apply {
                text = context.getString(s.labelId)
                contentDescription = text
                maxLines = 1
                gravity = Gravity.CENTER
                setTextColor(if (selected) onAccentColor else textColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                background = StateListDrawable().apply {
                    addState(intArrayOf(android.R.attr.state_pressed), pill(ColorUtils.setAlphaComponent(textColor, 64)))
                    addState(intArrayOf(), pill(if (selected) accentColor else ColorUtils.setAlphaComponent(textColor, 26)))
                }
                isSelected = selected
                setOnClickListener { feedback(it); selectStyle(s) }
            }, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply { setMargins(gap, gap, gap, gap) })
        }
    }

    /** hides the panel, text that was not inserted is dropped so it doesn't show up in another app */
    fun stop() {
        isVisible = false
        text.setLength(0)
    }

    val currentText: String get() = text.toString()

    private fun showText() {
        field.text = style.convert(text)
        field.typeface = if (text.isEmpty()) KeyboardTypeface.customTypeface() ?: Typeface.DEFAULT else emojiTypeface()
        insertButton.alpha = if (text.isEmpty()) 0.4f else 1f
    }

    /** types the big letters in the app and keeps the text in the recents */
    fun insert() {
        if (text.isEmpty()) return
        val plain = text.toString()
        listener.onTextInput(style.textToType(plain))
        if (!Settings.getValues().mIncognitoModeEnabled) style.recents.add(plain)
        text.setLength(0)
        showText()
        showRecents()
    }

    private fun showRecents() {
        recentRow.removeAllViews()
        val recents = style.recents.get()
        // the row stays, so the keyboard doesn't change its height when the first text is added
        if (recents.isEmpty()) {
            recentRow.addView(TextView(context).apply {
                text = context.getString(R.string.text_style_recents_empty)
                maxLines = 1
                gravity = Gravity.CENTER_VERTICAL
                setTextColor(ColorUtils.setAlphaComponent(textColor, 130))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setPadding(padding, 0, padding, 0)
            }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
        }
        recents.forEach { plain ->
            recentRow.addView(TextView(context).apply {
                text = style.convert(plain)
                typeface = emojiTypeface()
                maxLines = 1 // not singleLine: that scrolls horizontally, and centered text would be outside the chip
                gravity = Gravity.CENTER
                setTextColor(textColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                setPadding(padding, 0, padding, 0)
                background = StateListDrawable().apply {
                    addState(intArrayOf(android.R.attr.state_pressed), pill(ColorUtils.setAlphaComponent(textColor, 64)))
                    addState(intArrayOf(), pill(ColorUtils.setAlphaComponent(textColor, 26)))
                }
                contentDescription = plain
                setOnClickListener {
                    feedback(it)
                    listener.onTextInput(style.textToType(plain))
                    if (!Settings.getValues().mIncognitoModeEnabled) style.recents.add(plain)
                }
                setOnLongClickListener {
                    feedback(it, HapticEvent.KEY_LONG_PRESS)
                    style.recents.remove(plain)
                    showRecents()
                    true
                }
            }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT).apply { setMargins(gap, gap, gap, gap) })
        }
    }

    // big letters are emojis (other letters fall back to the system font), runes and Galactic letters are normal text
    private fun emojiTypeface() = (if (style == TextStyle.BIG_LETTERS) KeyboardTypeface.emojiTypeface() else null)
        ?: KeyboardTypeface.customTypeface() ?: Typeface.DEFAULT

    // sound and vibration like a key
    private fun feedback(view: android.view.View, event: HapticEvent = HapticEvent.KEY_PRESS) =
        AudioAndHapticFeedbackManager.getInstance().performHapticAndAudioFeedback(KeyCode.NOT_SPECIFIED, view, event)

    private fun pill(color: Int): Drawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = 100 * density
        setColor(color)
    }

    private fun iconButton(iconId: Int, descriptionId: Int, onClick: () -> Unit) = ImageView(context).apply {
        setImageDrawable(ContextCompat.getDrawable(context, iconId))
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        setPadding(gap * 2, gap * 2, gap * 2, gap * 2)
        contentDescription = context.getString(descriptionId)
        setOnClickListener { feedback(it); onClick() }
    }
}
