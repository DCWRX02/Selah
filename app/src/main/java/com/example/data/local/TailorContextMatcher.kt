package com.example.data.local

import java.util.Locale

/**
 * Complete snapshot of the user's Tailor personalization inputs (feelings, challenges, plans,
 * interests, recent interactions, optional calendar signals, and preferred translation) used to
 * prioritize relevant scriptures in both AI crafting and offline/background shuffle-bag selection.
 */
data class TailorProfile(
    val feelings: List<String> = emptyList(),
    val challenges: String = "",
    val plans: String = "",
    val interests: List<String> = emptyList(),
    val recentInteractions: String = "",
    val calendarSignals: List<String> = emptyList(),
    val translation: String = "NIV",
    val calendarContextEnabled: Boolean = false
) {
    fun hasSignals(): Boolean =
        feelings.any { it.isNotBlank() } ||
            challenges.isNotBlank() ||
            plans.isNotBlank() ||
            interests.any { it.isNotBlank() } ||
            recentInteractions.isNotBlank() ||
            calendarSignals.any { it.isNotBlank() }
}

internal data class WeightedTerm(
    val token: String,
    val weight: Int,
    val sourceLabel: String
)

internal data class CompiledTailorQuery(
    val terms: List<WeightedTerm>,
    val preferredBooks: Set<Int>,
    val primaryLabels: List<String>
) {
    val isEmpty: Boolean get() = terms.isEmpty()
}

internal data class TailorScoreResult(
    val score: Int,
    val matchedLabel: String?
)

/**
 * Fast, deterministic semantic context matcher that connects a user's Tailor inputs (feelings,
 * written challenges, plans, interests, recent interactions, and calendar titles) to relevant
 * scriptures across all 66 books of the Bible (31,102 verses).
 *
 * Used to:
 * 1. Prioritize situation-matched unseen verses during offline or instant screen-unlock cycles.
 * 2. Supply Tailor-relevant unseen Bible candidates when guiding Gemini AI retries.
 * 3. Craft warm, situation-aware reflection notes and context badges for offline/fallback cycles.
 */
object TailorContextMatcher {

    private val STOP_WORDS: Set<String> = setOf(
        "a", "an", "the", "and", "or", "but", "for", "nor", "so", "yet", "at", "by", "in",
        "of", "on", "to", "up", "as", "is", "it", "be", "am", "are", "was", "were", "been",
        "being", "have", "has", "had", "do", "does", "did", "will", "would", "shall", "should",
        "can", "could", "may", "might", "must", "this", "that", "these", "those", "with",
        "from", "into", "about", "over", "after", "before", "between", "through", "during",
        "very", "just", "really", "feeling", "feel", "much", "more", "most", "some", "many",
        "also", "been", "they", "them", "their", "there", "here", "when", "what", "where",
        "which", "who", "whom", "whose", "how", "why", "all", "any", "both", "each", "few",
        "other", "such", "only", "own", "same", "than", "too", "not", "out", "now", "today",
        "tomorrow", "week", "month", "year", "time", "going", "getting", "trying", "want",
        "need", "make", "making", "things", "thing", "lot", "lots", "myself", "yourself",
        "been", "having", "still", "even", "because", "while", "since", "until", "again"
    )

