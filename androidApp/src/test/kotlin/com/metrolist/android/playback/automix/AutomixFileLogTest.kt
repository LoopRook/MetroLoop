package com.metrolist.android.playback.automix

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import timber.log.Timber
import java.io.File
import java.nio.file.Files

class AutomixFileLogTest {
    private fun tempDir(): File = Files.createTempDirectory("automix-log-test").toFile().also { it.deleteOnExit() }

    private fun waitFor(
        timeoutMs: Long = 3_000,
        condition: () -> Boolean,
    ) {
        val end = System.currentTimeMillis() + timeoutMs
        while (!condition() && System.currentTimeMillis() < end) Thread.sleep(10)
    }

    @Test
    fun linesAreAppendedInOrder() {
        val dir = tempDir()
        val log = RotatingLogFile(dir)
        log.append("one")
        log.append("two")
        assertEquals(listOf("one", "two"), File(dir, "automix.log").readLines())
    }

    @Test
    fun theFileRotatesAtTheLimitAndKeepsTwoFilesWithTheNewestLines() {
        val dir = tempDir()
        val log = RotatingLogFile(dir, maxBytes = 100)
        repeat(60) { log.append("line %03d xxxxxxxxxx".format(it)) }
        val current = File(dir, "automix.log")
        val previous = File(dir, "automix.log.1")
        assertTrue(current.exists() && previous.exists())
        assertTrue("current ${current.length()}", current.length() <= 100)
        assertTrue("previous ${previous.length()}", previous.length() <= 100)
        // Only two files, and the newest line is in the current one.
        assertEquals(setOf("automix.log", "automix.log.1"), dir.list()!!.toSet())
        assertTrue(current.readLines().last().startsWith("line 059"))
        // Nothing older than the previous file survives.
        assertFalse((previous.readLines() + current.readLines()).any { it.startsWith("line 000") })
    }

    @Test
    fun aDebugTreeCopiesOnlyTheAutomixTags() {
        val dir = tempDir()
        val tree = AutomixFileLogTree.createOrNull(dir, debug = true)
        assertNotNull(tree)
        Timber.plant(tree!!)
        try {
            Timber.tag("Automix").i("plan cur=a next=b")
            Timber.tag("MetroLoopAutomix").d("analysed id=a")
            Timber.tag("Other").i("not for the file")
            waitFor { File(dir, "automix.log").takeIf { it.exists() }?.readLines()?.size == 2 }
        } finally {
            Timber.uproot(tree)
        }
        val lines = File(dir, "automix.log").readLines()
        assertEquals(2, lines.size)
        assertTrue(lines[0], Regex("""\d\d-\d\d \d\d:\d\d:\d\d\.\d{3} I/Automix: plan cur=a next=b""").matches(lines[0]))
        assertTrue(lines[1], lines[1].endsWith(" D/MetroLoopAutomix: analysed id=a"))
    }

    @Test
    fun aReleaseBuildCreatesNoTreeAndWritesNothing() {
        val dir = tempDir()
        assertNull(AutomixFileLogTree.createOrNull(File(dir, "automix-log"), debug = false))
        assertFalse(File(dir, "automix-log").exists())
    }

    @Test
    fun aLineIsFormattedLikeLogcat() {
        val line = AutomixFileLogTree.format(0L, android.util.Log.WARN, "Automix", "mix aborted")
        assertTrue(line, line.endsWith(" W/Automix: mix aborted"))
    }
}
