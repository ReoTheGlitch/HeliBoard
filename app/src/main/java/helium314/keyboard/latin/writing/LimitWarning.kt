// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.util.Supplier // the one of Java needs Android 7
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.prefs
import java.util.concurrent.Executors

/**
 * A small "⚠ Mia: no anal" at the end of the suggestion strip when the text names something the partner of this app said
 * no to, see [Limits]. It only tells, and goes away by itself; the same one is not shown again for this text. A tap offers
 * to hide it, or that this phrase is fine with her ([Partner.fine]).
 * The text is looked at when typing pauses, the partners are read and compared in the background.
 */
class LimitWarning(private val context: Context) {
    private val handler = Handler(Looper.getMainLooper())
    /** what was shown for this text */
    private val seen = HashSet<Limits.Hit>()
    private var view: View? = null
    /** what [view] is about */
    private var shown: Limits.Warning? = null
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
                        Limits.warnings(GroupChat.withoutNames(words, names), names.flatMap { Limits.partnersFor(partners, app, it) }.distinctBy { it.id })
                    } else Limits.warnings(words, Limits.partnersFor(partners, app, scenes.scene?.partners?.getOrNull(scenes.focus)))
                }
            }.getOrDefault(emptyList())
            handler.post {
                if (asked != field || WritingLock.isPanic(prefs) || WritingLock.isLocked(prefs)) return@post
                // the words after it are there by now: "choke", "choke on"
                hits.firstOrNull { it.hit == shown?.hit }?.let { shown = it }
                hits.firstOrNull { it.hit !in seen }?.let { warning -> strip.get()?.let { show(warning, it) } }
            }
        }
    }

    private fun dp(value: Int) = (value * context.resources.displayMetrics.density).toInt()

    private fun show(warning: Limits.Warning, strip: ViewGroup) {
        hide()
        if (!strip.isShown) return
        seen.add(warning.hit)
        val (_, name, label) = warning.hit
        add(strip, pill(context.getString(R.string.writing_limit_warning, name, label),
            context.getString(R.string.writing_limit_warning_spoken, name, label), TAG, maxOf(dp(140), strip.width * 3 / 5)) { offer(strip) })
        shown = warning
    }

    /** after a tap: that the phrase is fine, or only hide it */
    private fun offer(strip: ViewGroup) {
        val warning = shown ?: return hide()
        hide()
        if (WritingLock.isPanic(context.prefs()) || WritingLock.isLocked(context.prefs())) return
        val row = LinearLayout(context)
        // nothing about someone under 18 is ever fine; the check for that doesn't look at these phrases
        if (!CharacterMaker.saysUnderage(warning.phrase)) row.addView(pill(context.getString(R.string.writing_limit_fine, warning.phrase),
            context.getString(R.string.writing_limit_fine_spoken, warning.phrase, warning.hit.name), TAG_FINE, maxOf(dp(140), strip.width * 3 / 5)) { allow(warning) },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(32)).apply { marginEnd = dp(4) })
        row.addView(pill("✕", context.getString(R.string.writing_limit_hide), TAG_HIDE, dp(60)) { hide() }.apply { minWidth = dp(44) },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(32)))
        add(strip, row)
    }

    private fun allow(warning: Limits.Warning) {
        hide()
        val partner = Partners.get(context, warning.hit.partnerId) ?: return
        if (warning.phrase !in partner.fine) Partners.save(context, partner.copy(fine = partner.fine + warning.phrase))
        // other words for it in the same text still warn
        seen.remove(warning.hit)
        if (!WritingFiles.failedNow())
            Toast.makeText(context, context.getString(R.string.writing_limit_fine_done, warning.phrase, partner.name), Toast.LENGTH_LONG).show()
    }

    private fun pill(label: String, spoken: String, viewTag: String, most: Int, onClick: () -> Unit) = TextView(context).apply {
        val accent = Settings.getValues().mColors.get(ColorType.ACTION_KEY_BACKGROUND) or 0xff000000.toInt()
        text = label
        contentDescription = spoken
        gravity = Gravity.CENTER
        maxLines = 1
        maxWidth = most
        ellipsize = TextUtils.TruncateAt.END
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        setTextColor(readableOn(accent))
        setPadding(dp(12), 0, dp(12), 0)
        background = GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(accent) }
        isFocusable = false
        tag = viewTag
        setOnClickListener { onClick() }
    }

    private fun add(strip: ViewGroup, new: View) {
        view = new
        strip.addView(new, RelativeLayout.LayoutParams(RelativeLayout.LayoutParams.WRAP_CONTENT, dp(32)).apply {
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
        shown = null
    }

    companion object {
        const val PREF = "writing_limit_warning"
        const val TAG = "writing_limit_warning"
        const val TAG_FINE = "writing_limit_fine"
        const val TAG_HIDE = "writing_limit_hide"
        /** the text before the cursor that is looked at */
        const val TEXT_LENGTH = 400
        private const val PAUSE_MS = 500L
        private const val MAX_WAIT_MS = 2500L
        private const val SHOWN_MS = 5000L
        private val executor by lazy { Executors.newSingleThreadExecutor { Thread(it, "limits").apply { isDaemon = true } } }
    }
}