    // Curated biblical vocabulary & book affinities for all 12 Tailor feeling presets
    private val FEELING_LEXICON: Map<String, Pair<List<String>, Set<Int>>> = mapOf(
        "anxious" to (
            listOf(
                "fear not", "be not afraid", "peace", "anxious", "careful for nothing", "troubled",
                "quiet", "rest", "trust", "refuge", "still", "cast thy burden", "comfort", "keep thee",
                "careth for you", "heart", "deliver", "help"
            ) to setOf(19, 23, 40, 43, 50, 60)
        ),
        "overwhelmed" to (
            listOf(
                "burden", "heavy laden", "rest", "refuge", "strength", "overwhelmed", "rock",
                "shelter", "help", "uphold", "peace", "still", "quiet", "wings", "shadow", "carry",
                "sustain", "fear not"
            ) to setOf(19, 23, 40, 47, 50, 60)
        ),
        "grieving" to (
            listOf(
                "comfort", "mourn", "weep", "tears", "brokenhearted", "broken heart", "heal",
                "near", "sorrow", "valley", "shadow of death", "wipe away", "compassion", "mercy",
                "refuge", "bind up", "hope", "peace"
            ) to setOf(19, 23, 25, 40, 43, 47, 52, 66)
        ),
        "weary" to (
            listOf(
                "weary", "faint", "rest", "renew", "strength", "wings", "wait upon", "refresh",
                "sleep", "peace", "uphold", "sustain", "burden", "easy", "light", "revive", "restore"
            ) to setOf(19, 23, 40, 47, 48, 58)
        ),
        "seeking clarity" to (
            listOf(
                "wisdom", "understanding", "direct", "path", "guide", "light", "lamp", "way",
                "counsel", "teach", "show me", "lead", "discern", "knowledge", "truth", "steps",
                "order", "trust"
            ) to setOf(19, 20, 23, 24, 43, 59)
        ),
        "hopeful" to (
            listOf(
                "hope", "promise", "future", "new", "morning", "joy", "expectation", "faith",
                "anchor", "rejoice", "light", "good", "blessing", "spring", "wait", "steadfast"
            ) to setOf(19, 23, 24, 25, 45, 58, 60)
        ),
        "peaceful" to (
            listOf(
                "peace", "still", "quiet", "rest", "green pastures", "calm", "abide", "dwell",
                "gentle", "serene", "blessed", "keep", "tranquil", "trust", "grace", "mercy"
            ) to setOf(19, 23, 43, 45, 50, 51)
        ),
        "grateful" to (
            listOf(
                "thanks", "thankful", "thanksgiving", "praise", "bless", "goodness", "mercy",
                "rejoice", "glad", "gift", "abundant", "bountiful", "joy", "sing", "wonderful"
            ) to setOf(19, 13, 49, 50, 51, 52, 59)
        ),
        "joyful" to (
            listOf(
                "joy", "rejoice", "glad", "gladness", "sing", "delight", "praise", "cheerful",
                "happy", "blessed", "merry", "laughter", "song", "triumph", "goodness"
            ) to setOf(19, 20, 23, 43, 45, 50, 52)
        ),
        "determined" to (
            listOf(
                "courage", "strong", "steadfast", "endure", "persever", "run", "race", "press",
                "diligent", "work", "overcome", "victory", "faith", "stand", "firm", "bold",
                "commit", "strength"
            ) to setOf(6, 19, 20, 23, 46, 50, 55, 58)
        ),
        "restless" to (
            listOf(
                "still", "quiet", "rest", "peace", "wait", "patient", "abide", "anchor", "calm",
                "trust", "sleep", "soul", "dwelling", "refuge", "steady", "silent"
            ) to setOf(19, 23, 40, 43, 50, 58)
        ),
        "inspired" to (
            listOf(
                "create", "light", "shine", "glory", "beauty", "new", "spirit", "wonder",
                "vision", "wisdom", "skill", "work", "heavens", "good", "purpose", "praise"
            ) to setOf(1, 2, 19, 20, 23, 40, 49, 50)
        )
    )

