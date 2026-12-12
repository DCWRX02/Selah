package com.example.ui

import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.model.DailyPairing
import com.example.data.model.MotionStyle
import com.example.data.model.SelahHelpers
import com.example.data.model.WallpaperPalette
import com.example.data.model.WallpaperScene
import com.example.wallpaper.MovingWallpaperCanvas
import com.example.wallpaper.SelahWallpaperService

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TodayScreen(
    uiState: SelahUiState,
    contentBottomPadding: PaddingValues,
    onCraftNewPairing: () -> Unit,
    onToggleFavorite: (DailyPairing) -> Unit,
    onSaveVisuals: (WallpaperScene, MotionStyle, WallpaperPalette) -> Unit,
    onNavigateToSchedule: () -> Unit,
    onDismissError: () -> Unit
) {
    val context = LocalContext.current
    val active = uiState.activePairing

    var showCustomizer by remember { mutableStateOf(false) }
    var showReflectionSheet by remember { mutableStateOf(false) }

    var previewScene by remember(active?.id) { mutableStateOf(active?.scene ?: WallpaperScene.GOLDEN_VALLEY) }
    var previewMotion by remember(active?.id) { mutableStateOf(active?.motion ?: MotionStyle.GOLDEN_MOTES) }
    var previewPalette by remember(active?.id) { mutableStateOf(active?.palette ?: WallpaperPalette.DAWN_GOLD) }

    val displayScene = if (showCustomizer) previewScene else (active?.scene ?: WallpaperScene.GOLDEN_VALLEY)
    val displayMotion = if (showCustomizer) previewMotion else (active?.motion ?: MotionStyle.GOLDEN_MOTES)
    val displayPalette = if (showCustomizer) previewPalette else (active?.palette ?: WallpaperPalette.DAWN_GOLD)

    Box(modifier = Modifier.fillMaxSize()) {
        // Full-bleed HD Moving Wallpaper Live Preview
        MovingWallpaperCanvas(
            scene = displayScene,
            motion = displayMotion,
            palette = displayPalette,
            scrimIntensity = 0.54f
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(bottom = contentBottomPadding.calculateBottomPadding())
                .padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Top editorial status pills
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.58f),
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .border(
                            1.dp,
                            displayPalette.accentColor.copy(alpha = 0.35f),
                            RoundedCornerShape(50)
                        )
                        .clickable(onClick = onNavigateToSchedule)
                        .testTag("today_schedule_pill")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Schedule,
                            contentDescription = "Daily schedule",
                            tint = displayPalette.accentColor,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (uiState.settings.autoRotateEnabled) {
                                "Daily · ${uiState.settings.formattedScheduleTime()}"
                            } else {
                                "Manual Rotation"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.58f),
                    modifier = Modifier.border(
                        1.dp,
                        Color.White.copy(alpha = 0.14f),
                        RoundedCornerShape(50)
                    )
                ) {
                    Text(
                        text = "${uiState.pairings.size} Unique · 0 Repeats",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }

            // Transparent Error Banner (surfaces real Gemini / Firestore errors)
            AnimatedVisibility(
                visible = uiState.errorMessage != null,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.92f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 560.dp)
                        .padding(top = 12.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = uiState.errorMessage.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = {
                            onDismissError()
                            onCraftNewPairing()
                        }) {
                            Text("Retry", color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }

            // Center Scripture Sanctuary — Long-press opens Google Search in context!
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .widthIn(max = 580.dp),
                contentAlignment = Alignment.Center
            ) {
                if (active == null && (uiState.isLoadingInitial || uiState.isCrafting)) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        CircularProgressIndicator(
                            color = MaterialTheme.colorScheme.primary,
                            strokeWidth = 2.5.dp
                        )
                        Text(
                            text = "Crafting today’s moving scripture…",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = "Selecting an unrepeated Bible verse and HD motion landscape for your season",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                } else if (active == null) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Text(
                            text = "Ready for your first pairing",
                            style = MaterialTheme.typography.headlineLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = "Tap below to craft a personalized HD moving wallpaper and Bible verse.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        Button(
                            onClick = onCraftNewPairing,
                            modifier = Modifier.testTag("empty_craft_button")
                        ) {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(id = R.string.craft_fresh_pairing))
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.extraLarge)
                            .clickable { showReflectionSheet = true }
                            .padding(horizontal = 16.dp, vertical = 22.dp)
                            .testTag("today_verse_block"),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        if (active.contextSummary.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = displayPalette.accentColor.copy(alpha = 0.16f),
                                modifier = Modifier.border(
                                    1.dp,
                                    displayPalette.accentColor.copy(alpha = 0.38f),
                                    RoundedCornerShape(50)
                                )
                            ) {
                                Text(
                                    text = active.contextSummary.uppercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = displayPalette.accentColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                                )
                            }
                            Spacer(modifier = Modifier.height(18.dp))
                        }

                        // Ornamental antique-gold divider
                        Box(
                            modifier = Modifier
                                .width(54.dp)
                                .height(1.5.dp)
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(
                                            Color.Transparent,
                                            displayPalette.accentColor,
                                            Color.Transparent
                                        )
                                    )
                                )
                        )

                        Spacer(modifier = Modifier.height(22.dp))

                        val dynamicSize = when {
                            active.verseText.length > 180 -> 24.sp
                            active.verseText.length > 110 -> 28.sp
                            else -> 33.sp
                        }
                        Text(
                            text = "\u201C${active.verseText}\u201D",
                            style = MaterialTheme.typography.displayMedium.copy(
                                fontSize = dynamicSize,
                                lineHeight = dynamicSize * 1.24f
                            ),
                            color = Color(0xFFFAF6EE),
                            textAlign = TextAlign.Center
                        )

                        Spacer(modifier = Modifier.height(20.dp))

                        Text(
                            text = "${active.verseReference.uppercase()}  ·  ${active.translation}",
                            style = MaterialTheme.typography.labelLarge.copy(letterSpacing = 1.6.sp),
                            color = displayPalette.accentColor,
                            textAlign = TextAlign.Center
                        )

                        if (active.tailoredNote.isNotBlank()) {
                            Spacer(modifier = Modifier.height(14.dp))
                            Text(
                                text = active.tailoredNote,
                                style = MaterialTheme.typography.bodyMedium.copy(fontStyle = FontStyle.Italic),
                                color = Color(0xFFE7DFD0).copy(alpha = 0.88f),
                                textAlign = TextAlign.Center,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 8.dp)
                            )
                        }

                        Spacer(modifier = Modifier.height(18.dp))

                        // Direct tappable Read in Context action pill
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = Color.Black.copy(alpha = 0.34f),
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .border(
                                    1.dp,
                                    displayPalette.accentColor.copy(alpha = 0.4f),
                                    RoundedCornerShape(50)
                                )
                                .clickable {
                                    SelahHelpers.openVerseInGoogleSearch(
                                        context,
                                        active.verseReference,
                                        active.translation
                                    )
                                }
                                .testTag("today_read_in_context_pill")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Search,
                                    contentDescription = null,
                                    tint = displayPalette.accentColor,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(id = R.string.read_in_context),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color(0xFFF6EFE1)
                                )
                            }
                        }
                    }
                }
            }

            // Bottom Frosted Editorial Control Dock
            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 580.dp)
                    .border(
                        width = 1.dp,
                        color = displayPalette.accentColor.copy(alpha = 0.24f),
                        shape = MaterialTheme.shapes.extraLarge
                    )
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = onCraftNewPairing,
                            enabled = !uiState.isCrafting,
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("craft_new_pairing_button")
                        ) {
                            if (uiState.isCrafting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    strokeWidth = 2.dp
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Crafting…", style = MaterialTheme.typography.labelLarge)
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = stringResource(id = R.string.craft_fresh_pairing),
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        if (active != null) {
                            IconButton(
                                onClick = { onToggleFavorite(active) },
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.7f))
                                    .testTag("today_bookmark_button")
                            ) {
                                Icon(
                                    imageVector = if (active.favorite) Icons.Rounded.Bookmark else Icons.Outlined.BookmarkBorder,
                                    contentDescription = if (active.favorite) "Remove bookmark" else "Bookmark pairing",
                                    tint = if (active.favorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                )
                            }

                            IconButton(
                                onClick = {
                                    previewScene = active.scene
                                    previewMotion = active.motion
                                    previewPalette = active.palette
                                    showCustomizer = true
                                },
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.7f))
                                    .testTag("today_customize_visuals_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Palette,
                                    contentDescription = "Customize moving wallpaper",
                                    tint = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilledTonalButton(
                            onClick = { launchLiveWallpaperPicker(context) },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("set_live_wallpaper_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Wallpaper,
                                contentDescription = null,
                                modifier = Modifier.size(17.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(id = R.string.set_live_wallpaper),
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1
                            )
                        }

                        if (active != null) {
                            FilledTonalButton(
                                onClick = {
                                    SelahHelpers.openVerseInGoogleSearch(
                                        context,
                                        active.verseReference,
                                        active.translation
                                    )
                                },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("read_in_context_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Search,
                                    contentDescription = null,
                                    modifier = Modifier.size(17.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(id = R.string.read_in_context),
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Visual Customizer Bottom Sheet (live previews directly behind the sheet!)
    if (showCustomizer && active != null) {
        ModalBottomSheet(
            onDismissRequest = { showCustomizer = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    text = "HD Moving Canvas Studio",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Blend a fresh HD landscape, living motion layer, and atmosphere. Every saved combination remains unique.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Text("Landscape Backdrop", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    WallpaperScene.entries.forEach { scene ->
                        val selected = previewScene == scene
                        SelectablePill(
                            label = scene.displayName,
                            selected = selected,
                            onClick = { previewScene = scene }
                        )
                    }
                }

                Text("Living Motion Layer", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MotionStyle.entries.forEach { motion ->
                        val selected = previewMotion == motion
                        SelectablePill(
                            label = motion.displayName,
                            selected = selected,
                            onClick = { previewMotion = motion }
                        )
                    }
                }

                Text("Color Atmosphere", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    WallpaperPalette.entries.forEach { palette ->
                        val selected = previewPalette == palette
                        SelectablePill(
                            label = palette.displayName,
                            selected = selected,
                            accentDot = palette.accentColor,
                            onClick = { previewPalette = palette }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))
                Button(
                    onClick = {
                        onSaveVisuals(previewScene, previewMotion, previewPalette)
                        showCustomizer = false
                    },
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("apply_custom_visuals_button")
                ) {
                    Text("Apply to Live Wallpaper & Widget", style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }

    // Reflection & Scripture Context Sheet
    if (showReflectionSheet && active != null) {
        ModalBottomSheet(
            onDismissRequest = { showReflectionSheet = false },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .padding(bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = "${active.verseReference} · ${active.translation}",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "\u201C${active.verseText}\u201D",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (active.tailoredNote.isNotBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                text = "WHY THIS VERSE TODAY",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = active.tailoredNote,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
                Text(
                    text = "Canvas: ${active.scene.displayName} · ${active.motion.displayName} · ${active.palette.displayName}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(
                    onClick = {
                        showReflectionSheet = false
                        SelahHelpers.openVerseInGoogleSearch(context, active.verseReference, active.translation)
                    },
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("sheet_google_search_button")
                ) {
                    Icon(Icons.Rounded.Search, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Read Full Chapter on Google", style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

@Composable
private fun SelectablePill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    accentDot: Color? = null
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (accentDot != null) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(accentDot)
                )
                Spacer(modifier = Modifier.width(8.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

fun launchLiveWallpaperPicker(context: Context) {
    val specificIntent = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).apply {
        putExtra(
            WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
            ComponentName(context, SelahWallpaperService::class.java)
        )
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    val launched = runCatching {
        context.startActivity(specificIntent)
        true
    }.getOrDefault(false)

    if (!launched) {
        val fallbackIntent = Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(fallbackIntent) }
    }
}
