// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.Context
import android.util.JsonReader
import helium314.keyboard.latin.R
import kotlinx.coroutines.asCoroutineDispatcher
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors

/** a chapter in the list: all but its text and story, see [Chapter]. [scene] is how the scene was then */
data class ChapterInfo(val id: String, val title: String, val date: Long, val scene: Scene, val people: List<String> = emptyList())

/** a scene that was saved to read it again: what happened as [text], and the whole [story] as it was */
data class Chapter(val info: ChapterInfo, val text: String, val story: SceneStory)

/**
 * The chapters, each in a file of its own (files/writing/chapter-….json): there can be many long ones, so the list reads
 * only the start of the files, and a text is only in the memory while it is used. Only the user removes them, those of a
 * deleted scene stay too. All reading and writing is done in [io], one after the other.
 */
object Diary {
    private const val PREFIX = "chapter-"
    private const val SUFFIX = ".json"
    private const val PARAGRAPH = 1500

    /** one thread: what was saved when an editor closed is there when the list is read after it */
    internal val executor = Executors.newSingleThreadExecutor { Thread(it, "diary").apply { isDaemon = true } }
    internal val io = executor.asCoroutineDispatcher()

    /** what the start of a chapter's file says, until the file changes */
    private class Known(val modified: Long, val length: Long, val writeCount: Int, val info: ChapterInfo?)
    private val known = HashMap<String, Known>()

    enum class Saved { OK, UNDERAGE, FAILED }

    /** what can stay when the next chapter starts */
    enum class Keep(val labelId: Int) {
        MONEY(R.string.writing_diary_keep_money), SECRETS(R.string.writing_diary_keep_secrets), CLOTHES(R.string.writing_diary_keep_clothes),
        PLACES(R.string.writing_diary_keep_places), HEAT(R.string.writing_diary_keep_heat), PLANS(R.string.writing_diary_keep_plans),
        FEELINGS(R.string.writing_diary_keep_feelings)
    }

    private fun dir(context: Context) = File(context.filesDir, "writing")
    private fun file(context: Context, id: String) = File(dir(context), PREFIX + id + SUFFIX)

    /** all chapters, the newest first */
    @Synchronized
    fun list(context: Context): List<ChapterInfo> {
        val files = dir(context).listFiles { _, name -> name.startsWith(PREFIX) && name.endsWith(SUFFIX) }.orEmpty()
        val old = HashMap(known)
        known.clear()
        files.forEach { f ->
            val writes = WritingFiles.writeCount(f)
            known[f.path] = old[f.path]?.takeIf { it.modified == f.lastModified() && it.length == f.length() && it.writeCount == writes }
                ?: Known(f.lastModified(), f.length(), writes, readInfo(f))
        }
        return known.values.mapNotNull { it.info }.sortedWith(compareByDescending<ChapterInfo> { it.date }.thenBy { it.id })
    }

    /** the chapter with its text, null when it is gone or can't be read (the file stays then) */
    fun load(context: Context, id: String): Chapter? = file(context, id).takeIf { it.isFile }?.let { read(it) }

    /**
     * Saves how [scene] stands as a new chapter, with sensible values to change after it: its id. The one saved before when
     * nothing changed since, neither in the scene nor in that chapter; null when it says that someone is under 18.
     */
    fun create(context: Context, scene: Scene, story: SceneStory, now: Long = System.currentTimeMillis()): String? {
        val before = list(context).filter { it.scene.id == scene.id }
        val text = startText(story)
        before.firstOrNull()?.let { load(context, it.id) }?.let { last ->
            if (last.story == story && last.text == text && last.info.scene == scene) return last.info.id
        }
        val people = Story.people(scene, story)
        if (saysUnderage("", people, text) || CharacterMaker.saysUnderage(Story.recapText(scene, story, 0))) return null
        val titles = before.map { it.title }.toSet()
        val title = generateSequence(before.size + 1) { it + 1 }.map { context.getString(R.string.writing_diary_chapter, it) }.first { it !in titles }
        val info = ChapterInfo(UUID.randomUUID().toString(), title, now, scene, people)
        write(context, Chapter(info, text, story))
        return info.id
    }

