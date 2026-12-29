package com.jannehy.nightshift.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.jannehy.nightshift.R
import com.jannehy.nightshift.core.JobMonitor
import com.jannehy.nightshift.core.Session
import com.jannehy.nightshift.kit.*
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale

/**
 * The nightly sync as a card on the download page, like on the web: the
 * schedule, a button to run it now, and its own log while it runs. It used to
 * be a tab; Discover and the playlist manager needed the room.
 */
@Composable
fun NightlyCard(session: Session, monitor: JobMonitor) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    Card(spacing = 12.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Symbol(Icons.moon, 22.dp, palette.accent)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.nightly_sync), style = Type.subheadline.medium())
                Text(scheduleText(session.me?.nightlySchedule), style = Type.caption, color = palette.secondary)
            }
            TintedButton(stringResource(R.string.run_now), Icons.play, enabled = !monitor.state.isBusy) { monitor.start { session.api!!.startNightly() } }
        }
        Text(stringResource(R.string.nightly_help), style = Type.footnote, color = palette.secondary)
        if (monitor.state.isBusy || monitor.lines.isNotEmpty()) {
            Line()
            JobStatusView(monitor)
            ConsoleView(monitor, height = 320.dp)
        }
        monitor.trouble?.let { ErrorBanner(errorText(context, it)) { monitor.trouble = null } }
    }
}

/** Turns the handful of cron shapes Nightshift actually uses into plain text;
 *  anything else falls back to the raw expression. */
@Composable
private fun scheduleText(cron: String?): String {
    if (cron.isNullOrBlank()) return stringResource(R.string.unknown)
    val parts = cron.trim().split(Regex("""\s+"""))
    val minute = parts.getOrNull(0)?.toIntOrNull()
    val hour = parts.getOrNull(1)?.toIntOrNull()
    if (parts.size != 5 || minute == null || hour == null || parts[2] != "*" || parts[3] != "*") return cron
    val time = "%02d:%02d".format(hour, minute)
    if (parts[4] == "*") return stringResource(R.string.daily_at, time)
    // Cron counts from Sunday, as 0 or as 7.
    val day = parts[4].toIntOrNull()?.takeIf { it in 0..7 } ?: return cron
    return stringResource(R.string.weekday_at, DayOfWeek.of(if (day == 0) 7 else day).getDisplayName(TextStyle.FULL_STANDALONE, Locale.getDefault()), time)
}
