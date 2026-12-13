// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import helium314.keyboard.latin.R

/**
 * Makes and edits a partner: her apps, likes, limits, scenes, last recap, pet names, notes and the kink checklist
 * (a tap cycles ✓ / ? / ✗). Leaving keeps the changes; only the delete button removes her.
 */
class PartnerEditActivity : Activity() {
    private var partner = Partner(name = "")
    private var isNew = true
    private var deleted = false
    private lateinit var form: LinearLayout
    private lateinit var nameField: EditText
    private lateinit var appsField: EditText
    private lateinit var likesField: EditText
    private lateinit var limitsField: EditText
    private lateinit var recapField: EditText
    private lateinit var petNamesField: EditText
    private lateinit var callsMeField: EditText
    private lateinit var notesField: EditText
    private lateinit var countsView: TextView
    private val scenes = mutableListOf<String>()
    private val density get() = resources.displayMetrics.density

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (WritingLockActivity.guard(this)) return
        // after a restart, the partner saved when leaving
        val saved = (savedInstanceState?.getString(EXTRA_ID) ?: intent.getStringExtra(EXTRA_ID))?.let { Partners.get(this, it) }
        if (saved != null) { partner = saved; isNew = false }
        else intent.getStringExtra(EXTRA_APP)?.takeIf { it.isNotBlank() }?.let { partner = partner.copy(apps = listOf(it)) }
        scenes.addAll(partner.scenes)
        val pad = (16 * density).toInt()
        form = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad * 2) }
        form.addView(editorTitle(getString(R.string.writing_partners)))
        form.addView(TextView(this).apply { setText(R.string.writing_partner_help); alpha = 0.75f })

        nameField = field(R.string.writing_partner_name, partner.name, InputType.TYPE_TEXT_FLAG_CAP_WORDS)
        appsField = field(R.string.writing_partner_apps, partner.apps.joinToString(", "), InputType.TYPE_TEXT_VARIATION_URI)
        appOptions()
        petNamesField = field(R.string.writing_partner_pet_names, partner.petNames, InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
        callsMeField = field(R.string.writing_partner_calls_me, partner.callsMe, InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
        likesField = field(R.string.writing_partner_likes, partner.likes, InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, multiLine = true)
        limitsField = field(R.string.writing_partner_limits, partner.limits, InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, multiLine = true)
        limitOptions()
        sceneOptions()
        recapField = field(R.string.writing_partner_recap, partner.recap, InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, multiLine = true)
        notesField = field(R.string.writing_partner_notes, partner.notes, InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, multiLine = true)
        checklist()

        form.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, pad, 0, 0)
            addView(Button(this@PartnerEditActivity).apply {
                setText(R.string.writing_save)
                setOnClickListener { save(); finish() }
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(Button(this@PartnerEditActivity).apply {
                setText(R.string.writing_partner_delete)
                setOnClickListener { confirmDelete() }
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        })
        setEditorContent(ScrollView(this).apply { addView(form) })
        title = getString(R.string.writing_partners)
    }

    // ---------- views ----------
    private fun label(text: String) = TextView(this).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        alpha = 0.75f
        setPadding(0, (14 * density).toInt(), 0, 0)
    }

    private fun field(labelId: Int, value: String, type: Int, multiLine: Boolean = false): EditText {
        form.addView(label(getString(labelId)))
        return EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or type or (if (multiLine) InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0)
            if (!multiLine) isSingleLine = true else minLines = 2
            setText(value)
        }.also { form.addView(it) }
    }

    private fun chip(text: String, selected: Boolean, onClick: (TextView) -> Unit) = TextView(this).apply {
        this.text = text
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        val pad = (12 * density).toInt()
        setPadding(pad, 0, pad, 0)
        mark(this, selected)
        layoutParams = ViewGroup.MarginLayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, (36 * density).toInt())
        setOnClickListener { onClick(this) }
    }

    private fun mark(chip: TextView, selected: Boolean) {
        val color = chip.currentTextColor
        chip.background = GradientDrawable().apply {
            cornerRadius = 8 * density
            setColor(if (selected) ColorUtils.setAlphaComponent(color, 60) else Color.TRANSPARENT)
            setStroke(maxOf(1, density.toInt()), ColorUtils.setAlphaComponent(color, if (selected) 160 else 70))
        }
    }

    /** a tap adds the option to the comma list of the field, or takes it out again */
    private fun toggleOptions(options: List<Pair<String, String>>, edit: EditText) {
        val flow = PartnerWrapLayout(this, (4 * density).toInt())
        fun chosen() = edit.text.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        options.forEach { (value, text) ->
            flow.addView(chip(text, chosen().any { it.equals(value, true) }) { chip ->
                val items = chosen().toMutableList()
                val on = !items.removeAll { it.equals(value, true) }
                if (on) items.add(value)
                edit.setText(items.joinToString(", "))
                mark(chip, on)
            })
        }
        form.addView(flow)
    }

    /** the apps the keyboard kept drafts in (and the one it was opened from) */
    private fun appOptions() {
        val apps = (partner.apps + Drafts.load(this).map { it.app }).filter { it.isNotBlank() }.distinct().take(12)
        if (apps.isNotEmpty()) toggleOptions(apps.map { it to appLabel(this, it) }, appsField)
    }

    private fun limitOptions() {
        val options = runCatching { CharacterMaker.fields(this) }.getOrDefault(emptyList()).firstOrNull { it.key == "limits" }?.options
        if (!options.isNullOrEmpty()) toggleOptions(options.map { it.text to it.text }, limitsField)
    }

    /** the scenes of the sounds tab, tapped to say they run with her */
    private fun sceneOptions() {
        val names = (Scenes.load(this).scenes.map { it.name } + scenes).filter { it.isNotBlank() }.distinct()
        if (names.isEmpty()) return
        form.addView(label(getString(R.string.writing_partner_scenes)))
        val flow = PartnerWrapLayout(this, (4 * density).toInt())
        names.forEach { name ->
            flow.addView(chip("👥 $name", name in scenes) { chip ->
                val on = !scenes.remove(name)
                if (on) scenes.add(name)
                mark(chip, on)
            })
        }
        form.addView(flow)
    }

    /** the kinks in groups; a tap goes unknown → ✓ → ? → ✗ */
    private fun checklist() {
        form.addView(label(getString(R.string.writing_partner_kinks)))
        countsView = TextView(this).apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f) }
        form.addView(countsView)
        updateCounts()
        Kinks.withOthers(Kinks.groups(this), partner, getString(R.string.writing_partner_kinks_other)).forEach { group ->
            form.addView(label(group.label).apply { isAllCaps = true; letterSpacing = 0.06f })
            val flow = PartnerWrapLayout(this, (4 * density).toInt())
            group.kinks.forEach { kink ->
                flow.addView(chip(kinkLabel(kink, partner.answer(kink)), partner.answer(kink) != KinkAnswer.UNKNOWN) { chip ->
                    partner = partner.cycle(kink)
                    val answer = partner.answer(kink)
                    chip.text = kinkLabel(kink, answer)
                    chip.alpha = if (answer == KinkAnswer.NO) 0.6f else 1f
                    mark(chip, answer != KinkAnswer.UNKNOWN)
                    updateCounts()
                }.apply { alpha = if (partner.answer(kink) == KinkAnswer.NO) 0.6f else 1f })
            }
            form.addView(flow)
        }
    }

    private fun kinkLabel(kink: String, answer: KinkAnswer) = if (answer == KinkAnswer.UNKNOWN) kink else "${answer.mark} $kink"

    private fun updateCounts() {
        countsView.text = getString(R.string.writing_partner_counts,
            partner.count(KinkAnswer.YES), partner.count(KinkAnswer.MAYBE), partner.count(KinkAnswer.NO))
    }

    // ---------- content ----------
    private fun current() = partner.copy(
        name = nameField.text.toString().trim(),
        apps = appsField.text.split(',', ' ', '\n').map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
        likes = likesField.text.toString().trim(),
        limits = limitsField.text.toString().trim(),
        scenes = scenes.toList(),
        recap = recapField.text.toString().trim(),
        notes = notesField.text.toString().trim(),
        petNames = petNamesField.text.toString().trim(),
        callsMe = callsMeField.text.toString().trim(),
    )

    private fun save() {
        if (deleted) return
        val p = current()
        val empty = p.name.isEmpty() && p.likes.isEmpty() && p.limits.isEmpty() && p.recap.isEmpty() && p.notes.isEmpty() &&
            p.petNames.isEmpty() && p.callsMe.isEmpty() && p.kinks.isEmpty() && p.scenes.isEmpty()
        if (empty && isNew) return // nothing to keep
        val stored = if (isNew) null else Partners.get(this, p.id)
        if (stored != null && stored == p.copy(updated = stored.updated)) return // unchanged
        partner = p.copy(name = p.name.ifEmpty { getString(R.string.writing_partner_new) }, updated = System.currentTimeMillis())
        Partners.save(this, partner)
        isNew = false
        Names.learn(this, listOf(partner.name))
    }

    private fun confirmDelete() {
        AlertDialog.Builder(this)
            .setMessage(getString(R.string.writing_partner_delete_confirm, nameField.text.toString().ifBlank { getString(R.string.writing_partner_new) }))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.writing_partner_delete) { _, _ ->
                if (!isNew) Partners.remove(this, partner.id)
                deleted = true
                finish()
            }
            .show()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        save()
        if (!isNew) outState.putString(EXTRA_ID, partner.id)
    }

    // leaving keeps the changes
    override fun onPause() {
        super.onPause()
        save()
    }

    companion object {
        const val EXTRA_ID = "partner_id"
        /** a new partner starts in this app */
        const val EXTRA_APP = "partner_app"

        fun appLabel(context: Context, packageName: String): String = runCatching {
            val pm = context.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
        }.getOrDefault(packageName)
    }
}

