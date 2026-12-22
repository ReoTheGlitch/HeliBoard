// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** what a partner said about a kink; a tap goes to the next one */
enum class KinkAnswer(val mark: String) {
    UNKNOWN(""), YES("✓"), MAYBE("?"), NO("✗");

    fun next(): KinkAnswer = entries[(ordinal + 1) % entries.size]
}

/**
 * A real partner, so she is never mixed up with another: [apps] are the package names of the apps she is in, [scenes]
 * the names of the scenes running with her, [petNames] what she likes to be called, [callsMe] what she calls the user.
 * [kinks] keeps only the kinks with an answer, by their name in lower case.
 */
data class Partner(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val apps: List<String> = emptyList(),
    val likes: String = "",
    val limits: String = "",
    val scenes: List<String> = emptyList(),
    val recap: String = "",
    val notes: String = "",
    val petNames: String = "",
    val callsMe: String = "",
    val kinks: Map<String, KinkAnswer> = emptyMap(),
    val updated: Long = System.currentTimeMillis(),
    /** how the user writes to her, see [PartnerStyle] */
    val style: Set<WriteStyle> = emptySet(),
    /** phrases that don't show the limit warning for her, see [Limits.warnings]; her limits stay as they are */
    val fine: List<String> = emptyList(),
) {
    fun answer(kink: String) = kinks[kink.trim().lowercase()] ?: KinkAnswer.UNKNOWN

    /** the same partner with the answer for [kink] set (unknown removes it) */
    fun withAnswer(kink: String, answer: KinkAnswer): Partner {
        val key = kink.trim().lowercase()
        return copy(kinks = if (answer == KinkAnswer.UNKNOWN) kinks - key else kinks + (key to answer))
    }

    /** the next answer for [kink]: unknown → ✓ → ? → ✗ → unknown */
    fun cycle(kink: String) = withAnswer(kink, answer(kink).next())

    fun count(answer: KinkAnswer) = kinks.values.count { it == answer }

    fun kinksWith(answer: KinkAnswer) = kinks.filterValues { it == answer }.keys.sorted()
}

/** the partners, saved in files/writing/partners.json; only the user removes them */
object Partners {
    private const val FILE = "partners.json"
    private val cache = FileCache<List<Partner>>()

    // the folder is made when a file is written
    private fun file(context: Context) = File(File(context.filesDir, "writing"), FILE)

    /** read again only when the file changed */
    fun load(context: Context): List<Partner> = file(context).let { f -> cache.get(f) { read(f) } }

    private fun read(f: File): List<Partner> {
        if (!f.isFile) return emptyList()
        return try {
            val array = JSONObject(f.readText()).optJSONArray("partners") ?: JSONArray()
            val partners = (0 until array.length()).mapNotNull { i -> runCatching { fromJson(array.getJSONObject(i)) }.getOrNull() }
            if (partners.size < array.length()) WritingFiles.keepBroken(f)
            partners
        } catch (e: Exception) {
            WritingFiles.keepBroken(f) // a copy stays, the next save would replace the file
            emptyList()
        }
    }

    fun get(context: Context, id: String) = load(context).firstOrNull { it.id == id }

    /** adds or replaces the partner with the same id */
    fun save(context: Context, partner: Partner) {
        val partners = load(context).toMutableList()
        val i = partners.indexOfFirst { it.id == partner.id }
        if (i >= 0) partners[i] = partner else partners.add(partner)
        write(context, partners)
    }

    fun remove(context: Context, id: String) = write(context, load(context).filter { it.id != id })

    private fun write(context: Context, partners: List<Partner>) {
        val json = JSONObject().put("version", 1).put("partners", JSONArray(partners.map { toJson(it) }))
        WritingFiles.save(context, file(context), json.toString(1))
    }

    /** the partners in [app] first, then by name */
    fun ordered(partners: List<Partner>, app: String?): List<Partner> =
        partners.sortedWith(compareBy({ app == null || app !in it.apps }, { it.name.lowercase() }))

