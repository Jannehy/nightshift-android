package com.jannehy.nightshift.ui

import android.content.Context
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.jannehy.nightshift.R
import com.jannehy.nightshift.core.ApiException
import com.jannehy.nightshift.core.NdPlaylist
import com.jannehy.nightshift.core.NdPlaylistUser
import com.jannehy.nightshift.core.Session
import com.jannehy.nightshift.core.attempt
import com.jannehy.nightshift.kit.*
import kotlinx.coroutines.launch

/**
 * One tab for both kinds of playlists: the ones Nightshift keeps in sync, and -
 * for admins - every playlist in Navidrome. Navidrome's own web interface does
 * not reliably save changes from a phone, which is why the manager exists.
 */
@Composable
fun PlaylistsScreen(session: Session, seen: Boolean, state: LazyListState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheets = LocalSheets.current
    val overlay = LocalOverlay.current
    val showsManager = session.isAdmin && session.navidromeEnabled
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val shown = when {
        !session.syncEnabled -> 1
        !showsManager -> 0
        else -> tab
    }
    val sync = remember(session.api) { SyncList(session, context) }
    val manager = remember(session.api) { Manager(session, context) }
    val anchor = rememberAnchor()

    WhileSeen(seen, shown) { if (shown == 0) sync.load() else manager.load() }

    val allOwners = stringResource(R.string.all_owners)
    val ownerWord = stringResource(R.string.owner)
    val buttons = if (shown == 1 && manager.users.isNotEmpty()) listOf(listOf(BarButton(Icons.filter, ownerWord, anchor) {
        overlay.menu(
            anchor, listOf(MenuItem(allOwners, checked = manager.owner.isEmpty()) { manager.owner = "" }),
            manager.users.map { MenuItem(it.userName, checked = manager.owner == it.id) { manager.owner = it.id } },
        )
    })) else emptyList()

    Page(stringResource(R.string.tab_playlists), state = state, spacing = 0.dp, buttons = buttons, refresh = { if (shown == 0) sync.load() else manager.load() }) {
        if (session.syncEnabled && showsManager) item(key = "which") {
            Segmented(listOf(stringResource(R.string.tab_sync), "Navidrome"), shown, Modifier.padding(bottom = 16.dp)) { tab = it }
        }
        if (shown == 0) syncItems(sync) { item ->
            sheets.show { close ->
                SyncEditor(session, item, close, { name, owner, public -> sync.save(item, name, owner, public) }) { scope.launch { sync.remove(item) } }
            }
        }
        else managerItems(session, manager, { pl, public -> scope.launch { if (manager.setPublic(pl, public)) overlay.say(context.getString(if (public) R.string.now_public else R.string.now_private), Icons.check) } }) { pl ->
            sheets.show { close ->
                PlaylistEditor(pl, manager.users, close, { fields -> manager.update(pl, fields) }) { removeFile ->
                    scope.launch { if (manager.delete(pl, removeFile)) overlay.say(context.getString(R.string.playlist_deleted), Icons.trash) }
                }
            }
        }
    }
}

/** What the page says while there is nothing to list. */
internal fun LazyListScope.waiting() = item(key = "wheel") { Box(Modifier.fillMaxWidth().padding(top = 110.dp), Alignment.Center) { Spinner(28.dp) } }

/** A row of a list whose rows are laid out only when they come into view, with the line under it. */
@Composable
internal fun ListRow(first: Boolean, last: Boolean, lineFrom: Dp, onClick: (() -> Unit)?, content: @Composable RowScope.() -> Unit) = CardPart(first, last) {
    Box(if (onClick != null) Modifier.fillMaxWidth().tap(onClick = onClick) else Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 20.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
        ) { content() }
        if (!last) Line(Modifier.align(Alignment.BottomCenter).padding(start = lineFrom))
    }
}