    /** everything that happened, a line for each event */
    fun startText(story: SceneStory) = story.recap.map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")

    /** changes what the user can edit in the chapter with [id]; the rest stays, and what is null */
    fun edit(context: Context, id: String, newTitle: String?, newPeople: List<String>?, newText: String?): Saved = try {
        val old = load(context, id)
        val title = newTitle ?: old?.info?.title.orEmpty()
        val people = newPeople ?: old?.info?.people.orEmpty()
        val text = newText ?: old?.text.orEmpty()
        when {
            old == null -> Saved.FAILED
            saysUnderage(title, people, text) -> Saved.UNDERAGE
            else -> {
                write(context, Chapter(old.info.copy(title = title.ifBlank { old.info.title }, people = people), text, old.story))
                Saved.OK
            }
        }
    } catch (e: Exception) {
        Saved.FAILED // no space
    }

    private fun saysUnderage(title: String, people: List<String>, text: String) = people.any { AgeCheck.nameSaysUnderage(it) }
        || CharacterMaker.saysUnderage(listOf(title, people.joinToString(", "), text).joinToString("\n"))

    fun remove(context: Context, id: String) { file(context, id).delete() }

    /**
     * those of [chapters] that have all words of [query] in the title, scene, people or text. The texts are read one after
     * the other; [check] is called before each and may throw to stop.
     */
    fun search(context: Context, chapters: List<ChapterInfo>, query: String, check: () -> Unit = {}): List<ChapterInfo> {
        val words = query.split(' ', '\n').filter { it.isNotBlank() }
        if (words.isEmpty()) return chapters
        return chapters.filter { info ->
            val head = (listOf(info.title, info.scene.name) + info.people).joinToString("\n")
            val rest = words.filter { !head.contains(it, true) }
            if (rest.isEmpty()) return@filter true
            check()
            val text = text(context, info.id)
            rest.all { text.contains(it, true) }
        }
    }

    /** [chapters] (newest first) by scene, with the name the scene has now ([scenes]) or had */
    fun byScene(chapters: List<ChapterInfo>, scenes: List<Scene>): List<Pair<String, List<ChapterInfo>>> {
        val names = scenes.filter { it.id.isNotEmpty() }.associate { it.id to it.name }
        return chapters.groupBy { it.scene.id }.map { (id, own) -> (names[id] ?: own.first().scene.name) to own }
    }

    /** whether what happened in [story] starts with all that is in [chapter], so the next one can start after it */
    fun canStartNext(story: SceneStory, chapter: SceneStory) =
        chapter.recap.isNotEmpty() && story.recap.take(chapter.recap.size) == chapter.recap

    /** what there is in [story] to choose about */
    fun choices(story: SceneStory): List<Keep> = Keep.entries.filter { without(story, it) != story }

    /** [story] for the chapter after [chapter]: without what happened in that one, and without what is not in [keep] */
    fun next(story: SceneStory, chapter: SceneStory, keep: Collection<Keep>): SceneStory {
        // what was added since is not in the chapter, so it stays
        val recap = story.recap.toMutableList().also { rest -> chapter.recap.forEach { rest.remove(it) } }
        return Keep.entries.filter { it !in keep }.fold(story.copy(recap = recap)) { s, k -> without(s, k) }
    }

    private fun without(story: SceneStory, what: Keep) = when (what) {
        // the price list is no money yet
        Keep.MONEY -> story.copy(payments = emptyList(), debts = emptyList(), spent = 0.0, request = null)
        Keep.SECRETS -> story.copy(secrets = emptyList())
        Keep.CLOTHES -> story.copy(wearing = emptyMap())
        Keep.PLACES -> story.copy(places = emptyMap())
        Keep.HEAT -> story.copy(heat = 0, partnerHeat = emptyMap())
        Keep.PLANS -> story.copy(timeline = emptyList())
        Keep.FEELINGS -> story.copy(feelings = story.feelings.copy(meters = emptyMap(), steps = emptyList()))
    }

