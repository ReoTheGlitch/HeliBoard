// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.Context
import helium314.keyboard.latin.R
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** a piece of clothing someone in the scene has [on], or took off */
data class Clothing(val item: String, val on: Boolean = true)

/** a secret and who knows it */
data class Secret(val text: String, val knownBy: List<String> = emptyList())

/** what a service costs, in the price list */
data class Price(val service: String, val amount: Double)

/** money that was paid: [who] paid [amount] for [what], [time] as the user wrote it */
data class Payment(val who: String, val amount: Double, val what: String, val time: String = "")

/** someone who pays: what he [likes], and what he usually pays ([amount], 0 when not known) for which [service], see [Clients] */
data class Client(val name: String, val likes: String = "", val service: String = "", val amount: Double = 0.0, val notes: String = "")

/**
 * money owed, like the rent, [due] as the user wrote it, or a [goal] to save for. [part] is what was taken for it from
 * the money earned in the story, see [Ledger.cash]. With [dueWhen] it comes due by itself
 */
data class Debt(val what: String, val amount: Double, val due: String = "", val paid: Boolean = false,
                val part: Double = 0.0, val goal: Boolean = false, val dueWhen: DueWhen? = null)

/** something that will happen, [time] as the user wrote it ("Friday", "at 9"); with [dueWhen] it comes up by itself */
data class Plan(val time: String, val text: String, val done: Boolean = false, val dueWhen: DueWhen? = null)

/** how a scene stands: what happened so far and how things are now */
data class SceneStory(
    /** what happened, newest last */
    val recap: List<String> = emptyList(),
    /** what each person wears now, by name */
    val wearing: Map<String, List<Clothing>> = emptyMap(),
    /** where each person is, by name */
    val places: Map<String, String> = emptyMap(),
    val secrets: List<Secret> = emptyList(),
    val prices: List<Price> = emptyList(),
    /** newest last */
    val payments: List<Payment> = emptyList(),
    val debts: List<Debt> = emptyList(),
    /** how far the scene has gone, 0 ("says no") to [Story.MAX_HEAT] ("insatiable") */
    val heat: Int = 0,
    /** the heat of each partner, by name; a partner without one has the scene's */
    val partnerHeat: Map<String, Int> = emptyMap(),
    /** what will happen, in the order it was added */
    val timeline: List<Plan> = emptyList(),
    /** the partners who had the attention, newest last, see [Turns] */
    val turns: List<String> = emptyList(),
    /** what was paid for debts that were removed, it is not in hand any more */
    val spent: Double = 0.0,
    /** the people who pay, in the order they were added */
    val clients: List<Client> = emptyList(),
    /** what each partner really thinks, by name; only for the user and the AI, see [HerThoughts] */
    val thoughts: Map<String, String> = emptyMap(),
    /** what is offered stays teasing while the heat is low, see [SlowBurn] */
    val slowBurn: Boolean = false,
    /** what is put in is said by the partner in focus, see [GroupChat] */
    val groupChat: Boolean = false,
    /** what a client asks for now and was not answered yet, see [ClientRequests] */
    val request: ClientRequest? = null,
    /** how much each partner trusts the user's character, is jealous or feels guilty, see [Meters] */
    val feelings: Feelings = Feelings(),
)

/**
 * The story of each scene, saved in files/writing/story.json by the id of the scene. A deleted scene's story stays in
 * the file, only the user removes things.
 */
object Story {
    private const val FILE = "story.json"
    const val MAX_HEAT = 5
    private val cache = FileCache<Map<String, SceneStory>>()

    private fun file(context: Context) = File(File(context.filesDir, "writing"), FILE)

    fun loadAll(context: Context): Map<String, SceneStory> = file(context).let { f -> cache.get(f) { read(f) } }

    /** the story of [scene], empty when it has none yet */
    fun of(context: Context, scene: Scene?): SceneStory =
        scene?.id?.takeIf { it.isNotEmpty() }?.let { loadAll(context)[it] } ?: SceneStory()

    /**
     * changes the story of the scene with [id]; [count]: something happens in it, so a new or removed event counts for what is
     * due after some events and the [Meters] follow; not when a story is made, copied or put in order
     */
    fun update(context: Context, id: String, count: Boolean = true, change: (SceneStory) -> SceneStory) {
        val all = loadAll(context)
        val old = all[id] ?: SceneStory()
        val new = change(old)
        val counted = if (count) Meters.follow(context, id, old, Consequences.counted(old, new)) else new
        WritingFiles.save(context, file(context), toJson(all + (id to counted)).toString(2))
        Meters.tell(context, new, counted)
    }