/** Every playlist in Navidrome, and what an admin does with them. */
@Stable
private class Manager(private val session: Session, private val context: Context) {
    var playlists by mutableStateOf<List<NdPlaylist>>(emptyList())
        private set
    var users by mutableStateOf<List<NdPlaylistUser>>(emptyList())
        private set
    var loading by mutableStateOf(true)
        private set
    var error by mutableStateOf<String?>(null)
    var query by mutableStateOf("")
    var owner by mutableStateOf("")

    val shown by derivedStateOf {
        val words = query.trim()
        playlists.filter {
            (owner.isEmpty() || it.ownerId == owner) && (words.isEmpty() || it.name.contains(words, ignoreCase = true) || it.ownerName.contains(words, ignoreCase = true))
        }
    }

    suspend fun load() {
        val api = session.api ?: return
        attempt { api.ndPlaylists() }.onSuccess {
            playlists = it.playlists
            users = it.users
            error = null
        }.onFailure { if (it is ApiException.Unauthorized) session.handleUnauthorized() else error = errorText(context, it) }
        loading = false
    }

    private fun put(playlist: NdPlaylist) { playlists = playlists.map { if (it.id == playlist.id) playlist else it } }

    /** The switch turns at once and turns back when the server does not want to. */
    suspend fun setPublic(playlist: NdPlaylist, public: Boolean): Boolean {
        put(playlist.copy(isPublic = public))
        val failed = update(playlist, mapOf("public" to public))
        if (failed != null) { put(playlist); error = failed }
        return failed == null
    }

    /** Every change goes out at once, like on the web page. Null, or what went wrong. */
    suspend fun update(playlist: NdPlaylist, fields: Map<String, Any?>): String? {
        val api = session.api ?: return context.getString(R.string.not_signed_in)
        return attempt { api.updateNdPlaylist(playlist.id, fields) }.onSuccess(::put).exceptionOrNull()?.let { errorText(context, it) }
    }

    suspend fun delete(playlist: NdPlaylist, removeFile: Boolean): Boolean {
        val api = session.api ?: return false
        val result = attempt { api.deleteNdPlaylist(playlist.id, removeFile) }
        result.onSuccess { playlists = playlists.filterNot { it.id == playlist.id } }
        error = result.fold({ it.error }, { errorText(context, it) })
        return error == null
    }
}

private fun LazyListScope.managerItems(session: Session, manager: Manager, onPublic: (NdPlaylist, Boolean) -> Unit, onOpen: (NdPlaylist) -> Unit) {
    item(key = "field") { SearchField(manager.query, stringResource(R.string.search_playlists), Modifier.padding(bottom = 14.dp)) { manager.query = it } }
    manager.error?.let { item(key = "error") { ErrorBanner(it, Modifier.padding(bottom = 14.dp)) { manager.error = null } } }
    val shown = manager.shown
    if (manager.loading && manager.playlists.isEmpty()) return waiting()
    item(key = "count") { Text(stringResource(R.string.n_playlists, shown.size), Modifier.padding(start = 20.dp, bottom = 8.dp), Type.headline, LocalPalette.current.secondary) }
    itemsIndexed(shown, key = { _, it -> it.id }, contentType = { _, _ -> "playlist" }) { i, playlist ->
        PlaylistRow(session, playlist, i == 0, i == shown.lastIndex, { onPublic(playlist, it) }) { onOpen(playlist) }
    }
}

@Composable
private fun PlaylistRow(session: Session, playlist: NdPlaylist, first: Boolean, last: Boolean, onPublic: (Boolean) -> Unit, onOpen: () -> Unit) {
    val palette = LocalPalette.current
    ListRow(first, last, 78.dp, onOpen) {
        // Navidrome's collage, fetched through Nightshift with the session cookie.
        Artwork(remember(playlist.id, playlist.updatedAt) { session.api?.ndPlaylistCover(playlist.id, playlist.updatedAt) }, Modifier.size(46.dp), icon = Icons.queueMusic)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(playlist.name, Modifier.weight(1f, fill = false), maxLines = 1)
                if (playlist.nightshift) Symbol(Icons.sync, 15.dp, palette.accent)
                if (playlist.smart) Symbol(Icons.wand, 15.dp, palette.secondary)
            }
            Text("${playlist.ownerName} · ${stringResource(R.string.songs_n, playlist.songCount)} · ${playlist.durationText}", style = Type.caption, color = palette.secondary, maxLines = 1)
        }
        // The state under the switch says what the switch is for.
        Column(
            Modifier.toggleable(playlist.isPublic, remember { MutableInteractionSource() }, null, role = Role.Switch, onValueChange = onPublic),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Switch(playlist.isPublic)
            Text(stringResource(if (playlist.isPublic) R.string.visibility_public else R.string.visibility_private), style = Type.caption2, color = if (playlist.isPublic) palette.accent else palette.secondary, maxLines = 1)
        }
    }
}

