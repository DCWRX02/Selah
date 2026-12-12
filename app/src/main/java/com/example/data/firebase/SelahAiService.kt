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
            ),
            "sceneId" to Schema.enumeration(
                values = WallpaperScene.entries.map { it.name },
                description = "Visual HD backdrop that harmonizes emotionally with the verse."
            ),
            "motionStyle" to Schema.enumeration(
                values = MotionStyle.entries.map { it.name },
                description = "Animated particle or atmospheric motion layer matching the verse's mood."
            ),
            "paletteId" to Schema.enumeration(
                values = WallpaperPalette.entries.map { it.name },
                description = "Color grading atmosphere matching the tone of the scripture."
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
        seenReferences: Set<String>
    ): DailyPairing {
        val translation = BibleTranslation.fromRaw(settings.translation)
        val prompt = buildPrompt(settings, translation, upcomingCalendar, seenReferences)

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

        var chosenScene = WallpaperScene.fromRaw(json.optString("sceneId"))
        var chosenMotion = MotionStyle.fromRaw(json.optString("motionStyle"))
        var chosenPalette = WallpaperPalette.fromRaw(json.optString("paletteId"))

        // Mathematical Uniqueness Guard: guarantee this (verse + wallpaper) combination has NEVER occurred
        var combinationKey = SelahHelpers.buildCombinationKey(rawRef, chosenScene, chosenMotion, chosenPalette)
        if (combinationKey in seenCombinationKeys) {
            val resolved = resolveUniqueVisualCombo(rawRef, chosenScene, chosenMotion, chosenPalette, seenCombinationKeys)
            chosenScene = resolved.first
            chosenMotion = resolved.second
            chosenPalette = resolved.third
            combinationKey = SelahHelpers.buildCombinationKey(rawRef, chosenScene, chosenMotion, chosenPalette)
        }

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

    private fun resolveUniqueVisualCombo(
        verseRef: String,
        preferredScene: WallpaperScene,
        preferredMotion: MotionStyle,
        preferredPalette: WallpaperPalette,
        seenKeys: Set<String>
    ): Triple<WallpaperScene, MotionStyle, WallpaperPalette> {
        val scenes = listOf(preferredScene) + WallpaperScene.entries.filter { it != preferredScene }
        val motions = listOf(preferredMotion) + MotionStyle.entries.filter { it != preferredMotion }
        val palettes = listOf(preferredPalette) + WallpaperPalette.entries.filter { it != preferredPalette }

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
        return Triple(preferredScene, preferredMotion, preferredPalette)
    }

    private fun buildPrompt(
        settings: UserSettings,
        translation: BibleTranslation,
        calendarEvents: List<UpcomingCalendarSignal>,
        seenReferences: Set<String>
    ): String {
        val recentAvoid = seenReferences.take(60).joinToString(", ")
        val calendarLine = if (settings.calendarContextEnabled && calendarEvents.isNotEmpty()) {
            calendarEvents.joinToString("; ") { "${it.dayLabel}: ${it.title}" }
        } else {
            "None shared"
        }

        return buildString {
            appendLine("You are Selah, a wise, compassionate scripture curator crafting a daily HD moving wallpaper paired with a deeply resonant Bible verse.")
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
                appendLine("STRICT NON-REPEAT RULE: Do NOT choose any of these previously used Bible verses: $recentAvoid.")
                appendLine("Pick a fresh, meaningful scripture the user has not seen yet.")
            }
            appendLine()
            appendLine("Visual pairing guidance:")
            appendLine("- Choose a sceneId, motionStyle, and paletteId that evoke the imagery and emotional tone of the verse (e.g., waters -> STILL_WATERS/STARLIT_SEA; dawn/hope -> GOLDEN_VALLEY/GOLDEN_MOTES/DAWN_GOLD; rest/forest -> CEDAR_DAWN/MORNING_MIST/CEDAR_SAGE; wonder/heavens -> CELESTIAL_AURORA/CELESTIAL_STARS/MIDNIGHT_SAPPHIRE; evening/reflection -> OLIVE_HILLS/LANTERN_GLOW/DESERT_TERRACOTTA).")
            appendLine("- Keep tailoredNote warm, grounded, and personal (1-2 concise sentences).")
        }
    }
}