    private fun toJson(p: Partner) = JSONObject()
        .put("id", p.id)
        .put("name", p.name)
        .put("apps", JSONArray(p.apps))
        .put("likes", p.likes)
        .put("limits", p.limits)
        .put("scenes", JSONArray(p.scenes))
        .put("recap", p.recap)
        .put("notes", p.notes)
        .put("petNames", p.petNames)
        .put("callsMe", p.callsMe)
        .put("kinks", JSONObject(p.kinks.mapValues { it.value.name }))
        .put("updated", p.updated)
        .put("style", JSONArray(p.style.map { it.name }))
        .put("fine", JSONArray(p.fine))

    private fun fromJson(o: JSONObject): Partner {
        fun list(key: String) = o.optJSONArray(key)?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList()
        val kinks = o.optJSONObject("kinks")?.let { k ->
            k.keys().asSequence().mapNotNull { key ->
                KinkAnswer.entries.firstOrNull { it.name == k.optString(key) }?.let { key to it }
            }.toMap()
        } ?: emptyMap()
        return Partner(o.getString("id"), o.optString("name"), list("apps"), o.optString("likes"), o.optString("limits"),
            list("scenes"), o.optString("recap"), o.optString("notes"), o.optString("petNames"), o.optString("callsMe"),
            kinks, o.optLong("updated"), list("style").mapNotNullTo(LinkedHashSet()) { s -> WriteStyle.entries.firstOrNull { it.name == s } },
            list("fine"))
    }
}

/** the kinks of the checklist, in groups */
object Kinks {
    data class Group(val label: String, val kinks: List<String>)

    /** when the options of the character maker have no kinks */
    val BUILT_IN = listOf(
        Group("Soft", listOf("being praised", "slow sex", "teasing", "dirty talk", "kissing", "cuddling", "aftercare")),
        Group("Rough", listOf("rough sex", "being degraded", "being choked", "hair pulling", "spanking", "biting",
            "marking and hickeys")),
        Group("Sex", listOf("oral", "giving head", "deepthroat", "riding", "anal", "creampies", "breeding", "facials", "edging")),
        Group("Power", listOf("bondage", "blindfolds", "sir / master", "daddy kink", "mommy kink", "size difference")),
        Group("Others", listOf("public sex", "being watched", "threesomes", "group sex", "roleplay", "sexting pictures", "voice notes")),
    )

    fun groups(context: Context): List<Group> = groups(runCatching { CharacterMaker.fields(context) }.getOrDefault(emptyList()))

    /**
     * The kink fields of the character maker (tagged [kink], or a key starting with "kink") and "likes", one group each. A single field is sorted into the
     * built-in groups (what is in none stays under its own label). A kink is only in the first group that has it.
     */
    fun groups(fields: List<CharacterMaker.Field>): List<Group> {
        val source = fields.filter { "kink" in it.tags || it.key.startsWith("kink") || it.key == "likes" }
            .map { f -> Group(f.label, f.options.map { it.text }) }.filter { it.kinks.isNotEmpty() }
        val groups = when {
            source.isEmpty() -> BUILT_IN
            source.size == 1 -> {
                val all = source[0].kinks
                val sorted = BUILT_IN.map { g -> Group(g.label, all.filter { k -> g.kinks.any { it.equals(k, true) } }) }
                val rest = all.filter { k -> BUILT_IN.none { g -> g.kinks.any { it.equals(k, true) } } }
                sorted + Group(source[0].label, rest)
            }
            else -> source
        }
        val seen = mutableSetOf<String>()
        return groups.map { g -> Group(g.label, g.kinks.filter { seen.add(it.trim().lowercase()) }) }.filter { it.kinks.isNotEmpty() }
    }

    /** [groups] and a group of the kinks the partner has an answer for that are in no group (e.g. removed from the list) */
    fun withOthers(groups: List<Group>, partner: Partner, label: String): List<Group> {
        val known = groups.flatMap { g -> g.kinks.map { it.trim().lowercase() } }.toSet()
        val others = partner.kinks.keys.filter { it !in known }.sorted()
        return if (others.isEmpty()) groups else groups + Group(label, others)
    }
}
