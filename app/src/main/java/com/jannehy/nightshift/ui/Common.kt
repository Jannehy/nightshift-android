package com.jannehy.nightshift.ui

import android.content.Context
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import coil3.compose.AsyncImage
import com.jannehy.nightshift.R
import com.jannehy.nightshift.core.ApiException
import com.jannehy.nightshift.core.CookieStatus
import com.jannehy.nightshift.core.JobMonitor
import com.jannehy.nightshift.core.LogKind
import com.jannehy.nightshift.core.LogLine
import com.jannehy.nightshift.core.QueueStatus
import com.jannehy.nightshift.kit.*

/** Work that belongs to a page: it runs while the page is in front and the app on the screen. */
@Composable
fun WhileSeen(seen: Boolean, vararg keys: Any?, block: suspend () -> Unit) {
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(seen, owner, *keys) {
        if (seen) owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { block() }
    }
}

/** Nightshift 2.0 names its errors; the known ones, and those of the network, are said in the app's language. */
fun errorText(context: Context, e: Throwable): String = when (e) {
    is ApiException.Coded -> when (e.code) {
        "noai" -> R.string.err_noai
        "search_running" -> R.string.err_search_running
        "no_picks" -> R.string.err_no_picks
        "bad_kind" -> R.string.err_bad_kind
        "no_genre" -> R.string.err_no_genre
        "no_prompt" -> R.string.err_no_prompt
        "not_found" -> R.string.err_not_found
        "disabled" -> R.string.err_disabled
        "no_account" -> R.string.err_no_account
        "no_db" -> R.string.err_no_db
        else -> null
    }
    is ApiException.Unauthorized -> R.string.not_signed_in
    is ApiException.Forbidden -> R.string.admins_only
    is ApiException.Transport -> when (e.kind) {
        ApiException.Transport.Kind.UNKNOWN_HOST -> R.string.error_host
        ApiException.Transport.Kind.REFUSED -> R.string.error_refused
        ApiException.Transport.Kind.TIMEOUT -> R.string.error_timeout
        ApiException.Transport.Kind.TLS -> R.string.error_tls
        ApiException.Transport.Kind.OTHER -> R.string.server_unreachable
    }
    is kotlinx.serialization.SerializationException -> R.string.unexpected_response
    else -> null
}?.let { context.getString(it) } ?: e.message ?: context.getString(R.string.failed)

/** Session stores short markers for its own failures; everything else is the
 *  message the server or the network produced. */
@Composable
fun errorText(raw: String): String = when (raw) {
    "invalid" -> stringResource(R.string.invalid_url)
    "host" -> stringResource(R.string.error_host)
    "refused" -> stringResource(R.string.error_refused)
    "timeout" -> stringResource(R.string.error_timeout)
    "tls" -> stringResource(R.string.error_tls)
    "auth" -> stringResource(R.string.error_auth)
    "unreachable" -> stringResource(R.string.server_unreachable)
    else -> raw
}

@Composable
fun oneOrMany(count: Int, one: Int, many: Int): String = if (count == 1) stringResource(one) else stringResource(many, count)

// ------------------------------------------------------------------ banners

/** A strip in a veil of its colour. */
@Composable
private fun Strip(icon: ImageVector, tint: Color, modifier: Modifier = Modifier, end: (@Composable () -> Unit)? = null, content: @Composable () -> Unit) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(tint.copy(alpha = 0.12f)).padding(start = 12.dp, end = if (end == null) 12.dp else 2.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top,
    ) {
        Symbol(icon, 20.dp, tint, Modifier.padding(top = 11.dp))
        Box(Modifier.weight(1f).padding(vertical = 12.dp)) { content() }
        end?.invoke()
    }
}

/** Inline error strip – used where a question would interrupt too much. */
@Composable
fun ErrorBanner(message: String, modifier: Modifier = Modifier, onDismiss: (() -> Unit)? = null) {
    val palette = LocalPalette.current
    Strip(Icons.warning, palette.red, modifier, onDismiss?.let { gone ->
        { IconButton(Icons.close, stringResource(R.string.close), size = 17.dp, color = palette.secondary, onClick = gone) }
    }) { Text(message, style = Type.footnote) }
}

@Composable
fun InfoBanner(text: String, modifier: Modifier = Modifier) = Strip(Icons.info, LocalPalette.current.accent, modifier) { Text(text, style = Type.footnote) }

/**
 * Standing notice for cookie files that stopped working.
 *
 * Expired cookies are the quietest failure Nightshift has: downloads that need
 * a signed-in session come back censored or not at all, and the run still
 * reports success. Saying it on the first screen is the whole point.
 */
