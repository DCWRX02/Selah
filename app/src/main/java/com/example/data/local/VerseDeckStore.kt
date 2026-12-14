package com.example.data.local

import android.util.Log
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.BufferedWriter
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import kotlin.random.Random

private const val TAG = "VerseDeckStore"
private const val DECK_MAGIC = 0x52484431 // "RHD1"

internal data class DeckPopResult(
    val entry: BibleVerseEntry,
    val shownCount: Int,
    val remainingInDeck: Int,
    val historyWasReset: Boolean,
    val matchedTailorLabel: String? = null
)

/**
 * Single-source-of-truth durable storage for:
 * 1. `shownVerseIds` (`rheme_shown_verse_ids.txt`) — every canonical verse ID ("book:chapter:verse")
 *    already displayed in either foreground crafting or background cycling.
 * 2. Shuffled unseen verse queue (`rheme_shuffle_deck.bin`) — a Fisher-Yates shuffled deck of all
 *    remaining unseen indices from the 31,102-verse Bible dataset plus the current pop cursor.
 *
 * All mutations write to a temporary sibling file and atomically replace the target file, and
 * callers must invoke methods while holding `ActiveWallpaperStore.STORE_LOCK`.
 */
internal class VerseDeckStore(private val storageDir: File) {

    private val shownFile = File(storageDir, "rheme_shown_verse_ids.txt")
    private val deckFile = File(storageDir, "rheme_shuffle_deck.bin")

    private data class PersistedDeck(
        val cursor: Int,
        val indices: IntArray
    )

    private data class ScoredDeckPosition(
        val deckPos: Int,
        val entry: BibleVerseEntry,
        val score: Int,
        val matchedLabel: String?
    )

    fun readShownVerseIds(): LinkedHashSet<String> {
        val result = LinkedHashSet<String>()
        if (!shownFile.exists()) return result
        runCatching {
            shownFile.bufferedReader(Charsets.UTF_8).useLines { lines ->
                lines.forEach { raw ->
                    val id = raw.trim()
                    if (id.isNotEmpty()) result.add(id)
                }
            }
        }.onFailure { err ->
            Log.e(TAG, "Failed reading shownVerseIds from ${shownFile.name}", err)
        }
        return result
    }

    fun getShownCount(): Int = readShownVerseIds().size

    fun addShownVerseIds(newIds: Collection<String>): Int {
        if (newIds.isEmpty()) return getShownCount()
        val existing = readShownVerseIds()
        var changed = false
        for (raw in newIds) {
            val id = raw.trim()
            if (id.isNotEmpty() && existing.add(id)) {
                changed = true
            }
        }
        if (changed) {
            writeShownVerseIdsAtomically(existing)
        }
        return existing.size
    }

    fun clearShownVerseIdsAndDeck() {
        writeShownVerseIdsAtomically(emptySet())
        runCatching { if (deckFile.exists()) deckFile.delete() }
    }

    /**
     * Pops the next guaranteed unseen verse from the persisted 31,102-verse shuffle-bag deck.
     */
    fun popNextUnseenVerse(
        catalog: FullBibleCatalog.LoadedCatalog,
        currentActiveVerseId: String?,
        extraExcludedIds: Set<String> = emptySet(),
        random: Random? = null
    ): DeckPopResult = popNextTailoredUnseenVerse(
        catalog = catalog,
        tailorProfile = TailorProfile(),
        currentActiveVerseId = currentActiveVerseId,
        extraExcludedIds = extraExcludedIds,
        random = random
    )

