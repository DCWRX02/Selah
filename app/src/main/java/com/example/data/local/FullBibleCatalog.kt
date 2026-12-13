package com.example.data.local

import android.content.Context
import android.util.Log
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.BitSet
import java.util.Locale
import java.util.zip.GZIPInputStream
import kotlin.random.Random

private const val TAG = "FullBibleCatalog"

data class BibleVerseEntry(
    val index: Int,
    val verseId: String,
    val bookNumber: Int,
    val bookName: String,
    val chapter: Int,
    val verse: Int,
    val reference: String,
    val text: String
)

data class VerseSelectionResult(
    val entry: BibleVerseEntry,
    val historyWasReset: Boolean,
    val totalDatasetSize: Int
)

/**
 * Provides O(1)-indexed access to the complete 66-book public-domain King James Version (KJV)
 * Bible dataset (31,102 verses, Genesis 1:1 through Revelation 22:21) bundled in
 * `assets/bible_kjv.tsv.gz`.
 *
 * Guarantees strict non-repeating random selection across all 31,102 verses until every single
 * verse has been displayed.
 */
object FullBibleCatalog {

    private const val ASSET_PATH = "bible_kjv.tsv.gz"
    const val EXPECTED_TOTAL_VERSES = 31_102

    val CANONICAL_BOOKS: List<String> = listOf(
        "Genesis", "Exodus", "Leviticus", "Numbers", "Deuteronomy",
        "Joshua", "Judges", "Ruth", "1 Samuel", "2 Samuel",
        "1 Kings", "2 Kings", "1 Chronicles", "2 Chronicles", "Ezra",
        "Nehemiah", "Esther", "Job", "Psalm", "Proverbs",
        "Ecclesiastes", "Song of Solomon", "Isaiah", "Jeremiah", "Lamentations",
        "Ezekiel", "Daniel", "Hosea", "Joel", "Amos",
        "Obadiah", "Jonah", "Micah", "Nahum", "Habakkuk",
        "Zephaniah", "Haggai", "Zechariah", "Malachi",
        "Matthew", "Mark", "Luke", "John", "Acts",
        "Romans", "1 Corinthians", "2 Corinthians", "Galatians", "Ephesians",
        "Philippians", "Colossians", "1 Thessalonians", "2 Thessalonians", "1 Timothy",
        "2 Timothy", "Titus", "Philemon", "Hebrews", "James",
        "1 Peter", "2 Peter", "1 John", "2 John", "3 John",
        "Jude", "Revelation"
    )