@Composable
private fun PlaylistEditor(playlist: NdPlaylist, users: List<NdPlaylistUser>, close: () -> Unit, onSave: suspend (Map<String, Any?>) -> String?, onDelete: (Boolean) -> Unit) {
    val overlay = LocalOverlay.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(playlist.name) }
    var comment by remember { mutableStateOf(playlist.comment) }
    var ownerId by remember { mutableStateOf(playlist.ownerId) }
    var public by remember { mutableStateOf(playlist.isPublic) }
    var removeFile by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val fields = buildMap<String, Any?> {
        if (name.trim() != playlist.name) put("name", name.trim())
        if (comment != playlist.comment) put("comment", comment)
        if (ownerId != playlist.ownerId) put("ownerId", ownerId)
        if (public != playlist.isPublic) put("public", public)
    }
    // Only a file the next scan would import again is worth asking about.
    val hasFile = playlist.file.isNotEmpty() && !playlist.nightshift
    val question = stringResource(R.string.delete_playlist_q, playlist.name)
    val cancel = stringResource(R.string.cancel)
    val delete = stringResource(R.string.delete)

    SheetPage(playlist.name, BarButton(null, cancel, run = close), BarButton(null, stringResource(R.string.save), enabled = name.isNotBlank() && fields.isNotEmpty() && !saving) {
        saving = true
        scope.launch {
            error = onSave(fields)
            saving = false
            if (error == null) { close(); overlay.say(context.getString(R.string.saved), Icons.check) }
        }
    }, spacing = 0.dp) {
        error?.let { item(key = "error") { ErrorBanner(it, Modifier.padding(bottom = 16.dp)) { error = null } } }
        item(key = "words") {
            Group(footer = if (playlist.nightshift) stringResource(R.string.pl_synced_hint) else null) {
                FieldRow(name, stringResource(R.string.name), capitals = true) { name = it }
                FieldRow(comment, stringResource(R.string.comment), capitals = true, lines = 2) { comment = it }
            }
        }
        item(key = "owner") {
            Group {
                ChoiceRow(stringResource(R.string.owner), ownerId, users.map { it.id to it.userName }.ifEmpty { listOf(playlist.ownerId to playlist.ownerName) }) { ownerId = it }
                SwitchRow(stringResource(R.string.visibility_public), public) { public = it }
            }
        }
        item(key = "facts") {
            Group {
                ValueRow(stringResource(R.string.songs), "${playlist.songCount}")
                ValueRow(stringResource(R.string.duration), playlist.durationText)
                if (playlist.file.isNotEmpty()) ValueRow(stringResource(R.string.file), playlist.file.substringAfterLast('/'))
            }
        }
        item(key = "delete") {
            Group(footer = if (playlist.nightshift) stringResource(R.string.pl_remove_sync_first) else if (hasFile) stringResource(R.string.pl_move_file_why) else null) {
                if (hasFile) SwitchRow(stringResource(R.string.pl_move_file_too), removeFile) { removeFile = it }
                ActionRow(stringResource(R.string.delete_playlist), danger = true) {
                    overlay.ask(question, null, Answer(cancel), Answer(delete, danger = true) { close(); onDelete(removeFile && playlist.file.isNotEmpty()) })
                }
            }
        }
    }
}
