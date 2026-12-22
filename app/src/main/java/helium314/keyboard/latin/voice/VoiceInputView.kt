// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.voice

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputConnection
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.view.isVisible
import helium314.keyboard.event.HapticEvent
import helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import helium314.keyboard.latin.AudioAndHapticFeedbackManager
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.settings.SettingsActivity
import helium314.keyboard.settings.SettingsDestination
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors

/**
 * Built-in voice typing, opened with the voice key over the keyboard: it listens at once, a tap on the big
 * microphone stops and writes it down with whisper on the phone, then it can listen again. The audio only exists
 * in memory, and the text is committed as whisper heard it.
 */
class VoiceInputView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : LinearLayout(context, attrs) {
    enum class State { NO_MODEL, NO_PERMISSION, READY, RECORDING, TRANSCRIBING }

    private val density = resources.displayMetrics.density
    private val gap = (4 * density).toInt()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null
    private var textColor = Color.BLACK
    private val accentColor get() = Settings.getValues().mColors.get(ColorType.ACTION_KEY_BACKGROUND)

    /** the app's text; null when the keyboard is not connected */
    var inputConnection: () -> InputConnection? = { null }
    var onClose: () -> Unit = {}
    /** the height of the keyboard below, the panel takes its place */
    var keyboardHeight: () -> Int = { 0 }

    var state = State.READY
        private set
    private var level = 0f
    private val recorder: VoiceRecorder = VoiceRecorder(
        onLevel = { l -> post { level = l; mic.invalidate() } },
        onFull = { post { if (state == State.RECORDING) finishRecording() } },
        onError = { post { if (state == State.RECORDING) { recorder.cancel(); show(State.READY, context.getString(R.string.voice_mic_failed)) } } },
    )
    private val store by lazy { VoiceModelStore.forContext(context) }
    private var model: File? = null

    private val title = TextView(context).apply {
        text = context.getString(R.string.voice_typing)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        gravity = Gravity.CENTER_VERTICAL
        setPadding(gap * 4, 0, gap * 2, 0)
    }
    private val languageButton = TextView(context).apply {
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setPadding(gap * 3, gap, gap * 3, gap)
        setOnClickListener { feedback(it); nextLanguage() }
    }
    private val closeButton = ImageView(context).apply {
        setImageDrawable(ContextCompat.getDrawable(context, R.drawable.ic_close))
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        setPadding(gap * 2, gap * 2, gap * 2, gap * 2)
        contentDescription = context.getString(R.string.big_letters_close)
        setOnClickListener { feedback(it); onClose() }
    }
    private val mic = MicButton(context).apply {
        contentDescription = context.getString(R.string.spoken_description_mic)
        setOnClickListener { feedback(it); onMicClicked() }
    }
    private val status = TextView(context).apply {
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        setPadding(gap * 4, gap * 2, gap * 4, gap)
    }
    private val action = TextView(context).apply {
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        setPadding(gap * 5, gap * 2, gap * 5, gap * 2)
        minHeight = (40 * density).toInt()
        setOnClickListener { feedback(it); onAction() }
    }

