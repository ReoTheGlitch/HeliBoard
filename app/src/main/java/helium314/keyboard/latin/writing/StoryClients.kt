// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import helium314.keyboard.latin.R

/** the people who pay in a story, see [Client]. What they paid is only in the payments, found by the name */
object Clients {
    /** in the prompt of the AI */
    private const val MOST = 2
    private const val BUDGET = 200
    /** people who paid and are no clients yet, to offer as one */
    private const val OFFERED = 2

    /** the client who paid as [who]: the one with this name, else the only one it can be; null when it is not clear */
    fun of(story: SceneStory, who: String): Client? {
        val found = Names.matching(who, story.clients) { listOf(it.name) }
        return found.singleOrNull() ?: found.firstOrNull { it.name.trim().equals(who.trim(), true) }
    }

    fun payments(story: SceneStory, client: Client): List<Payment> = story.payments.filter { of(story, it.who) == client }

    fun total(story: SceneStory, client: Client): Double = payments(story, client).sumOf { it.amount }

    /** what he usually pays, or what the price list says for his service; 0 when it is not known */
    fun price(story: SceneStory, client: Client): Double = client.amount.takeIf { it > 0 }
        ?: client.service.trim().takeIf { it.isNotEmpty() }?.let { s -> story.prices.firstOrNull { it.service.trim().equals(s, true) }?.amount } ?: 0.0

    /** the last ones who paid and are not in the client book, as clients with what they paid last */
    fun payers(story: SceneStory): List<Client> = story.payments.asReversed()
        .filter { it.who.isNotBlank() && Names.matching(it.who, story.clients) { c -> listOf(c.name) }.isEmpty() }
        .distinctBy { it.who.trim().lowercase() }.take(OFFERED)
        .map { Client(it.who.trim(), service = it.what.trim(), amount = maxOf(0.0, it.amount)) }

    /** the client at [index] (or a new one) is [new]; when he got another name, what he paid stays his */
    fun edited(story: SceneStory, index: Int, new: Client): SceneStory {
        val old = story.clients.getOrNull(index) ?: return story.copy(clients = story.clients + new)
        val changed = story.copy(clients = story.clients.mapIndexed { i, c -> if (i == index) new else c })
        return changed.copy(payments = changed.payments.map {
            if (of(story, it.who) == old && of(changed, it.who) != new) it.copy(who = new.name) else it
        }, request = story.request?.let { if (it.client.name == old.name) it.copy(client = new) else it })
    }

    /** without the last payment that is [payment], e.g. after a tap on the wrong client */
    fun withoutPayment(story: SceneStory, payment: Payment): SceneStory {
        val index = story.payments.lastIndexOf(payment)
        return story.copy(payments = story.payments.filterIndexed { i, _ -> i != index })
    }

    fun saysUnderage(client: Client) = AgeCheck.nameSaysUnderage(client.name) ||
        CharacterMaker.saysUnderage(listOf(client.name, client.likes, client.service, client.notes).joinToString("\n"))

    /** the clients who matter now: they are one of the [people], or named in the [text] */
    fun relevant(story: SceneStory, people: List<String>, text: String): List<Client> = story.clients.filter { client ->
        client.name.isNotBlank() && (people.any { Names.isSame(it, client.name) } || isNamed(client.name.trim(), text))
    }

    private fun isNamed(name: String, text: String): Boolean = name.length > 1 && Regex(
        "(?<![\\p{L}\\p{N}])" + Regex.escape(name) + "(?![\\p{L}\\p{N}])",
        // "the plumber" is also "The plumber", but "Will" is not "will"
        if (' ' in name) setOf(RegexOption.IGNORE_CASE) else emptySet()
    ).containsMatchIn(text)

    /** "Mike is a client, likes it slow, usually all night ($500), paid $700 so far. Notes" with a [currency], else without the money and the notes */
    fun about(story: SceneStory, client: Client, currency: String? = null): String {
        val parts = mutableListOf("${client.name.trim()} is a client")
        fun clean(text: String) = text.trim().trimEnd('.')
        if (client.likes.isNotBlank()) parts.add("likes " + clean(client.likes))
        val price = if (currency == null) 0.0 else price(story, client)
        val money = Ledger.format(price, currency.orEmpty())
        if (client.service.isNotBlank()) parts.add("usually " + clean(client.service) + if (price > 0) " ($money)" else "")
        else if (price > 0) parts.add("usually pays $money")
        if (currency == null) return parts.joinToString(", ") + "."
        total(story, client).takeIf { it > 0 }?.let { parts.add("paid ${Ledger.format(it, currency)} so far") }
        return parts.joinToString(", ") + "." + client.notes.trim().let { if (it.isEmpty()) "" else " $it" }
    }

    /** for the AI: the few clients who matter for the [text], short */
    fun forAi(story: SceneStory, people: List<String>, text: String, currency: String): String =
        relevant(story, people, text).take(MOST).joinToString("\n") { client ->
            about(story, client, currency).let { if (it.length <= BUDGET) it else it.take(BUDGET - 1).substringBeforeLast(' ') + "…" }
        }
}

/** the clients with what each usually pays and when he paid last, a tap adds that payment; then those who paid and are none yet */
internal fun WritingToolsView.showStoryClients(story: SceneStory) {
    // the one who asked for something is offered there, see showClientRequest
    val asked = requestAnswer?.takeIf { it.sceneId == Scenes.load(context).scene?.id }?.offered(story)?.name
    val payers = Clients.payers(story).filter { it.name != asked }
    if (story.clients.isEmpty() && payers.isEmpty()) return
    val currency = Ledger.currency(context)
    fun show() = showTab(WritingToolsView.Tab.STORY)
    val undo = clientPaid?.takeIf { (scene, payment) -> scene == Scenes.load(context).scene?.id && payment in story.payments }?.second
    val flow = FlowLayout(context)
    story.clients.forEachIndexed { i, client ->
        val price = Clients.price(story, client)
        val last = Clients.payments(story, client).lastOrNull()?.time
        val label = listOf("👤 " + client.name, if (price > 0) Ledger.format(price, currency) else "", last.orEmpty())
        flow.addView(chip(label.filter { it.isNotBlank() }.joinToString(" · "), false) {
            if (price <= 0) editStory(StoryEditActivity.Kind.PAYMENT, person = client.name, text = client.service)
            else {
                val payment = Payment(client.name, price, client.service, timeNow())
                Story.change(context) { it.copy(payments = it.payments + payment) }
                clientPaid = Story.sceneId(context, Scenes.load(context).active) to payment
                show()
            }
        }.apply { setOnLongClickListener { editStory(StoryEditActivity.Kind.CLIENT, i); true } }, flowParams())
        // next to the client that was tapped
        if (undo != null && undo.who == client.name)
            flow.addView(chip(context.getString(R.string.writing_client_undo, Ledger.format(undo.amount, currency)), true) {
                clientPaid = null
                Story.change(context) { Clients.withoutPayment(it, undo) }
                show()
            }, flowParams())
    }
    payers.forEach { payer ->
        flow.addView(chip(context.getString(R.string.writing_client_from_payment, payer.name), false) {
            if (Clients.saysUnderage(payer)) toast(context.getString(R.string.writing_card_adults))
            else {
                Story.change(context) { it.copy(clients = it.clients + payer) }
                show()
            }
        }.apply { alpha = 0.7f }, flowParams())
    }
    content.addView(flow)
}
