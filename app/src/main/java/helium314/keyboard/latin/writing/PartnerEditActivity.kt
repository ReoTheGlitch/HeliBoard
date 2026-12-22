// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import helium314.keyboard.latin.R
import kotlin.concurrent.thread

/**
 * Makes and edits a partner: her apps, how the user writes to her, likes, limits, scenes, last recap, pet names, notes and the kink checklist
 * (a tap cycles ✓ / ? / ✗). Leaving keeps the changes; only the delete button removes her.
 */
class PartnerEditActivity : Activity() {
    private var partner = Partner(name = "")
    /** as she was opened or saved last: without changes here nothing is saved, so changes made elsewhere stay */
    private var base: Partner? = null
    private var isNew = true
    private var deleted = false
    private lateinit var form: LinearLayout
    private lateinit var nameField: EditText
    private lateinit var appChips: WrapLayout
    private val apps = mutableListOf<String>()
    private lateinit var likesField: EditText
    private lateinit var limitsField: EditText
    private lateinit var recapField: EditText
    private lateinit var petNamesField: EditText
    private lateinit var callsMeField: EditText
    private lateinit var notesField: EditText
    private lateinit var countsView: TextView
    private val scenes = mutableListOf<String>()
    /** the phrases without a limit warning when she was opened, and whether they still are */
    private val fine = LinkedHashMap<String, Boolean>()
    private val openGroups = mutableSetOf<String>()
    private var allLimits = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (WritingLockActivity.guard(this)) return
        // after a restart, the partner saved when leaving
        val saved = (savedInstanceState?.getString(EXTRA_ID) ?: intent.getStringExtra(EXTRA_ID))?.let { Partners.get(this, it) }
        if (saved != null) { partner = saved; isNew = false }
        else intent.getStringExtra(EXTRA_APP)?.takeIf { it.isNotBlank() }?.let { partner = partner.copy(apps = listOf(it)) }
        scenes.addAll(partner.scenes)
        if (!isNew) base = partner
        apps.addAll(partner.apps)
        form = editorForm()
        form.addView(editorTitle(getString(R.string.writing_partners)))
        form.addView(editorHelp(getString(R.string.writing_partner_help)))

        nameField = field(R.string.writing_partner_name, partner.name, InputType.TYPE_TEXT_FLAG_CAP_WORDS)
        form.addView(editorLabel(getString(R.string.writing_partner_apps)))
        appChips = WrapLayout(this).also { form.addView(it) }
        fillApps()
        addStyleChips(form, { partner.style }) { partner = partner.copy(style = it) }
        petNamesField = field(R.string.writing_partner_pet_names, partner.petNames, InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
        callsMeField = field(R.string.writing_partner_calls_me, partner.callsMe, InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
        likesField = field(R.string.writing_partner_likes, partner.likes, InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, multiLine = true)
        limitsField = field(R.string.writing_partner_limits, partner.limits, InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, multiLine = true)
        limitOptions()
        fineOptions()
        sceneOptions()
        recapField = field(R.string.writing_partner_recap, partner.recap, InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, multiLine = true)
        notesField = field(R.string.writing_partner_notes, partner.notes, InputType.TYPE_TEXT_FLAG_CAP_SENTENCES, multiLine = true)
        checklist()

        setEditorContent(ScrollView(this).apply { addView(form) },
            EditorAction(getString(R.string.writing_partner_delete)) { confirmDelete() },
            EditorAction(getString(R.string.writing_save), primary = true) { if (save()) finish() })
        onEditorBack { leave() }
        title = getString(R.string.writing_partners)
    }

    // ---------- views ----------
    private fun field(labelId: Int, value: String, type: Int, multiLine: Boolean = false): EditText {
        form.addView(editorLabel(getString(labelId)))
        return EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or type or (if (multiLine) InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0)
            if (!multiLine) isSingleLine = true else minLines = 2
            setText(value)
        }.also { form.addView(it) }
    }

    /** her apps and those the keyboard kept drafts in (likely ones), and a chip to choose from all apps */
    private fun fillApps() {
        appChips.removeAllViews()
        val drafts = Drafts.load(this).map { it.app }.filter { it.isNotBlank() }.distinct().take(8)
        (apps + drafts).distinct().forEach { app ->
            appChips.addView(editorChip(appLabel(this, app), app in apps) { chip ->
                val on = !apps.remove(app)
                if (on) apps.add(app)
                markChip(chip, on)
            })
        }
        appChips.addView(editorChip(getString(R.string.writing_partner_app_add), false) { chooseApps() })
    }

