// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.util.TypedValue
import helium314.keyboard.latin.R
import kotlin.math.roundToInt

/** "▰▰▰▱▱▱▱▱▱▱", full only when all is there */
internal fun progressBar(progress: Double, length: Int = 10): String {
    val full = (progress * length).roundToInt().coerceIn(if (progress > 0) 1 else 0, if (progress < 1) length - 1 else length)
    return "▰".repeat(full) + "▱".repeat(length - full)
}

/** the examples in "service = amount" lines */
internal fun parsePrices(lines: List<String>): List<Price> = lines.mapNotNull { line ->
    Ledger.parse(line.substringAfterLast('=', ""))?.let { Price(line.substringBeforeLast('=').trim(), it) }
}

/** the money of the scene: how far she is with each debt and goal, the price list, and the payments */
internal fun WritingToolsView.showStoryMoney(story: SceneStory) {
    heading(R.string.writing_story_money)
    val currency = Ledger.currency(context)
    fun money(amount: Double) = Ledger.format(amount, currency)
    fun change(change: (SceneStory) -> SceneStory) {
        Story.change(context, change)
        showTab(WritingToolsView.Tab.STORY)
    }
    fun small(text: String) = content.addView(message(text).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setPadding(gap * 2, gap, gap * 2, gap)
    })
    val cash = Ledger.cash(story)
    small(context.getString(R.string.writing_story_money_sum, money(Ledger.total(story)), money(cash), money(Ledger.owed(story))))

    story.debts.withIndex().filter { !it.value.paid }.forEach { (i, debt) ->
        val kind = if (debt.goal) StoryEditActivity.Kind.GOAL else StoryEditActivity.Kind.DEBT
        val due = debt.due.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty() + Consequences.suffix(context, debt.dueWhen)
        val flow = FlowLayout(context)
        flow.addView(chip((if (debt.goal) "🎯 " else "⏰ ") + "${debt.what} ${money(debt.amount)}$due", true) {
            change { Ledger.withPaid(it, i, true) }
        }.apply { setOnLongClickListener { editStory(kind, i); true } }, flowParams())
        val now = minOf(cash, Ledger.remaining(debt))
        if (now >= 0.005) flow.addView(chip(context.getString(R.string.writing_story_pay_now, debt.what, money(now)), false) {
            change { Ledger.payFromCash(it, i) }
        }, flowParams())
        content.addView(flow)
        val toEarn = Ledger.toEarn(story, debt)
        val lines = mutableListOf(progressBar(Ledger.progress(story, debt)) + "  " +
            context.getString(R.string.writing_story_goal_progress, money(debt.amount - toEarn), money(debt.amount), money(toEarn)))
        Ledger.howMany(story.prices, toEarn).takeIf { it.isNotEmpty() }?.let { ways ->
            lines.add(context.getString(R.string.writing_story_goal_how_many,
                ways.joinToString(context.getString(R.string.writing_story_goal_or)) { (n, service) -> "$n × $service" }))
        }
        small(lines.joinToString("\n"))
    }

    val quick = FlowLayout(context)
    quick.addView(chip(context.getString(R.string.writing_story_client_paid), false) { editStory(StoryEditActivity.Kind.PAYMENT) }, flowParams())
    quick.addView(chip(context.getString(R.string.writing_story_rent_due), false) {
        editStory(StoryEditActivity.Kind.DEBT, text = context.getString(R.string.writing_story_rent))
    }, flowParams())
    quick.addView(chip(context.getString(R.string.writing_story_goal_add), false) { editStory(StoryEditActivity.Kind.GOAL) }, flowParams())
    quick.addView(chip(context.getString(R.string.writing_story_price_add), false) { editStory(StoryEditActivity.Kind.PRICE) }, flowParams())
    quick.addView(chip(context.getString(R.string.writing_client_add), false) { editStory(StoryEditActivity.Kind.CLIENT) }, flowParams())
    if (story.prices.isEmpty() && spicyAllowed()) quick.addView(chip(context.getString(R.string.writing_story_price_starter), false) {
        change { it.copy(prices = parsePrices(resources.getStringArray(R.array.writing_story_prices).toList())) }
    }, flowParams())
    requestChip(story)?.let { quick.addView(it, flowParams()) }
    content.addView(quick)
    showStoryClients(story)
    showClientRequest(story)

    if (story.prices.isNotEmpty()) {
        val prices = FlowLayout(context)
        story.prices.forEachIndexed { i, price ->
            prices.addView(chip("💵 ${price.service} · ${money(price.amount)}", false) {
                toast(context.getString(R.string.writing_story_paid_added, money(price.amount), price.service))
                change { it.copy(payments = it.payments + Payment("", price.amount, price.service, timeNow())) }
            }.apply { setOnLongClickListener { editStory(StoryEditActivity.Kind.PRICE, i); true } }, flowParams())
        }
        content.addView(prices)
    }

    val paidOff = story.debts.withIndex().filter { it.value.paid }
    if (paidOff.isNotEmpty()) {
        val flow = FlowLayout(context)
        paidOff.forEach { (i, debt) ->
            val kind = if (debt.goal) StoryEditActivity.Kind.GOAL else StoryEditActivity.Kind.DEBT
            flow.addView(chip("✓ ${debt.what} ${money(debt.amount)}", false) { change { Ledger.withPaid(it, i, false) } }
                .apply { setOnLongClickListener { editStory(kind, i); true } }, flowParams())
        }
        // the rent comes back: the last one of each name, when none is open
        paidOff.map { it.value }.filter { !it.goal }.associateBy { it.what.lowercase() }
            .filterKeys { what -> story.debts.none { !it.paid && it.what.lowercase() == what } }.values.forEach { debt ->
                flow.addView(chip(context.getString(R.string.writing_story_again, debt.what), false) {
                    change { it.copy(debts = it.debts + debt.copy(paid = false, part = 0.0, dueWhen = null)) }
                }, flowParams())
            }
        content.addView(flow)
    }

    if (story.payments.isNotEmpty()) {
        val payments = FlowLayout(context)
        story.payments.withIndex().toList().takeLast(WritingToolsView.STORY_EVENTS).reversed().forEach { (i, p) ->
            val label = listOf("+" + money(p.amount), p.who, p.what, p.time).filter { it.isNotBlank() }.joinToString(" · ")
            payments.addView(chip(label, false) { editStory(StoryEditActivity.Kind.PAYMENT, i) }, flowParams())
        }
        content.addView(payments)
    }
    content.addView(hint(R.string.writing_story_money_help))
}
