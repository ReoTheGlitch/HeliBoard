// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.Context
import android.content.SharedPreferences
import android.view.View
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.latin.writing.SceneBuilder.Person
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * What a [client] asks [her] for: he [ask]s for a [service] and offers [price], up to [most] when she haggles. With a
 * [plan] ("Friday") it is agreed for later, else he pays at once. [said] is what he answered last, after [rounds] of
 * haggling; [heat] is how explicit it is.
 */
data class ClientRequest(val client: Client, val her: String, val ask: String, val service: String, val price: Double, val most: Double,
                         val plan: String = "", val heat: Int = 0, val said: String = "", val rounds: Int = 0)

/** makes the requests from assets/writing/client_requests.txt, and what comes of them. The clients are men, she is a woman */
internal object ClientRequests {
    const val FILE = "client_requests.txt"
    /** after so many he has said his last word */
    const val ROUNDS = 3
    /** how often of 100 he walks away, in each round */
    private val WALKS = listOf(10, 25, 40)
    /** how much more than usual he pays at most */
    private const val MORE = 1.4

    /** a line of the file: "ask | service | 80-200 | Friday" */
    class Offer(val ask: String, val service: String, val low: Double, val high: Double, val plan: String)

    fun offer(line: PlayLine): Offer? {
        val parts = line.text.split('|').map { it.trim() }
        val range = parts.getOrNull(2)?.split('-')?.mapNotNull { it.trim().toDoubleOrNull() }.orEmpty()
        if (range.size != 2) return null
        return Offer(parts[0], parts[1], range[0], range[1], parts.getOrNull(3).orEmpty())
    }

    /** the other woman of the scene, for the requests with two */
    fun other(cast: PlayCast, her: Person): Person? = cast.people.firstOrNull { !it.man && it.name.isNotEmpty() && it.name != her.name }

    fun fitting(lines: List<PlayLine>, cast: PlayCast, her: Person): List<PlayLine> {
        val other = other(cast, her)
        return lines.filter { line -> if ("women" in line.tags) other != null && cast.fits(line, listOf(her, other)) else cast.fits(line, listOf(her)) }
    }

    /** a request for the woman of the scene; null when there is none, or nothing fits */
    fun make(lists: Map<String, List<PlayLine>>, cast: PlayCast, story: SceneStory, cards: List<Card>, prefs: SharedPreferences, random: Random = Random): ClientRequest? {
        val her = cast.woman ?: return null
        val fitting = fitting(lists["request"].orEmpty(), cast, her)
        if (fitting.isEmpty()) return null
        val known = story.clients.filter { it.name.isNotBlank() && cast.people.none { p -> !p.man && Names.isSame(it.name, p.name) } && SceneBuilder.manFromCards(it.name, cards) != false
            && !Clients.saysUnderage(it) }.takeIf { random.nextBoolean() }?.randomOrNull(random)
        val client = known ?: newMan(lists, cast, her, story, cards, prefs, random) ?: return null
        val line = PlayLines.pick(prefs, "request", fitting, random) { line -> known != null && offer(line)?.let { likes(known, it, story) } == true } ?: return null
        val offer = offer(line) ?: return null
        val (price, most) = price(offer, story, known, random)
        return ClientRequest(client, her.name, offer.ask.replace("{other}", other(cast, her)?.name.orEmpty()), offer.service, price, most, offer.plan, line.heat)
    }

    /** someone with a name that nobody has yet */
    private fun newMan(lists: Map<String, List<PlayLine>>, cast: PlayCast, her: Person, story: SceneStory, cards: List<Card>, prefs: SharedPreferences, random: Random): Client? {
        val taken = cast.people.map { it.name } + story.clients.map { it.name } + story.payments.map { it.who } + cards.filter { it.kind == CardKind.CHARACTER }.map { it.title }
        val name = PlayLines.pick(prefs, "man", lists["man"].orEmpty().filter { man -> taken.none { Names.isSame(it, man.text) } }, random) ?: return null
        val who = PlayLines.pick(prefs, "who", lists["who"].orEmpty().filter { cast.fits(it, listOf(her)) }, random)
        return Client(name.text, notes = who?.text.orEmpty())
    }

    /** whether it is what [client] usually pays for or likes, or what he can pay */
    fun likes(client: Client, offer: Offer, story: SceneStory): Boolean {
        if (same(client.service, offer.service)) return true
        val words = words(client.likes + " " + client.service)
        if (words(offer.ask + " " + offer.service).any { it in words }) return true
        return words.isEmpty() && Clients.price(story, client) in offer.low..offer.high
    }

    /** the longer words, by their start: "stocking" and "stockings" */
    private fun words(text: String) = text.lowercase().split(Regex("[^\\p{L}]+")).filter { it.length >= 4 && it !in COMMON }.map { it.take(5) }.toSet()
    private val COMMON = setOf("with", "when", "your", "that", "then", "while", "till", "from", "have", "like", "likes", "just", "slow", "slowly", "night", "good", "really", "into", "being")

    private fun same(a: String, b: String) = a.isNotBlank() && a.trim().equals(b.trim(), true)