    /** all apps with an icon on the home screen, to tick hers */
    private fun chooseApps() {
        thread {
            val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val found = runCatching { packageManager.queryIntentActivities(launcher, 0) }.getOrDefault(emptyList())
                .map { it.activityInfo.packageName }.distinct().map { it to appLabel(this, it) }.sortedBy { it.second.lowercase() }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                val chosen = BooleanArray(found.size) { found[it].first in apps }
                AlertDialog.Builder(this)
                    .setTitle(R.string.writing_partner_apps)
                    .setMultiChoiceItems(found.map { it.second }.toTypedArray(), chosen) { _, i, on -> chosen[i] = on }
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(android.R.string.ok) { _, _ ->
                        // apps that are not installed any more are kept
                        found.forEachIndexed { i, (app, _) -> if (!chosen[i]) apps.remove(app) else if (app !in apps) apps.add(app) }
                        fillApps()
                    }
                    .show()
            }
        }
    }

    private fun limitOptions() {
        val options = runCatching { CharacterMaker.fields(this) }.getOrDefault(emptyList()).firstOrNull { it.key == "limits" }
            ?.options?.map { it.text }
        if (options.isNullOrEmpty()) return
        val flow = WrapLayout(this).also { form.addView(it) }
        fun fill() = fillOptionChips(flow, limitsField, options, false, allLimits) { allLimits = it; refillLimits() }
        refillLimits = { fill() }
        fill()
        limitsField.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) = fill()
        })
    }
    private var refillLimits: () -> Unit = {}

    /** the phrases the limit warning was told are fine, see [LimitWarning]; a tap takes one away (and back until she is left) */
    private fun fineOptions() {
        partner.fine.forEach { fine[it] = true }
        if (fine.isEmpty()) return
        form.addView(editorLabel(getString(R.string.writing_partner_fine)))
        val flow = WrapLayout(this).also { form.addView(it) }
        fine.keys.toList().forEach { phrase ->
            flow.addView(editorChip("“$phrase”", true) { chip ->
                val on = fine[phrase] != true
                fine[phrase] = on
                markChip(chip, on)
            })
        }
    }

    /** the scenes of the sounds tab, tapped to say they run with her */
    private fun sceneOptions() {
        val names = (Scenes.load(this).scenes.map { it.name } + scenes).filter { it.isNotBlank() }.distinct()
        if (names.isEmpty()) return
        form.addView(editorLabel(getString(R.string.writing_partner_scenes)))
        val flow = WrapLayout(this)
        names.forEach { name ->
            flow.addView(editorChip("👥 $name", name in scenes) { chip ->
                val on = !scenes.remove(name)
                if (on) scenes.add(name)
                markChip(chip, on)
            })
        }
        form.addView(flow)
    }

    /** the kinks in groups that fold out; a tap on a kink goes unknown → ✓ → ? → ✗ */
    private fun checklist() {
        form.addView(TextView(this).apply {
            text = getString(R.string.writing_partner_kinks)
            setTextColor(editorTextColor())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setPadding(0, dp(20), 0, dp(4))
        })
        countsView = editorHelp("")
        form.addView(countsView)
        updateCounts()
        Kinks.withOthers(Kinks.groups(this), partner, getString(R.string.writing_partner_kinks_other)).forEach { group ->
            val flow = WrapLayout(this).apply { visibility = View.GONE }
            val header = TextView(this).apply {
                setTextColor(editorTextColor())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                gravity = Gravity.CENTER_VERTICAL
                minHeight = dp(48)
            }
            fun update() {
                val open = group.label in openGroups
                val answered = group.kinks.count { partner.answer(it) != KinkAnswer.UNKNOWN }
                header.text = (if (open) "▾ " else "▸ ") + group.label + (if (answered > 0) "  ($answered)" else "")
                flow.visibility = if (open) View.VISIBLE else View.GONE
                if (open && flow.childCount == 0) group.kinks.forEach { kink ->
                    fun show(chip: TextView) {
                        val answer = partner.answer(kink)
                        chip.text = kinkLabel(kink, answer)
                        chip.alpha = if (answer == KinkAnswer.NO) 0.6f else 1f
                        markChip(chip, answer != KinkAnswer.UNKNOWN)
                    }
                    flow.addView(editorChip(kink, false) { chip ->
                        partner = partner.cycle(kink)
                        show(chip)
                        updateCounts()
                        update()
                    }.also { show(it) })
                }
            }
            header.setOnClickListener {
                if (!openGroups.remove(group.label)) openGroups.add(group.label)
                update()
            }
            update()
            form.addView(header)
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
        apps = apps.distinct(),
        likes = likesField.text.toString().trim(),
        limits = limitsField.text.toString().trim(),
        scenes = scenes.toList(),
        recap = recapField.text.toString().trim(),
        notes = notesField.text.toString().trim(),
        petNames = petNamesField.text.toString().trim(),
        callsMe = callsMeField.text.toString().trim(),
        fine = fine.filterValues { it }.keys.toList(),
    )

    /** going back keeps the changes; asks when they can't be saved */
    private fun leave() {
        if (save()) finish() else confirmDiscard { deleted = true; finish() }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = leave()

    /** false when there is no space for it */
    private fun save(): Boolean {
        if (deleted || !::notesField.isInitialized) return true // or locked, nothing was shown
        var p = current()
        if (p == base) return true
        val fineHere = p.fine
        val empty = p.name.isEmpty() && p.likes.isEmpty() && p.limits.isEmpty() && p.recap.isEmpty() && p.notes.isEmpty() &&
            p.petNames.isEmpty() && p.callsMe.isEmpty() && p.kinks.isEmpty() && p.style.isEmpty() && p.scenes.isEmpty()
        if (empty && isNew) return true // nothing to keep
        val stored = if (isNew) null else Partners.get(this, p.id)
        // and those said to be fine while she was open here
        if (stored != null) p = p.copy(fine = p.fine + stored.fine.filter { it !in fine })
        if (stored != null && stored == p.copy(updated = stored.updated)) return true // unchanged
        partner = p.copy(name = p.name.ifEmpty { getString(R.string.writing_partner_new) }, updated = System.currentTimeMillis())
        if (!WritingFiles.saved { Partners.save(this, partner) }) return false
        base = partner.copy(fine = fineHere)
        isNew = false
        intent.putExtra(EXTRA_ID, partner.id) // after the PIN she opens again, not another new one
        Names.learn(this, listOf(partner.name))
        return true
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
