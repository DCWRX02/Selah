package com.example.share

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

/**
 * Lightweight, cancellable Material 3 progress dialog displayed while Rheme renders
 * an archived verse + moving wallpaper combination into a shareable animated GIF.
 *
 * Displays a live static preview frame (rendered with the exact crop, dynamic text scaling,
 * contrast backing, and "RHEME" watermark of frame 0), a compact 9:16 Story vs. 1:1 Square
 * segmented toggle that smoothly resizes the preview and restarts rendering, and encoding progress.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareArchiveGifDialog(
    verseReference: String,
    aspectRatio: GifAspectRatio,
    progress: GifRenderProgress,
    onSelectAspectRatio: (GifAspectRatio) -> Unit,
    onCancel: () -> Unit
) {
    val activePreviewBitmap = progress.previewBitmap?.takeUnless { it.isRecycled }
    val previewImageBitmap = remember(activePreviewBitmap) {
        activePreviewBitmap?.asImageBitmap()
    }

    // Recycle any replaced preview bitmap cleanly on aspect-ratio switch or dialog dismissal
    DisposableEffect(activePreviewBitmap) {
        onDispose {
            activePreviewBitmap?.let { bmp ->
                if (!bmp.isRecycled) {
                    bmp.recycle()
                }
            }
        }
    }

    val targetRatio = aspectRatio.width.toFloat() / aspectRatio.height.toFloat()
    val animatedRatio by animateFloatAsState(
        targetValue = targetRatio,
        animationSpec = tween(durationMillis = 220),
        label = "share_preview_aspect_ratio"
    )

    AlertDialog(
        onDismissRequest = onCancel,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
                Text(
                    text = "Creating your moving verse...",
                    style = MaterialTheme.typography.titleMedium
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Live static preview frame bounded cleanly so dialog never overflows small screens
                BoxWithConstraints(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    val maxPreviewHeight = 250.dp
                    val safeRatio = animatedRatio.coerceIn(0.5f, 1.2f)
                    val previewHeight = minOf(maxPreviewHeight, maxWidth / safeRatio)
                    val previewWidth = previewHeight * safeRatio
                    val previewShape = RoundedCornerShape(12.dp)

                    Surface(
                        shape = previewShape,
                        shadowElevation = 4.dp,
                        border = BorderStroke(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
                        ),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .width(previewWidth)
                            .height(previewHeight)
                            .testTag("share_gif_preview_frame")
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(previewShape)
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                            contentAlignment = Alignment.Center
                        ) {
                            if (previewImageBitmap != null) {
                                Image(
                                    bitmap = previewImageBitmap,
                                    contentDescription = "Preview of exported ${aspectRatio.shortLabel} moving verse",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .testTag("share_gif_preview_image")
                                )
                            } else {
                                CircularProgressIndicator(
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(24.dp),
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }

                if (verseReference.isNotBlank()) {
                    Text(
                        text = "$verseReference · ${aspectRatio.dimensionsLabel}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                SingleChoiceSegmentedButtonRow(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val ratios = GifAspectRatio.entries
                    ratios.forEachIndexed { index, option ->
                        val selected = option == aspectRatio
                        val tag = if (option == GifAspectRatio.STORY_9_16) {
                            "share_aspect_story_button"
                        } else {
                            "share_aspect_square_button"
                        }
                        SegmentedButton(
                            selected = selected,
                            onClick = {
                                if (!selected) {
                                    onSelectAspectRatio(option)
                                }
                            },
                            shape = SegmentedButtonDefaults.itemShape(
                                index = index,
                                count = ratios.size
                            ),
                            modifier = Modifier.testTag(tag),
                            label = {
                                Text(
                                    text = option.shortLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1
                                )
                            }
                        )
                    }
                }

                LinearProgressIndicator(
                    progress = { progress.fraction.coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = progress.stageLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "${(progress.fraction.coerceIn(0f, 1f) * 100).toInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                onClick = onCancel,
                modifier = Modifier.testTag("cancel_share_gif_button")
            ) {
                Text("Cancel")
            }
        }
    )
}
