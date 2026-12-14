package com.example

import com.example.data.local.FullBibleCatalog
import com.example.data.local.TailorContextMatcher
import com.example.data.local.TailorProfile
import com.example.data.local.VerseDeckStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import kotlin.random.Random

class FullBibleNonRepeatingCycleTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var assetFile: File
    private lateinit var catalog: FullBibleCatalog.LoadedCatalog

    @Before
    fun setUp() {
        assetFile = listOf(
            File("src/main/assets/bible_kjv.tsv"),
            File("app/src/main/assets/bible_kjv.tsv")
        ).first { it.exists() }
        catalog = FileInputStream(assetFile).use { FullBibleCatalog.loadCatalogFromTsvStream(it) }
    }

    @Test
    fun fullBiblePlainTsvContainsAll66BooksAnd31102Verses() {
        assertEquals(31_102, catalog.verses.size)
        assertEquals(66, catalog.verses.map { it.bookNumber }.toSet().size)
        assertEquals("Genesis 1:1", catalog.verses.first().reference)
        assertEquals("1:1:1", catalog.verses.first().verseId)
        assertEquals("Revelation 22:21", catalog.verses.last().reference)
        assertEquals("66:22:21", catalog.verses.last().verseId)
    }

    @Test
    fun incompleteDatasetNeverFallsBackToGenesis11() {
        val emptyCatalog = FullBibleCatalog.loadCatalogFromTsvStream(ByteArrayInputStream(ByteArray(0)))
        assertEquals(0, emptyCatalog.verses.size)

        val deckStore = VerseDeckStore(tempFolder.newFolder("empty_test"))
        var threw = false
        try {
            deckStore.popNextUnseenVerse(emptyCatalog, currentActiveVerseId = null)
        } catch (_: IllegalArgumentException) {
            threw = true
        }
        assertTrue("VerseDeckStore must refuse incomplete catalog rather than falling back to Genesis 1:1", threw)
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
    fun persistedShuffleDeckNeverRepeatsAcross500CyclesAndProcessRestarts() {
        val storageDir = tempFolder.newFolder("deck_persist")
        val drawnIds = HashSet<String>()
        var currentActiveId: String? = null
        val rng = Random(12345)

        // Pre-seed Genesis 1:1 as already shown (simulating prior bug history)
        VerseDeckStore(storageDir).addShownVerseIds(listOf("1:1:1"))
        drawnIds.add("1:1:1")

        for (i in 1..500) {
            // Re-instantiate store on every cycle to prove disk persistence across background wakeups
            val store = VerseDeckStore(storageDir)
            val result = store.popNextUnseenVerse(
                catalog = catalog,
                currentActiveVerseId = currentActiveId,
                random = rng
            )
            assertFalse("History must not reset on cycle $i", result.historyWasReset)
            assertNotEquals("Genesis 1:1 must not repeat when already in shownVerseIds", "1:1:1", result.entry.verseId)
            assertNotEquals("Verse repeated back-to-back on cycle $i", currentActiveId, result.entry.verseId)
            assertTrue("Verse ${result.entry.reference} repeated on cycle $i", drawnIds.add(result.entry.verseId))
            assertEquals(i + 1, result.shownCount)
            currentActiveId = result.entry.verseId
        }

        assertEquals(501, VerseDeckStore(storageDir).getShownCount())
    }

    @Test
    fun foregroundShownVerseIsSkippedByPersistedBackgroundDeck() {
        val storageDir = tempFolder.newFolder("fg_bg_sync")
        val store = VerseDeckStore(storageDir)

        // Peek upcoming front card from deck (initializes persisted deck)
        val upcoming = store.peekUpcomingUnseenReferences(catalog, count = 3, random = Random(99))
        assertEquals(3, upcoming.size)

        // Foreground AI crafts the exact verse sitting at the front of the deck
        val frontVerseIds = FullBibleCatalog.parseReferenceToVerseIds(upcoming.first())
        store.addShownVerseIds(frontVerseIds)

        // Next background pop MUST skip the foreground-shown card and return the next unseen verse
        val popped = VerseDeckStore(storageDir).popNextUnseenVerse(
            catalog = catalog,
            currentActiveVerseId = frontVerseIds.first(),
            random = Random(99)
        )
        assertFalse(popped.entry.verseId in frontVerseIds)
        assertEquals(upcoming[1], popped.entry.reference)
    }

    @Test
    fun shuffleDeckOnlyResetsAfterAll31102VersesAreExhausted() {
        val storageDir = tempFolder.newFolder("exhaustion_test")
        val store = VerseDeckStore(storageDir)

        // Mark 31,101 verses shown, leaving only Revelation 22:21 unseen
        val allExceptLast = catalog.verses.dropLast(1).map { it.verseId }
        store.addShownVerseIds(allExceptLast)
        assertEquals(31_101, store.getShownCount())

        // Pop #1: must return Revelation 22:21 WITHOUT resetting history
        val finalPick = store.popNextUnseenVerse(
            catalog = catalog,
            currentActiveVerseId = "1:1:1",
            random = Random(7)
        )
        assertFalse(finalPick.historyWasReset)
        assertEquals("Revelation 22:21", finalPick.entry.reference)
        assertEquals(31_102, finalPick.shownCount)

        // Pop #2: all 31,102 verses exhausted -> clears history, reshuffles full Bible, never repeats Revelation 22:21
        val afterReset = store.popNextUnseenVerse(
            catalog = catalog,
            currentActiveVerseId = finalPick.entry.verseId,
            random = Random(7)
        )
        assertTrue(afterReset.historyWasReset)
        assertNotEquals(finalPick.entry.verseId, afterReset.entry.verseId)
        assertEquals(1, afterReset.shownCount)
        assertEquals(31_101, afterReset.remainingInDeck)
    }

    @Test
    fun tailoredShuffleDeckPrioritizesUserSituationWithoutRepeating() {
        val storageDir = tempFolder.newFolder("tailor_priority_test")
        val anxiousProfile = TailorProfile(
            feelings = listOf("Anxious", "Overwhelmed"),
            challenges = "Feeling stressed about an upcoming surgery and hospital recovery",
            plans = "Seeking peace and healing this week",
            interests = listOf("Peace", "Healing"),
            calendarSignals = listOf("Doctor consultation")
        )
        val compiledQuery = TailorContextMatcher.compileQuery(anxiousProfile)
        assertFalse(compiledQuery.isEmpty)

        val drawnIds = HashSet<String>()
        var currentActiveId: String? = null
        val rng = Random(2026)

        for (i in 1..60) {
            val store = VerseDeckStore(storageDir)
            val result = store.popNextTailoredUnseenVerse(
                catalog = catalog,
                tailorProfile = anxiousProfile,
                currentActiveVerseId = currentActiveId,
                random = rng
            )
            val relevance = TailorContextMatcher.scoreVerse(result.entry, compiledQuery)
            assertTrue(
                "Cycle $i verse '${result.entry.reference}: ${result.entry.text}' should score strongly for Tailor profile (got ${relevance.score})",
                relevance.score >= 8
            )
            assertNotNull("Matched Tailor label should be populated on cycle $i", result.matchedTailorLabel)
            assertTrue("Verse ${result.entry.reference} repeated on tailored cycle $i", drawnIds.add(result.entry.verseId))
            assertFalse(result.historyWasReset)
            currentActiveId = result.entry.verseId
        }

        // Tailored peek for AI retries must also return high-relevance unseen references not in drawnIds
        val peeked = VerseDeckStore(storageDir).peekUpcomingUnseenReferences(
            catalog = catalog,
            count = 8,
            tailorProfile = anxiousProfile,
            random = rng
        )
        assertEquals(8, peeked.size)
        for (ref in peeked) {
            val ids = FullBibleCatalog.parseReferenceToVerseIds(ref)
            assertTrue("Peeked candidate $ref must be unseen", ids.none { it in drawnIds })
            val entry = catalog.verses[catalog.indexByVerseId[ids.first()]!!]
            val score = TailorContextMatcher.scoreVerse(entry, compiledQuery).score
            assertTrue("Peeked candidate $ref should match Tailor profile (score=$score)", score >= 5)
        }
    }
}
