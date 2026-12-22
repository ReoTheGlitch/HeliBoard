// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.Intent
import helium314.keyboard.latin.R

/** opens the scene builder, for the cards and the story tab */
internal fun WritingToolsView.sceneBuildChip() = chip(context.getString(R.string.writing_scene_build), false) {
    context.startActivity(Intent(context, SceneBuildActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** the button in the story tab */
internal fun WritingToolsView.addSceneBuilder() {
    val flow = FlowLayout(context)
    flow.addView(sceneBuildChip(), flowParams())
    content.addView(flow)
}