    /** makes a new scene of [chapter] as it was then and goes on there in [app]; the current one stays as it is */
    fun continueFrom(context: Context, chapter: Chapter, app: String?): Scene =
        SceneCopy.add(context, chapter.info.scene, chapter.story, context.getString(R.string.writing_continued_name), 0, app, chapter.info.id)

    /** the lines of [text] for a list, which only makes the views on the screen; very long lines in parts */
    fun paragraphs(text: String): List<String> = text.lines().flatMap { line ->
        if (line.length <= PARAGRAPH) return@flatMap listOf(line)
        val parts = mutableListOf<String>()
        var start = 0
        while (line.length - start > PARAGRAPH) {
            // not within a word, or a character of two parts
            val space = line.lastIndexOf(' ', start + PARAGRAPH)
            var end = if (space > start) space + 1 else start + PARAGRAPH
            if (line[end - 1].isHighSurrogate()) end--
            parts.add(line.substring(start, end))
            start = end
        }
        parts + line.substring(start)
    }

    // ---------- files ----------
    private fun write(context: Context, chapter: Chapter) {
        val info = chapter.info
        // the parts for the list first, see readInfo
        val json = JSONObject()
            .put("title", info.title)
            .put("date", info.date)
            .put("people", JSONArray(info.people))
            .put("scene", JSONObject().put("id", info.scene.id).put("name", info.scene.name).put("me", info.scene.me)
                .put("partners", JSONArray(info.scene.partners)).put("from", info.scene.from).put("fromName", info.scene.fromName)
                .put("fromChapter", info.scene.fromChapter))
            .put("story", Story.toJson(mapOf(STORY to chapter.story)))
            .put("text", chapter.text)
        WritingFiles.write(file(context, info.id), json.toString())
    }
    private const val STORY = "chapter"

    private fun id(f: File) = f.name.removePrefix(PREFIX).removeSuffix(SUFFIX)

    private fun read(f: File): Chapter? = try {
        val json = JSONObject(f.readText())
        val story = json.optJSONObject("story")?.let { s -> Story.fromJson(s) { WritingFiles.keepBroken(f) }[STORY] }
        Chapter(info(f, json), text(json, "text"), story ?: SceneStory())
    } catch (e: Exception) {
        null
    }

    /** only for the search */
    private fun text(context: Context, id: String) =
        runCatching { text(JSONObject(file(context, id).readText()), "text") }.getOrDefault("")

    private fun text(o: JSONObject, key: String) = if (o.isNull(key)) "" else o.optString(key)

    private fun info(f: File, json: JSONObject): ChapterInfo {
        fun list(o: JSONObject, key: String) = o.optJSONArray(key)?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
        val scene = json.optJSONObject("scene") ?: JSONObject()
        return ChapterInfo(id(f), text(json, "title"), json.optLong("date"), Scene(text(scene, "name"), text(scene, "me"),
            list(scene, "partners"), text(scene, "id"), text(scene, "from"), text(scene, "fromName"), text(scene, "fromChapter")), list(json, "people"))
    }

    /** reads until the parts for the list are there, not the long ones after them; a file changed by hand is read completely */
    private fun readInfo(f: File): ChapterInfo? = runCatching {
        val json = JSONObject()
        JsonReader(f.bufferedReader()).use { r ->
            r.beginObject()
            while (json.length() < 4 && r.hasNext()) when (val key = r.nextName()) {
                "title" -> json.put(key, r.nextString())
                "date" -> json.put(key, r.nextLong())
                "people" -> json.put(key, strings(r))
                "scene" -> {
                    val scene = JSONObject()
                    r.beginObject()
                    while (r.hasNext()) r.nextName().let { scene.put(it, if (it == "partners") strings(r) else r.nextString()) }
                    r.endObject()
                    json.put(key, scene)
                }
                else -> r.skipValue()
            }
        }
        info(f, json)
    }.getOrNull() ?: read(f)?.info

    private fun strings(r: JsonReader) = JSONArray().apply {
        r.beginArray()
        while (r.hasNext()) put(r.nextString())
        r.endArray()
    }
}
