package io.github.amitmi1.gpsdrivesim.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.amitmi1.gpsdrivesim.ui.components.ProblemBanner
import io.github.amitmi1.gpsdrivesim.ui.components.ProblemLevel
import java.util.Locale

/** What the one-time setup still needs. Notifications are recommended, not required. */
data class SetupStatus(
    val mockAppSelected: Boolean,
    val hasLocationPermission: Boolean,
    val notificationsAllowed: Boolean,
    /** The phone's own Location switch. When off, apps get no location at all, mock ones included. */
    val locationOn: Boolean = true,
) {
    /** Start stays disabled until these are done. */
    val blocking: Boolean get() = !mockAppSelected || !hasLocationPermission
    val doneCount: Int get() = listOf(mockAppSelected, hasLocationPermission, notificationsAllowed).count { it }
}

private const val DEV_OPTIONS_HELP =
    "Don't see Developer options? Turn them on: Settings > About phone > Software information > tap " +
        "\u201cBuild number\u201d seven times (on some phones Build number is directly under About phone). " +
        "Developer options then appear at the bottom of Settings."

/** Blocked mode: the setup checklist. */
@Composable
fun SetupContent(
    setup: SetupStatus,
    onOpenDeveloperOptions: () -> Unit,
    onGrantLocation: () -> Unit,
    onAllowNotifications: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column {
            Text("Finish setup", style = MaterialTheme.typography.titleLarge)
            Text(
                "${setup.doneCount} of 3 done",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (!setup.mockAppSelected) {
            ProblemBanner(
                level = ProblemLevel.Error,
                title = "Not the mock location app",
                body = "In Developer options, choose GPS Drive Sim under \u201cSelect mock location app\u201d.",
                action = "Open Developer options",
                onAction = onOpenDeveloperOptions,
                info = DEV_OPTIONS_HELP,
            )
        }
        if (!setup.hasLocationPermission) {
            ProblemBanner(
                level = ProblemLevel.Error,
                title = "Location permission missing",
                body = "Needed to publish and check locations.",
                action = "Grant permission",
                onAction = onGrantLocation,
            )
        }
        if (!setup.notificationsAllowed) {
            NotificationsBanner(onAllowNotifications)
        }
        HonestyNote()
    }
}

@Composable
fun NotificationsBanner(onAllow: () -> Unit) {
    ProblemBanner(
        level = ProblemLevel.Warning,
        title = "Notifications are off",
        body = "Android 13+ needs this for the ongoing drive notification, with its Pause and Stop buttons.",
        action = "Allow notifications",
        onAction = onAllow,
    )
}

/** Location is off on the phone: the drive runs, but no app receives its locations. */
@Composable
fun LocationOffBanner(onOpenSettings: () -> Unit) {
    ProblemBanner(
        level = ProblemLevel.Warning,
        title = "Location is off on this phone",
        body = "The drive runs, but no app receives its locations until Location is turned on.",
        action = "Turn on location",
        onAction = onOpenSettings,
    )
}

@Composable
fun HonestyNote() {
    Text(
        "This app simulates your phone\u2019s location. Every location it publishes is marked as mock.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Another app became the mock location app during a drive. */
@Composable
fun TakeoverContent(drivenMeters: Double?, onOpenDeveloperOptions: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column {
            Text("Drive stopped", style = MaterialTheme.typography.titleLarge)
            Text(
                "Another app took over mock location",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.error,
            )
        }
        val at = drivenMeters?.let { String.format(Locale.US, " at %.1f km", it / 1000) } ?: ""
        ProblemBanner(
            level = ProblemLevel.Error,
            title = "Publishing stopped$at",
            body = "Android allows one mock location app. Another app was selected mid-drive, so publishing stopped.",
            action = "Open Developer options",
            onAction = onOpenDeveloperOptions,
            info = DEV_OPTIONS_HELP,
        )
        Text(
            "Choose GPS Drive Sim again, then restart the drive. The route is kept.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