    private val BOOK_ALIASES: Map<String, Int> = buildMap {
        CANONICAL_BOOKS.forEachIndexed { idx, name ->
            val bookNum = idx + 1
            put(normalizeBookKey(name), bookNum)
        }
        // Standard variants & abbreviations across Bible translations and AI citations
        val extra = mapOf(
            "gen" to 1, "ge" to 1, "gn" to 1,
            "exod" to 2, "exo" to 2, "ex" to 2,
            "lev" to 3, "lv" to 3,
            "num" to 4, "nm" to 4, "nu" to 4,
            "deut" to 5, "dt" to 5, "deu" to 5,
            "josh" to 6, "jos" to 6,
            "judg" to 7, "jdg" to 7, "jg" to 7,
            "ru" to 8, "rth" to 8,
            "1sam" to 9, "1sa" to 9, "isamuel" to 9, "isam" to 9, "firstsamuel" to 9,
            "2sam" to 10, "2sa" to 10, "iisamuel" to 10, "iisam" to 10, "secondsamuel" to 10,
            "1kgs" to 11, "1ki" to 11, "1king" to 11, "ikings" to 11, "firstkings" to 11,
            "2kgs" to 12, "2ki" to 12, "2king" to 12, "iikings" to 12, "secondkings" to 12,
            "1chr" to 13, "1ch" to 13, "1chron" to 13, "ichronicles" to 13,
            "2chr" to 14, "2ch" to 14, "2chron" to 14, "iichronicles" to 14,
            "ezr" to 15,
            "neh" to 16, "ne" to 16,
            "est" to 17, "esth" to 17,
            "jb" to 18,
            "psalms" to 19, "psa" to 19, "ps" to 19, "psalm" to 19,
            "prov" to 20, "pro" to 20, "pr" to 20, "prv" to 20,
            "eccl" to 21, "ecc" to 21, "eccles" to 21, "qoh" to 21,
            "songofsongs" to 22, "song" to 22, "sos" to 22, "ss" to 22, "cant" to 22, "canticles" to 22,
            "isa" to 23, "is" to 23,
            "jer" to 24, "je" to 24,
            "lam" to 25, "la" to 25,
            "ezek" to 26, "eze" to 26, "ezk" to 26,
            "dan" to 27, "da" to 27, "dn" to 27,
            "hos" to 28, "ho" to 28,
            "jl" to 29, "joe" to 29,
            "am" to 30, "amo" to 30,
            "obad" to 31, "ob" to 31, "oba" to 31,
            "jon" to 32, "jnh" to 32,
            "mic" to 33, "mi" to 33,
            "nah" to 34, "na" to 34,
            "hab" to 35,
            "zeph" to 36, "zep" to 36,
            "hag" to 37, "hg" to 37,
            "zech" to 38, "zec" to 38,
            "mal" to 39, "ml" to 39,
            "matt" to 40, "mat" to 40, "mt" to 40,
            "mk" to 41, "mrk" to 41, "mar" to 41,
            "lk" to 42, "luk" to 42, "lu" to 42,
            "jn" to 43, "jhn" to 43, "joh" to 43,
            "act" to 44, "ac" to 44,
            "rom" to 45, "ro" to 45, "rm" to 45,
            "1cor" to 46, "1co" to 46, "icorinthians" to 46, "icor" to 46,
            "2cor" to 47, "2co" to 47, "iicorinthians" to 47, "iicor" to 47,
            "gal" to 48, "ga" to 48,
            "eph" to 49, "ep" to 49,
            "phil" to 50, "php" to 50, "pp" to 50,
            "col" to 51,
            "1thess" to 52, "1thes" to 52, "1th" to 52, "ithessalonians" to 52,
            "2thess" to 53, "2thes" to 53, "2th" to 53, "iithessalonians" to 53,
            "1tim" to 54, "1ti" to 54, "itimothy" to 54,
            "2tim" to 55, "2ti" to 55, "iitimothy" to 55,
            "tit" to 56, "ti" to 56,
            "phlm" to 57, "phm" to 57, "philem" to 57,
            "heb" to 58,
            "jas" to 59, "jam" to 59, "jm" to 59,
            "1pet" to 60, "1pe" to 60, "1pt" to 60, "ipeter" to 60,
            "2pet" to 61, "2pe" to 61, "2pt" to 61, "iipeter" to 61,
            "1jn" to 62, "1jo" to 62, "1joh" to 62, "ijohn" to 62,
            "2jn" to 63, "2jo" to 63, "2joh" to 63, "iijohn" to 63,
            "3jn" to 64, "3jo" to 64, "3joh" to 64, "iiijohn" to 64,
            "jud" to 65, "jde" to 65,
            "rev" to 66, "revelations" to 66, "re" to 66, "rv" to 66
        )
        putAll(extra)
    }

    private val REFERENCE_REGEX = Regex(
        """^\s*([1-3]?\s*[A-Za-z][A-Za-z\s.]*?)\s+(\d+)\s*:\s*(\d+)(?:\s*[-–—]\s*(\d+))?"""
    )

    internal data class LoadedCatalog(
        val verses: List<BibleVerseEntry>,
        val indexByVerseId: HashMap<String, Int>
    )

    @Volatile
    private var cachedCatalog: LoadedCatalog? = null

    private fun loadCatalog(context: Context): LoadedCatalog {
        cachedCatalog?.let { return it }
        synchronized(this) {
            cachedCatalog?.let { return it }
            val loaded = readAssetCatalog(context.applicationContext)
            cachedCatalog = loaded
            return loaded
        }
    }

