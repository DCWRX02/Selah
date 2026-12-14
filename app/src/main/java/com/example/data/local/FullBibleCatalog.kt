package com.example.data.local

import android.content.Context
import android.util.Log
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import java.security.SecureRandom
import java.util.Locale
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

/**
 * Provides O(1)-indexed access to the complete 66-book public-domain King James Version (KJV)
 * Bible dataset (31,102 verses, Genesis 1:1 through Revelation 22:21) bundled as plain UTF-8 TSV
 * in `assets/bible_kjv.tsv` (stored uncompressed in assets/ so Android Gradle Plugin never strips
 * extensions, while APK/AAB ZIP packaging automatically compresses it).
 *
 * Strictly forbids any index-0 / Genesis 1:1 fallback: if the complete dataset cannot be loaded,
 * callers receive `null` and abort without overwriting active wallpaper state or verse history.
 */
object FullBibleCatalog {

    private const val ASSET_PATH = "bible_kjv.tsv"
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

    /**
     * Loads and validates the complete 66-book Bible dataset (all 31,102 verses).
     * Returns `null` if the asset cannot be opened or is incomplete—NEVER falls back to
     * Genesis 1:1 / index 0 and NEVER caches an incomplete dataset.
     */
    internal fun loadCatalogOrNull(context: Context): LoadedCatalog? {
        cachedCatalog?.let { return it }
        synchronized(this) {
            cachedCatalog?.let { return it }
            val loaded = try {
                context.applicationContext.assets.open(ASSET_PATH).use { raw ->
                    loadCatalogFromTsvStream(raw)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to load complete Bible dataset from assets/$ASSET_PATH", e)
                null
            }
            if (loaded != null && loaded.verses.size >= EXPECTED_TOTAL_VERSES) {
                cachedCatalog = loaded
                return loaded
            }
            Log.e(
                TAG,
                "Bible dataset incomplete (got ${loaded?.verses?.size ?: 0}, expected $EXPECTED_TOTAL_VERSES); refusing fallback."
            )
            return null
        }
    }

    internal fun loadCatalogFromTsvStream(raw: InputStream): LoadedCatalog {
        val list = ArrayList<BibleVerseEntry>(EXPECTED_TOTAL_VERSES)
        val idIndex = HashMap<String, Int>(EXPECTED_TOTAL_VERSES * 4 / 3 + 16)
        BufferedReader(InputStreamReader(raw, Charsets.UTF_8), 32 * 1024).use { reader ->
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
        return LoadedCatalog(verses = list, indexByVerseId = idIndex)
    }

    internal fun setCatalogForTesting(raw: InputStream) {
        val loaded = loadCatalogFromTsvStream(raw)
        require(loaded.verses.size >= EXPECTED_TOTAL_VERSES) {
            "Test Bible dataset incomplete: ${loaded.verses.size}"
        }
        cachedCatalog = loaded
    }

    internal fun clearCatalogCacheForTesting() {
        cachedCatalog = null
    }

    fun getTotalVerseCount(context: Context): Int =
        loadCatalogOrNull(context)?.verses?.size ?: EXPECTED_TOTAL_VERSES

    fun getVerseByIndex(context: Context, index: Int): BibleVerseEntry? =
        loadCatalogOrNull(context)?.verses?.getOrNull(index)

    fun getVerseById(context: Context, verseId: String): BibleVerseEntry? {
        val catalog = loadCatalogOrNull(context) ?: return null
        val idx = catalog.indexByVerseId[verseId] ?: return null
        return catalog.verses.getOrNull(idx)
    }

    /**
     * Parses any human-readable Bible reference (single verse like "Psalm 46:10" or range like
     * "Proverbs 3:5-6" or "1 Cor 13:4-7") into canonical verse IDs ("bookNum:chapter:verse").
     */
    fun parseReferenceToVerseIds(reference: String): Set<String> {
        val trimmed = reference.trim()
        if (trimmed.isEmpty()) return emptySet()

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
     * Resolves a human-readable Bible reference to canonical verse IDs confirmed present in the
     * full 31,102-verse catalog.
     */
    fun resolveReferenceToCanonicalIds(context: Context, reference: String): Set<String> {
        val catalog = loadCatalogOrNull(context)
        val parsed = parseReferenceToVerseIds(reference)
        if (parsed.isEmpty()) return emptySet()
        if (catalog == null) return parsed
        return parsed.filterTo(LinkedHashSet(parsed.size)) { it in catalog.indexByVerseId }
    }

    /**
     * Parses a legacy combination key (e.g. "psalm_46_10__golden_valley__..." or
     * "proverbs_3_5_6__...") back into canonical verse IDs so prior-day verses are excluded.
     */
    fun resolveCombinationKeyToCanonicalIds(context: Context, combinationKey: String): Set<String> {
        val rawRefPart = combinationKey.substringBefore("__").trim()
        if (rawRefPart.isEmpty()) return emptySet()
        val tokens = rawRefPart.split('_').filter { it.isNotEmpty() }
        if (tokens.size < 3) return emptySet()

        val last = tokens.last().toIntOrNull() ?: return emptySet()
        val secondLast = tokens[tokens.size - 2].toIntOrNull() ?: return emptySet()
        val thirdLast = if (tokens.size >= 4) tokens[tokens.size - 3].toIntOrNull() else null

        val reconstructed = if (thirdLast != null && tokens.size >= 4 && last >= secondLast) {
            val bookPart = tokens.subList(0, tokens.size - 3).joinToString(" ")
            "$bookPart $thirdLast:$secondLast-$last"
        } else {
            val bookPart = tokens.subList(0, tokens.size - 2).joinToString(" ")
            "$bookPart $secondLast:$last"
        }
        return resolveReferenceToCanonicalIds(context, reconstructed)
    }

    /**
     * Builds a Fisher-Yates shuffled deck of ALL remaining unseen verse indices in the 31,102-verse
     * catalog (excluding every verse ID present in [shownVerseIds]).
     *
     * If [avoidFirstVerseId] is provided and happens to land at deck position 0 (for example,
     * immediately after a full 31,102-verse deck exhaustion reshuffle), swaps position 0 with a
     * random later card so back-to-back repeats are impossible even across a full-Bible reset.
     */
    internal fun buildShuffledUnseenDeck(
        catalog: LoadedCatalog,
        shownVerseIds: Set<String>,
        avoidFirstVerseId: String? = null,
        random: Random? = null
    ): IntArray {
        val verses = catalog.verses
        val remaining = IntArray(verses.size)
        var count = 0
        for (i in verses.indices) {
            if (verses[i].verseId !in shownVerseIds) {
                remaining[count++] = i
            }
        }
        val deck = if (count == remaining.size) remaining else remaining.copyOf(count)
        if (deck.size <= 1) return deck

        if (random != null) {
            for (i in deck.lastIndex downTo 1) {
                val j = random.nextInt(i + 1)
                val tmp = deck[i]
                deck[i] = deck[j]
                deck[j] = tmp
            }
            if (!avoidFirstVerseId.isNullOrBlank() && verses[deck[0]].verseId == avoidFirstVerseId) {
                val swapIdx = 1 + random.nextInt(deck.size - 1)
                val tmp = deck[0]
                deck[0] = deck[swapIdx]
                deck[swapIdx] = tmp
            }
        } else {
            val secure = SecureRandom()
            for (i in deck.lastIndex downTo 1) {
                val j = secure.nextInt(i + 1)
                val tmp = deck[i]
                deck[i] = deck[j]
                deck[j] = tmp
            }
            if (!avoidFirstVerseId.isNullOrBlank() && verses[deck[0]].verseId == avoidFirstVerseId) {
                val swapIdx = 1 + secure.nextInt(deck.size - 1)
                val tmp = deck[0]
                deck[0] = deck[swapIdx]
                deck[swapIdx] = tmp
            }
        }
        return deck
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

    private fun normalizeBookKey(raw: String): String {
        return raw.lowercase(Locale.US)
            .replace(Regex("[^a-z0-9]"), "")
    }
}
