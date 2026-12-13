package com.example.scheduler

import com.example.data.model.ActiveWallpaperSnapshot
import com.example.data.model.MotionStyle
import com.example.data.model.SelahHelpers
import com.example.data.model.WallpaperPalette
import com.example.data.model.WallpaperScene
import java.util.UUID
import kotlin.random.Random

/**
 * Public-domain King James Bible verse catalog reserved strictly for unattended offline
 * background alarm rotations when the app UI is closed. Interactive in-app crafting
 * always uses Firebase AI Logic (Gemini).
 */
object OfflineRotationVault {

    private data class SeedVerse(
        val reference: String,
        val text: String,
        val themeTag: String,
        val note: String
    )

    private val publicDomainVerses = listOf(
        SeedVerse(
            reference = "Psalm 46:10",
            text = "Be still, and know that I am God: I will be exalted among the heathen, I will be exalted in the earth.",
            themeTag = "Peace",
            note = "Pause for a quiet breath today and release what feels rushed."
        ),
        SeedVerse(
            reference = "Isaiah 40:31",
            text = "But they that wait upon the LORD shall renew their strength; they shall mount up with wings as eagles; they shall run, and not be weary.",
            themeTag = "Strength",
            note = "Steady patience restores energy when demands feel heavy."
        ),
        SeedVerse(
            reference = "Proverbs 3:5-6",
            text = "Trust in the LORD with all thine heart; and lean not unto thine own understanding. In all thy ways acknowledge him, and he shall direct thy paths.",
            themeTag = "Clarity",
            note = "You do not need every answer in advance to take the next faithful step."
        ),
        SeedVerse(
            reference = "Psalm 23:2-3",
            text = "He maketh me to lie down in green pastures: he leadeth me beside the still waters. He restoreth my soul.",
            themeTag = "Rest",
            note = "Let today include unhurried moments that replenish your spirit."
        ),
        SeedVerse(
            reference = "Joshua 1:9",
            text = "Be strong and of a good courage; be not afraid, neither be thou dismayed: for the LORD thy God is with thee whithersoever thou goest.",
            themeTag = "Courage",
            note = "Step into unfamiliar plans knowing you are not walking alone."
        ),
        SeedVerse(
            reference = "Psalm 121:1-2",
            text = "I will lift up mine eyes unto the hills, from whence cometh my help. My help cometh from the LORD, which made heaven and earth.",
            themeTag = "Hope",
            note = "Lift your gaze beyond immediate pressure toward lasting perspective."
        ),
        SeedVerse(
            reference = "Lamentations 3:22-23",
            text = "It is of the LORD'S mercies that we are not consumed, because his compassions fail not. They are new every morning: great is thy faithfulness.",
            themeTag = "Renewal",
            note = "Every morning arrives with fresh grace and an uncluttered horizon."
        ),
        SeedVerse(
            reference = "Philippians 4:6-7",
            text = "Be careful for nothing; but in every thing by prayer and supplication with thanksgiving let your requests be made known unto God. And the peace of God shall keep your hearts and minds.",
            themeTag = "Calm",
            note = "Trade anxious rehearsing for honest gratitude and quiet peace."
        ),
        SeedVerse(
            reference = "Psalm 119:105",
            text = "Thy word is a lamp unto my feet, and a light unto my path.",
            themeTag = "Guidance",
            note = "Enough light for today's single step is always enough."
        ),
        SeedVerse(
            reference = "Matthew 11:28",
            text = "Come unto me, all ye that labour and are heavy laden, and I will give you rest.",
            themeTag = "Weary",
            note = "Set down the invisible weight you have been carrying alone."
        ),
        SeedVerse(
            reference = "Psalm 27:1",
            text = "The LORD is my light and my salvation; whom shall I fear? the LORD is the strength of my life; of whom shall I be afraid?",
            themeTag = "Confidence",
            note = "Walk calmly through uncertainty with quiet inner steadiness."
        ),
        SeedVerse(
            reference = "James 1:5",
            text = "If any of you lack wisdom, let him ask of God, that giveth to all men liberally, and upbraideth not; and it shall be given him.",
            themeTag = "Wisdom",
            note = "Discernment is generously available for the choices ahead of you."
        ),
        SeedVerse(
            reference = "Psalm 19:1",
            text = "The heavens declare the glory of God; and the firmament sheweth his handywork.",
            themeTag = "Wonder",
            note = "Notice beauty in the sky and stillness around you today."
        ),
        SeedVerse(
            reference = "1 Corinthians 16:14",
            text = "Let all your things be done with charity.",
            themeTag = "Relationships",
            note = "Let warmth and patience shape every interaction today."
        )
    )

