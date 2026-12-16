package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CollectionsBookmark
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CollectionsBookmark
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.R
import com.example.auth.signOutUser
import com.example.data.firebase.SelahAiService
import com.example.data.firebase.SelahFirestoreRepository
import com.example.data.local.ActiveWallpaperStore
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.launch

enum class SelahTab(
    val routeId: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    TODAY("today", R.string.tab_today, Icons.Rounded.AutoAwesome, Icons.Outlined.AutoAwesome),
    TAILOR("tailor", R.string.tab_tailor, Icons.Rounded.Tune, Icons.Outlined.Tune),
    ARCHIVE("archive", R.string.tab_archive, Icons.Rounded.CollectionsBookmark, Icons.Outlined.CollectionsBookmark)
}

@Composable
fun SelahAuthenticatedApp(
    currentUserId: String,
    userDisplayName: String,
    userEmail: String?,
    onSignedOut: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val viewModel: SelahViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                SelahViewModel(
                    repository = SelahFirestoreRepository(db),
                    aiService = SelahAiService(),
                    localStore = ActiveWallpaperStore(app),
                    appContext = app.applicationContext,
                    currentUserId = currentUserId,
                    defaultDisplayName = userDisplayName
                )
            }
        }
    )

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    var activeTab by remember { mutableStateOf(SelahTab.TODAY) }
    val snackbarHostState = remember { SnackbarHostState() }

    // Sync active verse, wallpaper, and background archive whenever the app resumes foreground
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.onForegroundResume()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(uiState.statusMessage) {
        val msg = uiState.statusMessage
        if (!msg.isNullOrBlank()) {
            val duration = if (msg.contains("AI crafting limit", ignoreCase = true)) {
                SnackbarDuration.Long
            } else {
                SnackbarDuration.Short
            }
            snackbarHostState.showSnackbar(message = msg, duration = duration)
            viewModel.clearMessages()
        }
    }

    // Back gesture returns from Tailor/Archive back to Today
    BackHandler(enabled = activeTab != SelahTab.TODAY) {
        activeTab = SelahTab.TODAY
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 600.dp

        if (useNavRail) {
            Scaffold(
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                contentWindowInsets = WindowInsets(0, 0, 0, 0)
            ) { innerPadding ->
                Row(modifier = Modifier.fillMaxSize()) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        Spacer(modifier = Modifier.weight(1f))
                        SelahTab.entries.forEach { tab ->
                            val selected = activeTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { activeTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(id = tab.labelRes)
                                    )
                                },
                                label = { Text(stringResource(id = tab.labelRes)) },
                                modifier = Modifier.testTag("nav_tab_${tab.routeId}")
                            )
                        }
                        Spacer(modifier = Modifier.weight(1f))
                    }

                    Box(modifier = Modifier.weight(1f)) {
                        SelahTabContent(
                            activeTab = activeTab,
                            uiState = uiState,
                            userEmail = userEmail,
                            contentBottomPadding = innerPadding,
                            viewModel = viewModel,
                            onNavigateToTab = { activeTab = it },
                            onShowSnackbar = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
                            onSignOut = {
                                signOutUser(credentialManager, scope, onSignOutComplete = onSignedOut)
                            }
                        )
                    }
                }
            }
        } else {
            Scaffold(
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                bottomBar = {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                        windowInsets = WindowInsets.navigationBars
                    ) {
                        SelahTab.entries.forEach { tab ->
                            val selected = activeTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { activeTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(id = tab.labelRes)
                                    )
                                },
                                label = {
                                    Text(
                                        text = stringResource(id = tab.labelRes),
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.onPrimary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primary,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                ),
                                modifier = Modifier.testTag("nav_tab_${tab.routeId}")
                            )
                        }
                    }
                }
            ) { innerPadding ->
                SelahTabContent(
                    activeTab = activeTab,
                    uiState = uiState,
                    userEmail = userEmail,
                    contentBottomPadding = innerPadding,
                    viewModel = viewModel,
                    onNavigateToTab = { activeTab = it },
                    onShowSnackbar = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
                    onSignOut = {
                        signOutUser(credentialManager, scope, onSignOutComplete = onSignedOut)
                    }
                )
            }
        }
    }
}

@Composable
private fun SelahTabContent(
    activeTab: SelahTab,
    uiState: SelahUiState,
    userEmail: String?,
    contentBottomPadding: PaddingValues,
    viewModel: SelahViewModel,
    onNavigateToTab: (SelahTab) -> Unit,
    onShowSnackbar: (String) -> Unit,
    onSignOut: () -> Unit
) {
    when (activeTab) {
        SelahTab.TODAY -> TodayScreen(
            uiState = uiState,
            contentBottomPadding = contentBottomPadding,
            onCraftNewPairing = { viewModel.craftNewTailoredPairing() },
            onToggleFavorite = { viewModel.toggleFavorite(it) },
            onSaveCanvasAndTypography = { s, m, p, font, autoFont, scale, color, autoColor, backing, align ->
                viewModel.saveCanvasAndTypography(
                    scene = s,
                    motion = m,
                    palette = p,
                    fontStyle = font,
                    autoFontStyle = autoFont,
                    fontScale = scale,
                    textColor = color,
                    autoTextColor = autoColor,
                    contrastBacking = backing,
                    verticalAlignment = align
                )
            },
            onNavigateToSchedule = { onNavigateToTab(SelahTab.TAILOR) },
            onDismissError = { viewModel.clearMessages() }
        )

        SelahTab.TAILOR -> TailorScreen(
            uiState = uiState,
            userEmail = userEmail,
            contentBottomPadding = contentBottomPadding,
            onSavePreferences = { h, min, interval, tr, feelings, chal, plans, interests, inter, cal, autoRot, showRefl, quietEnabled, quietStart, quietEnd, craftNow ->
                viewModel.savePersonalContextAndSchedule(
                    rotationHour = h,
                    rotationMinute = min,
                    cycleInterval = interval,
                    translation = tr,
                    currentFeelings = feelings,
                    challenges = chal,
                    plans = plans,
                    interests = interests,
                    recentInteractions = inter,
                    calendarContextEnabled = cal,
                    autoRotateEnabled = autoRot,
                    showReflectionOnWallpaper = showRefl,
                    quietHoursEnabled = quietEnabled,
                    quietHoursStartMinutes = quietStart,
                    quietHoursEndMinutes = quietEnd,
                    craftImmediately = craftNow
                )
                if (craftNow) {
                    onNavigateToTab(SelahTab.TODAY)
                }
            },
            onSaveQuietHours = { enabled, startMin, endMin ->
                viewModel.saveQuietHours(
                    enabled = enabled,
                    startMinutes = startMin,
                    endMinutes = endMin
                )
            },
            onRefreshCalendar = { viewModel.refreshCalendarSignals() },
            onShowSnackbar = onShowSnackbar,
            onSignOut = onSignOut
        )

        SelahTab.ARCHIVE -> ArchiveScreen(
            uiState = uiState,
            contentBottomPadding = contentBottomPadding,
            onActivatePairing = { pairing ->
                viewModel.activatePairing(pairing)
                onNavigateToTab(SelahTab.TODAY)
            },
            onToggleFavorite = { viewModel.toggleFavorite(it) },
            onDeletePairing = { viewModel.deletePairing(it) },
            onShowSnackbar = onShowSnackbar
        )
    }
}