    /** what he offers and the most he pays: what he usually pays for it, else what the price list says, else from the range */
    fun price(offer: Offer, story: SceneStory, known: Client?, random: Random): Pair<Double, Double> {
        val usual = known?.takeIf { same(it.service, offer.service) && it.amount > 0 }?.amount
            ?: story.prices.firstOrNull { same(it.service, offer.service) && it.amount > 0 }?.amount
        if (usual != null) return usual to maxOf(usual, rounded(usual * MORE))
        // he starts low
        return rounded(offer.low + random.nextDouble() * (offer.high - offer.low) / 2) to offer.high
    }

    private fun rounded(price: Double): Double = (if (price < 200) 5 else 10).let { step -> (price / step).roundToInt() * step.toDouble() }

    fun canHaggle(request: ClientRequest) = request.rounds < ROUNDS

    /** she wants more: his new price and answer, or null and he is gone */
    fun haggle(request: ClientRequest, lists: Map<String, List<PlayLine>>, random: Random = Random): ClientRequest? {
        if (random.nextInt(100) < WALKS[request.rounds.coerceIn(WALKS.indices)]) return null
        val more = minOf(request.most, rounded(request.price + (request.most - request.price) * (0.3 + random.nextDouble() * 0.4)))
        val raised = more > request.price
        val rounds = if (raised) request.rounds + 1 else ROUNDS
        val said = lists[if (raised && rounds < ROUNDS) "raise" else "last"].orEmpty().randomOrNull(random)?.text.orEmpty()
        return request.copy(price = maxOf(more, request.price), said = said, rounds = rounds)
    }

    fun payment(request: ClientRequest, time: String) = Payment(request.client.name.trim(), request.price, request.service, time)

    /** "Mike: dinner date, $150" on Friday */
    fun plan(request: ClientRequest, currency: String) =
        Plan(request.plan, "${request.client.name.trim()}: ${request.service}, ${Ledger.format(request.price, currency)}")

    /** him as a client with this as what he usually pays for, null when he is one already */
    fun newClient(request: ClientRequest, story: SceneStory): Client? =
        request.client.copy(service = request.service, amount = request.price)
            .takeIf { new -> Names.matching(new.name, story.clients) { listOf(it.name) }.isEmpty() }

    /** what she can say, see the lists yes, no, haggle and gone; not hotter than what he asked for */
    fun line(kind: String, request: ClientRequest, lists: Map<String, List<PlayLine>>, cast: PlayCast, prefs: SharedPreferences, random: Random = Random): String {
        val her = cast.people.firstOrNull { it.name == request.her } ?: cast.woman
        val fitting = lists[kind].orEmpty().filter { it.heat <= request.heat && !("there" in it.tags && REMOTE.containsMatchIn(request.service)) && cast.fits(it, listOfNotNull(her)) }
        return PlayLines.pick(prefs, "her_$kind", fitting, random) { it.heat > 0 }?.text.orEmpty()
    }

    /** what she does without him being there */
    private val REMOTE = Regex("\\b(phone|calls?|chat|texts?|message|pics|tape|cam show|writing help)\\b", RegexOption.IGNORE_CASE)

    fun fill(text: String, request: ClientRequest, currency: String) = text.replace("{price}", Ledger.format(request.price, currency))
        .replace("{her}", request.her.ifEmpty { "baby" }).replace("{client}", request.client.name.trim())
}

/** what was answered last in the scene with [sceneId], shown until the panel closes: [kind] yes, no, haggle or gone, and a [line] for her */
internal class RequestAnswer(val sceneId: String, val request: ClientRequest, val kind: String, val line: String,
                             val payment: Payment? = null, val plan: Plan? = null) {
    /** whether it can be taken back: what it added is still there, and no other request came */
    fun canUndo(story: SceneStory) = story.request == null && kind != "gone" &&
        (payment == null || payment in story.payments) && (plan == null || plan in story.timeline)

    fun undone(story: SceneStory): SceneStory {
        val without = if (payment == null) story else Clients.withoutPayment(story, payment)
        val index = if (plan == null) -1 else without.timeline.lastIndexOf(plan)
        return without.copy(request = request, timeline = without.timeline.filterIndexed { i, _ -> i != index })
    }

    /** the new client to offer */
    fun offered(story: SceneStory): Client? = if (kind == "yes" && canUndo(story)) ClientRequests.newClient(request, story) else null
}

private fun WritingToolsView.cast() = PlayCast.of(context, packageName(), spicyAllowed())
private fun WritingToolsView.showStoryAgain() = showTab(WritingToolsView.Tab.STORY)
private fun lists(context: Context) = PlayLines.load(context, ClientRequests.FILE)

/** brings a request, next to what else can be added to the money; null while one is open, or without a woman */
internal fun WritingToolsView.requestChip(story: SceneStory): View? {
    val state = Scenes.load(context)
    if (story.request != null || PlayCast.of(state, story, Cards.load(context), emptyList(), null, true, true).woman == null) return null
    return chip(context.getString(R.string.writing_request_new), false) {
        val request = ClientRequests.make(lists(context), cast(), story, Cards.load(context), context.prefs())
        if (request == null) toast(context.getString(R.string.writing_play_nothing))
        else {
            requestAnswer = null
            Story.change(context) { it.copy(request = request) }
            showStoryAgain()
        }
    }
}

