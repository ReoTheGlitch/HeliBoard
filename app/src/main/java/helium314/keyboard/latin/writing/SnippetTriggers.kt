// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.Context
import android.os.SystemClock

/** a card's short word (like ;intro) followed by space is replaced by the card's text */
object SnippetTriggers {
    /** without a save of the app, the cards file is looked at again after this time (it may have been restored) */
    private const val RECHECK_MS = 2000L

    @Volatile private var cache: Map<String, Card> = emptyMap()
    private var cacheCards: List<Card>? = null
    private var checkedAt = 0L
    private var checkedWrites = -1

    /** this runs on every space: the file is only looked at after a save or a while, not each time */
    @Synchronized
    private fun triggers(context: Context): Map<String, Card> {
        val now = SystemClock.uptimeMillis()
        val writes = WritingFiles.writes
        if (cacheCards != null && writes == checkedWrites && now - checkedAt in 0 until RECHECK_MS) return cache
        val cards = Cards.load(context) // the same list while the file is unchanged
        if (cards !== cacheCards) {
            cache = cards.filter { it.trigger.isNotBlank() }.associateBy { it.trigger.trim().lowercase() }
            cacheCards = cards
        }
        checkedAt = now
        checkedWrites = writes
        return cache
    }

    /** whether any card has a short word; without one, the text before the cursor is not needed */
    @JvmStatic
    fun hasAny(context: Context) = triggers(context).isNotEmpty()

    /** the short word at the end of [before] and the text it stands for (scene names filled in), or null */
    @JvmStatic
    fun find(context: Context, before: CharSequence?): Pair<String, String>? {
        if (before.isNullOrEmpty()) return null
        val triggers = triggers(context)
        if (triggers.isEmpty()) return null
        val text = before.toString()
        val word = text.substring(text.lastIndexOfAny(SEPARATORS) + 1)
        // "Brb" at the start of a sentence is brb
        val card = triggers[word.lowercase()] ?: return null
        val scene = Scenes.load(context)
        return word to Scenes.fill(Cards.pasteText(card, Cards.load(context)), scene.scene, scene.focus, Ledger.amounts(context, scene.scene))
    }

    private val SEPARATORS = charArrayOf(' ', '\n', '\t')
}