@Composable
fun CookieBanner(entries: List<CookieStatus>) {
    val palette = LocalPalette.current
    val res = LocalContext.current
    val urgent = entries.any { it.isUrgent }
    val title = stringResource(when {
        entries.any { it.state == "signed_out" } -> R.string.cookies_signedout_title
        entries.any { it.state == "expired" } -> R.string.cookies_expired_title
        entries.any { it.state == "missing" } -> R.string.cookies_missing_title
        else -> R.string.cookies_soon_title
    })
    val detail = entries.joinToString(" · ") { entry ->
        when (entry.state) {
            "signed_out" -> res.getString(R.string.cookies_signedout_line, entry.kind)
            "expired" -> res.getString(R.string.cookies_expired_line, entry.kind)
            "missing" -> res.getString(R.string.cookies_missing_line, entry.kind)
            else -> res.getString(R.string.cookies_soon_line, entry.kind, Math.round(entry.daysLeft ?: 0.0).toInt())
        }
    } + " — " + stringResource(R.string.cookies_hint)
    Strip(if (urgent) Icons.warning else Icons.clock, if (urgent) palette.red else palette.orange) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = Type.footnote.semibold())
            Text(detail, style = Type.caption, color = palette.secondary)
        }
    }
}

// ------------------------------------------------------------ rows in cards

/** A hairline between the parts of a card. */
@Composable
fun Line(modifier: Modifier = Modifier) = Box(modifier.fillMaxWidth().height(0.5.dp).background(LocalPalette.current.separator))

/** A switch and what it is for, inside a card. */
@Composable
fun CardSwitch(name: String, note: String?, on: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().toggleable(on, remember { MutableInteractionSource() }, null, role = Role.Switch, onValueChange = onChange), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(name)
        if (note != null) Text(note, style = Type.caption, color = LocalPalette.current.secondary)
    }
    Switch(on)
}

/** One of several from a menu, inside a card: the choice stands in the app's colour. */
@Composable
fun <T> CardChoice(name: String, chosen: T, options: List<Pair<T, String>>, onChoose: (T) -> Unit) {
    val overlay = LocalOverlay.current
    val palette = LocalPalette.current
    val anchor = rememberAnchor()
    Row(
        Modifier.fillMaxWidth().tap { overlay.menu(anchor, options.map { (value, text) -> MenuItem(text, checked = value == chosen) { onChoose(value) } }) }.padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(name, Modifier.weight(1f))
        Row(Modifier.anchor(anchor), verticalAlignment = Alignment.CenterVertically) {
            Text(options.firstOrNull { it.first == chosen }?.second ?: "", color = palette.accent, maxLines = 1)
            Symbol(Icons.upDown, 18.dp, palette.accent)
        }
    }
}

/**
 * One part of a card whose rows are laid out only as they come into view: the
 * first has the card's upper corners, the last its lower ones.
 */
@Composable
fun CardPart(first: Boolean, last: Boolean, modifier: Modifier = Modifier, corner: Dp = 26.dp, content: @Composable () -> Unit) {
    val shape = remember(first, last, corner) {
        val top = if (first) corner else 0.dp
        val foot = if (last) corner else 0.dp
        RoundedCornerShape(top, top, foot, foot)
    }
    Box(modifier.fillMaxWidth().clip(shape).background(LocalPalette.current.card)) { content() }
}

