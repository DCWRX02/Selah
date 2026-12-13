package com.example.scheduler

import android.content.Context
import com.example.data.local.FullBibleCatalog
import com.example.data.model.ActiveWallpaperSnapshot
import com.example.data.model.MotionStyle
import com.example.data.model.SelahHelpers
import com.example.data.model.WallpaperPalette
import com.example.data.model.WallpaperScene
import java.text.SimpleDateFormat
import java.util.BitSet
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.random.Random

data class BackgroundCycleSelection(
    val snapshot: ActiveWallpaperSnapshot,
    val verseIndex: Int,
    val verseId: String,
    val historyWasReset: Boolean
)

/**
 * Selects a strictly non-repeating Bible verse from the complete 66-book KJV dataset
 * (all 31,102 verses, Genesis through Revelation) paired with a fresh randomized HD moving
 * wallpaper background for scheduled alarms and screen-unlock background cycles.
 */
object OfflineRotationVault {

    fun nextUniqueFullBibleSnapshot(
        context: Context,
        shownBitSet: BitSet,
        seenCombinationKeys: Set<String>,
        currentVerseId: String?,
        scheduleLabel: String,
        showReflection: Boolean,
        previousScene: WallpaperScene? = null,
        previousMotion: MotionStyle? = null,
        previousPalette: WallpaperPalette? = null,
        cycleContextPrefix: String = "Auto Cycle",
        cycledAtMillis: Long = System.currentTimeMillis(),
        random: Random = Random.Default
    ): BackgroundCycleSelection {
        // 1. Strictly select an unseen verse FIRST from the full 66-book Bible (31,102 verses).
        //    Never loops over visuals on a single verse and only resets when all 31,102 verses are exhausted.
        val verseResult = FullBibleCatalog.selectNextUnseenVerse(
            context = context,
            shownBitSet = shownBitSet,
            currentVerseId = currentVerseId,
            random = random
        )
        val verse = verseResult.entry

        // 2. Independently randomize HD moving wallpaper visuals avoiding back-to-back repeats.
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

        val snapshot = ActiveWallpaperSnapshot(
            pairingId = "auto_${UUID.randomUUID().toString().take(8)}",
            combinationKey = combinationKey,
            verseReference = verse.reference,
            verseText = verse.text,
            translation = "KJV",
            tailoredNote = FullBibleCatalog.buildReflectionNote(verse),
            contextSummary = "$cycleContextPrefix · $timeLabel · ${verse.bookName}",
            scene = chosenScene,
            motion = chosenMotion,
            palette = chosenPalette,
            showReflection = showReflection,
            scheduleLabel = scheduleLabel,
            scheduledDate = isoDate
        )

        return BackgroundCycleSelection(
            snapshot = snapshot,
            verseIndex = verse.index,
            verseId = verse.verseId,
            historyWasReset = verseResult.historyWasReset
        )
    }
}
