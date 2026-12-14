package com.example.scheduler

import com.example.data.local.BibleVerseEntry
import com.example.data.local.FullBibleCatalog
import com.example.data.local.TailorContextMatcher
import com.example.data.local.TailorProfile
import com.example.data.model.ActiveWallpaperSnapshot
import com.example.data.model.MotionStyle
import com.example.data.model.SelahHelpers
import com.example.data.model.WallpaperPalette
import com.example.data.model.WallpaperScene
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.random.Random

/**
 * Pairs a verse already popped from the persisted full-Bible shuffle-bag deck with a fresh,
 * non-repeating HD moving wallpaper background (scene + motion + palette) and Tailor context.
 */
object OfflineRotationVault {

    fun buildSnapshotForDeckVerse(
        verse: BibleVerseEntry,
        seenCombinationKeys: Set<String>,
        scheduleLabel: String,
        showReflection: Boolean,
        previousScene: WallpaperScene? = null,
        previousMotion: MotionStyle? = null,
        previousPalette: WallpaperPalette? = null,
        cycleContextPrefix: String = "Auto Cycle",
        cycledAtMillis: Long = System.currentTimeMillis(),
        tailorProfile: TailorProfile = TailorProfile(),
        matchedTailorLabel: String? = null,
        random: Random = Random.Default
    ): ActiveWallpaperSnapshot {
        val scenes = WallpaperScene.entries
            .filter { it != previousScene }
            .shuffled(random) + listOfNotNull(previousScene)
        val motions = MotionStyle.entries
            .filter { it != previousMotion }
            .shuffled(random) + listOfNotNull(previousMotion)
        val palettes = WallpaperPalette.entries
            .filter { it != previousPalette }
            .shuffled(random) + listOfNotNull(previousPalette)

        var chosenScene = scenes.first()
        var chosenMotion = motions.first()
        var chosenPalette = palettes.first()
        var combinationKey = SelahHelpers.buildCombinationKey(
            verse.reference,
            chosenScene,
            chosenMotion,
            chosenPalette
        )

        outer@ for (s in scenes) {
            for (m in motions) {
                for (p in palettes) {
                    val candidateKey = SelahHelpers.buildCombinationKey(verse.reference, s, m, p)
                    if (candidateKey !in seenCombinationKeys) {
                        chosenScene = s
                        chosenMotion = m
                        chosenPalette = p
                        combinationKey = candidateKey
                        break@outer
                    }
                }
            }
        }
        if (combinationKey in seenCombinationKeys) {
            combinationKey = "${combinationKey}_${cycledAtMillis % 100000}"
        }

        val cycleDate = Date(cycledAtMillis)
        val isoDate = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(cycleDate)
        val timeLabel = SimpleDateFormat("h:mm a", Locale.US).format(cycleDate)

        val note = if (tailorProfile.hasSignals()) {
            TailorContextMatcher.buildTailoredReflectionNote(verse, tailorProfile, matchedTailorLabel)
        } else {
            FullBibleCatalog.buildReflectionNote(verse)
        }
        val summary = if (tailorProfile.hasSignals()) {
            TailorContextMatcher.buildTailoredContextSummary(
                cycleContextPrefix = cycleContextPrefix,
                timeLabel = timeLabel,
                profile = tailorProfile,
                matchedLabel = matchedTailorLabel,
                bookName = verse.bookName
            )
        } else {
            "$cycleContextPrefix · $timeLabel · ${verse.bookName}"
        }

        return ActiveWallpaperSnapshot(
            pairingId = "auto_${UUID.randomUUID().toString().take(8)}",
            combinationKey = combinationKey,
            verseReference = verse.reference,
            verseText = verse.text,
            translation = "KJV",
            tailoredNote = note,
            contextSummary = summary,
            scene = chosenScene,
            motion = chosenMotion,
            palette = chosenPalette,
            showReflection = showReflection,
            scheduleLabel = scheduleLabel,
            scheduledDate = isoDate
        )
    }
}