/** A cover, with a note on a grey ground until it is there. */
@Composable
fun Artwork(url: String?, modifier: Modifier = Modifier, corner: Dp = 8.dp, icon: ImageVector = Icons.note, iconSize: Dp = 22.dp) {
    val palette = LocalPalette.current
    Box(modifier.clip(RoundedCornerShape(corner)).background(palette.fill), Alignment.Center) {
        Symbol(icon, iconSize, palette.secondary)
        if (!url.isNullOrEmpty()) AsyncImage(url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

// --------------------------------------------------------------------- jobs

/** What waits on the server, for a page's bar: how many, and which ones when it is touched. */
@Composable
fun queueButton(queue: QueueStatus?): List<BarButton> {
    val overlay = LocalOverlay.current
    val anchor = rememberAnchor()
    if (queue == null || queue.isEmpty) return emptyList()
    val running = queue.running?.label?.ifEmpty { null }
    return listOf(BarButton(null, "${queue.count}", anchor) {
        overlay.menu(
            anchor,
            listOfNotNull(running?.let { MenuItem(it, Icons.downloads) {} }),
            queue.pending.filter { it.label.isNotEmpty() }.take(12).map { MenuItem(it.label, Icons.clock) {} },
        )
    })
}

/** Something is going on, and nobody knows how long it takes. */
@Composable
fun BusyBar() {
    val palette = LocalPalette.current
    val at by rememberInfiniteTransition(label = "busy").animateFloat(-0.35f, 1f, infiniteRepeatable(tween(1300, easing = LinearEasing), RepeatMode.Restart), label = "busy")
    Canvas(Modifier.fillMaxWidth().height(5.dp).clip(CircleShape)) {
        val r = CornerRadius(size.height / 2)
        drawRoundRect(palette.fill, cornerRadius = r)
        drawRoundRect(palette.accent, Offset(size.width * at, 0f), size.copy(width = size.width * 0.35f), r)
    }
}

/** Progress, status line and queue position of a running job. */
@Composable
fun JobStatusView(monitor: JobMonitor) {
    val palette = LocalPalette.current
    val state = monitor.state
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            when (state) {
                is JobMonitor.State.Idle -> Symbol(Icons.clock, 21.dp, palette.secondary)
                is JobMonitor.State.Queued -> Symbol(Icons.clock, 21.dp, palette.orange)
                is JobMonitor.State.Running -> Symbol(Icons.downloads, 21.dp, palette.accent)
                is JobMonitor.State.Finished -> Symbol(Icons.checkCircle, 21.dp, palette.green)
                is JobMonitor.State.Failed -> Symbol(Icons.warning, 21.dp, palette.red)
            }
            Text(headline(state), Modifier.weight(1f), Type.subheadline.medium())
            monitor.trackCounter?.let { Text(it, style = Type.caption.digits(), color = palette.secondary) }
        }
        if (state.isBusy) monitor.progress.let { if (it != null) Bar(it) else BusyBar() }
        // The line that ended the job is its headline already.
        monitor.statusMessage?.takeIf { it.isNotEmpty() && state.isBusy }?.let { Text(it, style = Type.caption, color = palette.secondary, maxLines = 2) }
        monitor.queue?.pending?.takeIf { it.isNotEmpty() }?.let {
            Text(oneOrMany(it.size, R.string.jobs_waiting_one, R.string.jobs_waiting_many), style = Type.caption2, color = palette.secondary)
        }
    }
}

@Composable
private fun headline(state: JobMonitor.State): String = when (state) {
    is JobMonitor.State.Idle -> stringResource(R.string.idle)
    is JobMonitor.State.Queued -> if (state.position > 0) stringResource(R.string.queued_ahead, state.position) else stringResource(R.string.starting)
    is JobMonitor.State.Running -> stringResource(R.string.running)
    is JobMonitor.State.Finished -> state.message.ifEmpty { stringResource(R.string.done) }
    is JobMonitor.State.Failed -> state.message.ifEmpty { stringResource(R.string.failed) }
}

/**
 * The log, folded away.
 *
 * While something runs, two questions matter: is it still going, and did
 * anything go wrong. The header answers both. The lines are for whoever wants
 * them, and start hidden - on a phone they otherwise fill the screen.
 */
@Composable
fun ConsoleView(monitor: JobMonitor, height: Dp = 280.dp) {
    val palette = LocalPalette.current
    var open by rememberSaveable { mutableStateOf(false) }
    val turn by animateFloatAsState(if (open) 1f else 0f, tween(200), label = "console")
    val tally = monitor.tally
    val summary = listOfNotNull(
        stringResource(if (monitor.state.isBusy) R.string.console_running else R.string.console_done),
        if (tally.errors > 0) oneOrMany(tally.errors, R.string.console_error_one, R.string.console_error_many) else null,
        if (tally.missing > 0) oneOrMany(tally.missing, R.string.console_missing_one, R.string.console_missing_many) else null,
    ).joinToString(" · ")
    Column {
        Row(Modifier.fillMaxWidth().tap { open = !open }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Symbol(Icons.chevronRight, 18.dp, palette.secondary, Modifier.graphicsLayer { rotationZ = 90 * turn })
            Text(stringResource(R.string.console_title), style = Type.subheadline.medium())
            Text(
                summary, Modifier.weight(1f), Type.caption,
                if (tally.errors > 0) palette.red else if (tally.missing > 0) palette.orange else palette.secondary, maxLines = 1,
            )
            Text("${monitor.lines.size}", style = Type.caption.digits(), color = palette.secondary)
        }
        if (open) {
            Spacer(Modifier.height(8.dp))
            LogView(monitor.lines, height)
        }
    }
}

/** Monospaced live log that stays at its end while new lines arrive – unless someone has scrolled up to read. */
@Composable
private fun LogView(lines: List<LogLine>, height: Dp) {
    val palette = LocalPalette.current
    val state = rememberLazyListState(initialFirstVisibleItemIndex = (lines.size - 1).coerceAtLeast(0))
    var follow by remember { mutableStateOf(true) }
    LaunchedEffect(state) { snapshotFlow { state.isScrollInProgress }.collect { if (!it) follow = !state.canScrollForward } }
    LaunchedEffect(lines.size) { if (follow && lines.isNotEmpty()) state.scrollToItem(lines.lastIndex) }
    SelectionContainer {
        LazyColumn(
            Modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(12.dp)).background(palette.fill), state, PaddingValues(10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            items(lines.size, contentType = { 0 }) { index ->
                val line = lines[index]
                Text(line.text, Modifier.fillMaxWidth(), Type.mono, when (line.kind) {
                    LogKind.OK -> palette.green
                    LogKind.WARNING -> palette.orange
                    LogKind.ERROR -> palette.red
                    LogKind.PLAIN -> if (line.rule) palette.secondary else palette.label
                })
            }
        }
    }
}
