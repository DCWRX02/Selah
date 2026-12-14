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
 * using Firebase AI Logic (Gemini 3.5 Flash-Lite with ThinkingLevel.MINIMAL as primary,
 * retrying once on transient timeouts/overload before callers fall back to on-device
 * Tailor-matched selection from the bundled 66-book Bible dataset).
 */
class SelahAiService {

    companion object {
        const val PRIMARY_MODEL_NAME: String = "gemini-3.5-flash-lite"
        const val BACKUP_MODEL_NAME: String = "gemini-3.5-flash-lite"
        val PRIMARY_THINKING_LEVEL: ThinkingLevel = ThinkingLevel.MINIMAL
        val BACKUP_THINKING_LEVEL: ThinkingLevel = ThinkingLevel.MINIMAL
        const val PRIMARY_ATTEMPT_TIMEOUT_MS: Long = PRIMARY_TIMEOUT_MS
        const val BACKUP_ATTEMPT_TIMEOUT_MS: Long = FALLBACK_TIMEOUT_MS
    }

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
            modelName = PRIMARY_MODEL_NAME,
            generationConfig = buildConfig(PRIMARY_THINKING_LEVEL)
        )
    }

    private val retryModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = BACKUP_MODEL_NAME,
            generationConfig = buildConfig(BACKUP_THINKING_LEVEL)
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
            return withTimeout(PRIMARY_ATTEMPT_TIMEOUT_MS) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model ($PRIMARY_MODEL_NAME) timed out after ${PRIMARY_ATTEMPT_TIMEOUT_MS}ms; retrying once", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            Log.w(TAG, "Primary model ($PRIMARY_MODEL_NAME) hit transient error; retrying once", e)
        }
        return withTimeout(BACKUP_ATTEMPT_TIMEOUT_MS) { block(retryModel) }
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
        val recentAvoid = seenReferences.take(120).joinToString(", ")
        val calendarLine = if (settings.calendarContextEnabled && calendarEvents.isNotEmpty()) {
            calendarEvents.joinToString("; ") { "${it.dayLabel}: ${it.title}" }
        } else {
            "None shared"
        }

        val hasSpecificInputs = settings.challenges.isNotBlank() ||
            settings.plans.isNotBlank() ||
            settings.recentInteractions.isNotBlank() ||
            settings.currentFeelings.isNotEmpty() ||
            settings.interests.isNotEmpty() ||
            (settings.calendarContextEnabled && calendarEvents.isNotEmpty())

        return buildString {
            appendLine("You are Rheme, a wise, deeply pastoral scripture curator crafting a daily HD moving wallpaper paired with a Bible verse drawn from across all 66 books of the Bible (Genesis through Revelation).")
            appendLine("Select ONE authentic Bible passage (1 to 3 verses max so it reads gracefully on a phone wallpaper) in the ${translation.fullName} (${translation.code}) translation.")
            appendLine()
            appendLine("PRIORITY #1 — PERSONALIZATION TO THE USER'S REAL SITUATION:")
            if (hasSpecificInputs) {
                appendLine("The heart of Rheme is finding scripture that speaks directly to what the user shared in Tailor.")
                appendLine("Give the HIGHEST weight to their personally written Challenges, Upcoming Plans & Goals, Recent Interactions & Reflections, and Calendar events, harmonized with their Current Feelings and Interests.")
                appendLine("Do NOT pick a generic or unrelated passage—choose a verse whose message directly comforts, strengthens, guides, or encourages them in THIS exact situation.")
            } else {
                appendLine("The user has not entered specific life details yet; choose an uplifting, deeply resonant passage from anywhere across the 66 books.")
            }
            appendLine()
            appendLine("User's Tailor life context:")
            appendLine("- Current challenges (high priority): ${settings.challenges.ifBlank { "None specified" }}")
            appendLine("- Upcoming plans & goals (high priority): ${settings.plans.ifBlank { "None specified" }}")
            appendLine("- Recent interactions & reflections (high priority): ${settings.recentInteractions.ifBlank { "None specified" }}")
            appendLine("- Upcoming 7-day calendar schedule: $calendarLine")
            appendLine("- Current feelings: ${settings.currentFeelings.ifEmpty { listOf("Open to encouragement") }.joinToString(", ")}")
            appendLine("- Interests & themes: ${settings.interests.ifEmpty { listOf("Peace", "Wisdom") }.joinToString(", ")}")
            appendLine()
            if (recentAvoid.isNotBlank()) {
                appendLine("STRICT NON-REPEAT RULE: Do NOT choose any of these previously shown Bible verses: $recentAvoid.")
                appendLine("Draw deeply across all 66 books (Psalms, Proverbs, Prophets, Gospels, Epistles, Wisdom, Old & New Testament) to find a fresh, never-shown verse that still directly fits the user's Tailor situation above.")
            }
            if (suggestedUnseenReferences.isNotEmpty()) {
                appendLine("TAILOR-MATCHED UNSEEN CANDIDATES: Pick the strongest match for the user's situation from these guaranteed unseen passages (or another genuinely unseen verse from the 66-book Bible that fits even better): ${suggestedUnseenReferences.joinToString(", ")}.")
            }
            appendLine()
            appendLine("Output guidance:")
            appendLine("- tailoredNote: 1-2 warm, grounded sentences explicitly connecting this scripture to the user's stated Tailor situation without sounding robotic.")
            appendLine("- contextSummary: 2-5 word label naming the actual Tailor theme/situation matched (e.g., 'Anxious · Work transition' or 'Grieving · Steady comfort').")
        }
    }
}
