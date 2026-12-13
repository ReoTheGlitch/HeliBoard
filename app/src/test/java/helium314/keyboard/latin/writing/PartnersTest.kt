// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import androidx.test.core.app.ApplicationProvider
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class PartnersTest {
    private val context = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val dir get() = File(context.filesDir, "writing").apply { mkdirs() }

    @Before
    fun clean() {
        dir.listFiles()?.filter { it.name.startsWith("partners.json") }?.forEach { it.delete() }
    }

    @Test
    fun roundTrip() {
        val anna = Partner(name = "Anna", apps = listOf("org.telegram.messenger"), likes = "slow teasing", limits = "no pain",
            scenes = listOf("Office"), recap = "she was on the desk", notes = "works nights", petNames = "kitten, princess",
            callsMe = "sir", updated = 42)
            .withAnswer("Spanking", KinkAnswer.YES).withAnswer("anal", KinkAnswer.NO).withAnswer("edging", KinkAnswer.MAYBE)
        Partners.save(context, anna)
        Partners.save(context, Partner(name = "Bea"))
        assertEquals(listOf("Anna", "Bea"), Partners.load(context).map { it.name })
        assertEquals(anna, Partners.get(context, anna.id))
        // read from the file, not the cache
        val text = File(dir, "partners.json").readText()
        File(dir, "partners.json").delete()
        File(dir, "partners.json").writeText(text)
        assertEquals(anna, Partners.get(context, anna.id))
        Partners.remove(context, anna.id)
        assertEquals(listOf("Bea"), Partners.load(context).map { it.name })
    }

    @Test
    fun missingAndOldFiles() {
        assertEquals(emptyList(), Partners.load(context))
        // a file of an older version: fields missing, an unknown answer
        File(dir, "partners.json").writeText("""{"partners":[{"id":"a","name":"Cleo","kinks":{"oral":"YES","x":"LATER"}}]}""")
        val cleo = Partners.load(context).single()
        assertEquals("Cleo", cleo.name)
        assertEquals(emptyList(), cleo.apps)
        assertEquals(mapOf("oral" to KinkAnswer.YES), cleo.kinks)
    }

    @Test
    fun brokenFileIsKept() {
        val broken = """{"partners":[{"id":"a","name":"Dana"}"""
        File(dir, "partners.json").writeText(broken)
        assertEquals(emptyList(), Partners.load(context))
        Partners.save(context, Partner(name = "Eve"))
        val copies = dir.listFiles()!!.filter { it.name.startsWith("partners.json.broken-") }
        assertEquals(1, copies.size)
        assertEquals(broken, copies[0].readText())
        // one bad partner is skipped, the file is kept too
        File(dir, "partners.json").writeText("""{"partners":[{"id":"a","name":"Fay"},{"name":"no id"}]}""")
        assertEquals(listOf("Fay"), Partners.load(context).map { it.name })
        assertEquals(2, dir.listFiles()!!.count { it.name.startsWith("partners.json.broken-") })
    }

    @Test
    fun checklistCycles() {
        var p = Partner(name = "Gia")
        val seen = mutableListOf<KinkAnswer>()
        repeat(4) { p = p.cycle("Bondage"); seen.add(p.answer("bondage")) }
        assertEquals(listOf(KinkAnswer.YES, KinkAnswer.MAYBE, KinkAnswer.NO, KinkAnswer.UNKNOWN), seen)
        assertEquals(emptyMap(), p.kinks) // unknown is not kept
        p = p.cycle("oral").cycle("anal").cycle("riding").cycle("riding")
        assertEquals(2, p.count(KinkAnswer.YES))
        assertEquals(1, p.count(KinkAnswer.MAYBE))
        assertEquals(listOf("anal", "oral"), p.kinksWith(KinkAnswer.YES))
    }

    @Test
    fun orderedByApp() {
        val a = Partner(name = "anna", apps = listOf("com.whatsapp"))
        val b = Partner(name = "Bea", apps = listOf("org.telegram.messenger"))
        val c = Partner(name = "Cleo")
        val d = Partner(name = "Dana", apps = listOf("org.telegram.messenger", "com.whatsapp"))
        assertEquals(listOf("Bea", "Dana", "anna", "Cleo"), Partners.ordered(listOf(c, d, a, b), "org.telegram.messenger").map { it.name })
        assertEquals(listOf("anna", "Bea", "Cleo", "Dana"), Partners.ordered(listOf(c, d, a, b), null).map { it.name })
    }

    @Test
    fun kinkGroups() {
        // from the options of the character maker: every field of kinks
        val groups = Kinks.groups(context)
        val all = groups.flatMap { it.kinks }
        assertTrue("spanking" in all && "aftercare" in all, all.toString())
        assertEquals(all.size, all.map { it.lowercase() }.toSet().size) // each kink once
        assertTrue(groups.size > 1)
        // several kink fields: one group each
        val fields = listOf(
            CharacterMaker.Field("likes", "Likes", listOf("oral", "kissing"), null, false),
            CharacterMaker.Field("kinks_rough", "Rough", listOf("spanking", "oral"), null, false),
            CharacterMaker.Field("limits", "Limits", listOf("no pain"), null, false),
        )
        assertEquals(listOf(Kinks.Group("Likes", listOf("oral", "kissing")), Kinks.Group("Rough", listOf("spanking"))), Kinks.groups(fields))
        // no kinks in the options: the built-in list
        assertEquals(Kinks.BUILT_IN, Kinks.groups(emptyList()))
        // answers for kinks no longer in the list are still shown
        val p = Partner(name = "Eve").withAnswer("feet", KinkAnswer.YES)
        assertEquals(Kinks.Group("Other", listOf("feet")), Kinks.withOthers(Kinks.BUILT_IN, p, "Other").last())
    }
}