    /** changes the story of the active scene */
    fun change(context: Context, change: (SceneStory) -> SceneStory) {
        update(context, sceneId(context, Scenes.load(context).active), change = change)
    }

    /** the id of the scene at [index] (or the active one), given and saved when it has none; makes a scene when there is none */
    fun sceneId(context: Context, index: Int): String {
        var state = Scenes.load(context)
        if (state.scenes.isEmpty()) state = Scenes.State(listOf(Scene(context.getString(R.string.writing_scene_default))), 0, 0)
        val i = if (index in state.scenes.indices) index else state.active.coerceIn(0, state.scenes.lastIndex)
        val scene = state.scenes[i]
        if (scene.id.isNotEmpty()) return scene.id
        val id = UUID.randomUUID().toString()
        Scenes.save(context, state.copy(scenes = state.scenes.toMutableList().also { it[i] = scene.copy(id = id) }))
        return id
    }

    /** the heat of the partner [focus] points to, or of the scene */
    fun heat(scene: Scene?, story: SceneStory, focus: Int): Int {
        val partner = scene?.partners?.getOrNull(focus)
        return (partner?.let { story.partnerHeat[it] } ?: story.heat).coerceIn(0, MAX_HEAT)
    }

    /** the story with the heat of [partner] (or the scene, null) changed by [by] */
    fun withHeat(story: SceneStory, partner: String?, by: Int): SceneStory {
        if (partner == null) return story.copy(heat = (story.heat + by).coerceIn(0, MAX_HEAT))
        val old = story.partnerHeat[partner] ?: story.heat
        return story.copy(partnerHeat = story.partnerHeat + (partner to (old + by).coerceIn(0, MAX_HEAT)))
    }

    /** the story after people got other names ([names], old to new) */
    fun withNames(story: SceneStory, names: Map<String, String>): SceneStory {
        if (names.isEmpty()) return story
        fun name(old: String) = names[old] ?: old
        // the story can still have something of a former person with the new name: the renamed one comes first
        fun <T> moved(map: Map<String, T>, join: (T, T) -> T) = map.entries.groupBy { name(it.key) }
            .mapValues { (_, same) -> same.sortedBy { it.key !in names }.map { it.value }.reduce(join) }
        val renamed = story.copy(
            wearing = moved(story.wearing) { hers, other -> hers + other.filter { it !in hers } },
            places = moved(story.places) { hers, other -> hers.ifBlank { other } },
            partnerHeat = moved(story.partnerHeat) { hers, _ -> hers },
            secrets = story.secrets.map { s -> s.copy(knownBy = s.knownBy.map { name(it) }.distinct()) },
            payments = story.payments.map { it.copy(who = name(it.who)) },
            turns = story.turns.map { name(it) },
            clients = story.clients.map { it.copy(name = name(it.name)) },
            thoughts = moved(story.thoughts) { hers, other -> hers.ifBlank { other } },
            request = story.request?.let { it.copy(client = it.client.copy(name = name(it.client.name)), her = name(it.her)) },
            feelings = Meters.renamed(story.feelings, ::name) { meters -> moved(meters) { hers, _ -> hers } },
        )
        // what a client paid stays his, also when his name is written otherwise there ("mike")
        return renamed.copy(payments = renamed.payments.zip(story.payments) { new, old ->
            val client = Clients.of(story, old.who)?.takeIf { it.name in names }?.let { it.copy(name = name(it.name)) }
            if (client != null && Clients.of(renamed, new.who) != client) new.copy(who = client.name) else new
        })
    }

    /** the timeline with its index, what is still to come first, then what is done */
    fun upcoming(story: SceneStory): List<IndexedValue<Plan>> =
        story.timeline.withIndex().sortedBy { it.value.done }

    /** the people of the scene, and others the story still has something of (e.g. after a name was changed) */
    fun people(scene: Scene?, story: SceneStory): List<String> =
        (listOfNotNull(scene?.me) + scene?.partners.orEmpty() + story.wearing.filterValues { it.isNotEmpty() }.keys + story.places.keys + story.thoughts.keys)
            .filter { it.isNotBlank() }.distinct()

