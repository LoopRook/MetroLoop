package com.metrolist.shared.playback.automix

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** In-memory folder with a controllable clock and failure switch. */
internal class FakeAnalysisDirectory : AnalysisDirectory {
    val files = LinkedHashMap<String, String>()
    val modified = HashMap<String, Long>()
    var failWrites = false
    var reads = 0

    override fun list() = files.map { (name, text) -> AnalysisFileInfo(name, text.encodeToByteArray().size.toLong(), modified[name] ?: 0L) }

    override fun read(name: String): String? {
        reads++
        return files[name]
    }

    override fun exists(name: String): Boolean = name in files

    override fun writeAtomic(
        name: String,
        content: String,
    ) {
        if (failWrites) error("disk full")
        files[name] = content
    }

    override fun delete(name: String) {
        files.remove(name)
        modified.remove(name)
    }

    override fun touch(
        name: String,
        timeMs: Long,
    ) {
        if (name in files) modified[name] = timeMs
    }
}

class AnalysisStoreTest {
    private val json = Json { encodeDefaults = true }
    private var now = 1_000L
    private val clock = { now++ }

    private fun sample(
        id: String = "song-1",
        durationMs: Long = 240_000L,
    ): TrackAnalysis {
        val beats = IntArray(480) { 230 + it * 500 + (if (it % 7 == 0) 3 else 0) }
        return TrackAnalysis(
            trackId = id,
            durationMs = durationMs,
            bpm = 120f,
            beatConfidence = 0.83f,
            beats = BeatGrid.fromTimes(beats),
            downbeatPhase = 2,
            downbeatConfidence = 0.6f,
            phraseBoundariesMs = List(15) { 230 + it * 16_000 },
            key = MusicalKey(9, minor = true),
            keyConfidence = 0.41f,
            audibleStartMs = 230,
            contentEndMs = 238_500,
            introEndMs = 32_230,
            outroStartMs = 208_230,
            mixInCandidates =
                listOf(
                    MixCandidate(32_230, 0.9f, MixCandidateType.INTRO_DROP),
                    MixCandidate(230, 0.45f, MixCandidateType.PICKUP),
                ),
            mixOutCandidates =
                listOf(
                    MixCandidate(208_230, 0.88f, MixCandidateType.OUTRO_START),
                    MixCandidate(238_500, 0.5f, MixCandidateType.CONTENT_END),
                ),
            energyCurve = EnergyCurve.fromRms(500, FloatArray(480) { 0.05f + (it % 40) * 0.003f }),
            lowEnergyCurve = EnergyCurve.fromRms(500, FloatArray(480) { 0.02f + (it % 25) * 0.002f }),
        )
    }

    private fun store(
        directory: FakeAnalysisDirectory,
        maxFiles: Int = 3000,
        maxBytes: Long = 30L * 1024 * 1024,
        memoryEntries: Int = 48,
    ) = AnalysisStore(directory, clock, maxFiles, maxBytes, memoryEntries)

    @Test
    fun roundTripSurvivesANewStoreOverTheSameFolder() =
        runTest {
            val directory = FakeAnalysisDirectory()
            val original = sample()
            assertTrue(store(directory).put(original))
            val reloaded = store(directory).get("song-1", 240_000L)
            assertEquals(original, reloaded)
            assertEquals(original.beatTimesMs().toList(), reloaded!!.beatTimesMs().toList())
        }

    @Test
    fun beatGridReproducesEveryBeatExactly() {
        val times = intArrayOf(230, 731, 1229, 1735, 2230, 2733, 3228)
        val grid = BeatGrid.fromTimes(times)!!
        assertEquals(times.toList(), grid.timesMs().toList())
        assertNull(BeatGrid.fromTimes(intArrayOf(5)))
    }

    @Test
    fun downbeatsAreEveryFourthBeatFromThePhase() {
        val analysis =
            TrackAnalysis(
                trackId = "t",
                durationMs = 20_000,
                bpm = 120f,
                beats =
                    BeatGrid.fromTimes(
                        IntArray(10) {
                            100 +
                                it * 500
                        },
                    ),
                downbeatPhase = 1,
            )
        assertEquals(listOf(600, 2600, 4600), analysis.downbeatTimesMs().toList())
    }

    @Test
    fun fileWithAnOldSchemaIsIgnoredAndDeleted() =
        runTest {
            val directory = FakeAnalysisDirectory()
            val name = AnalysisStore.fileNameFor("song-1")
            directory.files[name] = """{"schema":0,"trackId":"song-1","durationMs":240000,"somethingFromTheOldLayout":[1,2,3]}"""
            assertNull(store(directory).get("song-1", 240_000L))
            assertFalse(name in directory.files)
        }

    @Test
    fun fileWithANewerSchemaIsIgnoredEvenWhenItWouldNotDecode() =
        runTest {
            val directory = FakeAnalysisDirectory()
            val name = AnalysisStore.fileNameFor("song-1")
            directory.files[name] = """{"schema":${ANALYSIS_SCHEMA_VERSION + 1},"trackId":42}"""
            assertNull(store(directory).get("song-1", 0L))
            assertFalse(name in directory.files)
        }

