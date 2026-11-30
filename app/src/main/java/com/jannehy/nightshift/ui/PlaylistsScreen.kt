package com.jannehy.nightshift.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jannehy.nightshift.R
import com.jannehy.nightshift.core.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * One tab for both kinds of playlists: the ones Nightshift keeps in sync, and -
 * for admins - every playlist in Navidrome. Navidrome's own web interface does
 * not reliably save changes from a phone, which is why the manager exists.
 */
@Composable
fun PlaylistsScreen(session: Session) {
    val showsManager = session.isAdmin && session.navidromeEnabled
    var tab by remember { mutableIntStateOf(0) }
    val effective = when {
        !session.syncEnabled -> 1
        !showsManager -> 0
        else -> tab
    }

    Column(Modifier.fillMaxSize()) {
        Text(stringResource(R.string.tab_playlists),
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp))
        if (showsManager && session.syncEnabled) {
            TabRow(selectedTabIndex = tab, modifier = Modifier.padding(top = 8.dp)) {
                Tab(selected = tab == 0, onClick = { tab = 0 },
                    text = { Text(stringResource(R.string.tab_sync)) })
                Tab(selected = tab == 1, onClick = { tab = 1 },
                    text = { Text("Navidrome") })
            }
        }
        when (effective) {
            0 -> SyncScreen(session, showTitle = false)
            else -> NavidromePlaylists(session)
        }
    }
}