    /**
     * Pops the next guaranteed unseen verse from the persisted 31,102-verse shuffle-bag deck,
     * prioritizing verses that speak directly to the user's [tailorProfile] inputs when present.
     *
     * When [tailorProfile] has signals, scans up to [MAX_TAILOR_SCAN] unseen cards ahead of the
     * cursor in the Fisher-Yates shuffled deck, picks from the top-scoring Tailor-relevant unseen
     * verses, swaps the chosen card to the deck cursor, marks it in `shownVerseIds`, and persists
     * BOTH `shownVerseIds` and the updated deck atomically BEFORE returning.
     *
     * Only clears `shownVerseIds` and reshuffles the complete 31,102-verse Bible once EVERY single
     * verse in [catalog] has been displayed.
     */
    fun popNextTailoredUnseenVerse(
        catalog: FullBibleCatalog.LoadedCatalog,
        tailorProfile: TailorProfile,
        currentActiveVerseId: String?,
        extraExcludedIds: Set<String> = emptySet(),
        random: Random? = null
    ): DeckPopResult {
        val total = catalog.verses.size
        require(total >= FullBibleCatalog.EXPECTED_TOTAL_VERSES) {
            "Refusing to pop from incomplete Bible catalog (size=$total)"
        }

        val shown = readShownVerseIds()
        if (!currentActiveVerseId.isNullOrBlank()) {
            shown.add(currentActiveVerseId)
        }
        for (extra in extraExcludedIds) {
            if (extra.isNotBlank()) {
                shown.add(extra)
            }
        }

        val query = TailorContextMatcher.compileQuery(tailorProfile)
        val persisted = readDeckOrNull(total)
        var historyWasReset = false

        var activeDeck = persisted?.indices
        var cursor = persisted?.cursor ?: 0

        // Advance cursor past any already-shown cards at the front of the deck
        if (activeDeck != null) {
            cursor = advancePastShown(activeDeck, cursor, catalog, shown, currentActiveVerseId)
        }

        // If deck is missing or has no unseen cards left, rebuild from ALL remaining unseen verses
        if (activeDeck == null || cursor >= activeDeck.size) {
            val remainingDeck = FullBibleCatalog.buildShuffledUnseenDeck(
                catalog = catalog,
                shownVerseIds = shown,
                avoidFirstVerseId = currentActiveVerseId,
                random = random
            )
            if (remainingDeck.isNotEmpty()) {
                activeDeck = remainingDeck
                cursor = advancePastShown(activeDeck, 0, catalog, shown, currentActiveVerseId)
            } else {
                activeDeck = null
                cursor = 0
            }
        }

        // ONLY when every single verse in the entire 31,102-verse Bible has been shown:
        // clear shownVerseIds and reshuffle the complete Bible while avoiding back-to-back repeat.
        if (activeDeck == null || cursor >= activeDeck.size) {
            shown.clear()
            historyWasReset = true
            activeDeck = FullBibleCatalog.buildShuffledUnseenDeck(
                catalog = catalog,
                shownVerseIds = emptySet(),
                avoidFirstVerseId = currentActiveVerseId,
                random = random
            )
            cursor = advancePastShown(activeDeck, 0, catalog, shown, currentActiveVerseId)
        }

        val deck = checkNotNull(activeDeck) {
            "Failed to build shuffle deck from the 31,102-verse catalog"
        }

        val picked = selectFromDeckWithTailorPriority(
            deck = deck,
            cursor = cursor,
            catalog = catalog,
            shown = shown,
            currentActiveVerseId = currentActiveVerseId,
            query = query,
            random = random
        )

        // Swap the picked card into position `cursor` and advance cursor by 1 so the remaining
        // suffix [cursor+1 .. deck.lastIndex] stays a pristine Fisher-Yates shuffled unseen deck.
        if (picked.deckPos != cursor) {
            val tmp = deck[cursor]
            deck[cursor] = deck[picked.deckPos]
            deck[picked.deckPos] = tmp
        }
        val nextCursor = cursor + 1
        val verified = picked.entry

        check(verified.verseId != currentActiveVerseId) {
            "Invariant violation: popped verse ${verified.verseId} matches currentActiveVerseId"
        }
        check(verified.verseId !in shown) {
            "Invariant violation: popped verse ${verified.verseId} is already in shownVerseIds"
        }

        // Persist shownVerseIds and updated shuffle deck atomically BEFORE returning
        shown.add(verified.verseId)
        writeShownVerseIdsAtomically(shown)
        writeDeckAtomically(cursor = nextCursor, indices = deck)

        return DeckPopResult(
            entry = verified,
            shownCount = shown.size,
            remainingInDeck = (deck.size - nextCursor).coerceAtLeast(0),
            historyWasReset = historyWasReset,
            matchedTailorLabel = picked.matchedLabel
        )
    }

