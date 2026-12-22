// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.widget.LinearLayout
import helium314.keyboard.latin.R

/** the partners in one row, [shown] is marked; a tap switches to her and her scene, a long press edits her */
internal fun WritingToolsView.addQuickSwitch(shown: Partner? = QuickSwitch.current(context, packageName())) {
    val app = packageName()
    val partners = Partners.ordered(Partners.load(context), app)
    if (partners.isEmpty()) return
    val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
    partners.forEach { p ->
        row.addView(chip("💬 " + p.name, p.id == shown?.id) {
            if (!QuickSwitch.switchTo(context, app, p)) toast(context.getString(R.string.writing_switch_no_scene, p.name))
            showTab(tab)
        }.apply { setOnLongClickListener { editPartner(p.id); true } }, rowParams())
    }
    addRow(row)
}
