// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.writing

import java.io.File
import org.junit.Test
import kotlin.test.assertEquals

/**
 * Android's regex engine (ICU) refuses a brace that is not escaped, like "\\{me}", which Java on the computer accepts,
 * so the tests pass and the app crashes. This checks the patterns in the code of the writing tools, voice and GIFs.
 */
class RegexAndroidTest {
    @Test
    fun bracesAreEscaped() {
        val dirs = listOf("writing", "voice").map { File("src/main/java/helium314/keyboard/latin/$it") } +
            File("src/main/java/helium314/keyboard/keyboard/emoji")
        val bad = mutableListOf<String>()
        dirs.flatMap { it.walk().filter { f -> f.extension == "kt" }.toList() }.forEach { file ->
            val text = file.readText()
            Regex("""Regex\(\s*"((?:[^"\\]|\\.)*)"""").findAll(text).forEach { m ->
                val pattern = m.groupValues[1].replace("\\\\", "\\")
                val rest = pattern.replace(Regex("""\\[{}]"""), "")
                    .replace(Regex("""\\[pPx]\{[^}]*\}"""), "")
                    .replace(Regex("""\{\d*,?\d*\}"""), "")
                    .replace(Regex("""\$\{[^}]*\}"""), "")
                if ('{' in rest || '}' in rest) bad.add("${file.name}: ${m.groupValues[1]}")
            }
        }
        assertEquals(emptyList(), bad)
    }
}
