package com.example.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AlignVerticalBottom
import androidx.compose.material.icons.rounded.AlignVerticalCenter
import androidx.compose.material.icons.rounded.AlignVerticalTop
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.ContrastBackingStyle
import com.example.data.model.DailyPairing
import com.example.data.model.MotionStyle
import com.example.data.model.VerseFontStyle
import com.example.data.model.VerseTextColor
import com.example.data.model.VerseVerticalAlignment
import com.example.data.model.WallpaperPalette
import com.example.data.model.WallpaperScene
import com.example.data.model.WallpaperStyleMatcher
import com.example.wallpaper.MovingWallpaperCanvas
import kotlin.math.roundToInt

/**
 * Shared scripture typography block used both on TodayScreen and inside the live
 * preview canvas of the Customization Studio so users see exact 1:1 styling.
 */
@Composable
fun StyledVerseContent(
    verseText: String,
    verseReference: String,
    translation: String,
    tailoredNote: String,
    scene: WallpaperScene,
    motion: MotionStyle,
    palette: WallpaperPalette,
    autoFontStyle: Boolean,
    fontStyle: VerseFontStyle,
    fontScale: Float,
    autoTextColor: Boolean,
    textColor: VerseTextColor,
    contrastBacking: ContrastBackingStyle,
    modifier: Modifier = Modifier,
    compactPreview: Boolean = false,
    showNote: Boolean = true
) {
    val clampedScale = fontScale.coerceIn(0.75f, 1.40f)
    val resolved = remember(
        scene,
        motion,
        palette,
        autoFontStyle,
        fontStyle,
        autoTextColor,
        textColor,
        contrastBacking
    ) {
        WallpaperStyleMatcher.resolve(
            scene = scene,
            motion = motion,
            palette = palette,
            autoFontStyle = autoFontStyle,
            manualFontStyle = fontStyle,
            autoTextColor = autoTextColor,
            manualTextColor = textColor,
            contrastBacking = contrastBacking
        )
    }

    val activeFontStyle = resolved.fontStyle
    val activeTextColor = resolved.textColor
    val fontFamily = remember(activeFontStyle) { activeFontStyle.toComposeFontFamily() }
    val fontWeight = if (activeFontStyle.isBold) FontWeight.Bold else FontWeight.Normal

    val fontFactor = when (activeFontStyle) {
        VerseFontStyle.SCRIPT -> 1.06f
        VerseFontStyle.SANS_SERIF, VerseFontStyle.MODERN_BOLD -> 0.86f
        VerseFontStyle.CLASSIC_DISPLAY -> 0.84f
        VerseFontStyle.SERIF -> 1.0f
    }

    val baseSp = if (compactPreview) {
        when {
            verseText.length > 160 -> 13f
            verseText.length > 100 -> 15f
            else -> 17f
        }
    } else {
        when {
            verseText.length > 180 -> 24f
            verseText.length > 110 -> 28f
            else -> 33f
        }
    }
    val finalVerseSize = (baseSp * fontFactor * clampedScale).sp
    val finalRefSize = ((if (compactPreview) 9.5f else 13f) * (0.90f + (clampedScale - 1f) * 0.30f)).sp
    val finalNoteSize = ((if (compactPreview) 10f else 14f) * (0.90f + (clampedScale - 1f) * 0.30f)).sp

    val refColor = resolved.referenceColor
    val noteColor = resolved.noteColor
    val ruleColor = resolved.ruleColor

    val textShadow = when (contrastBacking) {
        ContrastBackingStyle.SHADOW -> Shadow(
            color = resolved.shadowColor,
            offset = Offset(0f, if (compactPreview) 2f else 4f),
            blurRadius = if (compactPreview) 8f else 14f
        )
        ContrastBackingStyle.SOFT_SCRIM, ContrastBackingStyle.PILL_HALO -> Shadow(
            color = resolved.shadowColor.copy(alpha = 0.62f),
            offset = Offset(0f, 2f),
            blurRadius = 6f
        )
        ContrastBackingStyle.LIGHT_FROST, ContrastBackingStyle.NONE -> null
    }

    val containerModifier = when (contrastBacking) {
        ContrastBackingStyle.SOFT_SCRIM -> modifier
            .clip(RoundedCornerShape(if (compactPreview) 14.dp else 22.dp))
            .background(Color(0x94080C18))
            .border(
                width = 1.dp,
                color = palette.accentColor.copy(alpha = 0.36f),
                shape = RoundedCornerShape(if (compactPreview) 14.dp else 22.dp)
            )
            .padding(
                horizontal = if (compactPreview) 12.dp else 20.dp,
                vertical = if (compactPreview) 10.dp else 20.dp
            )

        ContrastBackingStyle.LIGHT_FROST -> modifier
            .clip(RoundedCornerShape(if (compactPreview) 14.dp else 22.dp))
            .background(Color(0xD8F7F2E8))
            .border(
                width = 1.dp,
                color = Color(0x73A08048),
                shape = RoundedCornerShape(if (compactPreview) 14.dp else 22.dp)
            )
            .padding(
                horizontal = if (compactPreview) 12.dp else 20.dp,
                vertical = if (compactPreview) 10.dp else 20.dp
            )

        ContrastBackingStyle.PILL_HALO -> modifier
            .clip(RoundedCornerShape(if (compactPreview) 16.dp else 28.dp))
            .background(
                Brush.radialGradient(
                    colors = listOf(
                        Color(0xA8060A14),
                        Color(0x62060A14),
                        Color.Transparent
                    )
                )
            )
            .padding(
                horizontal = if (compactPreview) 12.dp else 18.dp,
                vertical = if (compactPreview) 10.dp else 18.dp
            )

        ContrastBackingStyle.SHADOW, ContrastBackingStyle.NONE -> modifier.padding(
            horizontal = if (compactPreview) 10.dp else 8.dp,
            vertical = if (compactPreview) 6.dp else 8.dp
        )
    }

    Column(
        modifier = containerModifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Ornamental rule
        Box(
            modifier = Modifier
                .width(if (compactPreview) 32.dp else 54.dp)
                .height(1.5.dp)
                .background(
                    Brush.horizontalGradient(
                        listOf(Color.Transparent, ruleColor, Color.Transparent)
                    )
                )
        )

        Spacer(modifier = Modifier.height(if (compactPreview) 8.dp else 18.dp))

        Text(
            text = "\u201C$verseText\u201D",
            style = MaterialTheme.typography.displayMedium.copy(
                fontFamily = fontFamily,
                fontWeight = fontWeight,
                fontSize = finalVerseSize,
                lineHeight = finalVerseSize * 1.24f,
                shadow = textShadow
            ),
            color = activeTextColor.color,
            textAlign = TextAlign.Center,
            maxLines = if (compactPreview) 4 else Int.MAX_VALUE,
            overflow = TextOverflow.Ellipsis
        )

        Spacer(modifier = Modifier.height(if (compactPreview) 8.dp else 16.dp))

        Text(
            text = "${verseReference.uppercase()}  ·  $translation",
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = finalRefSize,
                letterSpacing = if (compactPreview) 1.0.sp else 1.6.sp,
                shadow = textShadow
            ),
            color = refColor,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        if (showNote && !compactPreview && tailoredNote.isNotBlank()) {
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = tailoredNote,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = finalNoteSize,
                    fontStyle = FontStyle.Italic,
                    shadow = textShadow
                ),
                color = noteColor,
                textAlign = TextAlign.Center,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 6.dp)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CanvasStudioSheet(
    active: DailyPairing,
    previewScene: WallpaperScene,
    previewMotion: MotionStyle,
    previewPalette: WallpaperPalette,
    previewAutoFontStyle: Boolean,
    previewFontStyle: VerseFontStyle,
    previewFontScale: Float,
    previewAutoTextColor: Boolean,
    previewTextColor: VerseTextColor,
    previewContrastBacking: ContrastBackingStyle,
    previewVerticalAlignment: VerseVerticalAlignment,
    onSceneChange: (WallpaperScene) -> Unit,
    onMotionChange: (MotionStyle) -> Unit,
    onPaletteChange: (WallpaperPalette) -> Unit,
    onAutoFontStyleChange: (Boolean) -> Unit,
    onFontStyleChange: (VerseFontStyle) -> Unit,
    onFontScaleChange: (Float) -> Unit,
    onAutoTextColorChange: (Boolean) -> Unit,
    onTextColorChange: (VerseTextColor) -> Unit,
    onContrastBackingChange: (ContrastBackingStyle) -> Unit,
    onVerticalAlignmentChange: (VerseVerticalAlignment) -> Unit,
    onApply: () -> Unit,
    onDismiss: () -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Typography & Layout, 1 = Canvas
    val resolvedPreview = remember(
        previewScene,
        previewMotion,
        previewPalette,
        previewAutoFontStyle,
        previewFontStyle,
        previewAutoTextColor,
        previewTextColor,
        previewContrastBacking
    ) {
        WallpaperStyleMatcher.resolve(
            scene = previewScene,
            motion = previewMotion,
            palette = previewPalette,
            autoFontStyle = previewAutoFontStyle,
            manualFontStyle = previewFontStyle,
            autoTextColor = previewAutoTextColor,
            manualTextColor = previewTextColor,
            contrastBacking = previewContrastBacking
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
        scrimColor = Color.Black.copy(alpha = 0.28f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "Wallpaper & Text Studio",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface
            )

            // Live Interactive Wallpaper Preview Card
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .border(
                        1.dp,
                        previewPalette.accentColor.copy(alpha = 0.4f),
                        RoundedCornerShape(20.dp)
                    )
                    .testTag("studio_live_preview_card")
            ) {
                MovingWallpaperCanvas(
                    scene = previewScene,
                    motion = previewMotion,
                    palette = previewPalette,
                    scrimIntensity = 0.54f
                )

                val previewAlignment = when (previewVerticalAlignment) {
                    VerseVerticalAlignment.TOP -> Alignment.TopCenter
                    VerseVerticalAlignment.CENTER -> Alignment.Center
                    VerseVerticalAlignment.BOTTOM -> Alignment.BottomCenter
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                    contentAlignment = previewAlignment
                ) {
                    StyledVerseContent(
                        verseText = active.verseText,
                        verseReference = active.verseReference,
                        translation = active.translation,
                        tailoredNote = active.tailoredNote,
                        scene = previewScene,
                        motion = previewMotion,
                        palette = previewPalette,
                        autoFontStyle = previewAutoFontStyle,
                        fontStyle = previewFontStyle,
                        fontScale = previewFontScale,
                        autoTextColor = previewAutoTextColor,
                        textColor = previewTextColor,
                        contrastBacking = previewContrastBacking,
                        compactPreview = true,
                        showNote = false
                    )
                }

                Surface(
                    shape = RoundedCornerShape(50),
                    color = Color.Black.copy(alpha = 0.45f),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp)
                ) {
                    Text(
                        text = "LIVE PREVIEW · ${previewVerticalAlignment.displayName.uppercase()}",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFFF5E6C8),
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                }
            }

            // Two-Section Switcher: Text & Layout vs Moving Canvas
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                    icon = {
                        Icon(
                            imageVector = Icons.Rounded.TextFields,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    modifier = Modifier.testTag("studio_tab_typography")
                ) {
                    Text("Text & Layout")
                }
                SegmentedButton(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                    icon = {
                        Icon(
                            imageVector = Icons.Rounded.Palette,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    modifier = Modifier.testTag("studio_tab_canvas")
                ) {
                    Text("Moving Canvas")
                }
            }

            if (selectedTab == 0) {
                // 1. Curated Font Selector with Auto / Match Wallpaper toggle
                AutoMatchHeaderRow(
                    title = "Font Style",
                    subtitle = if (previewAutoFontStyle) {
                        "Auto matched: ${resolvedPreview.fontStyle.displayName}"
                    } else {
                        "Manual: ${previewFontStyle.displayName}"
                    },
                    autoEnabled = previewAutoFontStyle,
                    onAutoToggle = onAutoFontStyleChange,
                    testTag = "auto_font_style_toggle"
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    VerseFontStyle.entries.forEach { font ->
                        val isManualSelected = !previewAutoFontStyle && previewFontStyle == font
                        val isAutoMatched = previewAutoFontStyle && resolvedPreview.fontStyle == font
                        val sampleFamily = remember(font) { font.toComposeFontFamily() }
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = when {
                                isManualSelected -> MaterialTheme.colorScheme.primary
                                isAutoMatched -> MaterialTheme.colorScheme.primaryContainer
                                else -> MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .then(
                                    if (isAutoMatched) {
                                        Modifier.border(
                                            1.5.dp,
                                            MaterialTheme.colorScheme.primary,
                                            RoundedCornerShape(14.dp)
                                        )
                                    } else {
                                        Modifier
                                    }
                                )
                                .clickable {
                                    onAutoFontStyleChange(false)
                                    onFontStyleChange(font)
                                }
                                .testTag("font_option_${font.name.lowercase()}")
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = "Aa",
                                    fontFamily = sampleFamily,
                                    fontWeight = if (font.isBold) FontWeight.Bold else FontWeight.Normal,
                                    fontSize = 20.sp,
                                    color = when {
                                        isManualSelected -> MaterialTheme.colorScheme.onPrimary
                                        isAutoMatched -> MaterialTheme.colorScheme.onPrimaryContainer
                                        else -> MaterialTheme.colorScheme.onSurface
                                    }
                                )
                                Text(
                                    text = font.displayName,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = when {
                                        isManualSelected -> MaterialTheme.colorScheme.onPrimary
                                        isAutoMatched -> MaterialTheme.colorScheme.onPrimaryContainer
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                        }
                    }
                }

                // 2. Font Size Slider (persisted & locked across random cycles)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Verse Size · ${(previewFontScale * 100f).roundToInt()}%",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = "Locked across all random verse cycles",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if ((previewFontScale * 100f).roundToInt() != 100) {
                        TextButton(onClick = { onFontScaleChange(1.0f) }) {
                            Text("Reset", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
                Slider(
                    value = previewFontScale,
                    onValueChange = { onFontScaleChange(it.coerceIn(0.75f, 1.40f)) },
                    valueRange = 0.75f..1.40f,
                    steps = 12,
                    colors = SliderDefaults.colors(
                        thumbColor = MaterialTheme.colorScheme.primary,
                        activeTrackColor = MaterialTheme.colorScheme.primary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("font_size_slider")
                )

                // 3. Text Color Swatches with Auto / Match Wallpaper toggle
                AutoMatchHeaderRow(
                    title = "Text Color",
                    subtitle = if (previewAutoTextColor) {
                        "Auto matched: ${resolvedPreview.textColor.displayName}"
                    } else {
                        "Manual: ${previewTextColor.displayName}"
                    },
                    autoEnabled = previewAutoTextColor,
                    onAutoToggle = onAutoTextColorChange,
                    testTag = "auto_text_color_toggle"
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    VerseTextColor.entries.forEach { colorPreset ->
                        val isManualSelected = !previewAutoTextColor && previewTextColor == colorPreset
                        val isAutoMatched = previewAutoTextColor && resolvedPreview.textColor == colorPreset
                        val highlighted = isManualSelected || isAutoMatched
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(colorPreset.color)
                                .border(
                                    width = if (highlighted) 3.dp else 1.dp,
                                    color = if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                    shape = CircleShape
                                )
                                .clickable {
                                    onAutoTextColorChange(false)
                                    onTextColorChange(colorPreset)
                                }
                                .testTag("text_color_${colorPreset.name.lowercase()}"),
                            contentAlignment = Alignment.Center
                        ) {
                            if (isManualSelected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = colorPreset.displayName,
                                    tint = if (colorPreset.isDarkInk) Color.White else Color(0xFF121826),
                                    modifier = Modifier.size(20.dp)
                                )
                            } else if (isAutoMatched) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = "Auto matched ${colorPreset.displayName}",
                                    tint = if (colorPreset.isDarkInk) Color.White else Color(0xFF121826),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }

                // 4. Contrast Backing / Drop Shadow Selector
                Text(
                    text = "Readability Backing",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ContrastBackingStyle.entries.forEach { backing ->
                        StudioPill(
                            label = backing.displayName,
                            selected = previewContrastBacking == backing,
                            onClick = { onContrastBackingChange(backing) },
                            modifier = Modifier.testTag("backing_option_${backing.name.lowercase()}")
                        )
                    }
                }

                // 5. Vertical Alignment Selector (Top / Center / Bottom — locked across cycles)
                Text(
                    text = "Vertical Placement",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = "Locked across all cycles so text never clashes with home screen icons or clock widgets.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    VerseVerticalAlignment.entries.forEach { alignOption ->
                        val selected = previewVerticalAlignment == alignOption
                        val icon = when (alignOption) {
                            VerseVerticalAlignment.TOP -> Icons.Rounded.AlignVerticalTop
                            VerseVerticalAlignment.CENTER -> Icons.Rounded.AlignVerticalCenter
                            VerseVerticalAlignment.BOTTOM -> Icons.Rounded.AlignVerticalBottom
                        }
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { onVerticalAlignmentChange(alignOption) }
                                .testTag("align_option_${alignOption.name.lowercase()}")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                                modifier = Modifier.fillMaxSize()
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = alignOption.displayName,
                                    tint = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = alignOption.displayName,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            } else {
                Text(
                    text = "Blend a fresh HD landscape, living motion layer, and atmosphere. Every saved visual combination remains unique.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Text("Landscape Backdrop", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    WallpaperScene.entries.forEach { scene ->
                        StudioPill(
                            label = scene.displayName,
                            selected = previewScene == scene,
                            onClick = { onSceneChange(scene) }
                        )
                    }
                }

                Text("Living Motion Layer", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MotionStyle.entries.forEach { motion ->
                        StudioPill(
                            label = motion.displayName,
                            selected = previewMotion == motion,
                            onClick = { onMotionChange(motion) }
                        )
                    }
                }

                Text("Color Atmosphere", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    WallpaperPalette.entries.forEach { palette ->
                        StudioPill(
                            label = palette.displayName,
                            selected = previewPalette == palette,
                            accentDot = palette.accentColor,
                            onClick = { onPaletteChange(palette) }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))
            Button(
                onClick = onApply,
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

@Composable
private fun AutoMatchHeaderRow(
    title: String,
    subtitle: String,
    autoEnabled: Boolean,
    onAutoToggle: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Surface(
            shape = RoundedCornerShape(50),
            color = if (autoEnabled) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            },
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .clickable { onAutoToggle(!autoEnabled) }
                .testTag(testTag)
        ) {
            Row(
                modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = if (autoEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = "Auto / Match",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (autoEnabled) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Switch(
                    checked = autoEnabled,
                    onCheckedChange = onAutoToggle,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                        checkedTrackColor = MaterialTheme.colorScheme.primary
                    )
                )
            }
        }
    }
}

@Composable
private fun StudioPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accentDot: Color? = null
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier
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