    /**
     * a short recap to paste, e.g. "So far: she let him in → they kissed. Mia: in the kitchen, wearing robe, bra off."
     * with the [last] events, where the people are, what they wear and who of them is a client; it goes into
     * the chat, so never secrets or thoughts
     */
    fun recapText(scene: Scene?, story: SceneStory, last: Int = 5): String {
        val parts = mutableListOf<String>()
        val events = story.recap.filter { it.isNotBlank() }.takeLast(last)
        if (events.isNotEmpty()) parts.add("So far: " + events.joinToString(" → ") { it.trim().trimEnd('.') } + ".")
        people(scene, story).forEach { name ->
            val about = mutableListOf<String>()
            story.places[name]?.takeIf { it.isNotBlank() }?.let { about.add(it.trim()) }
            val clothes = story.wearing[name].orEmpty()
            clothes.filter { it.on }.takeIf { it.isNotEmpty() }?.let { on -> about.add("wearing " + on.joinToString(", ") { it.item }) }
            clothes.filter { !it.on }.takeIf { it.isNotEmpty() }?.let { off -> about.add(off.joinToString(", ") { it.item } + " off") }
            if (about.isNotEmpty()) parts.add("$name: " + about.joinToString(", ") + ".")
        }
        // only those who are there or in what happened
        Clients.relevant(story, people(scene, story), events.joinToString("\n")).forEach { parts.add(Clients.about(story, it)) }
        return parts.joinToString(" ")
    }

    private fun read(f: File): Map<String, SceneStory> {
        if (!f.isFile) return emptyMap()
        return try {
            fromJson(JSONObject(f.readText())) { WritingFiles.keepBroken(f) }
        } catch (e: Exception) {
            WritingFiles.keepBroken(f) // a copy stays, the next save would replace the file
            emptyMap()
        }
    }

    fun toJson(all: Map<String, SceneStory>): JSONObject {
        val scenes = JSONObject()
        all.forEach { (id, story) -> scenes.put(id, storyJson(story)) }
        return JSONObject().put("scenes", scenes)
    }

    /** what can't be read is left out, then [broken] is called (once or more) */
    fun fromJson(json: JSONObject, broken: () -> Unit = {}): Map<String, SceneStory> {
        val reader = Reader(broken)
        return reader.map(json, "scenes") { scenes, id -> scenes.optJSONObject(id)?.let { reader.story(it) } }
    }

    private fun storyJson(story: SceneStory) = JSONObject()
        .put("recap", JSONArray(story.recap))
        .put("wearing", JSONObject().apply {
            story.wearing.forEach { (name, clothes) ->
                put(name, JSONArray(clothes.map { JSONObject().put("item", it.item).put("on", it.on) }))
            }
        })
        .put("places", JSONObject(story.places as Map<*, *>))
        .put("secrets", JSONArray(story.secrets.map { JSONObject().put("text", it.text).put("knownBy", JSONArray(it.knownBy)) }))
        .put("prices", JSONArray(story.prices.map { JSONObject().put("service", it.service).put("amount", it.amount) }))
        .put("payments", JSONArray(story.payments.map {
            JSONObject().put("who", it.who).put("amount", it.amount).put("what", it.what).put("time", it.time)
        }))
        .put("debts", JSONArray(story.debts.map {
            JSONObject().put("what", it.what).put("amount", it.amount).put("due", it.due).put("paid", it.paid)
                .put("part", it.part).put("goal", it.goal).put("dueWhen", dueWhenJson(it.dueWhen))
        }))
        .put("heat", story.heat)
        .put("partnerHeat", JSONObject(story.partnerHeat as Map<*, *>))
        .put("timeline", JSONArray(story.timeline.map {
            JSONObject().put("time", it.time).put("text", it.text).put("done", it.done).put("dueWhen", dueWhenJson(it.dueWhen))
        }))
        .put("turns", JSONArray(story.turns))
        .put("spent", story.spent)
        .put("clients", JSONArray(story.clients.map { clientJson(it) }))
        .put("thoughts", JSONObject(story.thoughts as Map<*, *>))
        .put("slowBurn", story.slowBurn)
        .put("groupChat", story.groupChat)
        .put("feelings", Meters.toJson(story.feelings))
        .put("request", story.request?.let {
            JSONObject().put("client", clientJson(it.client)).put("her", it.her).put("ask", it.ask).put("service", it.service).put("price", it.price)
                .put("most", it.most).put("plan", it.plan).put("heat", it.heat).put("said", it.said).put("rounds", it.rounds)
        })

    private fun clientJson(client: Client) = JSONObject().put("name", client.name).put("likes", client.likes)
        .put("service", client.service).put("amount", client.amount).put("notes", client.notes)

    /** null is left out of the file */
    private fun dueWhenJson(due: DueWhen?): JSONObject? =
        due?.let { JSONObject().put("at", it.at).put("wall", it.wall).put("set", it.set).put("events", it.events) }

