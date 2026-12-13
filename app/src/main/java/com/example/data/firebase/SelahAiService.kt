package com.example.data.firebase

import android.util.Log
import com.example.data.local.UpcomingCalendarSignal
import com.example.data.model.BibleTranslation
import com.example.data.model.DailyPairing
import com.example.data.model.MotionStyle
import com.example.data.model.SelahHelpers
import com.example.data.model.UserSettings
import com.example.data.model.WallpaperPalette
import com.example.data.model.WallpaperScene
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import kotlin.random.Random

private const val TAG = "SelahAiService"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

/**
 * Crafts personalized, non-repeating Bible verse + HD moving wallpaper pairings
 * using Firebase AI Logic (Gemini 4 Hydrogen with automatic failover to Gemini 3.5 Flash-Lite).
 */
class SelahAiService {

    private val pairingSchema = Schema.obj(
        properties = mapOf(
            "verseReference" to Schema.string(
                description = "Exact Bible citation such as 'Isaiah 41:10' or 'Psalm 23:1-3'"
            ),
            "verseText" to Schema.string(
                description = "Accurate, complete Bible verse text in the requested translation, concise enough to read gracefully on a phone wallpaper (1 to 3 verses)."
            ),
            "tailoredNote" to Schema.string(
                description = "Warm, thoughtful 1-2 sentence reflection connecting this scripture directly to the user's current life context."
            ),
            "contextSummary" to Schema.string(
                description = "Very short 2 to 5 word summary label of what tailored this verse, e.g. 'Seeking clarity · New chapter'."
            )
        )
    )

