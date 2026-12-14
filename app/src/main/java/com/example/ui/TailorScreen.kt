package com.example.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material.icons.rounded.WbTwilight
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.CalendarContextReader
import com.example.data.local.QuietHoursPolicy
import com.example.data.model.BibleTranslation
import com.example.data.model.CycleInterval
import com.example.data.model.SelahHelpers
import com.example.widget.SelahWidgetProvider
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun TailorScreen(
    uiState: SelahUiState,
    userEmail: String?,
    contentBottomPadding: PaddingValues,
    onSavePreferences: (
        rotationHour: Int,
        rotationMinute: Int,
        cycleInterval: CycleInterval,
        translation: BibleTranslation,
        currentFeelings: List<String>,
        challenges: String,
        plans: String,
        interests: List<String>,
        recentInteractions: String,
        calendarContextEnabled: Boolean,
        autoRotateEnabled: Boolean,
        showReflectionOnWallpaper: Boolean,
        quietHoursEnabled: Boolean,
        quietHoursStartMinutes: Int,
        quietHoursEndMinutes: Int,
        craftImmediately: Boolean
    ) -> Unit,
    onSaveQuietHours: (
        enabled: Boolean,
        startMinutes: Int,
        endMinutes: Int
    ) -> Unit,
    onRefreshCalendar: () -> Unit,
    onShowSnackbar: (String) -> Unit,
    onSignOut: () -> Unit
) {
    val context = LocalContext.current
    val s = uiState.settings

    var rotationHour by remember(s.rotationHour) { mutableIntStateOf(s.rotationHour.toInt()) }
    var rotationMinute by remember(s.rotationMinute) { mutableIntStateOf(s.rotationMinute.toInt()) }
    var cycleInterval by remember(s.cycleInterval) { mutableStateOf(s.cycleIntervalEnum) }
    var translation by remember(s.translation) { mutableStateOf(BibleTranslation.fromRaw(s.translation)) }
    var selectedFeelings by remember(s.currentFeelings) { mutableStateOf(s.currentFeelings) }
    var challenges by remember(s.challenges) { mutableStateOf(s.challenges) }
    var plans by remember(s.plans) { mutableStateOf(s.plans) }
    var selectedInterests by remember(s.interests) { mutableStateOf(s.interests) }
    var recentInteractions by remember(s.recentInteractions) { mutableStateOf(s.recentInteractions) }
    var calendarEnabled by remember(s.calendarContextEnabled) { mutableStateOf(s.calendarContextEnabled) }
    var autoRotateEnabled by remember(s.autoRotateEnabled) { mutableStateOf(s.autoRotateEnabled) }
    var showReflectionOnWallpaper by remember(s.showReflectionOnWallpaper) { mutableStateOf(s.showReflectionOnWallpaper) }
    var quietHoursEnabled by remember(s.quietHoursEnabled) { mutableStateOf(s.quietHoursEnabled) }
    var quietHoursStartMinutes by remember(s.quietHoursStartMinutes) { mutableIntStateOf(s.quietHoursStartClamped) }
    var quietHoursEndMinutes by remember(s.quietHoursEndMinutes) { mutableIntStateOf(s.quietHoursEndClamped) }

    var showTimePickerDialog by remember { mutableStateOf(false) }
    var showQuietStartPickerDialog by remember { mutableStateOf(false) }
    var showQuietEndPickerDialog by remember { mutableStateOf(false) }
    var showPrivacyDialog by remember { mutableStateOf(false) }

    val calendarPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            calendarEnabled = true
            onRefreshCalendar()
            onShowSnackbar("Calendar plans connected for verse tailoring.")
        } else {
            calendarEnabled = false
            onShowSnackbar("Calendar permission declined. You can still enter plans manually below.")
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            onShowSnackbar("Daily arrival notifications enabled.")
        } else {
            onShowSnackbar("Notifications off—your wallpaper and widget will still update quietly.")
        }
    }

    LaunchedEffect(calendarEnabled) {
        if (calendarEnabled && CalendarContextReader.hasCalendarPermission(context)) {
            onRefreshCalendar()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
                .statusBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(top = 18.dp, bottom = contentBottomPadding.calculateBottomPadding() + 28.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // Header
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "PERSONALIZE",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "Tailor & Schedule",
                    style = MaterialTheme.typography.displayMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "Share what you are walking through so Rheme pairs each day’s moving landscape with scripture that meets the moment.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Card 1: Personal Life Signals
            SectionCard(title = "Your Life Context", subtitle = "Feelings, challenges, plans, interests & interactions") {
                Text(
                    text = "How are you feeling today?",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SelahHelpers.FEELING_PRESETS.forEach { feeling ->
                        val isSelected = feeling in selectedFeelings
                        FilterChip(
                            selected = isSelected,
                            onClick = {
                                selectedFeelings = if (isSelected) {
                                    selectedFeelings - feeling
                                } else if (selectedFeelings.size < 12) {
                                    selectedFeelings + feeling
                                } else {
                                    selectedFeelings
                                }
                            },
                            label = { Text(feeling, style = MaterialTheme.typography.labelMedium) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primary,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                            )
                        )
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))

                OutlinedTextField(
                    value = challenges,
                    onValueChange = { challenges = it.take(600) },
                    label = { Text("Current challenges") },
                    placeholder = { Text("e.g., Navigating a tough transition, health worry, fatigue…") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("challenges_input")
                )

                OutlinedTextField(
                    value = plans,
                    onValueChange = { plans = it.take(600) },
                    label = { Text("Upcoming plans & goals") },
                    placeholder = { Text("e.g., Launching a new chapter, upcoming trip, big conversation…") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("plans_input")
                )

                OutlinedTextField(
                    value = recentInteractions,
                    onValueChange = { recentInteractions = it.take(600) },
                    label = { Text("Recent interactions & relationships") },
                    placeholder = { Text("e.g., Encouraging coffee with a friend, mending a rift with family…") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("interactions_input")
                )

                Text(
                    text = "Interests & scripture themes",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SelahHelpers.INTEREST_PRESETS.forEach { interest ->
                        val isSelected = interest in selectedInterests
                        FilterChip(
                            selected = isSelected,
                            onClick = {
                                selectedInterests = if (isSelected) {
                                    selectedInterests - interest
                                } else if (selectedInterests.size < 12) {
                                    selectedInterests + interest
                                } else {
                                    selectedInterests
                                }
                            },
                            label = { Text(interest, style = MaterialTheme.typography.labelMedium) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.secondary,
                                selectedLabelColor = MaterialTheme.colorScheme.onSecondary
                            )
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))

                // Optional Privacy-First Calendar Context Integration
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CalendarMonth,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Use Upcoming Calendar Events",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Reads event titles for the next 7 days (read-only) to tailor verses to your upcoming plans.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = calendarEnabled && uiState.hasCalendarPermission,
                        onCheckedChange = { wantEnabled ->
                            if (wantEnabled) {
                                if (CalendarContextReader.hasCalendarPermission(context)) {
                                    calendarEnabled = true
                                    onRefreshCalendar()
                                } else {
                                    calendarPermissionLauncher.launch(Manifest.permission.READ_CALENDAR)
                                }
                            } else {
                                calendarEnabled = false
                            }
                        },
                        modifier = Modifier.testTag("calendar_context_switch")
                    )
                }

                if (calendarEnabled && uiState.hasCalendarPermission) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "UPCOMING 7-DAY SIGNALS",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            if (uiState.upcomingCalendar.isEmpty()) {
                                Text(
                                    text = "No upcoming calendar events found in the next 7 days.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                uiState.upcomingCalendar.forEach { ev ->
                                    Text(
                                        text = "${ev.dayLabel} · ${ev.title}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Card 2: Rotation Schedule & Cycling Interval
            SectionCard(
                title = "Cycling Schedule & Interval",
                subtitle = "Unveils a fresh non-repeating verse and randomized background automatically"
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Auto-cycle wallpaper & verse",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Updates your HD live wallpaper and homescreen widget on your chosen schedule",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = autoRotateEnabled,
                        onCheckedChange = { autoRotateEnabled = it },
                        modifier = Modifier.testTag("auto_rotate_switch")
                    )
                }

                if (autoRotateEnabled) {
                    Text(
                        text = "Cycling Frequency",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        CycleInterval.entries.forEach { option ->
                            val selected = cycleInterval == option
                            FilterChip(
                                selected = selected,
                                onClick = { cycleInterval = option },
                                label = { Text(option.displayName, style = MaterialTheme.typography.labelMedium) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                modifier = Modifier.testTag("cycle_interval_${option.name.lowercase()}")
                            )
                        }
                    }

                    if (cycleInterval == CycleInterval.DAILY) {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MaterialTheme.shapes.medium)
                                .border(
                                    1.dp,
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                                    MaterialTheme.shapes.medium
                                )
                                .clickable { showTimePickerDialog = true }
                                .testTag("daily_time_picker_row")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Schedule,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Daily Rotation Time",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = formatHourMinute(rotationHour, rotationMinute),
                                        style = MaterialTheme.typography.headlineMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                Text(
                                    text = "Change",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }

                        // Quick time presets
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(
                                Triple("Dawn 6:00 AM", 6, 0),
                                Triple("Morning 7:30 AM", 7, 30),
                                Triple("Noon 12:00 PM", 12, 0),
                                Triple("Evening 8:30 PM", 20, 30)
                            ).forEach { (label, h, m) ->
                                val selected = rotationHour == h && rotationMinute == m
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        rotationHour = h
                                        rotationMinute = m
                                    },
                                    label = { Text(label, style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                        }
                    } else {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = if (cycleInterval == CycleInterval.ON_UNLOCK) {
                                    "Each time you unlock your phone with Rheme Live Wallpaper active, a new randomized background and scripture appear automatically—with zero background battery drain."
                                } else {
                                    "Cycles automatically ${cycleInterval.displayName.lowercase(Locale.US)} using battery-friendly, Doze-respecting Android scheduling, always picking a fresh random background."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

                    // Quiet Hours / Sleep Pause
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Bedtime,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Quiet Hours (Pause Cycling)",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Pauses scheduled & unlock cycles while you sleep, then catches up with one tailored verse when you wake.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = quietHoursEnabled,
                            onCheckedChange = { enabled ->
                                quietHoursEnabled = enabled
                                onSaveQuietHours(enabled, quietHoursStartMinutes, quietHoursEndMinutes)
                            },
                            modifier = Modifier.testTag("quiet_hours_switch")
                        )
                    }

                    AnimatedVisibility(visible = quietHoursEnabled) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Surface(
                                    shape = MaterialTheme.shapes.medium,
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 64.dp)
                                        .clip(MaterialTheme.shapes.medium)
                                        .border(
                                            1.dp,
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                                            MaterialTheme.shapes.medium
                                        )
                                        .clickable { showQuietStartPickerDialog = true }
                                        .testTag("quiet_hours_start_button")
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                imageVector = Icons.Rounded.Bedtime,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = "Start Time",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Text(
                                            text = QuietHoursPolicy.formatMinutes(quietHoursStartMinutes),
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }

                                Surface(
                                    shape = MaterialTheme.shapes.medium,
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 64.dp)
                                        .clip(MaterialTheme.shapes.medium)
                                        .border(
                                            1.dp,
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                                            MaterialTheme.shapes.medium
                                        )
                                        .clickable { showQuietEndPickerDialog = true }
                                        .testTag("quiet_hours_end_button")
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                imageVector = Icons.Rounded.WbTwilight,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text(
                                                text = "End Time",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Text(
                                            text = QuietHoursPolicy.formatMinutes(quietHoursEndMinutes),
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                            }

                            val rangeLabel = if (QuietHoursPolicy.isOvernightRange(quietHoursStartMinutes, quietHoursEndMinutes)) {
                                "Paused overnight · ${QuietHoursPolicy.formatMinutes(quietHoursStartMinutes)} – ${QuietHoursPolicy.formatMinutes(quietHoursEndMinutes)} · Wakes with 1 fresh verse (manual crafting stays available anytime)."
                            } else {
                                "Paused daily · ${QuietHoursPolicy.formatMinutes(quietHoursStartMinutes)} – ${QuietHoursPolicy.formatMinutes(quietHoursEndMinutes)} · Catches up with 1 fresh verse once Quiet Hours end (manual crafting stays available anytime)."
                            }
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = rangeLabel,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Show reflection on live wallpaper",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Displays a brief personal note beneath the Bible verse on your homescreen",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = showReflectionOnWallpaper,
                        onCheckedChange = { showReflectionOnWallpaper = it },
                        modifier = Modifier.testTag("show_reflection_switch")
                    )
                }

                Text(
                    text = "Bible Translation",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    BibleTranslation.entries.forEach { t ->
                        FilterChip(
                            selected = translation == t,
                            onClick = { translation = t },
                            label = { Text(t.code, style = MaterialTheme.typography.labelMedium) }
                        )
                    }
                }

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    OutlinedButton(
                        onClick = {
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                    ) {
                        Icon(Icons.Rounded.NotificationsActive, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Enable Daily Arrival Notifications")
                    }
                }
            }

            // Primary Save & Craft Actions
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = {
                        onSavePreferences(
                            rotationHour,
                            rotationMinute,
                            cycleInterval,
                            translation,
                            selectedFeelings,
                            challenges,
                            plans,
                            selectedInterests,
                            recentInteractions,
                            calendarEnabled,
                            autoRotateEnabled,
                            showReflectionOnWallpaper,
                            quietHoursEnabled,
                            quietHoursStartMinutes,
                            quietHoursEndMinutes,
                            true
                        )
                    },
                    enabled = !uiState.isSavingSettings && !uiState.isCrafting,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("save_and_craft_button")
                ) {
                    if (uiState.isSavingSettings || uiState.isCrafting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            color = MaterialTheme.colorScheme.onPrimary,
                            strokeWidth = 2.2.dp
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text("Saving & Crafting…", style = MaterialTheme.typography.titleMedium)
                    } else {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Save & Craft Tailored Pairing", style = MaterialTheme.typography.titleMedium)
                    }
                }

                OutlinedButton(
                    onClick = {
                        onSavePreferences(
                            rotationHour,
                            rotationMinute,
                            cycleInterval,
                            translation,
                            selectedFeelings,
                            challenges,
                            plans,
                            selectedInterests,
                            recentInteractions,
                            calendarEnabled,
                            autoRotateEnabled,
                            showReflectionOnWallpaper,
                            quietHoursEnabled,
                            quietHoursStartMinutes,
                            quietHoursEndMinutes,
                            false
                        )
                    },
                    enabled = !uiState.isSavingSettings,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("save_context_only_button")
                ) {
                    Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Save Schedule & Context Only")
                }
            }

            // Card 3: Homescreen Widget & Live Wallpaper Setup
            SectionCard(
                title = "Homescreen & Live Wallpaper",
                subtitle = "Bring living scripture directly to your Android homescreen"
            ) {
                FilledTonalButton(
                    onClick = { launchLiveWallpaperPicker(context) },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("tailor_set_live_wallpaper_button")
                ) {
                    Icon(Icons.Rounded.Wallpaper, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(id = R.string.set_live_wallpaper))
                }

                FilledTonalButton(
                    onClick = {
                        val pinned = SelahWidgetProvider.requestPinWidget(context)
                        if (pinned) {
                            onShowSnackbar("Follow the prompt to place the Rheme Daily Verse widget on your homescreen.")
                        } else {
                            onShowSnackbar("Long-press your homescreen, tap Widgets, and choose Rheme Daily Verse.")
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("add_home_widget_button")
                ) {
                    Icon(Icons.Rounded.Widgets, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(id = R.string.add_home_widget))
                }
            }

            // Card 4: Account
            SectionCard(title = "Account & Cloud Sync", subtitle = "Your personal archive and non-repeating history sync securely") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = uiState.settings.displayName.ifBlank { "Signed in with Google" },
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (!userEmail.isNullOrBlank()) {
                            Text(
                                text = userEmail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = onSignOut,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("sign_out_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Logout,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(id = R.string.sign_out))
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

                TextButton(
                    onClick = { showPrivacyDialog = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("tailor_privacy_policy_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PrivacyTip,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(id = R.string.privacy_policy_action))
                }
            }
        }
    }

    if (showTimePickerDialog) {
        val timePickerState = rememberTimePickerState(
            initialHour = rotationHour,
            initialMinute = rotationMinute,
            is24Hour = false
        )
        AlertDialog(
            onDismissRequest = { showTimePickerDialog = false },
            title = {
                Text(
                    text = "Choose Daily Rotation Time",
                    style = MaterialTheme.typography.headlineMedium
                )
            },
            text = {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    TimePicker(state = timePickerState)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        rotationHour = timePickerState.hour
                        rotationMinute = timePickerState.minute
                        showTimePickerDialog = false
                    },
                    modifier = Modifier.testTag("confirm_time_picker_button")
                ) {
                    Text("Set Time")
                }
            },
            dismissButton = {
                TextButton(onClick = { showTimePickerDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showQuietStartPickerDialog) {
        val startPickerState = rememberTimePickerState(
            initialHour = QuietHoursPolicy.hourOf(quietHoursStartMinutes),
            initialMinute = QuietHoursPolicy.minuteOf(quietHoursStartMinutes),
            is24Hour = false
        )
        AlertDialog(
            onDismissRequest = { showQuietStartPickerDialog = false },
            title = {
                Text(
                    text = "Quiet Hours Start Time",
                    style = MaterialTheme.typography.headlineMedium
                )
            },
            text = {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    TimePicker(state = startPickerState)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val updatedStart = QuietHoursPolicy.toMinutesOfDay(
                            startPickerState.hour,
                            startPickerState.minute
                        )
                        quietHoursStartMinutes = updatedStart
                        showQuietStartPickerDialog = false
                        onSaveQuietHours(quietHoursEnabled, updatedStart, quietHoursEndMinutes)
                    },
                    modifier = Modifier.testTag("confirm_quiet_start_picker_button")
                ) {
                    Text("Set Start")
                }
            },
            dismissButton = {
                TextButton(onClick = { showQuietStartPickerDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showQuietEndPickerDialog) {
        val endPickerState = rememberTimePickerState(
            initialHour = QuietHoursPolicy.hourOf(quietHoursEndMinutes),
            initialMinute = QuietHoursPolicy.minuteOf(quietHoursEndMinutes),
            is24Hour = false
        )
        AlertDialog(
            onDismissRequest = { showQuietEndPickerDialog = false },
            title = {
                Text(
                    text = "Quiet Hours End Time",
                    style = MaterialTheme.typography.headlineMedium
                )
            },
            text = {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    TimePicker(state = endPickerState)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val updatedEnd = QuietHoursPolicy.toMinutesOfDay(
                            endPickerState.hour,
                            endPickerState.minute
                        )
                        quietHoursEndMinutes = updatedEnd
                        showQuietEndPickerDialog = false
                        onSaveQuietHours(quietHoursEnabled, quietHoursStartMinutes, updatedEnd)
                    },
                    modifier = Modifier.testTag("confirm_quiet_end_picker_button")
                ) {
                    Text("Set End")
                }
            },
            dismissButton = {
                TextButton(onClick = { showQuietEndPickerDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showPrivacyDialog) {
        PrivacyPolicyDialog(onDismiss = { showPrivacyDialog = false })
    }
}

@Composable
private fun SectionCard(
    title: String,
    subtitle: String,
    content: @Composable () -> Unit
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f),
                shape = MaterialTheme.shapes.large
            )
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            content()
        }
    }
}

private fun formatHourMinute(hour24: Int, minute: Int): String {
    val h = hour24.coerceIn(0, 23)
    val m = minute.coerceIn(0, 59)
    val period = if (h >= 12) "PM" else "AM"
    val h12 = when {
        h == 0 -> 12
        h > 12 -> h - 12
        else -> h
    }
    return String.format(Locale.US, "%d:%02d %s", h12, m, period)
}