    init {
        orientation = VERTICAL
        isClickable = true // the keyboard below does not get touches
        addView(LinearLayout(context).apply {
            orientation = HORIZONTAL
            addView(title, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
            addView(languageButton, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
            addView(closeButton, LayoutParams((44 * density).toInt(), LayoutParams.MATCH_PARENT))
            minimumHeight = (44 * density).toInt()
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(FrameLayout(context).apply {
            addView(mic, FrameLayout.LayoutParams((120 * density).toInt(), (120 * density).toInt(), Gravity.CENTER))
        }, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        addView(status, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER
            addView(action, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
            setPadding(0, 0, 0, gap * 3)
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val height = keyboardHeight()
        super.onMeasure(widthMeasureSpec, if (height > 0) MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY) else heightMeasureSpec)
    }

    /** when shown: listens at once when it can */
    fun start() {
        val colors = Settings.getValues().mColors
        textColor = colors.get(ColorType.KEY_TEXT)
        colors.setBackground(this, ColorType.MAIN_BACKGROUND)
        title.setTextColor(textColor)
        status.setTextColor(ColorUtils.setAlphaComponent(textColor, 200))
        closeButton.setColorFilter(textColor)
        languageButton.setTextColor(textColor)
        languageButton.background = pill(ColorUtils.setAlphaComponent(textColor, 30))
        action.setTextColor(textColor)
        action.background = pill(ColorUtils.setAlphaComponent(textColor, 30))
        updateLanguage()
        val prefs = context.prefs()
        model = VoiceSettings.usableModel(prefs, store)?.let { store.file(it) }
        when {
            model == null -> show(State.NO_MODEL)
            !VoiceRecorder.hasPermission(context) -> show(State.NO_PERMISSION)
            else -> {
                preload()
                startRecording()
            }
        }
    }

    /** when hidden: stops listening, forgets the audio and frees the model */
    fun stop() {
        recorder.cancel()
        scope.coroutineContext.cancelChildren()
        job = null
        engines.abort()
        scope.launch(engineDispatcher) { engines.release() }
        state = State.READY
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        stop()
    }

    private fun preload() {
        val file = model ?: return
        scope.launch(engineDispatcher) { engines.get(file) }
    }

    private fun onMicClicked() {
        when (state) {
            State.RECORDING -> finishRecording()
            State.READY -> startRecording()
            State.NO_PERMISSION -> VoicePermissionActivity.start(context)
            State.NO_MODEL -> openSettings()
            State.TRANSCRIBING -> {}
        }
    }

    private fun onAction() {
        when (state) {
            State.NO_MODEL -> openSettings()
            State.NO_PERMISSION -> VoicePermissionActivity.start(context)
            State.RECORDING -> { recorder.cancel(); show(State.READY) }
            State.TRANSCRIBING -> {
                job?.cancel()
                engines.abort()
                show(State.READY)
            }
            State.READY -> onClose()
        }
    }

    private fun startRecording() {
        if (!VoiceRecorder.hasPermission(context)) return show(State.NO_PERMISSION)
        if (!recorder.start(context)) return show(State.READY, context.getString(R.string.voice_mic_failed))
        show(State.RECORDING)
    }

    private fun finishRecording() {
        val file = model ?: return show(State.NO_MODEL)
        show(State.TRANSCRIBING)
        val prefs = context.prefs()
        val language = VoiceSettings.language(prefs).code
        val prompt = if (VoiceSettings.useChatWords(prefs)) VoiceText.prompt(language) else ""
        job = scope.launch {
            val samples = withContext(Dispatchers.Default) { recorder.stop() }
            if (samples.size < VoiceAudio.WHISPER_RATE / 3) return@launch show(State.READY, context.getString(R.string.voice_nothing_heard))
            val quiet = VoiceAudio.isQuiet(samples)
            val result = withContext(engineDispatcher) {
                val engine = engines.get(file) ?: return@withContext null
                ensureActive() // cancelled while the model was loading
                engine.transcribe(samples, language, prompt).also { samples.fill(0f) } ?: ""
            }
            if (result == null) return@launch show(State.READY, context.getString(R.string.voice_failed))
            if (VoiceText.isPromptEcho(result, prompt, quiet) || !commit(result)) show(State.READY, context.getString(R.string.voice_nothing_heard))
            else show(State.READY)
        }
    }

    /** the text after the text before the cursor, with a space when needed; false when nothing was heard */
    private fun commit(raw: String): Boolean {
        val ic = inputConnection() ?: return false
        val text = VoiceText.prepare(raw, ic.getTextBeforeCursor(1, 0))
        if (text.isEmpty()) return false
        ic.beginBatchEdit()
        ic.finishComposingText()
        ic.commitText(text, 1)
        ic.endBatchEdit()
        return true
    }

    private fun show(newState: State, message: String? = null) {
        state = newState
        if (newState != State.RECORDING) level = 0f
        status.text = message ?: context.getString(when (newState) {
            State.NO_MODEL -> R.string.voice_no_model
            State.NO_PERMISSION -> R.string.voice_no_permission
            State.READY -> R.string.voice_tap_to_speak
            State.RECORDING -> R.string.voice_listening
            State.TRANSCRIBING -> R.string.voice_transcribing
        })
        action.text = context.getString(when (newState) {
            State.NO_MODEL -> R.string.voice_open_settings
            State.NO_PERMISSION -> R.string.voice_allow_microphone
            State.READY -> R.string.big_letters_close
            State.RECORDING, State.TRANSCRIBING -> R.string.voice_cancel
        })
        action.isVisible = true
        mic.alpha = if (newState == State.TRANSCRIBING) 0.5f else 1f
        mic.invalidate()
    }

    private fun nextLanguage() {
        val prefs = context.prefs()
        val languages = VoiceSettings.Language.entries
        VoiceSettings.setLanguage(prefs, languages[(VoiceSettings.language(prefs).ordinal + 1) % languages.size])
        updateLanguage()
    }

    private fun updateLanguage() {
        languageButton.text = when (VoiceSettings.language(context.prefs())) {
            VoiceSettings.Language.AUTO -> context.getString(R.string.voice_language_auto)
            VoiceSettings.Language.ENGLISH -> "EN"
            VoiceSettings.Language.ARABIC -> "عربي"
        }
    }

    private fun openSettings() {
        onClose()
        context.startActivity(Intent(context, SettingsActivity::class.java)
            .putExtra(SettingsActivity.EXTRA_DESTINATION, SettingsDestination.Voice)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
    }

    private fun pill(color: Int) = GradientDrawable().apply {
        cornerRadius = 18 * density
        setColor(color)
    }

    private fun feedback(view: View) = AudioAndHapticFeedbackManager.getInstance()
        .performHapticAndAudioFeedback(KeyCode.NOT_SPECIFIED, view, HapticEvent.KEY_PRESS)

    /** a round button in the accent color with a microphone, and a ring that follows the voice while listening */
    private inner class MicButton(context: Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val icon = ContextCompat.getDrawable(context, R.drawable.sym_keyboard_voice_rounded)?.mutate()

        override fun onDraw(canvas: Canvas) {
            val cx = width / 2f
            val cy = height / 2f
            val radius = minOf(cx, cy) * 0.7f
            val accent = accentColor or 0xff000000.toInt()
            if (state == State.RECORDING) {
                paint.color = ColorUtils.setAlphaComponent(accent, 70)
                canvas.drawCircle(cx, cy, radius * (1f + 0.42f * level), paint)
            }
            paint.color = if (state == State.RECORDING) Color.rgb(211, 47, 47) else accent
            canvas.drawCircle(cx, cy, radius, paint)
            icon?.let {
                val onAccent = if (ColorUtils.calculateContrast(Color.WHITE, paint.color) >= 3) Color.WHITE else Color.BLACK
                it.setTint(onAccent)
                val half = (radius * 0.5f).toInt()
                it.setBounds(cx.toInt() - half, cy.toInt() - half, cx.toInt() + half, cy.toInt() + half)
                it.draw(canvas)
            }
        }
    }

    companion object {
        /** all work with the model on one thread: loading, writing down and freeing never overlap */
        private val engineDispatcher = Executors.newSingleThreadExecutor { Thread(it, "whisper") }.asCoroutineDispatcher()
        private val engines = EngineCache()
    }

    /** the loaded model, kept while the panel is open */
    private class EngineCache {
        @Volatile private var engine: WhisperEngine? = null
        private var file: File? = null

        /** only on the engine thread */
        fun get(model: File): WhisperEngine? {
            if (file == model && engine != null) return engine
            release()
            engine = WhisperEngine.open(model)
            file = model
            return engine
        }

        /** only on the engine thread */
        fun release() {
            engine?.close()
            engine = null
            file = null
        }

        /** from any thread */
        fun abort() { engine?.abort() }
    }
}
