package com.jannehy.nightshift.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.jannehy.nightshift.R
import com.jannehy.nightshift.core.DiscoverRun
import com.jannehy.nightshift.core.Session
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date

/**
 * Library-growth runs as a whole, like the bar on the web pages.
 *
 * The console only ever shows the package that is running, forty songs at a
 * time; a run of 2000 is fifty of them. This says how far the whole run is and
 * when it should be through. Polls while on screen: every 15 s while something
 * moves, every minute otherwise.
 */
@Composable
fun rememberDiscoverRuns(session: Session): State<List<DiscoverRun>> {
    val runs = remember { mutableStateOf<List<DiscoverRun>>(emptyList()) }
    LaunchedEffect(session.discoverAllowed) {
        while (session.discoverAllowed) {
            runCatching { session.api?.discoverRuns() }.getOrNull()?.let { all ->
                runs.value = all.filter { it.total > 0 }
            }
            val moving = runs.value.any { !it.isFinished && !it.stalled }
            delay(if (moving) 15_000 else 60_000)
        }
    }
    return runs
}

@Composable
fun DiscoverRunsCard(runs: List<DiscoverRun>) {
    if (runs.isEmpty()) return
    val named = runs.map { (it.account ?: it.user ?: "").lowercase() }.toSet().size > 1
    SectionCard {
        runs.forEachIndexed { index, run ->
            if (index > 0) Spacer(Modifier.height(4.dp))
            DiscoverRunRow(run, named)
        }
    }
}

@Composable
private fun DiscoverRunRow(run: DiscoverRun, named: Boolean) {
    val res = LocalContext.current
    val tint = when {
        run.isFinished -> Color(0xFF4CAF50)
        run.stalled -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.primary
    }
    val headline = res.getString(
        if (run.isFinished) R.string.run_finished else R.string.run_status,
        run.checked, run.total,
    ).let { text ->
        val who = run.account ?: run.user ?: ""
        if (named && who.isNotEmpty()) "$who · $text" else text
    }
    val detail = buildList {
        when {
            run.stalled -> add(res.getString(R.string.run_stalled, run.donePackages, run.packages))
            run.waiting -> add(res.getString(R.string.run_waiting, run.packages))
            !run.isFinished -> add(res.getString(R.string.run_package,
                minOf(run.donePackages + 1, run.packages), run.packages))
        }
        add(res.getString(R.string.run_loaded, run.loaded))
        if (run.missing > 0) add(res.getString(R.string.run_missing, run.missing))
        run.etaMillis?.let {
            add(res.getString(R.string.run_eta,
                DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(it))))
        }
    }.joinToString(" · ")

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(
                when {
                    run.isFinished -> Icons.Default.CheckCircle
                    run.stalled -> Icons.Default.Warning
                    run.waiting -> Icons.Default.Schedule
                    else -> Icons.Default.AutoAwesome
                },
                contentDescription = null, tint = tint, modifier = Modifier.size(20.dp),
            )
            Text(headline, style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f))
            Text("${(run.fraction * 100).toInt()} %",
                style = MaterialTheme.typography.labelLarge, color = tint)
        }
        LinearProgressIndicator(progress = { run.fraction }, color = tint,
            modifier = Modifier.fillMaxWidth())
        Text(detail, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