/** puts the children in rows, a new row when one is full */
private class PartnerWrapLayout(context: Context, private val gap: Int) : ViewGroup(context) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
        var x = 0
        var y = 0
        var rowHeight = 0
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val lp = child.layoutParams
            val height = if (lp != null && lp.height >= 0) MeasureSpec.makeMeasureSpec(lp.height, MeasureSpec.EXACTLY)
                else MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
            child.measure(MeasureSpec.makeMeasureSpec(maxOf(0, width - gap * 2), MeasureSpec.AT_MOST), height)
            val w = child.measuredWidth + gap * 2
            if (x > 0 && x + w > width) { x = 0; y += rowHeight; rowHeight = 0 }
            x += w
            rowHeight = maxOf(rowHeight, child.measuredHeight + gap * 2)
        }
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), y + rowHeight + paddingTop + paddingBottom)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val width = r - l - paddingLeft - paddingRight
        var x = 0
        var y = paddingTop
        var rowHeight = 0
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val w = child.measuredWidth + gap * 2
            if (x > 0 && x + w > width) { x = 0; y += rowHeight; rowHeight = 0 }
            child.layout(paddingLeft + x + gap, y + gap, paddingLeft + x + gap + child.measuredWidth, y + gap + child.measuredHeight)
            x += w
            rowHeight = maxOf(rowHeight, child.measuredHeight + gap * 2)
        }
    }

    override fun generateDefaultLayoutParams() = MarginLayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
    override fun generateLayoutParams(attrs: android.util.AttributeSet?) = MarginLayoutParams(context, attrs)
    override fun generateLayoutParams(p: LayoutParams?) = MarginLayoutParams(p)
    override fun checkLayoutParams(p: LayoutParams?) = p is MarginLayoutParams
}
