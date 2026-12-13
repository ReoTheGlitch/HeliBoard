// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.Context
import helium314.keyboard.latin.utils.prefs
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/** the money of a scene: what was paid, what is owed, and the amounts for {paid}, {total} and {owed} */
object Ledger {
    const val PREF_CURRENCY = "writing_currency"
    const val DEFAULT_CURRENCY = "$"

    /** the amounts for the placeholders, already written with the currency; [paid] is null before the first payment */
    data class Amounts(val paid: String?, val total: String, val owed: String)

    fun total(story: SceneStory) = story.payments.sumOf { it.amount }

    /** what is still owed: the debts not paid yet */
    fun owed(story: SceneStory) = story.debts.filter { !it.paid }.sumOf { it.amount }

    /** what was paid minus what is still owed */
    fun balance(story: SceneStory) = total(story) - owed(story)

    fun currency(context: Context) = context.prefs().getString(PREF_CURRENCY, null)?.takeIf { it.isNotBlank() } ?: DEFAULT_CURRENCY

    fun amounts(story: SceneStory, currency: String) = Amounts(
        story.payments.lastOrNull()?.let { format(it.amount, currency) },
        format(total(story), currency),
        format(owed(story), currency),
    )

    /** the amounts of the active scene, for [Scenes.fill] */
    fun amounts(context: Context, scene: Scene?) = amounts(Story.of(context, scene), currency(context))

    /** "$50", "$12.50", "-$20"; a symbol of letters (like "EUR") gets a space */
    fun format(amount: Double, currency: String): String {
        val cents = abs(amount * 100).roundToLong()
        val number = if (cents % 100 == 0L) (cents / 100).toString() else String.format(Locale.ROOT, "%d.%02d", cents / 100, cents % 100)
        val symbol = if (currency.lastOrNull()?.isLetter() == true) "$currency " else currency
        return (if (amount < 0 && cents != 0L) "-" else "") + symbol + number
    }

    /** an amount as typed: "50", "$1,200", "12.50", "12,50"; null if it is not one */
    fun parse(text: String): Double? {
        var t = text.trim().filter { it.isDigit() || it == '.' || it == ',' || it == '-' }
        if (t.isEmpty()) return null
        t = when {
            ',' in t && '.' in t -> t.replace(",", "")
            // one comma with 1 or 2 digits after it is a decimal comma, else it groups thousands
            t.count { it == ',' } == 1 && t.substringAfter(',').length in 1..2 -> t.replace(',', '.')
            else -> t.replace(",", "")
        }
        return t.toDoubleOrNull()
    }
}
