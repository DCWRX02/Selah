package com.example.ui

import androidx.compose.foundation.Image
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.model.DailyPairing
import com.example.data.model.SelahHelpers
import com.example.share.ArchiveGifShareHelper
import com.example.share.GifAspectRatio
import com.example.share.GifRenderProgress
import com.example.share.ShareArchiveGifDialog
import com.example.share.ShareGifOutcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale

@Composable
fun ArchiveScreen(
    uiState: SelahUiState,
    contentBottomPadding: PaddingValues,
    onActivatePairing: (DailyPairing) -> Unit,
    onToggleFavorite: (DailyPairing) -> Unit,
    onDeletePairing: (DailyPairing) -> Unit,
    onShowSnackbar: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showSavedOnly by remember { mutableStateOf(false) }

    // Isolated share-as-GIF state (does not touch ViewModel or archive persistence)
    var sharingPairing by remember { mutableStateOf<DailyPairing?>(null) }
    var shareAspectRatio by remember { mutableStateOf(GifAspectRatio.STORY_9_16) }
    var shareProgress by remember {
        mutableStateOf(GifRenderProgress(0f, "Preparing moving canvas..."))
    }
    var readyGifFile by remember { mutableStateOf<File?>(null) }
    var isSavingGif by remember { mutableStateOf(false) }
    var isGifSaved by remember { mutableStateOf(false) }
    var shareJob by remember { mutableStateOf<Job?>(null) }
    var shareGeneration by remember { mutableStateOf(0) }

    DisposableEffect(Unit) {
        onDispose { shareJob?.cancel() }
    }

    fun dismissShareDialog() {
        shareGeneration += 1
        shareJob?.cancel()
        shareJob = null
        readyGifFile = null
        isSavingGif = false
        isGifSaved = false
        sharingPairing = null
    }

    fun startShareAsGif(
        pairing: DailyPairing,
        aspectRatio: GifAspectRatio = shareAspectRatio
    ) {
        val currentGen = shareGeneration + 1
        shareGeneration = currentGen
        shareJob?.cancel()
        shareAspectRatio = aspectRatio
        sharingPairing = pairing
        readyGifFile = null
        isSavingGif = false
        isGifSaved = false
        shareProgress = GifRenderProgress(0.02f, "Preparing ${aspectRatio.shortLabel}...")
        shareJob = scope.launch {
            try {
                val gifFile = ArchiveGifShareHelper.generateAnimatedGifFile(
                    context = context,
                    pairing = pairing,
                    settings = uiState.settings,
                    aspectRatio = aspectRatio,
                    onProgress = { progress ->
                        scope.launch(Dispatchers.Main.immediate) {
                            if (shareGeneration == currentGen) {
                                shareProgress = progress
                            }
                        }
                    }
                )
                withContext(Dispatchers.Main) {
                    if (shareGeneration != currentGen) return@withContext
                    readyGifFile = gifFile
                    shareProgress = shareProgress.copy(
                        fraction = 1f,
                        stageLabel = "Ready to share"
                    )
                }
            } catch (_: CancellationException) {
                // User cancelled or switched aspect ratio smoothly
                if (shareGeneration == currentGen) {
                    sharingPairing = null
                }
            } catch (_: Exception) {
                if (shareGeneration == currentGen) {
                    sharingPairing = null
                    onShowSnackbar("Could not create moving GIF right now. Please try again.")
                }
            } finally {
                if (shareGeneration == currentGen) {
                    shareJob = null
                }
            }
        }
    }

    fun saveReadyGif() {
        val file = readyGifFile ?: return
        if (isSavingGif) return
        val currentGen = shareGeneration
        isSavingGif = true
        scope.launch {
            try {
                ArchiveGifShareHelper.saveGifToDownloads(
                    context = context,
                    cachedGifFile = file
                )
                withContext(Dispatchers.Main) {
                    if (shareGeneration == currentGen) {
                        isSavingGif = false
                        isGifSaved = true
                        onShowSnackbar("GIF saved to Gallery & Downloads!")
                    }
                }
            } catch (_: Exception) {
                withContext(Dispatchers.Main) {
                    if (shareGeneration == currentGen) {
                        isSavingGif = false
                        onShowSnackbar("Could not save GIF right now. Please try again.")
                    }
                }
            }
        }
    }

    fun launchReadyGifShare(pairing: DailyPairing) {
        val file = readyGifFile ?: return
        val outcome = ArchiveGifShareHelper.shareOrSaveFallback(
            context = context,
            gifFile = file,
            pairing = pairing
        )
        dismissShareDialog()
        if (outcome is ShareGifOutcome.SavedFallback) {
            onShowSnackbar("GIF saved to Gallery & Downloads!")
        }
    }

    val visiblePairings = remember(uiState.pairings, showSavedOnly) {
        if (showSavedOnly) uiState.pairings.filter { it.favorite } else uiState.pairings
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
                .statusBarsPadding(),
            contentPadding = PaddingValues(
                start = 20.dp,
                end = 20.dp,
                top = 18.dp,
                bottom = contentBottomPadding.calculateBottomPadding() + 28.dp
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "NON-REPEATING VAULT",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "Scripture Archive",
                        style = MaterialTheme.typography.displayMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Verified,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(16.dp)
                        )
                        val shownTotal = maxOf(uiState.shownVerseCount, uiState.pairings.size)
                        val totalBible = String.format(Locale.US, "%,d", uiState.totalBibleVerses)
                        Text(
                            text = "$shownTotal of $totalBible Bible verses shown · 0 repeats",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        FilterChip(
                            selected = !showSavedOnly,
                            onClick = { showSavedOnly = false },
                            label = { Text("All (${uiState.pairings.size})") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primary,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            modifier = Modifier.testTag("archive_filter_all")
                        )
                        val favCount = uiState.pairings.count { it.favorite }
                        FilterChip(
                            selected = showSavedOnly,
                            onClick = { showSavedOnly = true },
                            label = { Text("Saved ($favCount)") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primary,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            modifier = Modifier.testTag("archive_filter_saved")
                        )
                    }
                }
            }

            if (visiblePairings.isEmpty()) {
                item {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp)
                            .border(
                                1.dp,
                                MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                                MaterialTheme.shapes.large
                            )
                    ) {
                        Column(
                            modifier = Modifier.padding(28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(34.dp)
                            )
                            Text(
                                text = if (showSavedOnly) "No saved pairings yet" else "Your archive is just beginning",
                                style = MaterialTheme.typography.headlineSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (showSavedOnly) {
                                    "Bookmark any moving wallpaper pairing to keep it close."
                                } else {
                                    "Each day’s unique wallpaper and Bible verse will be preserved here so combinations never repeat."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(items = visiblePairings, key = { it.id.ifBlank { it.combinationKey } }) { pairing ->
                    ArchivePairingCard(
                        pairing = pairing,
                        onActivate = { onActivatePairing(pairing) },
                        onShare = { startShareAsGif(pairing) },
                        onToggleFavorite = { onToggleFavorite(pairing) },
                        onDelete = { onDeletePairing(pairing) }
                    )
                }
            }
        }
    }

    val activeShare = sharingPairing
    if (activeShare != null) {
        ShareArchiveGifDialog(
            verseReference = activeShare.verseReference,
            aspectRatio = shareAspectRatio,
            progress = shareProgress,
            isReady = readyGifFile != null,
            isSaving = isSavingGif,
            isSaved = isGifSaved,
            onSelectAspectRatio = { newRatio ->
                startShareAsGif(activeShare, newRatio)
            },
            onSave = { saveReadyGif() },
            onShare = { launchReadyGifShare(activeShare) },
            onCancel = { dismissShareDialog() }
        )
    }
}

@Composable
private fun ArchivePairingCard(
    pairing: DailyPairing,
    onActivate: () -> Unit,
    onShare: () -> Unit,
    onToggleFavorite: () -> Unit,
    onDelete: () -> Unit
) {
    val context = LocalContext.current
    val palette = pairing.palette
    val drawableRes = pairing.scene.drawableRes

    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .border(
                width = if (pairing.active) 1.5.dp else 1.dp,
                color = if (pairing.active) palette.accentColor else MaterialTheme.colorScheme.outline.copy(alpha = 0.55f),
                shape = MaterialTheme.shapes.large
            )
            .clickable(onClick = onActivate)
            .testTag("archive_pairing_card_${pairing.id}")
    ) {
        Box {
            if (drawableRes != null) {
                Image(
                    painter = painterResource(id = drawableRes),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alpha = 0.24f,
                    modifier = Modifier.matchParentSize()
                )
            }
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                palette.topColor.copy(alpha = 0.72f),
                                palette.bottomColor.copy(alpha = 0.92f)
                            )
                        )
                    )
            )

            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "${pairing.verseReference} · ${pairing.translation}",
                            style = MaterialTheme.typography.titleMedium,
                            color = palette.accentColor
                        )
                        if (pairing.active) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = palette.accentColor.copy(alpha = 0.2f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = null,
                                        tint = palette.accentColor,
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = "Active",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.accentColor
                                    )
                                }
                            }
                        }
                    }

                    val timestampLabel = remember(pairing.createdAt, pairing.scheduledDate) {
                        val date = pairing.createdAt?.toDate()
                        if (date != null) {
                            SimpleDateFormat("MMM d · h:mm a", Locale.US).format(date)
                        } else {
                            pairing.scheduledDate
                        }
                    }
                    if (timestampLabel.isNotBlank()) {
                        Text(
                            text = timestampLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Text(
                    text = "\u201C${pairing.verseText}\u201D",
                    style = MaterialTheme.typography.headlineSmall,
                    color = Color(0xFFFAF6EE),
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
                )

                if (pairing.tailoredNote.isNotBlank()) {
                    Text(
                        text = pairing.tailoredNote,
                        style = MaterialTheme.typography.bodySmall.copy(fontStyle = FontStyle.Italic),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Text(
                    text = "${pairing.scene.displayName} · ${pairing.motion.displayName}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (!pairing.active) {
                            TextButton(
                                onClick = onActivate,
                                contentPadding = PaddingValues(horizontal = 8.dp)
                            ) {
                                Text("Set Active", color = palette.accentColor)
                            }
                        }
                        TextButton(
                            onClick = {
                                SelahHelpers.openVerseInGoogleSearch(
                                    context,
                                    pairing.verseReference,
                                    pairing.translation
                                )
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = null,
                                tint = palette.accentColor,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Read in Context", color = palette.accentColor)
                        }
                    }

                    Row {
                        IconButton(
                            onClick = onShare,
                            modifier = Modifier.testTag("archive_share_button_${pairing.id.ifBlank { pairing.combinationKey }}")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Share,
                                contentDescription = "Share animated GIF",
                                tint = palette.accentColor
                            )
                        }
                        IconButton(onClick = onToggleFavorite) {
                            Icon(
                                imageVector = if (pairing.favorite) Icons.Rounded.Bookmark else Icons.Outlined.BookmarkBorder,
                                contentDescription = if (pairing.favorite) "Remove bookmark" else "Save bookmark",
                                tint = if (pairing.favorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (!pairing.active) {
                            IconButton(onClick = onDelete) {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteOutline,
                                    contentDescription = "Delete pairing",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
