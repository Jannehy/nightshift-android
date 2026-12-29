package com.jannehy.nightshift.ui

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.jannehy.nightshift.R
import com.jannehy.nightshift.core.CookieStatus
import com.jannehy.nightshift.core.JobMonitor
import com.jannehy.nightshift.core.NavidromeUser
import com.jannehy.nightshift.core.Session
import com.jannehy.nightshift.core.attempt
import com.jannehy.nightshift.kit.*
import kotlinx.coroutines.delay

/** Where links may come from; the name stands under the field once one is recognised. */
private val SOURCES = listOf("spotify.com" to "Spotify", "soundcloud.com" to "SoundCloud", "youtube.com" to "YouTube", "youtu.be" to "YouTube")

@Composable
fun DownloadsScreen(session: Session, seen: Boolean, state: LazyListState) {
    val context = LocalContext.current
    val monitor = session.downloads
    val nightly = session.nightly
    var cookieWarnings by remember { mutableStateOf<List<CookieStatus>>(emptyList()) }

    // Cheap and cached on the server side, so it can run on every visit.
    WhileSeen(seen) {
        attempt { session.api?.cookieStatus() }.getOrNull()?.let { all -> cookieWarnings = all.cookies.filter { it.needsAttention } }
    }
    WhileSeen(seen, session.discoverAllowed) { session.watchRuns() }
    // Discover queues one job per package: look out for the next one instead
    // of keeping "Done" on screen.
    WhileSeen(seen) {
        while (true) {
            delay(5_000)
            monitor.pickUpNext()
            nightly.pickUpNext()
        }
    }

    Page(
        stringResource(R.string.tab_downloads), state = state, spacing = 16.dp, buttons = listOf(queueButton(monitor.queue)).filter { it.isNotEmpty() },
        refresh = { monitor.restore(); nightly.restore(); session.refreshRuns() },
    ) {
        if (cookieWarnings.isNotEmpty()) item(key = "cookies") { CookieBanner(cookieWarnings) }
        item(key = "link") { LinkCard(session, monitor) }
        if (session.runs.isNotEmpty()) item(key = "runs") { DiscoverRunsCard(session.runs) }
        if (monitor.state != JobMonitor.State.Idle || monitor.lines.isNotEmpty()) item(key = "job") {
            Card(spacing = 12.dp) {
                JobStatusView(monitor)
                ConsoleView(monitor)
            }
        }
        monitor.trouble?.let { e -> item(key = "trouble") { ErrorBanner(errorText(context, e)) { monitor.trouble = null } } }
        item(key = "nightly") { NightlyCard(session, nightly) }
    }
}

@Composable
private fun LinkCard(session: Session, monitor: JobMonitor) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val palette = LocalPalette.current
    var link by rememberSaveable { mutableStateOf("") }
    var sent by rememberSaveable { mutableStateOf("") }
    var keepInSync by rememberSaveable { mutableStateOf(false) }
    var owner by rememberSaveable { mutableStateOf<String?>(null) }
    var users by remember { mutableStateOf<List<NavidromeUser>>(emptyList()) }

    LaunchedEffect(session.navidromeEnabled) {
        if (!session.navidromeEnabled) return@LaunchedEffect
        attempt { session.api?.navidromeUsers() }.getOrNull()?.takeIf { it.enabled }?.let {
            users = it.users
            // Start on the signed-in user's own account: picking "public"
            // hands the playlist to the server's first admin instead of to
            // the person downloading it.
            if (it.defaultOwner != null) owner = it.defaultOwner
        }
    }
    // A link that got nowhere comes back into the field.
    LaunchedEffect(monitor.trouble) { if (monitor.trouble != null && link.isEmpty()) link = sent }

    val source = SOURCES.firstOrNull { link.contains(it.first, ignoreCase = true) }?.second
    // Only a playlist can be kept in sync or handed to someone; for an album
    // or a single track both controls were just noise. Same test as the web.
    val isPlaylist = isPlaylistLink(link)
    val ready = source != null && !monitor.state.isBusy
    val start = start@{
        if (!ready) return@start
        focus.clearFocus()
        val target = link.trim()
        val hand = if (isPlaylist) owner else null
        val sync = keepInSync && session.syncEnabled && isPlaylist
        sent = target
        monitor.start { session.api!!.startDownload(target, hand, sync) }
        link = ""
    }

    Card(spacing = 14.dp) {
        Text(stringResource(R.string.paste_link), style = Type.footnote, color = palette.secondary)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            FieldBox(Modifier.weight(1f)) {
                TypeField(link, "https://…", { link = it }, Modifier.fillMaxWidth(), type = KeyboardType.Uri, action = ImeAction.Go, onAction = start)
            }
            TintedButton(null, Icons.paste, label = stringResource(R.string.paste_from_clipboard), height = 44.dp) { clipboardText(context)?.let { link = it.trim() } }
        }
        if (link.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            val tint = if (source != null) palette.green else palette.orange
            Symbol(if (source != null) Icons.checkCircle else Icons.error, 16.dp, tint)
            Text(source ?: stringResource(R.string.unsupported_link), style = Type.caption, color = tint)
        }
        if (session.syncEnabled && isPlaylist) CardSwitch(stringResource(R.string.keep_in_sync), stringResource(R.string.keep_in_sync_help), keepInSync) { keepInSync = it }
        if (session.navidromeEnabled && isPlaylist && users.isNotEmpty()) CardChoice(
            stringResource(R.string.playlist_owner), owner,
            listOf(null to stringResource(R.string.visibility_public)) + users.map { it.id to it.name.ifEmpty { it.userName } },
        ) { owner = it }
        ProminentButton(stringResource(R.string.start_download), Modifier.fillMaxWidth(), Icons.downloads, enabled = ready, onClick = start)
    }
}

/** The web page's test. A SoundCloud short link could be anything, so it
 *  counts as a playlist to be safe. */
private fun isPlaylistLink(link: String): Boolean {
    val text = link.lowercase()
    return "playlist" in text || "/sets/" in text || "?list=" in text || "&list=" in text || "on.soundcloud.com" in text
}

private fun clipboardText(context: Context): String? {
    val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    return manager?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
}