@Composable
private fun NavidromePlaylists(session: Session) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var playlists by remember { mutableStateOf<List<NdPlaylist>>(emptyList()) }
    var users by remember { mutableStateOf<List<NdPlaylistUser>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var ownerFilter by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<NdPlaylist?>(null) }

    suspend fun load() {
        val api = session.api ?: return
        loading = true
        try {
            val res = api.ndPlaylists()
            playlists = res.playlists
            users = res.users
        } catch (e: ApiException.Unauthorized) {
            session.handleUnauthorized()
        } catch (e: Exception) {
            error = errorText(context, e)
        } finally {
            loading = false
        }
    }

    /** Every change goes out at once, like on the web page. */
    suspend fun update(pl: NdPlaylist, fields: Map<String, Any?>): Boolean {
        val api = session.api ?: return false
        return runCatching { api.updateNdPlaylist(pl.id, fields) }
            .onSuccess { updated ->
                playlists = playlists.map { if (it.id == pl.id) updated else it }
                notice = context.getString(
                    if (fields.size == 1 && fields.containsKey("public"))
                        (if (updated.isPublic) R.string.now_public else R.string.now_private)
                    else R.string.saved)
            }
            .onFailure { error = errorText(context, it) }
            .isSuccess
    }

    LaunchedEffect(Unit) { load() }

    val shown = playlists.filter { pl ->
        (ownerFilter.isEmpty() || pl.ownerId == ownerFilter) &&
            (query.isBlank() || pl.name.contains(query, ignoreCase = true) ||
                pl.ownerName.contains(query, ignoreCase = true))
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(top = 8.dp)) {
            OutlinedTextField(
                value = query, onValueChange = { query = it },
                placeholder = { Text(stringResource(R.string.search_playlists)) },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                singleLine = true, modifier = Modifier.weight(1f))
            OwnerFilter(users, ownerFilter) { ownerFilter = it }
            IconButton(onClick = { scope.launch { load() } }) {
                Icon(Icons.Default.Refresh, stringResource(R.string.refresh))
            }
        }
        error?.let { ErrorBanner(it) { error = null } }
        notice?.let {
            Text("✓ $it", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 6.dp))
            LaunchedEffect(it) { kotlinx.coroutines.delay(2500); notice = null }
        }
        if (loading && playlists.isEmpty()) {
            Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
        } else {
            Text(stringResource(R.string.n_playlists, shown.size),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp))
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 8.dp),
            ) {
                items(shown, key = { it.id }) { pl ->
                    Card(Modifier.fillMaxWidth().clickable { editing = pl }) {
                        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Cover(session, pl)
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(pl.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false))
                                    if (pl.nightshift) Icon(Icons.Default.Sync, null,
                                        Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                                    if (pl.smart) Icon(Icons.Default.AutoAwesome, null,
                                        Modifier.size(14.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Text("${pl.ownerName} · ${context.getString(R.string.songs_n, pl.songCount)} · ${pl.durationText}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            // The state under the switch says what the switch is for.
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Switch(checked = pl.isPublic, onCheckedChange = { value ->
                                    scope.launch { update(pl, mapOf("public" to value)) }
                                })
                                Text(stringResource(if (pl.isPublic) R.string.visibility_public
                                                    else R.string.visibility_private),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (pl.isPublic) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }

    editing?.let { pl ->
        PlaylistEditDialog(
            playlist = pl, users = users,
            onDismiss = { editing = null },
            onSave = { fields ->
                scope.launch {
                    if (fields.isEmpty() || update(pl, fields)) editing = null
                }
            },
            onDelete = { removeFile ->
                scope.launch {
                    runCatching { session.api?.deleteNdPlaylist(pl.id, removeFile) }
                        .onSuccess { res ->
                            playlists = playlists.filterNot { it.id == pl.id }
                            val failed = res?.error
                            if (failed != null) error = failed
                            else notice = context.getString(R.string.playlist_deleted)
                            editing = null
                        }
                        .onFailure { error = errorText(context, it); editing = null }
                }
            },
        )
    }
}

@Composable
private fun OwnerFilter(users: List<NdPlaylistUser>, value: String, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(Icons.Default.FilterList, stringResource(R.string.owner),
                tint = if (value.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant
                       else MaterialTheme.colorScheme.primary)
        }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text(stringResource(R.string.all_owners)) },
                onClick = { open = false; onPick("") })
            users.forEach { u ->
                DropdownMenuItem(text = { Text(u.userName) }, onClick = { open = false; onPick(u.id) })
            }
        }
    }
}

/** Navidrome's collage, fetched through Nightshift with the session cookie. */
@Composable
private fun Cover(session: Session, pl: NdPlaylist) {
    var image by remember(pl.id, pl.updatedAt) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(pl.id, pl.updatedAt) {
        val bytes = session.api?.ndPlaylistCover(pl.id, pl.updatedAt) ?: return@LaunchedEffect
        image = withContext(Dispatchers.Default) {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
        }
    }
    Box(Modifier.size(46.dp).clip(RoundedCornerShape(8.dp))
        .background(MaterialTheme.colorScheme.surfaceVariant), Alignment.Center) {
        val img = image
        if (img != null) {
            Image(img, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Icon(Icons.Default.QueueMusic, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun PlaylistEditDialog(
    playlist: NdPlaylist,
    users: List<NdPlaylistUser>,
    onDismiss: () -> Unit,
    onSave: (Map<String, Any?>) -> Unit,
    onDelete: (Boolean) -> Unit,
) {
    var name by remember { mutableStateOf(playlist.name) }
    var comment by remember { mutableStateOf(playlist.comment) }
    var ownerId by remember { mutableStateOf(playlist.ownerId) }
    var isPublic by remember { mutableStateOf(playlist.isPublic) }
    var removeFile by remember { mutableStateOf(true) }
    var confirmDelete by remember { mutableStateOf(false) }
    var ownerOpen by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(playlist.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.name)) },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(comment, { comment = it },
                    label = { Text(stringResource(R.string.comment)) },
                    minLines = 2, maxLines = 5, modifier = Modifier.fillMaxWidth())
                Box {
                    OutlinedButton(onClick = { ownerOpen = true }, modifier = Modifier.fillMaxWidth()) {
                        Text("${stringResource(R.string.owner)}: " +
                            (users.firstOrNull { it.id == ownerId }?.userName ?: playlist.ownerName))
                    }
                    DropdownMenu(ownerOpen, onDismissRequest = { ownerOpen = false }) {
                        users.forEach { u ->
                            DropdownMenuItem(text = { Text(u.userName) },
                                onClick = { ownerId = u.id; ownerOpen = false })
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.visibility_public), Modifier.weight(1f))
                    Switch(checked = isPublic, onCheckedChange = { isPublic = it })
                }
                if (playlist.nightshift) {
                    Text(stringResource(R.string.pl_synced_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                HorizontalDivider()
                if (playlist.file.isNotEmpty() && !playlist.nightshift) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = removeFile, onCheckedChange = { removeFile = it })
                        Text(stringResource(R.string.pl_move_file),
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
                TextButton(onClick = { confirmDelete = true }) {
                    Text(stringResource(R.string.delete_playlist), color = MaterialTheme.colorScheme.error)
                }
                if (playlist.nightshift) {
                    Text(stringResource(R.string.pl_remove_sync_first),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = {
                val fields = buildMap<String, Any?> {
                    if (name.trim() != playlist.name) put("name", name.trim())
                    if (comment != playlist.comment) put("comment", comment)
                    if (ownerId != playlist.ownerId) put("ownerId", ownerId)
                    if (isPublic != playlist.isPublic) put("public", isPublic)
                }
                onSave(fields)
            }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.delete_playlist_q, playlist.name)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    onDelete(removeFile && playlist.file.isNotEmpty())
                }) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}