    private fun buildConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = pairingSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = buildConfig(ThinkingLevel.LOW)
        )
    }

    private val fallbackModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = buildConfig(ThinkingLevel.MINIMAL)
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val msg = e.message.orEmpty().lowercase()
            if ("app check" in msg || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(msg)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(msg) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { it in msg }
        }
        return false
    }

    private suspend fun <T> runWithFallback(block: suspend (GenerativeModel) -> T): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; failing over", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            Log.w(TAG, "Primary model hit transient error; failing over", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
    }

    suspend fun craftTailoredPairing(
        userId: String,
        settings: UserSettings,
        upcomingCalendar: List<UpcomingCalendarSignal>,
        seenCombinationKeys: Set<String>,
        seenReferences: Set<String>,
        previousScene: WallpaperScene? = null,
        previousMotion: MotionStyle? = null,
        previousPalette: WallpaperPalette? = null,
        suggestedUnseenReferences: List<String> = emptyList()
    ): DailyPairing {
        val translation = BibleTranslation.fromRaw(settings.translation)
        val prompt = buildPrompt(
            settings = settings,
            translation = translation,
            calendarEvents = upcomingCalendar,
            seenReferences = seenReferences,
            suggestedUnseenReferences = suggestedUnseenReferences
        )

        val jsonString = runWithFallback { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                }
            }
            buffer.toString()
        }

        if (jsonString.isBlank()) {
            throw IllegalStateException("AI model returned an empty response.")
        }

        val json = JSONObject(jsonString)
        val rawRef = json.getString("verseReference").trim().take(80)
        val rawText = json.getString("verseText").trim().trim('"', '\u201C', '\u201D').take(800)
        val rawNote = json.optString("tailoredNote", "").trim().take(500)
        val rawSummary = json.optString("contextSummary", "Tailored for Today").trim().take(300)

        // Randomize the HD canvas background (scene, motion, palette) on every crafted pairing
        // while avoiding back-to-back repeats and preserving the never-repeating combination rule.
        val (chosenScene, chosenMotion, chosenPalette) = pickRandomizedUniqueVisuals(
            verseRef = rawRef,
            seenKeys = seenCombinationKeys,
            previousScene = previousScene,
            previousMotion = previousMotion,
            previousPalette = previousPalette
        )
        val combinationKey = SelahHelpers.buildCombinationKey(rawRef, chosenScene, chosenMotion, chosenPalette)

        return DailyPairing(
            userId = userId,
            combinationKey = combinationKey,
            verseReference = rawRef,
            verseText = rawText,
            translation = translation.code,
            tailoredNote = rawNote,
            contextSummary = rawSummary.ifBlank { "Tailored for Today" },
            sceneId = chosenScene.name,
            motionStyle = chosenMotion.name,
            paletteId = chosenPalette.name,
            favorite = false,
            active = true,
            scheduledDate = SelahHelpers.todayIsoDate()
        )
    }

    private fun pickRandomizedUniqueVisuals(
        verseRef: String,
        seenKeys: Set<String>,
        previousScene: WallpaperScene?,
        previousMotion: MotionStyle?,
        previousPalette: WallpaperPalette?
    ): Triple<WallpaperScene, MotionStyle, WallpaperPalette> {
        val scenes = WallpaperScene.entries
            .filter { it != previousScene }
            .shuffled(Random.Default) + listOfNotNull(previousScene)
        val motions = MotionStyle.entries
            .filter { it != previousMotion }
            .shuffled(Random.Default) + listOfNotNull(previousMotion)
        val palettes = WallpaperPalette.entries
            .filter { it != previousPalette }
            .shuffled(Random.Default) + listOfNotNull(previousPalette)

        for (s in scenes) {
            for (m in motions) {
                for (p in palettes) {
                    val key = SelahHelpers.buildCombinationKey(verseRef, s, m, p)
                    if (key !in seenKeys) {
                        return Triple(s, m, p)
                    }
                }
            }
        }
        return Triple(scenes.first(), motions.first(), palettes.first())
    }

    private fun buildPrompt(
        settings: UserSettings,
        translation: BibleTranslation,
        calendarEvents: List<UpcomingCalendarSignal>,
        seenReferences: Set<String>,
        suggestedUnseenReferences: List<String> = emptyList()
    ): String {
        val recentAvoid = seenReferences.take(80).joinToString(", ")
        val calendarLine = if (settings.calendarContextEnabled && calendarEvents.isNotEmpty()) {
            calendarEvents.joinToString("; ") { "${it.dayLabel}: ${it.title}" }
        } else {
            "None shared"
        }

        return buildString {
            appendLine("You are Rheme, a wise, compassionate scripture curator crafting a daily HD moving wallpaper paired with a deeply resonant Bible verse drawn from across all 66 books of the Bible (Genesis through Revelation).")
            appendLine("Select ONE authentic Bible passage (1 to 3 verses max so it reads beautifully on a lockscreen/wallpaper) in the ${translation.fullName} (${translation.code}) translation.")
            appendLine()
            appendLine("User's current life context:")
            appendLine("- Current feelings: ${settings.currentFeelings.ifEmpty { listOf("Open to encouragement") }.joinToString(", ")}")
            appendLine("- Current challenges: ${settings.challenges.ifBlank { "None specified" }}")
            appendLine("- Upcoming plans & goals: ${settings.plans.ifBlank { "None specified" }}")
            appendLine("- Interests & themes: ${settings.interests.ifEmpty { listOf("Peace", "Wisdom") }.joinToString(", ")}")
            appendLine("- Recent interactions & reflections: ${settings.recentInteractions.ifBlank { "None specified" }}")
            appendLine("- Upcoming calendar schedule: $calendarLine")
            appendLine()
            if (recentAvoid.isNotBlank()) {
                appendLine("STRICT NON-REPEAT RULE: Do NOT choose any of these previously shown Bible verses: $recentAvoid.")
                appendLine("Explore the full 66 books of scripture beyond the most common passages and pick a fresh verse the user has never seen.")
            }
            if (suggestedUnseenReferences.isNotEmpty()) {
                appendLine("GUARANTEED UNSEEN CANDIDATES: Choose one of these fresh, never-shown passages (or another genuinely unseen scripture from the 66-book Bible): ${suggestedUnseenReferences.joinToString(", ")}.")
            }
            appendLine()
            appendLine("Reflection guidance:")
            appendLine("- Keep tailoredNote warm, grounded, and personal (1-2 concise sentences).")
        }
    }
}
