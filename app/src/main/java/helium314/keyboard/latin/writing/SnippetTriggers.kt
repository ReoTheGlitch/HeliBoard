// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.Context
import java.io.File

/** a card's short word (like ;intro) followed by space is replaced by the card's text */
object SnippetTriggers {
    private var cache: Map<String, Card> = emptyMap()
    private var cacheStamp = -1L

    private fun triggers(context: Context): Map<String, Card> {
        val stamp = File(File(context.filesDir, "writing"), "cards.json").lastModified()
        if (stamp != cacheStamp) {
            cache = Cards.load(context).filter { it.trigger.isNotBlank() }.associateBy { it.trigger.trim().lowercase() }
            cacheStamp = stamp
        }
        return cache
    }

    /** the short word at the end of [before] and the text it stands for (scene names filled in), or null */
    @JvmStatic
    fun find(context: Context, before: CharSequence?): Pair<String, String>? {
        if (before.isNullOrEmpty()) return null
        val triggers = triggers(context)
        if (triggers.isEmpty()) return null
        val word = before.toString().split(' ', '\n', '\t').last()
        // "Brb" at the start of a sentence is brb
        val card = triggers[word.lowercase()] ?: return null
        val scene = Scenes.load(context)
        return word to Scenes.fill(Cards.pasteText(card, Cards.load(context)), scene.scene, scene.focus)
    }
}