    // Curated biblical vocabulary & book affinities for all 12 Tailor interest presets
    private val INTEREST_LEXICON: Map<String, Pair<List<String>, Set<Int>>> = mapOf(
        "peace" to (
            listOf("peace", "still", "quiet", "rest", "calm", "comfort", "gentle", "keep", "harmony")
                to setOf(19, 23, 43, 45, 50, 51)
        ),
        "wisdom" to (
            listOf("wisdom", "wise", "understanding", "knowledge", "counsel", "discern", "prudence", "teach", "truth")
                to setOf(19, 20, 21, 51, 59)
        ),
        "courage" to (
            listOf("courage", "strong", "fear not", "be not afraid", "bold", "strength", "shield", "deliver", "stand")
                to setOf(5, 6, 19, 23, 46, 55)
        ),
        "leadership" to (
            listOf("shepherd", "serve", "guide", "counsel", "integrity", "righteous", "wisdom", "faithful", "humble", "lead")
                to setOf(6, 16, 19, 20, 40, 41, 54, 60)
        ),
        "family" to (
            listOf("house", "children", "father", "mother", "love", "honour", "home", "bless", "generations", "heritage", "kind")
                to setOf(5, 6, 19, 20, 49, 51)
        ),
        "creativity" to (
            listOf("create", "work", "hands", "skill", "craft", "beauty", "sing", "new", "light", "wisdom", "form", "wonder")
                to setOf(1, 2, 19, 20, 23, 49)
        ),
        "rest" to (
            listOf("rest", "sabbath", "sleep", "still", "quiet", "refresh", "peace", "pastures", "wait", "renew")
                to setOf(2, 19, 23, 40, 58)
        ),
        "healing" to (
            listOf("heal", "health", "restore", "whole", "bind up", "comfort", "strength", "mercy", "life", "deliver", "renew")
                to setOf(2, 19, 20, 23, 24, 40, 41, 42, 59, 60)
        ),
        "relationships" to (
            listOf("love", "friend", "brother", "neighbour", "forgive", "kind", "patient", "gentle", "peace", "one another", "compassion")
                to setOf(20, 43, 45, 46, 49, 51, 62)
        ),
        "purpose" to (
            listOf("purpose", "call", "plan", "path", "way", "steps", "work", "good", "will", "commit", "guide", "prepare")
                to setOf(19, 20, 23, 24, 45, 49, 50)
        ),
        "forgiveness" to (
            listOf("forgive", "mercy", "grace", "pardon", "cleanse", "compassion", "love", "kind", "reconcile", "remember no more")
                to setOf(19, 20, 23, 40, 42, 49, 51, 62)
        ),
        "nature" to (
            listOf("heavens", "earth", "mountains", "hills", "waters", "rivers", "sea", "trees", "stars", "sun", "morning", "fields", "birds", "rain")
                to setOf(1, 18, 19, 22, 23, 40)
        )
    )

