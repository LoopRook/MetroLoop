package com.metrolist.shared.playback.automix

import kotlinx.coroutines.test.runTest
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FileAnalysisDirectoryTest {
    private val folder = File.createTempFile("automix", "dir").also { it.delete() }

    @AfterTest
    fun cleanUp() {
        folder.deleteRecursively()
    }

    @Test
    fun storeRoundTripsThroughRealFilesAndLeavesNoTempFiles() =
        runTest {
            val directory = FileAnalysisDirectory(folder)
            val store = AnalysisStore(directory, clock = { 5_000L })
            val analysis =
                TrackAnalysis(
                    trackId = "yt:abc",
                    durationMs = 200_000L,
                    bpm = 128f,
                    beats =
                        BeatGrid.fromTimes(
                            IntArray(40) {
                                100 +
                                    it * 469
                            },
                        ),
                )
            assertTrue(store.put(analysis))
            assertTrue(store.put(analysis.copy(bpm = 127f)))
            assertEquals(listOf(AnalysisStore.fileNameFor("yt:abc")), folder.list()!!.toList())
            val reloaded = AnalysisStore(directory, clock = { 6_000L }).get("yt:abc", 200_000L)
            assertNotNull(reloaded)
            assertEquals(127f, reloaded.bpm)
        }

    @Test
    fun listIgnoresAndCleansUpStrayTempFiles() {
        val directory = FileAnalysisDirectory(folder)
        directory.writeAtomic("a.json", "{}")
        File(folder, "b.json.tmp").writeText("partial")
        assertEquals(listOf("a.json"), directory.list().map { it.name })
        assertTrue(!File(folder, "b.json.tmp").exists())
    }

    @Test
    fun touchSetsModifiedTimeAndMissingFilesReadAsNull() {
        val directory = FileAnalysisDirectory(folder)
        directory.writeAtomic("a.json", "{}")
        directory.touch("a.json", 1_700_000_000_000L)
        assertEquals(1_700_000_000_000L, directory.list().single().modifiedMs)
        assertNull(directory.read("missing.json"))
        directory.delete("a.json")
        assertTrue(directory.list().isEmpty())
    }
}