/** too hot for an app where spicy is off, there it waits */
internal fun WritingToolsView.isHidden(request: ClientRequest) = request.heat > PlayLines.CLEAN && !spicyAllowed()

/** the open request with its answers, and after one what she can say, a way back, and him as a new client */
internal fun WritingToolsView.showClientRequest(story: SceneStory) {
    val currency = Ledger.currency(context)
    val lists by lazy { lists(context) }
    val answer = requestAnswer?.takeIf { it.sceneId == Scenes.load(context).scene?.id }
    fun answered(request: ClientRequest, kind: String, payment: Payment? = null, plan: Plan? = null, change: (SceneStory) -> SceneStory) {
        Story.change(context, change)
        requestAnswer = RequestAnswer(Story.sceneId(context, Scenes.load(context).active), request, kind,
            ClientRequests.line(kind, request, lists, cast(), context.prefs()), payment, plan)
        showStoryAgain()
    }
    /** what she can say, and another one */
    fun addLine(flow: WritingToolsView.FlowLayout, answer: RequestAnswer) {
        if (answer.line.isEmpty()) return
        val line = ClientRequests.fill(answer.line, answer.request, currency)
        flow.addView(chip("💬 $line", false, wrap = true) { insertSaidBy(answer.request.her, line) }, flowParams())
        flow.addView(chip("🎲", false) {
            requestAnswer = RequestAnswer(answer.sceneId, answer.request, answer.kind,
                ClientRequests.line(answer.kind, answer.request, lists, cast(), context.prefs()), answer.payment, answer.plan)
            showStoryAgain()
        }.apply { contentDescription = context.getString(R.string.writing_play_another) }, flowParams())
    }

    val request = story.request
    if (request != null) {
        if (isHidden(request)) return
        val who = listOf(request.client.name, request.client.notes).filter { it.isNotBlank() }.joinToString(", ")
        val price = Ledger.format(request.price, currency)
        val said = ClientRequests.fill(request.said.ifEmpty { request.ask }, request, currency)
        val head = listOf(who, request.service, request.plan, price).filter { it.isNotBlank() }.joinToString(" · ")
        val flow = FlowLayout(context)
        flow.addView(chip("📩 $head\n“$said”", false, wrap = true) {
            insertSaid(context.getString(R.string.writing_request_insert, who, price, said), hers = false)
        }.apply { maxLines = 6 }, flowParams())
        content.addView(flow)
        val answers = FlowLayout(context)
        answers.addView(chip(context.getString(R.string.writing_request_yes, listOf(request.plan, price).filter { it.isNotBlank() }.joinToString(" · ")), true) {
            if (request.plan.isBlank()) ClientRequests.payment(request, timeNow()).let { payment ->
                answered(request, "yes", payment = payment) { it.copy(payments = it.payments + payment, request = null) }
            } else ClientRequests.plan(request, currency).let { plan ->
                answered(request, "yes", plan = plan) { it.copy(timeline = it.timeline + plan, request = null) }
            }
        }, flowParams())
        if (ClientRequests.canHaggle(request)) answers.addView(chip(context.getString(R.string.writing_request_haggle), false) {
            val next = ClientRequests.haggle(request, lists)
            // her line is about the price before
            if (next != null) answered(request, "haggle") { it.copy(request = next) }
            else {
                val walk = lists["walk"].orEmpty().randomOrNull()?.text.orEmpty()
                answered(request.copy(said = walk), "gone") { it.copy(request = null) }
            }
        }, flowParams())
        answers.addView(chip(context.getString(R.string.writing_request_no), false) { answered(request, "no") { it.copy(request = null) } }, flowParams())
        content.addView(answers)
        if (answer?.kind == "haggle") FlowLayout(context).let { addLine(it, answer); content.addView(it) }
        return
    }

    if (answer == null || answer.kind == "haggle" || isHidden(answer.request)) return
    val name = answer.request.client.name
    val flow = FlowLayout(context)
    if (answer.kind == "gone") flow.addView(message(context.getString(R.string.writing_request_gone, name, answer.request.said)), flowParams())
    addLine(flow, answer)
    if (answer.canUndo(story)) flow.addView(chip(context.getString(R.string.writing_request_undo,
        if (answer.kind == "no") context.getString(R.string.writing_request_no) else answer.plan?.let { "🕘 " + it.time } ?: ("+" + Ledger.format(answer.request.price, currency))), true) {
        requestAnswer = null
        Story.change(context) { answer.undone(it) }
        showStoryAgain()
    }, flowParams())
    answer.offered(story)?.let { new ->
        flow.addView(chip(context.getString(R.string.writing_client_from_payment, name), false) {
            Story.change(context) { it.copy(clients = it.clients + new) }
            showStoryAgain()
        }, flowParams())
    }
    content.addView(flow)
}