    // Life-situation topic expansions for free-text Tailor inputs (challenges, plans, interactions, calendar)
    private val SITUATION_EXPANSIONS: List<Pair<Set<String>, Pair<List<String>, Set<Int>>>> = listOf(
        setOf("anxious", "anxiety", "worry", "worried", "panic", "stress", "stressed", "nervous", "afraid", "fear", "scared") to (
            listOf("fear not", "be not afraid", "peace", "troubled", "care", "trust", "quiet", "rest", "refuge", "heart", "still", "help")
                to setOf(19, 23, 40, 43, 50, 60)
        ),
        setOf("health", "sick", "illness", "hospital", "surgery", "doctor", "pain", "cancer", "diagnosis", "recovery", "healing", "medical", "therapy") to (
            listOf("heal", "health", "restore", "strength", "comfort", "deliver", "fear not", "life", "mercy", "whole", "uphold", "help")
                to setOf(19, 23, 24, 40, 42, 47, 59)
        ),
        setOf("work", "job", "career", "interview", "boss", "coworker", "office", "deadline", "project", "promotion", "business", "meeting", "presentation", "launch", "exam", "test", "school", "study") to (
            listOf("work", "hands", "wisdom", "counsel", "commit", "establish", "diligent", "prosper", "strength", "courage", "direct", "path", "faithful")
                to setOf(6, 19, 20, 23, 50, 51, 59)
        ),
        setOf("money", "debt", "bills", "rent", "mortgage", "financial", "finances", "budget", "broke", "income", "provision", "afford", "savings") to (
            listOf("provide", "supply", "need", "bread", "trust", "lack", "blessing", "content", "treasure", "abundant", "care", "give")
                to setOf(19, 20, 40, 42, 47, 50, 58)
        ),
        setOf("marriage", "spouse", "husband", "wife", "partner", "wedding", "anniversary", "divorce", "dating", "relationship", "conflict", "argument", "fight", "forgive", "reconcile") to (
            listOf("love", "patient", "kind", "forgive", "gentle", "peace", "one another", "soft answer", "grace", "compassion", "humble", "unity")
                to setOf(20, 22, 43, 46, 49, 51, 60, 62)
        ),
        setOf("family", "kids", "children", "child", "parent", "parenting", "son", "daughter", "mom", "mother", "dad", "father", "baby", "pregnant", "pregnancy") to (
            listOf("children", "house", "love", "bless", "heritage", "train", "wisdom", "gentle", "patience", "peace", "strength", "care")
                to setOf(5, 19, 20, 23, 49, 51)
        ),
        setOf("grief", "grieving", "loss", "died", "death", "funeral", "mourning", "passed", "miss", "heartbreak", "sad", "depressed", "depression", "hopeless") to (
            listOf("comfort", "mourn", "tears", "brokenhearted", "heal", "near", "sorrow", "valley", "hope", "light", "refuge", "compassion", "mercy")
                to setOf(19, 23, 25, 40, 43, 47, 52, 66)
        ),
        setOf("lonely", "alone", "isolated", "abandoned", "rejected", "friend", "friends", "community", "belong") to (
            listOf("with thee", "forsake", "never leave", "near", "friend", "love", "comfort", "presence", "brother", "companion", "dwell")
                to setOf(5, 6, 19, 20, 23, 40, 43, 58)
        ),
        setOf("decision", "choice", "confused", "lost", "direction", "moving", "move", "transition", "change", "new", "chapter", "future", "travel", "trip", "flight") to (
            listOf("way", "path", "direct", "guide", "wisdom", "light", "lamp", "steps", "lead", "new", "counsel", "trust", "keep")
                to setOf(19, 20, 23, 24, 43, 59)
        ),
        setOf("sleep", "insomnia", "tired", "exhausted", "burnout", "fatigue", "rest", "overworked") to (
            listOf("rest", "sleep", "lie down", "peace", "weary", "renew", "strength", "quiet", "still", "refresh")
                to setOf(19, 20, 23, 40, 50)
        ),
        setOf("temptation", "habit", "addiction", "struggle", "sin", "guilt", "shame", "regret", "forgive", "clean", "freedom") to (
            listOf("deliver", "forgive", "grace", "mercy", "cleanse", "new", "free", "strength", "escape", "renew", "redeem", "condemnation")
                to setOf(19, 23, 45, 46, 47, 49, 62)
        ),
        setOf("grateful", "thankful", "blessed", "celebrate", "birthday", "praise", "joy", "excited") to (
            listOf("thanks", "praise", "rejoice", "glad", "joy", "bless", "goodness", "mercy", "gift", "wonderful")
                to setOf(19, 49, 50, 51, 52)
        )
    )

    // Patterns that indicate genealogies, censuses, or architectural measurements—lightly de-prioritized
    // when the user has Tailor inputs so tailored verses feel pastoral and directly encouraging.
    private val GENEALOGY_OR_MEASUREMENT_MARKERS: List<String> = listOf(
        "begat", "cubits", "shekels", "numbered of the tribe", "generations of",
        "the sons of ", "son of ", "thousand and ", "hundred and "
    )

