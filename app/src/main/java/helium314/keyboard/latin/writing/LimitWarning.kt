// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.RelativeLayout
import android.widget.TextView
import androidx.core.util.Supplier // the one of Java needs Android 7
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.prefs
import java.util.concurrent.Executors

/**
 * A small "⚠ Mia: no anal" at the end of the suggestion strip when the text names something the partner of this app said
 * no to, see [Limits]. It only tells, and goes away by itself or with a tap; the same one is not shown again for this text.
 * The text is looked at when typing pauses, the partners are read and compared in the background.
 */
class LimitWarning(private val context: Context) {
    private val handler = Handler(Looper.getMainLooper())
    /** what was shown for this text */
    private val seen = HashSet<Limits.Hit>()
    private var view: TextView? = null
    /** changes with each text field, a late result of another one is dropped */
    private var field = 0
    private var firstChange = 0L
    private var pending: Runnable? = null
    private val hideLater = Runnable { hide() }

    /** the text or the cursor changed; [text] (before the cursor, null where it must not be looked at) and [strip] are asked later */
    fun textChanged(app: String?, text: Supplier<CharSequence?>, strip: Supplier<ViewGroup?>) {
        val now = android.os.SystemClock.uptimeMillis()
        if (pending == null) firstChange = now
        pending?.let { handler.removeCallbacks(it) }
        // typing without a pause: look at the finished words now and then
        val typing = now - firstChange > MAX_WAIT_MS
        val run = Runnable { pending = null; check(app, text, strip, typing) }
        pending = run
        handler.postDelayed(run, if (typing) 0 else PAUSE_MS)
    }

    /** another text field, or the keyboard is closed */
    fun reset() {
        field++
        pending?.let { handler.removeCallbacks(it) }
        pending = null
        seen.clear()
        hide()
    }

    private fun check(app: String?, text: Supplier<CharSequence?>, strip: Supplier<ViewGroup?>, typing: Boolean) {
        val prefs = context.prefs()
        if (app == null || !prefs.getBoolean(PREF, true) || WritingLock.isPanic(prefs) || WritingLock.isLocked(prefs)) return hide()
        val before = text.get()?.toString() ?: return hide()
        // sent or deleted, what comes next is a new text
        if (before.isBlank()) { seen.clear(); return hide() }
        val words = if (typing) before.dropLastWhile { it.isLetterOrDigit() } else before
        val asked = field
        executor.execute {
            val hits = runCatching {
                val partners = Partners.load(context)
                if (partners.none { app in it.apps }) emptyList()
                else {
                    val scenes = Scenes.load(context)
                    if (GroupChat.isOn(scenes.scene, Story.of(context, scenes.scene))) {
                        // all of the group read it, and the names in front of the lines are not what is said
                        val names = scenes.scene?.partners.orEmpty()
                        Limits.find(GroupChat.withoutNames(words, names), names.flatMap { Limits.partnersFor(partners, app, it) }.distinctBy { it.id })
                    } else Limits.find(words, Limits.partnersFor(partners, app, scenes.scene?.partners?.getOrNull(scenes.focus)))
                }
            }.getOrDefault(emptyList())
            handler.post {
                if (asked != field || WritingLock.isPanic(prefs) || WritingLock.isLocked(prefs)) return@post
                hits.firstOrNull { it !in seen }?.let { hit -> strip.get()?.let { show(hit, it) } }
            }
        }
    }

    private fun show(hit: Limits.Hit, strip: ViewGroup) {
        hide()
        if (!strip.isShown) return
        seen.add(hit)
        val colors = Settings.getValues().mColors
        val density = context.resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()
        val accent = colors.get(ColorType.ACTION_KEY_BACKGROUND) or 0xff000000.toInt()
        view = TextView(context).apply {
            text = context.getString(R.string.writing_limit_warning, hit.name, hit.label)
            contentDescription = context.getString(R.string.writing_limit_warning_spoken, hit.name, hit.label)
            gravity = Gravity.CENTER
            maxLines = 1
            maxWidth = maxOf(dp(140), strip.width * 3 / 5)
            ellipsize = TextUtils.TruncateAt.END
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(readableOn(accent))
            setPadding(dp(12), 0, dp(12), 0)
            background = GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(accent) }
            isFocusable = false
            tag = TAG
            setOnClickListener { hide() }
        }
        strip.addView(view, RelativeLayout.LayoutParams(RelativeLayout.LayoutParams.WRAP_CONTENT, dp(32)).apply {
            addRule(RelativeLayout.ALIGN_PARENT_END)
            addRule(RelativeLayout.CENTER_VERTICAL)
            marginEnd = dp(4)
        })
        handler.postDelayed(hideLater, SHOWN_MS)
    }

    private fun hide() {
        handler.removeCallbacks(hideLater)
        view?.let { (it.parent as? ViewGroup)?.removeView(it) }
        view = null
    }

    companion object {
        const val PREF = "writing_limit_warning"
        const val TAG = "writing_limit_warning"
        /** the text before the cursor that is looked at */
        const val TEXT_LENGTH = 400
        private const val PAUSE_MS = 500L
        private const val MAX_WAIT_MS = 2500L
        private const val SHOWN_MS = 5000L
        private val executor by lazy { Executors.newSingleThreadExecutor { Thread(it, "limits").apply { isDaemon = true } } }
    }
}
