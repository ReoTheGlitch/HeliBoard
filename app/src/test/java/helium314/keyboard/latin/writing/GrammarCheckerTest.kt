// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.util.Locale
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** needs the library built for this computer with harper-android/build.sh */
@RunWith(RobolectricTestRunner::class)
class GrammarCheckerTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Before
    fun load() {
        val lib = File("../harper-android/target/release/libharper_android.so")
        assumeTrue("Harper is not built for this computer", lib.exists())
        Harper.loadFrom(lib.absolutePath)
    }

    @Test
    fun findsMistakes() {
        val checker = GrammarChecker(context)
        val text = "I seen it , and its a recieve problem."
        val issues = checker.check(text)
        assertTrue(issues.isNotEmpty())
        val spelling = issues.first { text.substring(it.start, it.end) == "recieve" }
        assertTrue(spelling.isSpelling)
        assertTrue("receive" in spelling.suggestions, spelling.suggestions.toString())
        checker.close()
    }

    @Test
    fun positionsAreJavaPositions() {
        val checker = GrammarChecker(context)
        val text = "😈😈 she recieve it"
        val issue = checker.check(text).first { it.isSpelling }
        assertEquals("recieve", text.substring(issue.start, issue.end))
    }

    @Test
    fun crudeWordsAndNamesAreFine() {
        val checker = GrammarChecker(context)
        val text = "Fuck, that slut sucked his dick and Kaelthra moaned, ngl the bitch is thicc af."
        val issues = checker.check(text, Locale.US, listOf("Kaelthra"))
        val marked = issues.map { text.substring(it.start, it.end) }
        assertTrue(marked.none { it.lowercase() in setOf("fuck", "slut", "dick", "kaelthra", "ngl", "bitch", "thicc", "af") }, marked.toString())
    }
}