    internal fun compileQuery(profile: TailorProfile): CompiledTailorQuery {
        if (!profile.hasSignals()) {
            return CompiledTailorQuery(emptyList(), emptySet(), emptyList())
        }

        val termWeights = LinkedHashMap<String, WeightedTerm>()
        val preferredBooks = LinkedHashSet<Int>()
        val primaryLabels = LinkedHashSet<String>()

        fun addTerm(token: String, weight: Int, label: String) {
            val clean = token.lowercase(Locale.US).trim()
            if (clean.length < 3) return
            val existing = termWeights[clean]
            if (existing == null || weight > existing.weight) {
                termWeights[clean] = WeightedTerm(clean, weight, label)
            }
        }

        // 1. Highest priority: user's personally written challenges, plans, recent interactions & calendar
        val freeTextSources = listOf(
            profile.challenges to "your current challenge",
            profile.plans to "your upcoming plans",
            profile.recentInteractions to "your recent reflection",
            profile.calendarSignals.joinToString(" ") to "your upcoming schedule"
        )
        for ((rawText, sourceLabel) in freeTextSources) {
            if (rawText.isBlank()) continue
            val extracted = extractMeaningfulWords(rawText)
            val displayWord = extracted.firstOrNull()?.replaceFirstChar { it.titlecase(Locale.US) }
            if (displayWord != null) {
                primaryLabels.add(displayWord)
            }
            for (word in extracted) {
                addTerm(word, weight = 6, label = displayWord ?: sourceLabel)
                // Expand matching life situations into biblical vocabulary
                for ((triggers, expansion) in SITUATION_EXPANSIONS) {
                    if (word in triggers) {
                        val (keywords, books) = expansion
                        preferredBooks.addAll(books)
                        keywords.forEach { kw -> addTerm(kw, weight = 5, label = displayWord ?: sourceLabel) }
                    }
                }
            }
        }

        // 2. Strong priority: selected feelings from Tailor
        for (rawFeeling in profile.feelings) {
            val feeling = rawFeeling.trim()
            if (feeling.isEmpty()) continue
            primaryLabels.add(feeling)
            val key = feeling.lowercase(Locale.US)
            val entry = FEELING_LEXICON[key]
            if (entry != null) {
                preferredBooks.addAll(entry.second)
                entry.first.forEach { kw -> addTerm(kw, weight = 4, label = feeling) }
            } else {
                extractMeaningfulWords(feeling).forEach { w -> addTerm(w, weight = 4, label = feeling) }
            }
        }

        // 3. Supporting priority: selected interests & themes from Tailor
        for (rawInterest in profile.interests) {
            val interest = rawInterest.trim()
            if (interest.isEmpty()) continue
            primaryLabels.add(interest)
            val key = interest.lowercase(Locale.US)
            val entry = INTEREST_LEXICON[key]
            if (entry != null) {
                preferredBooks.addAll(entry.second)
                entry.first.forEach { kw -> addTerm(kw, weight = 3, label = interest) }
            } else {
                extractMeaningfulWords(interest).forEach { w -> addTerm(w, weight = 3, label = interest) }
            }
        }

        return CompiledTailorQuery(
            terms = termWeights.values.toList(),
            preferredBooks = preferredBooks,
            primaryLabels = primaryLabels.take(3)
        )
    }

    /**
     * Scores how well a Bible verse speaks to the compiled Tailor profile.
     * Higher positive score = stronger relevance to the user's stated situation.
     */
    internal fun scoreVerse(
        entry: BibleVerseEntry,
        query: CompiledTailorQuery
    ): TailorScoreResult {
        if (query.isEmpty) return TailorScoreResult(0, null)

        val lowerText = entry.text.lowercase(Locale.US)
        var keywordScore = 0
        var distinctHits = 0
        var bestTermWeight = 0
        var matchedLabel: String? = null

        for (term in query.terms) {
            if (containsWordOrPhrase(lowerText, term.token)) {
                keywordScore += term.weight
                distinctHits++
                if (term.weight > bestTermWeight) {
                    bestTermWeight = term.weight
                    matchedLabel = term.sourceLabel
                }
            }
        }

        if (keywordScore == 0) {
            return TailorScoreResult(0, null)
        }

        var total = keywordScore
        // Bonus for multi-keyword resonance (verse hits multiple facets of the user's situation)
        if (distinctHits >= 2) total += 3
        if (distinctHits >= 3) total += 3

        // Book affinity bonus (e.g., Psalms/Isaiah/Gospels/Epistles/Proverbs matching the theme)
        if (entry.bookNumber in query.preferredBooks) {
            total += 2
        }

        // Gentle preference for lockscreen-readable verse lengths (55..250 chars)
        val len = entry.text.length
        if (len in 55..250) {
            total += 2
        } else if (len < 30 || len > 360) {
            total -= 2
        }

        // De-prioritize census lists / genealogies / cubit measurements when matching Tailor context
        for (marker in GENEALOGY_OR_MEASUREMENT_MARKERS) {
            if (lowerText.contains(marker)) {
                total -= 6
                break
            }
        }

        return TailorScoreResult(
            score = total.coerceAtLeast(0),
            matchedLabel = matchedLabel ?: query.primaryLabels.firstOrNull()
        )
    }

