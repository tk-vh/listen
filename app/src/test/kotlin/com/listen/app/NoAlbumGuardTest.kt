package com.listen.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The product has no record grouping: no such field on Track, no sort key, route, tab or screen.
 * The only place the word may appear in code is the raw tag text the editor reads and writes.
 * Comments are skipped so documentation can say what is deliberately absent.
 */
class NoAlbumGuardTest {
    private val allowlist = setOf("Tags.kt", "TagFileCodec.kt", "TagEditorScreen.kt")
    private val sourceRoots = listOf("domain/src/main", "data/src/main", "playback/src/main", "app/src/main")
    private val forbidden = Regex("album", RegexOption.IGNORE_CASE)

    @Test
    fun noAlbumOutsideRawTagAllowlist() {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }
            .first { File(it, "settings.gradle.kts").exists() }
        val sources = sourceRoots.flatMap { dir ->
            File(root, dir).walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        }
        assertTrue("guard found no sources under $root", sources.size > 40)

        val violations = sources
            .filter { it.name !in allowlist }
            .flatMap { file ->
                stripComments(file.readText()).lineSequence().mapIndexedNotNull { i, line ->
                    if (forbidden.containsMatchIn(line)) "${file.relativeTo(root)}:${i + 1}: ${line.trim()}" else null
                }.toList()
            }
        assertEquals("album grouping leaked outside the raw tag allowlist:\n" + violations.joinToString("\n"), emptyList<String>(), violations)
    }

    @Test
    fun guardSeesCodeButNotComments() {
        val code = "val x = 1\n// album in a comment\n/* an\n album */ val sort = SortKey.Album"
        val stripped = stripComments(code)
        assertEquals(1, forbidden.findAll(stripped).count())
        assertEquals(4, stripped.lines().size)
    }

    /** Blanks comments but keeps their newlines, so reported line numbers match the file. */
    private fun stripComments(source: String): String =
        source.replace(Regex("""/\*[\s\S]*?\*/|//[^\n]*""")) { match -> match.value.replace(Regex("[^\n]"), "") }
}
