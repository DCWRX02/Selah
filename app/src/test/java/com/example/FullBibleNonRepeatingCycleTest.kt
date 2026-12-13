package com.example

import com.example.data.local.FullBibleCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.FileInputStream
import java.util.BitSet
import kotlin.random.Random

class FullBibleNonRepeatingCycleTest {

    private lateinit var assetFile: File

    @Before
    fun setUp() {
        assetFile = listOf(
            File("src/main/assets/bible_kjv.tsv.gz"),
            File("app/src/main/assets/bible_kjv.tsv.gz")
        ).first { it.exists() }
        FileInputStream(assetFile).use { stream ->
            FullBibleCatalog.setCatalogForTesting(stream)
        }
    }

    @Test
    fun fullBibleDatasetContainsAll66BooksAnd31102Verses() {
        val loaded = FileInputStream(assetFile).use { FullBibleCatalog.loadCatalogFromGzipStream(it) }
        assertEquals(31_102, loaded.verses.size)
        assertEquals(66, loaded.verses.map { it.bookNumber }.toSet().size)
        assertEquals("Genesis 1:1", loaded.verses.first().reference)
        assertEquals("1:1:1", loaded.verses.first().verseId)
        assertEquals("Revelation 22:21", loaded.verses.last().reference)
        assertEquals("66:22:21", loaded.verses.last().verseId)
    }

    @Test
    fun canonicalReferenceParsingHandlesRangesAndAliases() {
        assertEquals(setOf("20:3:5", "20:3:6"), FullBibleCatalog.parseReferenceToVerseIds("Proverbs 3:5-6"))
        assertEquals(setOf("19:46:10"), FullBibleCatalog.parseReferenceToVerseIds("Psalms 46:10"))
        assertEquals(setOf("46:13:4"), FullBibleCatalog.parseReferenceToVerseIds("1 Cor 13:4"))
        assertEquals(setOf("22:2:1"), FullBibleCatalog.parseReferenceToVerseIds("Song of Songs 2:1"))
        assertEquals(setOf("66:22:21"), FullBibleCatalog.parseReferenceToVerseIds("Rev 22:21"))
    }

    @Test
    fun strictNonRepeatingSelectionNeverRepeatsAcross200ConsecutiveCycles() {
        val shownBitSet = BitSet(31_102)
        val drawnIds = HashSet<String>()
        var currentVerseId: String? = null
        val rng = Random(42)

        for (i in 1..200) {
            val result = FullBibleCatalog.selectNextUnseenFromLoaded(
                shownBitSet = shownBitSet,
                currentVerseId = currentVerseId,
                random = rng
            )
            assertFalse("History should not reset on cycle $i", result.historyWasReset)
            assertTrue("Verse ${result.entry.reference} repeated on cycle $i", drawnIds.add(result.entry.verseId))
            shownBitSet.set(result.entry.index)
            currentVerseId = result.entry.verseId
        }
        assertEquals(200, drawnIds.size)
        assertEquals(200, shownBitSet.cardinality())
    }

    @Test
    fun historyOnlyResetsOnceAll31102VersesAreExhausted() {
        val almostFull = BitSet(31_102).apply { set(0, 31_101) }

        val finalPick = FullBibleCatalog.selectNextUnseenFromLoaded(
            shownBitSet = almostFull,
            currentVerseId = "1:1:1",
            random = Random(7)
        )
        assertFalse(finalPick.historyWasReset)
        assertEquals("Revelation 22:21", finalPick.entry.reference)

        almostFull.set(finalPick.entry.index)
        assertEquals(31_102, almostFull.cardinality())

        val postReset = FullBibleCatalog.selectNextUnseenFromLoaded(
            shownBitSet = almostFull,
            currentVerseId = finalPick.entry.verseId,
            random = Random(7)
        )
        assertTrue(postReset.historyWasReset)
        assertNotEquals(finalPick.entry.verseId, postReset.entry.verseId)
    }
}