    /**
     * Builds a warm, situation-aware reflection caption for offline/background Tailor-matched cycles.
     */
    fun buildTailoredReflectionNote(
        entry: BibleVerseEntry,
        profile: TailorProfile,
        matchedLabel: String?
    ): String {
        val feeling = profile.feelings.firstOrNull { it.isNotBlank() }
        val interest = profile.interests.firstOrNull { it.isNotBlank() }
        return when {
            !matchedLabel.isNullOrBlank() && profile.challenges.isNotBlank() ->
                "Tailored for your current season ($matchedLabel) — let this word from ${entry.bookName} steady and encourage your heart today."
            !feeling.isNullOrBlank() && !interest.isNullOrBlank() ->
                "Chosen for feeling $feeling with a focus on $interest — carry this promise from ${entry.bookName} into your day."
            !feeling.isNullOrBlank() ->
                "Chosen for a moment of feeling $feeling — let this passage from ${entry.bookName} bring grace and grounding today."
            !matchedLabel.isNullOrBlank() ->
                "Tailored to your focus on $matchedLabel — pause and let ${entry.bookName} speak into your day."
            else -> FullBibleCatalog.buildReflectionNote(entry)
        }
    }

    /**
     * Builds a crisp context badge label reflecting the matched Tailor signal(s).
     */
    fun buildTailoredContextSummary(
        cycleContextPrefix: String,
        timeLabel: String,
        profile: TailorProfile,
        matchedLabel: String?,
        bookName: String
    ): String {
        val labels = buildList {
            if (!matchedLabel.isNullOrBlank()) add(matchedLabel)
            profile.feelings.firstOrNull { it.isNotBlank() && !it.equals(matchedLabel, ignoreCase = true) }?.let { add(it) }
            profile.interests.firstOrNull { it.isNotBlank() && !it.equals(matchedLabel, ignoreCase = true) }?.let { add(it) }
        }.take(2)

        return if (labels.isNotEmpty()) {
            "Tailored · ${labels.joinToString(" & ")}"
        } else {
            "$cycleContextPrefix · $timeLabel · $bookName"
        }
    }

    private fun extractMeaningfulWords(raw: String): List<String> {
        val result = LinkedHashSet<String>()
        val tokens = raw.lowercase(Locale.US).split(Regex("[^a-z']+"))
        for (rawTok in tokens) {
            val tok = rawTok.trim('\'')
            if (tok.length >= 3 && tok !in STOP_WORDS) {
                result.add(tok)
            }
        }
        return result.toList()
    }

    private fun containsWordOrPhrase(haystack: String, needle: String): Boolean {
        var idx = haystack.indexOf(needle)
        while (idx >= 0) {
            val startOk = idx == 0 || !haystack[idx - 1].isLetter()
            val endPos = idx + needle.length
            // Allow common English/KJV inflection suffixes (e.g., "forgiv" / "comfort" / "heal" -> "healed", "healing", "healeth")
            val endOk = endPos >= haystack.length ||
                !haystack[endPos].isLetter() ||
                needle.length >= 4
            if (startOk && endOk) return true
            idx = haystack.indexOf(needle, idx + 1)
        }
        return false
    }
}