    private fun readAssetCatalog(appContext: Context): LoadedCatalog {
        val loaded = try {
            appContext.assets.open(ASSET_PATH).use { raw ->
                loadCatalogFromGzipStream(raw)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to load full Bible dataset from $ASSET_PATH", e)
            null
        }

        if (loaded != null && loaded.verses.isNotEmpty()) {
            return loaded
        }

        val fallback = BibleVerseEntry(
            index = 0,
            verseId = "1:1:1",
            bookNumber = 1,
            bookName = "Genesis",
            chapter = 1,
            verse = 1,
            reference = "Genesis 1:1",
            text = "In the beginning God created the heaven and the earth."
        )
        return LoadedCatalog(
            verses = listOf(fallback),
            indexByVerseId = hashMapOf(fallback.verseId to 0)
        )
    }

    internal fun loadCatalogFromGzipStream(raw: java.io.InputStream): LoadedCatalog {
        val list = ArrayList<BibleVerseEntry>(EXPECTED_TOTAL_VERSES)
        val idIndex = HashMap<String, Int>(EXPECTED_TOTAL_VERSES * 4 / 3 + 16)
        GZIPInputStream(raw).use { gzip ->
            BufferedReader(InputStreamReader(gzip, Charsets.UTF_8), 32 * 1024).use { reader ->
                var line = reader.readLine()
                while (line != null) {
                    val tab1 = line.indexOf('\t')
                    if (tab1 > 0) {
                        val tab2 = line.indexOf('\t', tab1 + 1)
                        val tab3 = if (tab2 > 0) line.indexOf('\t', tab2 + 1) else -1
                        if (tab2 > 0 && tab3 > 0) {
                            val bookNum = line.substring(0, tab1).toIntOrNull()
                            val chapter = line.substring(tab1 + 1, tab2).toIntOrNull()
                            val verse = line.substring(tab2 + 1, tab3).toIntOrNull()
                            val text = line.substring(tab3 + 1).trim()
                            if (bookNum != null && bookNum in 1..66 &&
                                chapter != null && verse != null && text.isNotEmpty()
                            ) {
                                val bookName = CANONICAL_BOOKS[bookNum - 1]
                                val verseId = "$bookNum:$chapter:$verse"
                                val idx = list.size
                                list.add(
                                    BibleVerseEntry(
                                        index = idx,
                                        verseId = verseId,
                                        bookNumber = bookNum,
                                        bookName = bookName,
                                        chapter = chapter,
                                        verse = verse,
                                        reference = "$bookName $chapter:$verse",
                                        text = text
                                    )
                                )
                                idIndex[verseId] = idx
                            }
                        }
                    }
                    line = reader.readLine()
                }
            }
        }
        return LoadedCatalog(verses = list, indexByVerseId = idIndex)
    }

    internal fun setCatalogForTesting(raw: java.io.InputStream) {
        cachedCatalog = loadCatalogFromGzipStream(raw)
    }

    internal fun selectNextUnseenFromLoaded(
        shownBitSet: BitSet,
        currentVerseId: String? = null,
        random: Random = Random.Default
    ): VerseSelectionResult {
        val catalog = checkNotNull(cachedCatalog) { "Catalog not initialized" }
        val verses = catalog.verses
        val total = verses.size
        val currentIdx = currentVerseId?.let { catalog.indexByVerseId[it] } ?: -1

        val unseenCount = countUnseen(total, shownBitSet)
        if (unseenCount > 0) {
            val pickRank = random.nextInt(unseenCount)
            val chosenIdx = findNthUnseenIndex(total, shownBitSet, pickRank)
            return VerseSelectionResult(
                entry = verses[chosenIdx],
                historyWasReset = false,
                totalDatasetSize = total
            )
        }

        val candidateIdx = if (total > 1 && currentIdx in 0 until total) {
            var pick = random.nextInt(total - 1)
            if (pick >= currentIdx) pick += 1
            pick
        } else {
            random.nextInt(total)
        }
        return VerseSelectionResult(
            entry = verses[candidateIdx],
            historyWasReset = true,
            totalDatasetSize = total
        )
    }

    fun getTotalVerseCount(context: Context): Int = loadCatalog(context).verses.size

    fun getIndexByVerseId(context: Context, verseId: String): Int? =
        loadCatalog(context).indexByVerseId[verseId]

    fun getVerseByIndex(context: Context, index: Int): BibleVerseEntry? =
        loadCatalog(context).verses.getOrNull(index)

    /**
     * Parses any human-readable Bible reference (single verse like "Psalm 46:10" or range like
     * "Proverbs 3:5-6" or "1 Cor 13:4-7") into canonical verse IDs ("bookNum:chapter:verse").
     */
    fun parseReferenceToVerseIds(reference: String): Set<String> {
        val trimmed = reference.trim()
        if (trimmed.isEmpty()) return emptySet()

        // Already in canonical "book:chapter:verse" format
        val canonicalParts = trimmed.split(':')
        if (canonicalParts.size == 3) {
            val b = canonicalParts[0].toIntOrNull()
            val c = canonicalParts[1].toIntOrNull()
            val v = canonicalParts[2].toIntOrNull()
            if (b != null && b in 1..66 && c != null && c > 0 && v != null && v > 0) {
                return setOf("$b:$c:$v")
            }
        }

        val match = REFERENCE_REGEX.find(trimmed) ?: return emptySet()
        val rawBook = match.groupValues[1]
        val chapter = match.groupValues[2].toIntOrNull() ?: return emptySet()
        val startVerse = match.groupValues[3].toIntOrNull() ?: return emptySet()
        val endVerseRaw = match.groupValues[4].toIntOrNull()
        val endVerse = if (endVerseRaw != null && endVerseRaw >= startVerse) {
            minOf(endVerseRaw, startVerse + 25)
        } else {
            startVerse
        }

        val bookNum = BOOK_ALIASES[normalizeBookKey(rawBook)] ?: return emptySet()
        return buildSet(endVerse - startVerse + 1) {
            for (v in startVerse..endVerse) {
                add("$bookNum:$chapter:$v")
            }
        }
    }

    /**
     * Resolves a Bible reference (single verse or range) to all matching 0-based indices
     * in the full 31,102-verse dataset.
     */
    fun resolveReferenceToIndices(context: Context, reference: String): List<Int> {
        val catalog = loadCatalog(context)
        val ids = parseReferenceToVerseIds(reference)
        if (ids.isEmpty()) return emptyList()
        return ids.mapNotNull { catalog.indexByVerseId[it] }
    }

    /**
     * Parses a legacy combination key (e.g. "psalm_46_10__golden_valley__..." or
     * "proverbs_3_5_6__...") back into matching 0-based indices in the 31,102-verse dataset
     * so verses shown prior to this update are immediately excluded on the very next background cycle.
     */
    fun resolveCombinationKeyToIndices(context: Context, combinationKey: String): List<Int> {
        val rawRefPart = combinationKey.substringBefore("__").trim()
        if (rawRefPart.isEmpty()) return emptyList()
        val tokens = rawRefPart.split('_').filter { it.isNotEmpty() }
        if (tokens.size < 3) return emptyList()

        // Try trailing (chapter, startVerse, endVerse) then (chapter, verse)
        val last = tokens.last().toIntOrNull() ?: return emptyList()
        val secondLast = tokens[tokens.size - 2].toIntOrNull() ?: return emptyList()
        val thirdLast = if (tokens.size >= 4) tokens[tokens.size - 3].toIntOrNull() else null

        val reconstructed = if (thirdLast != null && tokens.size >= 4 && last >= secondLast) {
            val bookPart = tokens.subList(0, tokens.size - 3).joinToString(" ")
            "$bookPart $thirdLast:$secondLast-$last"
        } else {
            val bookPart = tokens.subList(0, tokens.size - 2).joinToString(" ")
            "$bookPart $secondLast:$last"
        }
        return resolveReferenceToIndices(context, reconstructed)
    }

    /**
     * Strictly selects a random verse from ALL verses in the 66-book Bible dataset that are NOT
     * marked in [shownBitSet]. Only resets and clears history once EVERY SINGLE verse in the
     * entire dataset (~31,102 verses) has been shown.
     */
    fun selectNextUnseenVerse(
        context: Context,
        shownBitSet: BitSet,
        currentVerseId: String? = null,
        random: Random = Random.Default
    ): VerseSelectionResult {
        val catalog = loadCatalog(context)
        val verses = catalog.verses
        val total = verses.size
        val currentIdx = currentVerseId?.let { catalog.indexByVerseId[it] } ?: -1

        val unseenCount = countUnseen(total, shownBitSet)
        if (unseenCount > 0) {
            val pickRank = random.nextInt(unseenCount)
            val chosenIdx = findNthUnseenIndex(total, shownBitSet, pickRank)
            return VerseSelectionResult(
                entry = verses[chosenIdx],
                historyWasReset = false,
                totalDatasetSize = total
            )
        }

        // Every single verse across all 66 books has been displayed -> reset cycle history
        // while still guaranteeing the immediately next verse differs from the current verse.
        val candidateIdx = if (total > 1 && currentIdx in 0 until total) {
            var pick = random.nextInt(total - 1)
            if (pick >= currentIdx) pick += 1
            pick
        } else {
            random.nextInt(total)
        }
        return VerseSelectionResult(
            entry = verses[candidateIdx],
            historyWasReset = true,
            totalDatasetSize = total
        )
    }

    /**
     * Samples [count] distinct unseen verse references spread uniformly across the entire
     * 66-book Bible dataset (used to steer AI crafting away from repeated verses).
     */
    fun sampleUnseenReferences(
        context: Context,
        shownBitSet: BitSet,
        count: Int = 8,
        random: Random = Random.Default
    ): List<String> {
        val catalog = loadCatalog(context)
        val total = catalog.verses.size
        val unseenCount = countUnseen(total, shownBitSet)
        if (unseenCount <= 0) return emptyList()

        val target = minOf(count, unseenCount)
        val chosenRanks = LinkedHashSet<Int>(target * 2)
        while (chosenRanks.size < target) {
            chosenRanks.add(random.nextInt(unseenCount))
        }
        return chosenRanks.map { rank ->
            val idx = findNthUnseenIndex(total, shownBitSet, rank)
            catalog.verses[idx].reference
        }
    }

    /**
     * Generates a brief, thoughtful reflection caption matched to the scripture's biblical division.
     */
    fun buildReflectionNote(entry: BibleVerseEntry): String {
        return when (entry.bookNumber) {
            in 1..5 -> "From ${entry.bookName} — pause to reflect on God's enduring covenant and foundation."
            in 6..17 -> "From ${entry.bookName} — remember God's faithfulness unfolding across every generation."
            18 -> "From Job — hold steady in trust even when answers unfold slowly."
            19 -> "From the Psalms — let this prayerful line quiet your thoughts today."
            20 -> "From Proverbs — carry this piece of practical wisdom into your choices today."
            21, 22 -> "From ${entry.bookName} — savor beauty, reverence, and meaning in the present moment."
            in 23..39 -> "From the prophet ${entry.bookName} — lift your eyes toward God's steady promise and renewal."
            in 40..43 -> "From the Gospel of ${entry.bookName} — walk today in the grace and presence of Christ."
            44 -> "From Acts — step forward with courage and Spirit-led purpose."
            in 45..57 -> "From ${entry.bookName} — let grace, peace, and steadfast love shape today's moments."
            in 58..65 -> "From ${entry.bookName} — remain anchored in living faith and gentle perseverance."
            66 -> "From Revelation — rest in the eternal hope that light overcomes the darkness."
            else -> "Pause and reflect on this passage from ${entry.bookName}."
        }
    }

    private fun countUnseen(total: Int, shownBitSet: BitSet): Int {
        var shownInRange = 0
        var bit = shownBitSet.nextSetBit(0)
        while (bit in 0 until total) {
            shownInRange++
            bit = shownBitSet.nextSetBit(bit + 1)
        }
        return (total - shownInRange).coerceAtLeast(0)
    }

    private fun findNthUnseenIndex(total: Int, shownBitSet: BitSet, targetRank: Int): Int {
        var seenUnseen = 0
        var idx = shownBitSet.nextClearBit(0)
        while (idx < total) {
            if (seenUnseen == targetRank) return idx
            seenUnseen++
            idx = shownBitSet.nextClearBit(idx + 1)
        }
        return 0
    }

    private fun normalizeBookKey(raw: String): String {
        return raw.lowercase(Locale.US)
            .replace(Regex("[^a-z0-9]"), "")
    }
}