    /** every field may be missing or odd: older files, or one changed by hand */
    private class Reader(private val broken: () -> Unit) {
        fun story(o: JSONObject) = SceneStory(
            recap = strings(o, "recap"),
            wearing = map(o, "wearing") { w, name ->
                w.optJSONArray(name)?.let { objects(w, name) { Clothing(text(it, "item"), it.optBoolean("on", true)) } }
            },
            places = map(o, "places") { p, name -> text(p, name) },
            secrets = objects(o, "secrets") { Secret(text(it, "text"), strings(it, "knownBy")) },
            prices = objects(o, "prices") { Price(text(it, "service"), number(it, "amount")) },
            payments = objects(o, "payments") { Payment(text(it, "who"), number(it, "amount"), text(it, "what"), text(it, "time")) },
            debts = objects(o, "debts") {
                Debt(text(it, "what"), number(it, "amount"), text(it, "due"), it.optBoolean("paid"),
                    number(it, "part").coerceAtLeast(0.0), it.optBoolean("goal"), dueWhen(it))
            },
            heat = o.optInt("heat").coerceIn(0, MAX_HEAT),
            partnerHeat = map(o, "partnerHeat") { h, name -> h.optInt(name).coerceIn(0, MAX_HEAT) },
            timeline = objects(o, "timeline") { Plan(text(it, "time"), text(it, "text"), it.optBoolean("done"), dueWhen(it)) },
            turns = strings(o, "turns"),
            spent = number(o, "spent").coerceAtLeast(0.0),
            clients = objects(o, "clients") { client(it) },
            thoughts = map(o, "thoughts") { t, name -> text(t, name) },
            slowBurn = o.optBoolean("slowBurn"),
            groupChat = o.optBoolean("groupChat"),
            request = request(o),
            feelings = Meters.fromJson(o.opt("feelings"), broken),
        )

        private fun client(o: JSONObject) =
            Client(text(o, "name"), text(o, "likes"), text(o, "service"), number(o, "amount").coerceAtLeast(0.0), text(o, "notes"))

        private fun request(o: JSONObject): ClientRequest? {
            if (o.isNull("request")) return null
            val request = o.optJSONObject("request")
            val client = request?.optJSONObject("client") ?: return null.also { broken() }
            return ClientRequest(client(client), text(request, "her"), text(request, "ask"), text(request, "service"), number(request, "price").coerceAtLeast(0.0),
                number(request, "most"), text(request, "plan"), request.optInt("heat"), text(request, "said"), request.optInt("rounds").coerceAtLeast(0))
        }

        private fun dueWhen(o: JSONObject): DueWhen? {
            if (o.isNull("dueWhen")) return null
            val due = o.optJSONObject("dueWhen")
                ?.let { DueWhen(it.optLong("at"), it.optBoolean("wall"), it.optLong("set"), if (it.isNull("events")) null else it.optInt("events")) }
            return due?.takeIf { it.events != null || it.at > 0 } ?: null.also { broken() }
        }

        /** the object [key] as a map, without what [read] gives null for */
        fun <T : Any> map(o: JSONObject, key: String, read: (JSONObject, String) -> T?): Map<String, T> {
            val map = o.optJSONObject(key) ?: return emptyMap<String, T>().also { if (!o.isNull(key)) broken() }
            return map.keys().asSequence().toList().mapNotNull { name ->
                read(map, name)?.let { name to it } ?: null.also { broken() }
            }.toMap()
        }

        private fun <T : Any> list(o: JSONObject, key: String, read: (JSONArray, Int) -> T?): List<T> {
            val array = o.optJSONArray(key) ?: return emptyList<T>().also { if (!o.isNull(key)) broken() }
            return (0 until array.length()).mapNotNull { i -> read(array, i) ?: null.also { broken() } }
        }

        private fun <T : Any> objects(o: JSONObject, key: String, read: (JSONObject) -> T) = list(o, key) { a, i -> a.optJSONObject(i)?.let(read) }
        private fun strings(o: JSONObject, key: String) = list(o, key) { a, i -> if (a.isNull(i)) null else a.optString(i) }
        private fun text(o: JSONObject, key: String) = if (o.isNull(key)) "" else o.optString(key)
        private fun number(o: JSONObject, key: String) = if (o.isNull(key)) 0.0
            else o.optDouble(key, Double.NaN).takeIf { it.isFinite() } ?: 0.0.also { broken() }
    }
}
