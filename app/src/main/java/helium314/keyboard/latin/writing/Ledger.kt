// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.Context
import helium314.keyboard.latin.utils.prefs
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToLong

/** the money of a scene: what was paid, what is owed, and the amounts for {paid}, {total}, {owed} and {cash} */
object Ledger {
    const val PREF_CURRENCY = "writing_currency"
    const val DEFAULT_CURRENCY = "$"

    /** the amounts for the placeholders, already written with the currency; [paid] is null before the first payment */
    data class Amounts(val paid: String?, val total: String, val owed: String, val cash: String = total)

    fun total(story: SceneStory) = story.payments.sumOf { it.amount }

    /** what is still to pay of [debt] */
    fun remaining(debt: Debt) = if (debt.paid) 0.0 else maxOf(0.0, debt.amount - debt.part)

    /** what is still owed: the debts not paid yet, without the goals */
    fun owed(story: SceneStory) = story.debts.filter { !it.goal }.sumOf { remaining(it) }

    /** the money earned that was not used for debts or goals yet */
    fun cash(story: SceneStory) = maxOf(0.0, total(story) - story.spent - story.debts.sumOf { it.part })

    /** the debt at [index] paid off (from the cash as far as it goes), or open again with the money back */
    fun withPaid(story: SceneStory, index: Int, paid: Boolean): SceneStory = change(story, index) { debt ->
        if (paid) debt.copy(paid = true, part = debt.part + minOf(cash(story), remaining(debt)))
        else debt.copy(paid = false, part = 0.0)
    }

    /** the cash goes to the debt at [index], which is paid off when it is enough */
    fun payFromCash(story: SceneStory, index: Int): SceneStory = change(story, index) { debt ->
        val rest = remaining(debt)
        // half a cent: amounts are not exact
        if (cash(story) + 0.005 >= rest) debt.copy(paid = true, part = debt.part + minOf(cash(story), rest))
        else debt.copy(part = debt.part + cash(story))
    }

    /**
     * the debt at [index] (or a new one) with the values of [new], [paid] or not. What was paid in advance stays, but not
     * more than the new amount; when a paid one costs more now, that comes from the cash.
     */
    fun edited(story: SceneStory, index: Int, new: Debt, paid: Boolean): SceneStory {
        val old = story.debts.getOrNull(index) ?: return (story.debts + new).let { debts ->
            story.copy(debts = debts).let { if (paid) withPaid(it, debts.lastIndex, true) else it }
        }
        val debt = new.copy(paid = old.paid, part = minOf(old.part, new.amount))
        val changed = change(story, index) { debt }
        return when {
            paid != old.paid -> withPaid(changed, index, paid)
            paid && new.amount > old.amount -> change(changed, index) { it.copy(part = it.part + minOf(cash(changed), new.amount - old.amount)) }
            else -> changed
        }
    }

    /** without the debt at [index]; what was paid for it stays spent, only what was saved for an open goal is there again */
    fun without(story: SceneStory, index: Int): SceneStory {
        val debt = story.debts.getOrNull(index) ?: return story
        val spent = if (debt.goal && !debt.paid) 0.0 else debt.part
        return story.copy(debts = story.debts.filterIndexed { i, _ -> i != index }, spent = story.spent + spent)
    }

    private fun change(story: SceneStory, index: Int, change: (Debt) -> Debt) =
        story.copy(debts = story.debts.mapIndexed { i, debt -> if (i == index) change(debt) else debt })

    /** how much of [debt] is there, with the cash, from 0 to 1 */
    fun progress(story: SceneStory, debt: Debt): Double =
        if (debt.paid || debt.amount <= 0) 1.0 else ((debt.part + cash(story)) / debt.amount).coerceIn(0.0, 1.0)

    /** what is still to earn for [debt] after the cash */
    fun toEarn(story: SceneStory, debt: Debt) = maxOf(0.0, remaining(debt) - cash(story))

    /** how often each service of the price list earns [amount], the fewest first: "2 × all night" */
    fun howMany(prices: List<Price>, amount: Double, most: Int = 3): List<Pair<Int, String>> =
        if (amount < 0.005) emptyList()
        else prices.filter { it.amount > 0 && it.service.isNotBlank() }.sortedByDescending { it.amount }
            .map { ceil(amount / it.amount - 0.0001).toInt().coerceAtLeast(1) to it.service }
            .distinctBy { it.second }.take(most)

    fun currency(context: Context) = context.prefs().getString(PREF_CURRENCY, null)?.takeIf { it.isNotBlank() } ?: DEFAULT_CURRENCY

    fun amounts(story: SceneStory, currency: String) = Amounts(
        story.payments.lastOrNull()?.let { format(it.amount, currency) },
        format(total(story), currency),
        format(owed(story), currency),
        format(cash(story), currency),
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

    /** an amount as typed: "50", "$1,200", "12.50", "12,50", "1.200,50"; null if it is not one */
    fun parse(text: String): Double? {
        val t = text.mapNotNull { c ->
            when {
                c.isDigit() -> c.digitToInt().digitToChar() // also Arabic digits
                c == '.' || c == ',' || c == '-' -> c
                c == '٫' -> '.'
                c == '٬' -> ','
                else -> null
            }
        }.joinToString("")
        if (t.none { it.isDigit() }) return null
        val last = t.indexOfLast { it == '.' || it == ',' }
        if (last < 0) return t.toDoubleOrNull()?.takeIf { it.isFinite() }
        val before = t.substring(0, last)
        val after = t.substring(last + 1)
        val whole = before.filter { it != '.' && it != ',' }
        // the last separator is the decimal one, unless the same one was there before or it groups thousands: "1.200"
        val groups = t[last] in before
            || whole.length == before.length && after.length == 3 && whole.trimStart('-').let { it.length in 1..3 && it != "0" }
        return (if (groups) whole + after else "$whole.$after").toDoubleOrNull()?.takeIf { it.isFinite() }
    }
}