    /**
     * Non-destructively peeks up to [count] upcoming unseen verse references from the shuffle deck
     * (prioritizing verses matched to [tailorProfile] when user Tailor inputs exist) to guide AI
     * crafting and retries toward fresh, personally relevant scriptures across all 66 books.
     */
    fun peekUpcomingUnseenReferences(
        catalog: FullBibleCatalog.LoadedCatalog,
        count: Int = 8,
        tailorProfile: TailorProfile = TailorProfile(),
        random: Random? = null
    ): List<String> {
        val total = catalog.verses.size
        val shown = readShownVerseIds()
        var persisted = readDeckOrNull(total)
        if (persisted == null || persisted.cursor >= persisted.indices.size) {
            val freshDeck = FullBibleCatalog.buildShuffledUnseenDeck(
                catalog = catalog,
                shownVerseIds = shown,
                random = random
            )
            if (freshDeck.isEmpty()) return emptyList()
            writeDeckAtomically(cursor = 0, indices = freshDeck)
            persisted = PersistedDeck(cursor = 0, indices = freshDeck)
        }

        val query = TailorContextMatcher.compileQuery(tailorProfile)
        if (query.isEmpty) {
            val results = ArrayList<String>(count)
            var scan = persisted.cursor
            while (scan < persisted.indices.size && results.size < count) {
                val entry = catalog.verses.getOrNull(persisted.indices[scan++]) ?: continue
                if (entry.verseId !in shown) {
                    results.add(entry.reference)
                }
            }
            return results
        }

        // Scan up to MAX_TAILOR_SCAN unseen cards in the shuffled deck and return the top-scoring
        // Tailor-relevant unseen references across the full 66-book Bible.
        val topMatches = ArrayList<ScoredDeckPosition>(count + 1)
        var scan = persisted.cursor
        var unseenChecked = 0
        while (scan < persisted.indices.size && unseenChecked < MAX_TAILOR_SCAN) {
            val pos = scan++
            val entry = catalog.verses.getOrNull(persisted.indices[pos]) ?: continue
            if (entry.verseId in shown) continue
            unseenChecked++
            val scored = TailorContextMatcher.scoreVerse(entry, query)
            if (scored.score > 0) {
                insertIntoTopK(
                    list = topMatches,
                    candidate = ScoredDeckPosition(pos, entry, scored.score, scored.matchedLabel),
                    maxK = count
                )
            }
        }

        if (topMatches.size >= count) {
            return topMatches.map { it.entry.reference }
        }

        val refs = LinkedHashSet<String>(count)
        topMatches.forEach { refs.add(it.entry.reference) }
        scan = persisted.cursor
        while (scan < persisted.indices.size && refs.size < count) {
            val entry = catalog.verses.getOrNull(persisted.indices[scan++]) ?: continue
            if (entry.verseId !in shown) {
                refs.add(entry.reference)
            }
        }
        return refs.toList()
    }

    private fun advancePastShown(
        deck: IntArray,
        startCursor: Int,
        catalog: FullBibleCatalog.LoadedCatalog,
        shown: Set<String>,
        currentActiveVerseId: String?
    ): Int {
        var c = startCursor
        while (c < deck.size) {
            val candidate = catalog.verses.getOrNull(deck[c])
            if (candidate != null && candidate.verseId != currentActiveVerseId && candidate.verseId !in shown) {
                return c
            }
            c++
        }
        return c
    }

