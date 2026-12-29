package com.jannehy.nightshift.ui

import android.media.AudioAttributes
import android.media.MediaPlayer
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.jannehy.nightshift.R
import com.jannehy.nightshift.core.ApiException
import com.jannehy.nightshift.core.SearchEntity
import com.jannehy.nightshift.core.SearchResult
import com.jannehy.nightshift.core.Session
import com.jannehy.nightshift.kit.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Composable
fun SearchScreen(session: Session, seen: Boolean, state: LazyListState, onQueued: () -> Unit) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val overlay = LocalOverlay.current
    val scope = rememberCoroutineScope()
    val monitor = session.downloads
    var term by rememberSaveable { mutableStateOf("") }
    var kind by rememberSaveable { mutableIntStateOf(0) }
    var results by remember { mutableStateOf<List<SearchResult>>(emptyList()) }
    var searching by remember { mutableStateOf<Job?>(null) }
    var searched by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val player = remember { PreviewPlayer() }

    // A preview ends with the page, and with the app.
    DisposableEffect(Unit) { onDispose { player.stop() } }
    LaunchedEffect(seen) {
        if (!seen) player.stop() else session.visible.collect { if (!it) player.stop() }
    }

    fun run() {
        val client = session.api ?: return
        val query = term.trim().ifEmpty { return }
        val entity = SearchEntity.entries[kind]
        focus.clearFocus()
        player.stop()
        searching?.cancel()
        searching = scope.launch {
            error = null
            try {
                results = client.search(query, entity).distinctBy { it.stableId }
                searched = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException.Unauthorized) {
                session.handleUnauthorized()
            } catch (e: Exception) {
                results = emptyList()
                error = errorText(context, e)
            }
            searching = null
        }
    }

    // As many covers side by side as stand at 150 dp, two on a phone.
    val width = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }.coerceAtMost(680.dp + PageSide * 2) - PageSide * 2
    val columns = ((width + 12.dp) / 162.dp).toInt().coerceAtLeast(1)
    val rows = remember(results, columns) { results.chunked(columns) }

    Page(stringResource(R.string.tab_search), state = state, spacing = 12.dp, buttons = listOf(queueButton(monitor.queue)).filter { it.isNotEmpty() }) {
        item(key = "field") { SearchField(term, stringResource(R.string.search_hint), onSearch = ::run) { term = it; if (it.isEmpty()) { results = emptyList(); searched = false } } }
        item(key = "kind") {
            Segmented(listOf(R.string.kind_tracks, R.string.kind_albums, R.string.kind_artists).map { stringResource(it) }, kind, Modifier.padding(bottom = 4.dp)) { kind = it; run() }
        }
        error?.let { item(key = "error") { ErrorBanner(it) { error = null } } }
        if (searching != null) item(key = "wheel") { Box(Modifier.fillMaxWidth().padding(top = 90.dp), Alignment.Center) { Spinner(28.dp) } }
        else if (results.isEmpty()) {
            if (error == null) item(key = "empty") { Empty(Icons.search, stringResource(if (searched) R.string.no_results else R.string.search_empty), Modifier.padding(top = 60.dp)) }
        } else items(rows, key = { it.first().stableId }, contentType = { "row" }) { row ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { result ->
                    ResultCard(result, player.isPlaying(result.preview), Modifier.weight(1f).fillMaxHeight(), { player.toggle(result.preview) }) {
                        val client = session.api ?: return@ResultCard
                        player.stop()
                        if (monitor.state.isBusy) { overlay.say(context.getString(R.string.already_running), Icons.clock); return@ResultCard }
                        monitor.start { if (result.kind == "album" && result.id != null) client.downloadAlbum(result.id) else client.downloadFromQuery(result.query) }
                        overlay.say(context.getString(R.string.queued_item, result.title), Icons.downloads)
                        onQueued()
                    }
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun ResultCard(result: SearchResult, playing: Boolean, modifier: Modifier, onPreview: () -> Unit, onDownload: () -> Unit) {
    val palette = LocalPalette.current
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(palette.card).padding(10.dp)) {
        Box {
            Artwork(result.artwork, Modifier.fillMaxWidth().aspectRatio(1f), corner = 12.dp, icon = if (result.kind == "artist") Icons.person else Icons.note, iconSize = 40.dp)
            if (!result.preview.isNullOrEmpty()) Box(
                Modifier.align(Alignment.BottomEnd).padding(2.dp).size(44.dp).tap(onClick = onPreview), Alignment.Center,
            ) {
                Box(Modifier.size(32.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)), Alignment.Center) {
                    Symbol(if (playing) Icons.pause else Icons.play, 20.dp, Color.White, label = "Preview")
                }
            }
        }
        Text(result.title, Modifier.padding(top = 8.dp), Type.subheadline.medium(), maxLines = 2)
        Text(subtitle(result), Modifier.padding(top = 2.dp, bottom = 10.dp), Type.caption, palette.secondary, maxLines = 1)
        Spacer(Modifier.weight(1f))
        TintedButton(stringResource(if (result.kind == "album") R.string.album else R.string.download), Icons.downloads, Modifier.fillMaxWidth(), onClick = onDownload)
    }
}

@Composable
private fun subtitle(result: SearchResult): String = listOfNotNull(
    result.artist.takeIf { result.kind != "artist" },
    result.durationText,
    result.trackCount?.let { stringResource(R.string.tracks_count, it) },
    result.genre,
    result.releaseYear.takeIf { result.kind == "album" },
).filter { it.isNotEmpty() }.joinToString(" · ")

/** Plays the 30-second iTunes previews. One at a time. */
private class PreviewPlayer {
    private var player: MediaPlayer? = null
    private var current by mutableStateOf<String?>(null)

    fun isPlaying(url: String?): Boolean = url != null && url == current

    fun toggle(url: String?) {
        if (url.isNullOrEmpty()) return
        if (current == url) { stop(); return }
        stop()
        player = MediaPlayer().apply {
            setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            setOnPreparedListener { it.start() }
            setOnCompletionListener { stop() }
            setOnErrorListener { _, _, _ -> stop(); true }
            if (runCatching { setDataSource(url); prepareAsync() }.isFailure) { release(); return }
        }
        current = url
    }

    fun stop() {
        runCatching { player?.release() }
        player = null
        current = null
    }
}
