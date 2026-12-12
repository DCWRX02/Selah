package com.example.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R

@Composable
fun PrivacyPolicyDialog(
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(id = R.string.privacy_policy_title),
                    style = MaterialTheme.typography.headlineMedium
                )
                Text(
                    text = "Effective December 11, 2026",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                PrivacySection(
                    heading = "1. Account & Cloud Sync",
                    body = "Rheme uses Google Sign-In via Firebase Authentication (your UID, display name, and email) to securely sync your personal preferences and non-repeating daily verse archive in Cloud Firestore. Strict security rules isolate your data so only your account can access it."
                )
                PrivacySection(
                    heading = "2. Personal Life Context",
                    body = "Feelings, challenges, plans, interests, recent interactions, Bible translation, and daily schedule settings that you choose to enter are stored in your private Cloud Firestore profile and sent over HTTPS via Firebase AI Logic (protected by Firebase App Check) only to craft tailored daily Bible verses and moving wallpaper pairings."
                )
                PrivacySection(
                    heading = "3. Optional Calendar & Notifications",
                    body = "Calendar access is off by default. If you enable Use Upcoming Calendar Events and grant permission, Rheme performs a read-only check of up to 6 upcoming event titles over the next 7 days in memory to tailor verses—calendar titles are never stored in our cloud database. Notifications are optional and only alert you when a new daily pairing arrives."
                )
                PrivacySection(
                    heading = "4. No Ads & External Links",
                    body = "Rheme contains no advertising SDKs and never sells or rents your personal information. Tapping Read in Context opens your device browser to Google Search for the verse reference; Google's privacy policy applies once you leave Rheme."
                )
                PrivacySection(
                    heading = "5. Managing & Deleting Your Data",
                    body = "You can clear your context fields in the Tailor tab or delete saved entries in the Archive tab anytime. To permanently delete your Rheme account and all cloud data, email BugeyeWRXDC@gmail.com from your signed-in Google email with the subject \"Rheme Account Deletion Request\" (completed within 30 days)."
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("privacy_policy_close_button")
            ) {
                Text(stringResource(id = R.string.close))
            }
        }
    )
}

@Composable
private fun PrivacySection(
    heading: String,
    body: String
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = heading,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary
        )
        Text(
            text = body,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        HorizontalDivider(
            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
        )
    }
}