    private fun selectFromDeckWithTailorPriority(
        deck: IntArray,
        cursor: Int,
        catalog: FullBibleCatalog.LoadedCatalog,
        shown: Set<String>,
        currentActiveVerseId: String?,
        query: CompiledTailorQuery,
        random: Random?
    ): ScoredDeckPosition {
        val frontEntry = checkNotNull(catalog.verses.getOrNull(deck[cursor])) {
            "Deck cursor $cursor out of catalog range"
        }
        if (query.isEmpty) {
            return ScoredDeckPosition(cursor, frontEntry, 0, null)
        }

        val topPool = ArrayList<ScoredDeckPosition>(TOP_TAILOR_POOL_SIZE + 1)
        var scan = cursor
        var unseenChecked = 0
        while (scan < deck.size && unseenChecked < MAX_TAILOR_SCAN) {
            val pos = scan++
            val candidate = catalog.verses.getOrNull(deck[pos]) ?: continue
            if (candidate.verseId == currentActiveVerseId || candidate.verseId in shown) continue
            unseenChecked++
            val scored = TailorContextMatcher.scoreVerse(candidate, query)
            if (scored.score > 0) {
                insertIntoTopK(
                    list = topPool,
                    candidate = ScoredDeckPosition(pos, candidate, scored.score, scored.matchedLabel),
                    maxK = TOP_TAILOR_POOL_SIZE
                )
            }
        }

        if (topPool.isEmpty()) {
            return ScoredDeckPosition(cursor, frontEntry, 0, null)
        }

        // Keep only candidates close to the best relevance tier so weak single-word hits never
        // displace strong multi-facet matches, while still preserving natural freshness across cycles.
        val bestScore = topPool.first().score
        val threshold = (bestScore * 75) / 100
        val elite = topPool.filter { it.score >= threshold }
        val rng = random ?: Random.Default
        return elite[rng.nextInt(elite.size)]
    }

    private fun insertIntoTopK(
        list: ArrayList<ScoredDeckPosition>,
        candidate: ScoredDeckPosition,
        maxK: Int
    ) {
        if (list.size == maxK && candidate.score <= list.last().score) return
        var insertAt = list.size
        for (i in list.indices) {
            if (candidate.score > list[i].score) {
                insertAt = i
                break
            }
        }
        list.add(insertAt, candidate)
        if (list.size > maxK) {
            list.removeAt(list.lastIndex)
        }
    }

    companion object {
        private const val MAX_TAILOR_SCAN = 2_500
        private const val TOP_TAILOR_POOL_SIZE = 6
    }

    private fun readDeckOrNull(totalVerses: Int): PersistedDeck? {
        if (!deckFile.exists()) return null
        return runCatching {
            DataInputStream(BufferedInputStream(FileInputStream(deckFile), 16 * 1024)).use { dis ->
                val magic = dis.readInt()
                if (magic != DECK_MAGIC) return null
                val cursor = dis.readInt()
                val length = dis.readInt()
                if (length <= 0 || length > totalVerses || cursor < 0 || cursor > length) {
                    return null
                }
                val indices = IntArray(length)
                for (i in 0 until length) {
                    val idx = dis.readUnsignedShort()
                    if (idx >= totalVerses) return null
                    indices[i] = idx
                }
                PersistedDeck(cursor = cursor, indices = indices)
            }
        }.onFailure { err ->
            Log.w(TAG, "Persisted shuffle deck unreadable; will rebuild from shownVerseIds", err)
        }.getOrNull()
    }

    private fun writeDeckAtomically(cursor: Int, indices: IntArray) {
        if (!storageDir.exists()) storageDir.mkdirs()
        val tmp = File(storageDir, "${deckFile.name}.tmp")
        DataOutputStream(BufferedOutputStream(FileOutputStream(tmp), 16 * 1024)).use { dos ->
            dos.writeInt(DECK_MAGIC)
            dos.writeInt(cursor)
            dos.writeInt(indices.size)
            for (idx in indices) {
                dos.writeShort(idx)
            }
            dos.flush()
        }
        replaceAtomically(tmp, deckFile)
    }

    private fun writeShownVerseIdsAtomically(ids: Set<String>) {
        if (!storageDir.exists()) storageDir.mkdirs()
        val tmp = File(storageDir, "${shownFile.name}.tmp")
        BufferedWriter(OutputStreamWriter(FileOutputStream(tmp), Charsets.UTF_8), 16 * 1024).use { writer ->
            for (id in ids) {
                writer.write(id)
                writer.newLine()
            }
            writer.flush()
        }
        replaceAtomically(tmp, shownFile)
    }

    private fun replaceAtomically(tmp: File, target: File) {
        if (tmp.renameTo(target)) return
        // Fallback if target exists on filesystems requiring explicit delete before rename
        if (target.exists()) target.delete()
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
    }
}