    @Test
    fun otherAnalyzerVersionIsRecomputed() =
        runTest {
            val directory = FakeAnalysisDirectory()
            store(directory).put(sample().copy(analyzerVersion = ANALYZER_VERSION + 1))
            assertNull(store(directory).get("song-1", 240_000L))
            assertTrue(directory.files.isEmpty())
        }

    @Test
    fun corruptFileIsAMissAndIsRemoved() =
        runTest {
            val directory = FakeAnalysisDirectory()
            val name = AnalysisStore.fileNameFor("song-1")
            directory.files[name] = "{not json"
            assertNull(store(directory).get("song-1", 240_000L))
            assertFalse(name in directory.files)
        }

    @Test
    fun durationDifferenceBeyondFiveSecondsInvalidates() =
        runTest {
            val directory = FakeAnalysisDirectory()
            val store = store(directory)
            store.put(sample(durationMs = 240_000L))
            assertNotNull(store.get("song-1", 244_900L))
            assertNotNull(store.get("song-1", 235_100L))
            assertNull(store.get("song-1", 245_500L))
            assertTrue(directory.files.isEmpty())
            // An unknown duration (0) skips the check.
            store.put(sample(durationMs = 240_000L))
            assertNotNull(store.get("song-1", 0L))
        }

    @Test
    fun durationInvalidationAlsoAppliesToTheMemoryCopy() =
        runTest {
            val directory = FakeAnalysisDirectory()
            val store = store(directory)
            store.put(sample(durationMs = 240_000L))
            assertNull(store.get("song-1", 300_000L))
            assertNull(store.get("song-1", 240_000L))
        }

    @Test
    fun filesAreEvictedLeastRecentlyUsedFirstWhenOverTheFileLimit() =
        runTest {
            val directory = FakeAnalysisDirectory()
            val store = store(directory, maxFiles = 3)
            for (id in listOf("a", "b", "c")) store.put(sample(id))
            // Using "a" makes "b" the oldest.
            assertNotNull(store.get("a", 240_000L))
            store.put(sample("d"))
            assertEquals(3, directory.files.size)
            assertFalse(AnalysisStore.fileNameFor("b") in directory.files)
            assertTrue(AnalysisStore.fileNameFor("a") in directory.files)
            assertTrue(AnalysisStore.fileNameFor("d") in directory.files)
        }

    @Test
    fun filesAreEvictedWhenOverTheByteLimit() =
        runTest {
            val directory = FakeAnalysisDirectory()
            val oneFile =
                directory
                    .also { store(it).put(sample("probe")) }
                    .files.values
                    .single()
                    .encodeToByteArray()
                    .size
            directory.files.clear()
            val store = store(directory, maxBytes = oneFile * 2L + oneFile / 2)
            for (id in listOf("a", "b", "c", "d")) store.put(sample(id))
            assertEquals(2, directory.files.size)
            assertTrue(AnalysisStore.fileNameFor("d") in directory.files)
            assertTrue(AnalysisStore.fileNameFor("c") in directory.files)
        }

    @Test
    fun recencyFromAnEarlierRunDecidesPruningAfterARestart() =
        runTest {
            val directory = FakeAnalysisDirectory()
            val first = store(directory, maxFiles = 2)
            first.put(sample("a"))
            first.put(sample("b"))
            first.get("a", 240_000L)
            val second = store(directory, maxFiles = 2)
            second.put(sample("c"))
            assertTrue(AnalysisStore.fileNameFor("a") in directory.files)
            assertFalse(AnalysisStore.fileNameFor("b") in directory.files)
        }

    @Test
    fun memoryLruAvoidsReadingTheFileAgain() =
        runTest {
            val directory = FakeAnalysisDirectory()
            val store = store(directory, memoryEntries = 2)
            for (id in listOf("a", "b", "c")) store.put(sample(id))
            val before = directory.reads
            store.get("c", 240_000L)
            store.get("b", 240_000L)
            assertEquals(before, directory.reads)
            // "a" was pushed out of memory by "c" and must come from disk.
            assertNotNull(store.get("a", 240_000L))
            assertEquals(before + 1, directory.reads)
        }

    @Test
    fun failedWriteKeepsThePreviousEntry() =
        runTest {
            val directory = FakeAnalysisDirectory()
            val old = sample()
            store(directory).put(old)
            directory.failWrites = true
            assertFalse(store(directory).put(old.copy(bpm = 99f)))
            directory.failWrites = false
            assertEquals(120f, store(directory).get("song-1", 240_000L)!!.bpm)
        }

    @Test
    fun removeAndClearEmptyTheFolder() =
        runTest {
            val directory = FakeAnalysisDirectory()
            val store = store(directory)
            store.put(sample("a"))
            store.put(sample("b"))
            store.remove("a")
            assertNull(store.get("a", 0L))
            assertEquals(1, directory.files.size)
            store.clear()
            assertTrue(directory.files.isEmpty())
            assertNull(store.get("b", 0L))
        }

