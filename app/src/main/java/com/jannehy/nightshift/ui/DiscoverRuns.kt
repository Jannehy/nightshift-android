package com.jannehy.nightshift.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.jannehy.nightshift.R
import com.jannehy.nightshift.core.DiscoverRun
import com.jannehy.nightshift.kit.*
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

/**
 * Library-growth runs as a whole, like the bar on the web pages.
 *
 * The console only ever shows the package that is running, forty songs at a
 * time; a run of 2000 is fifty of them. This says how far the whole run is and
 * when it should be through.
 */
@Composable
fun DiscoverRunsCard(runs: List<DiscoverRun>, modifier: Modifier = Modifier) {
    if (runs.isEmpty()) return
    val named = runs.map { (it.account ?: it.user ?: "").lowercase() }.toSet().size > 1
    Card(modifier, spacing = 16.dp) { runs.forEach { DiscoverRunRow(it, named) } }
}

@Composable
private fun DiscoverRunRow(run: DiscoverRun, named: Boolean) {
    val res = LocalContext.current
    val palette = LocalPalette.current
    val tint = if (run.isFinished) palette.green else if (run.stalled) palette.red else palette.accent
    val who = run.account ?: run.user ?: ""
    val headline = (if (named && who.isNotEmpty()) "$who · " else "") +
        res.getString(if (run.isFinished) R.string.run_finished else R.string.run_status, run.checked, run.total)
    val detail = buildList {
        when {
            run.stalled -> add(res.getString(R.string.run_stalled, run.donePackages, run.packages))
            run.waiting -> add(res.getString(R.string.run_waiting, run.packages))
            !run.isFinished -> add(res.getString(R.string.run_package, minOf(run.donePackages + 1, run.packages), run.packages))
        }
        add(res.getString(R.string.run_loaded, run.loaded))
        if (run.missing > 0) add(res.getString(R.string.run_missing, run.missing))
        run.etaMillis?.let { add(res.getString(R.string.run_eta, DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(it)))) }
    }.joinToString(" · ")

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Symbol(if (run.isFinished) Icons.checkCircle else if (run.stalled) Icons.warning else if (run.waiting) Icons.clock else Icons.sparkles, 20.dp, tint)
            Text(headline, Modifier.weight(1f), Type.subheadline.medium(), maxLines = 2)
            Text("${(run.fraction * 100).roundToInt()} %", style = Type.subheadline.digits(), color = tint)
        }
        Bar(run.fraction, color = tint)
        Text(detail, style = Type.caption, color = palette.secondary)
    }
}
