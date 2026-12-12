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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.ContrastBackingStyle
import com.example.data.model.DailyPairing
import com.example.data.model.MotionStyle
import com.example.data.model.SelahHelpers
import com.example.data.model.VerseFontStyle
import com.example.data.model.VerseTextColor
import com.example.data.model.VerseVerticalAlignment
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
    onSaveCanvasAndTypography: (
        WallpaperScene,
        MotionStyle,
        WallpaperPalette,
        VerseFontStyle,
        Boolean,
        Float,
        VerseTextColor,
        Boolean,
        ContrastBackingStyle,
        VerseVerticalAlignment
    ) -> Unit,
    onNavigateToSchedule: () -> Unit,
    onDismissError: () -> Unit
) {
    val context = LocalContext.current
    val active = uiState.activePairing
    val settings = uiState.settings

    var showCustomizer by remember { mutableStateOf(false) }
    var showReflectionSheet by remember { mutableStateOf(false) }

    var previewScene by remember(active?.id) { mutableStateOf(active?.scene ?: WallpaperScene.GOLDEN_VALLEY) }
    var previewMotion by remember(active?.id) { mutableStateOf(active?.motion ?: MotionStyle.GOLDEN_MOTES) }
    var previewPalette by remember(active?.id) { mutableStateOf(active?.palette ?: WallpaperPalette.DAWN_GOLD) }
    var previewAutoFontStyle by remember(settings.autoFontStyle) { mutableStateOf(settings.autoFontStyle) }
    var previewFontStyle by remember(settings.fontStyle) { mutableStateOf(settings.fontStyleEnum) }
    var previewFontScale by remember(settings.fontScale) { mutableFloatStateOf(settings.fontScaleClamped) }
    var previewAutoTextColor by remember(settings.autoTextColor) { mutableStateOf(settings.autoTextColor) }
    var previewTextColor by remember(settings.textColorId) { mutableStateOf(settings.textColorEnum) }
    var previewContrastBacking by remember(settings.contrastBacking) { mutableStateOf(settings.contrastBackingEnum) }
    var previewVerticalAlignment by remember(settings.verticalAlignment) { mutableStateOf(settings.verticalAlignmentEnum) }

    val displayScene = if (showCustomizer) previewScene else (active?.scene ?: WallpaperScene.GOLDEN_VALLEY)
    val displayMotion = if (showCustomizer) previewMotion else (active?.motion ?: MotionStyle.GOLDEN_MOTES)
    val displayPalette = if (showCustomizer) previewPalette else (active?.palette ?: WallpaperPalette.DAWN_GOLD)
    val displayAutoFontStyle = if (showCustomizer) previewAutoFontStyle else settings.autoFontStyle
    val displayFontStyle = if (showCustomizer) previewFontStyle else settings.fontStyleEnum
    val displayFontScale = if (showCustomizer) previewFontScale else settings.fontScaleClamped
    val displayAutoTextColor = if (showCustomizer) previewAutoTextColor else settings.autoTextColor
    val displayTextColor = if (showCustomizer) previewTextColor else settings.textColorEnum
    val displayContrastBacking = if (showCustomizer) previewContrastBacking else settings.contrastBackingEnum
    val displayVerticalAlignment = if (showCustomizer) previewVerticalAlignment else settings.verticalAlignmentEnum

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
                            contentDescription = "Cycling schedule",
                            tint = displayPalette.accentColor,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = settings.formattedScheduleBadge(),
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

            // Scripture Sanctuary — mirrors live wallpaper vertical alignment & typography
            val sanctuaryAlignment = if (active == null) {
                Alignment.Center
            } else {
                when (displayVerticalAlignment) {
                    VerseVerticalAlignment.TOP -> Alignment.TopCenter
                    VerseVerticalAlignment.CENTER -> Alignment.Center
                    VerseVerticalAlignment.BOTTOM -> Alignment.BottomCenter
                }
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .widthIn(max = 580.dp)
                    .padding(vertical = 8.dp),
                contentAlignment = sanctuaryAlignment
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
                            .verticalScroll(rememberScrollState())
                            .clip(MaterialTheme.shapes.extraLarge)
                            .clickable { showReflectionSheet = true }
                            .padding(horizontal = 8.dp, vertical = 12.dp)
                            .testTag("today_verse_block"),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        if (active.contextSummary.isNotBlank()) {
                            val pillBg = if (displayPalette.isBright) {
                                Color(0xB813223D)
                            } else {
                                displayPalette.accentColor.copy(alpha = 0.16f)
                            }
                            val pillText = if (displayPalette.isBright) {
                                Color(0xFFFAF6EE)
                            } else {
                                displayPalette.accentColor
                            }
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = pillBg,
                                modifier = Modifier.border(
                                    1.dp,
                                    displayPalette.accentColor.copy(alpha = 0.38f),
                                    RoundedCornerShape(50)
                                )
                            ) {
                                Text(
                                    text = active.contextSummary.uppercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = pillText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                                )
                            }
                            Spacer(modifier = Modifier.height(14.dp))
                        }

                        StyledVerseContent(
                            verseText = active.verseText,
                            verseReference = active.verseReference,
                            translation = active.translation,
                            tailoredNote = active.tailoredNote,
                            scene = displayScene,
                            motion = displayMotion,
                            palette = displayPalette,
                            autoFontStyle = displayAutoFontStyle,
                            fontStyle = displayFontStyle,
                            fontScale = displayFontScale,
                            autoTextColor = displayAutoTextColor,
                            textColor = displayTextColor,
                            contrastBacking = displayContrastBacking,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Spacer(modifier = Modifier.height(16.dp))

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
                                    previewAutoFontStyle = settings.autoFontStyle
                                    previewFontStyle = settings.fontStyleEnum
                                    previewFontScale = settings.fontScaleClamped
                                    previewAutoTextColor = settings.autoTextColor
                                    previewTextColor = settings.textColorEnum
                                    previewContrastBacking = settings.contrastBackingEnum
                                    previewVerticalAlignment = settings.verticalAlignmentEnum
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
                                    contentDescription = "Customize wallpaper and text",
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

    // Wallpaper & Text Customization Studio (live preview inside sheet & behind on canvas)
    if (showCustomizer && active != null) {
        CanvasStudioSheet(
            active = active,
            previewScene = previewScene,
            previewMotion = previewMotion,
            previewPalette = previewPalette,
            previewAutoFontStyle = previewAutoFontStyle,
            previewFontStyle = previewFontStyle,
            previewFontScale = previewFontScale,
            previewAutoTextColor = previewAutoTextColor,
            previewTextColor = previewTextColor,
            previewContrastBacking = previewContrastBacking,
            previewVerticalAlignment = previewVerticalAlignment,
            onSceneChange = { previewScene = it },
            onMotionChange = { previewMotion = it },
            onPaletteChange = { previewPalette = it },
            onAutoFontStyleChange = { previewAutoFontStyle = it },
            onFontStyleChange = { previewFontStyle = it },
            onFontScaleChange = { previewFontScale = it },
            onAutoTextColorChange = { previewAutoTextColor = it },
            onTextColorChange = { previewTextColor = it },
            onContrastBackingChange = { previewContrastBacking = it },
            onVerticalAlignmentChange = { previewVerticalAlignment = it },
            onApply = {
                onSaveCanvasAndTypography(
                    previewScene,
                    previewMotion,
                    previewPalette,
                    previewFontStyle,
                    previewAutoFontStyle,
                    previewFontScale,
                    previewTextColor,
                    previewAutoTextColor,
                    previewContrastBacking,
                    previewVerticalAlignment
                )
                showCustomizer = false
            },
            onDismiss = { showCustomizer = false }
        )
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