    @Test
    fun aTruncatedOrIncompleteAnalysisIsNeverStored() =
        runTest {
            val directory = FakeAnalysisDirectory()
            val store = store(directory)
            // The decode ended at 80 s of a 240 s track.
            assertFalse(store.put(sample().copy(decodedDurationMs = 80_000L)))
            // The analyser said so itself (nothing decoded, or a reused source).
            assertFalse(store.put(sample().copy(complete = false, decodedDurationMs = 0L)))
            assertTrue(directory.files.isEmpty())
            assertNull(store.get("song-1", 240_000L))
            // A decode a little short of the reported duration (padding, rounding) is fine.
            assertTrue(store.put(sample().copy(decodedDurationMs = 238_000L)))
        }

    @Test
    fun aSilentTrackThatWasFullyDecodedIsStored() =
        runTest {
            val silent = TrackAnalysis(trackId = "silence", durationMs = 30_000L, decodedDurationMs = 30_000L, complete = true)
            assertFalse(silent.hasStructure)
            assertTrue(store(FakeAnalysisDirectory()).put(silent))
        }

    @Test
    fun anInconsistentAnalysisIsNotStoredAndAStoredOneIsDiscarded() =
        runTest {
            val directory = FakeAnalysisDirectory()
            val unordered = sample().copy(beats = BeatGrid(0, 500f, listOf(0, 0, -700, 0)))
            assertFalse(unordered.isConsistent())
            assertFalse(store(directory).put(unordered))
            assertFalse(store(directory).put(sample().copy(audibleStartMs = 9_000, contentEndMs = 4_000)))

            // The same damage written to the folder by someone else is a miss and the file goes.
            val json = Json { encodeDefaults = true }
            directory.writeAtomic(
                AnalysisStore.fileNameFor("song-1"),
                json.encodeToString(TrackAnalysis.serializer(), unordered),
            )
            assertNull(store(directory).get("song-1", 240_000L))
            assertTrue(directory.files.isEmpty())
        }

    @Test
    fun aDecodeShorterThanTheTrackTheCallerHasNowIsAMiss() =
        runTest {
            val directory = FakeAnalysisDirectory()
            val store = store(directory)
            assertTrue(store.put(sample().copy(decodedDurationMs = 238_000L)))
            assertNotNull(store.get("song-1", 243_000L))
            // The player now reports 244 s: 238 s of decoded audio is more than 5 s short of it.
            assertNull(store.get("song-1", 244_000L))
        }

    @Test
    fun aFileDeletedBehindTheStoreDoesNotKeepCountingAgainstTheLimit() =
        runTest {
            val directory = FakeAnalysisDirectory()
            val store = store(directory, maxFiles = 3, memoryEntries = 0)
            for (id in listOf("a", "b", "c")) store.put(sample(id))
            // Another component removes the newest file; the store finds out when it is asked for it.
            directory.files.remove(AnalysisStore.fileNameFor("c"))
            assertNull(store.get("c", 240_000L))
            store.put(sample("d"))
            // With a phantom "c" in the index the store would have found 4 files and evicted the good "a".
            assertNotNull(store.get("a", 240_000L))
            assertNotNull(store.get("b", 240_000L))
            assertNotNull(store.get("d", 240_000L))
        }

    @Test
    fun aFileDeletedBehindTheStoreWhileItsAnalysisIsInMemoryDoesNotComeBackIntoTheIndex() =
        runTest {
            val directory = FakeAnalysisDirectory()
            // The memory LRU holds every entry, so the later gets are answered without reading a file.
            val store = store(directory, maxFiles = 3, memoryEntries = 8)
            for (id in listOf("a", "b", "c")) store.put(sample(id))
            directory.files.remove(AnalysisStore.fileNameFor("c"))
            // Served from memory, and its file is gone: the index entry must go too, not be re-created by the hit.
            assertNotNull(store.get("c", 240_000L))
            store.put(sample("d"))
            // With a phantom "c" in the index the store would have counted 4 files and evicted the good "a".
            assertTrue(AnalysisStore.fileNameFor("a") in directory.files)
            assertTrue(AnalysisStore.fileNameFor("b") in directory.files)
            assertTrue(AnalysisStore.fileNameFor("d") in directory.files)
        }

    @Test
    fun fourMinuteAnalysisFitsInTenKilobytes() {
        val text = json.encodeToString(TrackAnalysis.serializer(), sample())
        val bytes = text.encodeToByteArray().size
        println("automix-metric: 4-minute analysis JSON = $bytes bytes")
        assertTrue(bytes < 10 * 1024, "JSON was $bytes bytes")
    }

    @Test
    fun sha1MatchesPublishedVectors() {
        assertEquals("a9993e364706816aba3e25717850c26c9cd0d89d", sha1Hex("abc"))
        assertEquals("da39a3ee5e6b4b0d3255bfef95601890afd80709", sha1Hex(""))
        assertEquals("84983e441c3bd26ebaae4aa1f95129e5e54670f1", sha1Hex("abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq"))
    }
}