    fun nextUniqueOfflineSnapshot(
        seenKeys: Set<String>,
        scheduleLabel: String,
        showReflection: Boolean,
        preferredThemes: Set<String>,
        previousScene: WallpaperScene? = null,
        previousMotion: MotionStyle? = null,
        previousPalette: WallpaperPalette? = null,
        cycleContextPrefix: String = "Auto Cycle"
    ): ActiveWallpaperSnapshot {
        val matchingVerses = publicDomainVerses
            .filter { seed -> preferredThemes.any { it.contains(seed.themeTag, ignoreCase = true) } }
            .shuffled(Random.Default)
        val otherVerses = publicDomainVerses
            .filter { seed -> preferredThemes.none { it.contains(seed.themeTag, ignoreCase = true) } }
            .shuffled(Random.Default)
        val prioritized = matchingVerses + otherVerses

        val scenes = WallpaperScene.entries
            .filter { it != previousScene }
            .shuffled(Random.Default) + listOfNotNull(previousScene)
        val motions = MotionStyle.entries
            .filter { it != previousMotion }
            .shuffled(Random.Default) + listOfNotNull(previousMotion)
        val palettes = WallpaperPalette.entries
            .filter { it != previousPalette }
            .shuffled(Random.Default) + listOfNotNull(previousPalette)

        // Search in randomized order for a never-repeated (verse + scene + motion + palette) combination
        for (verse in prioritized) {
            for (s in scenes) {
                for (m in motions) {
                    for (p in palettes) {
                        val key = SelahHelpers.buildCombinationKey(verse.reference, s, m, p)
                        if (key !in seenKeys) {
                            return ActiveWallpaperSnapshot(
                                pairingId = "auto_${UUID.randomUUID().toString().take(8)}",
                                combinationKey = key,
                                verseReference = verse.reference,
                                verseText = verse.text,
                                translation = "KJV",
                                tailoredNote = verse.note,
                                contextSummary = "$cycleContextPrefix · ${verse.themeTag}",
                                scene = s,
                                motion = m,
                                palette = p,
                                showReflection = showReflection,
                                scheduleLabel = scheduleLabel,
                                scheduledDate = SelahHelpers.todayIsoDate()
                            )
                        }
                    }
                }
            }
        }

        val fallback = prioritized.first()
        val fallbackScene = scenes.first()
        val fallbackMotion = motions.first()
        val fallbackPalette = palettes.first()
        val key = "${SelahHelpers.buildCombinationKey(fallback.reference, fallbackScene, fallbackMotion, fallbackPalette)}_${System.currentTimeMillis() % 10000}"
        return ActiveWallpaperSnapshot(
            pairingId = "auto_${UUID.randomUUID().toString().take(8)}",
            combinationKey = key,
            verseReference = fallback.reference,
            verseText = fallback.text,
            translation = "KJV",
            tailoredNote = fallback.note,
            contextSummary = "$cycleContextPrefix · ${fallback.themeTag}",
            scene = fallbackScene,
            motion = fallbackMotion,
            palette = fallbackPalette,
            showReflection = showReflection,
            scheduleLabel = scheduleLabel,
            scheduledDate = SelahHelpers.todayIsoDate()
        )
    }
}
