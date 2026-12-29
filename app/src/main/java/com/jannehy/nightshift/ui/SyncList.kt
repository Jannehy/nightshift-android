package com.jannehy.nightshift.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.jannehy.nightshift.R
import com.jannehy.nightshift.core.ApiException
import com.jannehy.nightshift.core.NightshiftUser
import com.jannehy.nightshift.core.Session
import com.jannehy.nightshift.core.SyncItem
import com.jannehy.nightshift.core.attempt
import com.jannehy.nightshift.kit.*
import kotlinx.coroutines.launch

private val SOURCE_ORDER = listOf("spotify", "soundcloud", "youtube")

/** Playlists the nightly job keeps up to date – the sync registry plus
 *  spotDL's own sync files. */
@Stable
class SyncList(private val session: Session, private val context: Context) {
    private var items by mutableStateOf<List<SyncItem>>(emptyList())
    var loading by mutableStateOf(true)
        private set
    var error by mutableStateOf<String?>(null)
    val isAdmin: Boolean get() = session.isAdmin

    /** By where they come from, each by name. */
    val groups by derivedStateOf {
        items.distinctBy { it.id }.groupBy { it.source }.entries
            .sortedWith(compareBy({ SOURCE_ORDER.indexOf(it.key).takeIf { i -> i >= 0 } ?: 99 }, { it.key }))
            .map { (_, group) -> group.first().sourceLabel to group.sortedBy { it.name.lowercase() } }
    }

    suspend fun load() {
        val api = session.api ?: return
        attempt { api.syncPlaylists().entries }.onSuccess { items = it; error = null }
            .onFailure { if (it is ApiException.Unauthorized) session.handleUnauthorized() else error = errorText(context, it) }
        loading = false
    }

    /** Null, or what went wrong. */
    suspend fun save(item: SyncItem, name: String, owner: String?, public: Boolean?): String? {
        val api = session.api ?: return context.getString(R.string.not_signed_in)
        val failed = attempt { api.updateSyncMeta(item.url, item.file, name, owner, public) }.exceptionOrNull()
        if (failed == null) load()
        return failed?.let { errorText(context, it) }
    }

    suspend fun remove(item: SyncItem) {
        val api = session.api ?: return
        attempt { api.removeSyncItem(item.url, item.file) }
            .onSuccess { items = items.filterNot { it.id == item.id } }
            .onFailure { error = errorText(context, it) }
    }
}

fun LazyListScope.syncItems(list: SyncList, onEdit: (SyncItem) -> Unit) {
    list.error?.let { item(key = "error") { ErrorBanner(it, Modifier.padding(bottom = 14.dp)) { list.error = null } } }
    val groups = list.groups
    if (groups.isEmpty()) {
        if (list.loading) waiting()
        else if (list.error == null) item(key = "none") { Empty(Icons.sync, stringResource(R.string.nothing_in_sync_body), Modifier.padding(top = 60.dp), title = stringResource(R.string.nothing_in_sync)) }
        return
    }
    groups.forEachIndexed { g, (label, items) ->
        item(key = "group.$label", contentType = "group") {
            Text(label, Modifier.padding(start = 20.dp, top = if (g == 0) 0.dp else 22.dp, bottom = 8.dp), Type.headline, LocalPalette.current.secondary)
        }
        itemsIndexed(items, key = { _, it -> "sync." + it.id }, contentType = { _, _ -> "sync" }) { i, item ->
            // Owners open the same sheet, with the name as the only field.
            SyncRow(item, i == 0, i == items.lastIndex, if (list.isAdmin || item.canRemove) ({ onEdit(item) }) else null)
        }
    }
}

@Composable
private fun SyncRow(item: SyncItem, first: Boolean, last: Boolean, onEdit: (() -> Unit)?) {
    val palette = LocalPalette.current
    val owner = item.owner?.takeIf { it.isNotEmpty() }
    ListRow(first, last, 56.dp, onEdit) {
        Symbol(when (item.source) { "spotify" -> Icons.queueMusic; "soundcloud" -> Icons.cloud; "youtube" -> Icons.video; else -> Icons.note }, 24.dp, palette.accent)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(item.name, maxLines = 2)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Symbol(if (owner != null) Icons.person else if (item.isPublic) Icons.globe else Icons.lock, 15.dp, palette.secondary)
                Text(owner ?: stringResource(if (item.isPublic) R.string.visibility_public else R.string.visibility_private), style = Type.caption, color = palette.secondary, maxLines = 1)
            }
        }
        if (onEdit != null) Symbol(Icons.sliders, 21.dp, palette.secondary)
    }
}

@Composable
fun SyncEditor(session: Session, item: SyncItem, close: () -> Unit, onSave: suspend (String, String?, Boolean?) -> String?, onRemove: () -> Unit) {
    val overlay = LocalOverlay.current
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(item.name) }
    var public by remember { mutableStateOf(item.isPublic) }
    var owner by remember { mutableStateOf(item.owner.orEmpty()) }
    var users by remember { mutableStateOf<List<NightshiftUser>>(emptyList()) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val cancel = stringResource(R.string.cancel)
    val remove = stringResource(R.string.remove)
    val question = stringResource(R.string.remove_sync_q, item.name)

    LaunchedEffect(Unit) { if (session.isAdmin) users = attempt { session.api?.users() }.getOrNull().orEmpty() }

    SheetPage(item.name, BarButton(null, cancel, run = close), BarButton(null, stringResource(R.string.save), enabled = name.isNotBlank() && !saving) {
        saving = true
        scope.launch {
            // Owner and visibility are the admin's alone; sent by anyone else the server refuses the whole change.
            error = onSave(name.trim(), owner.ifEmpty { null }, if (session.isAdmin) public else null)
            saving = false
            if (error == null) close()
        }
    }, spacing = 0.dp) {
        error?.let { item(key = "error") { ErrorBanner(it, Modifier.padding(bottom = 16.dp)) { error = null } } }
        // The media server reads the name from the playlist file, which the
        // nightly run writes again - so this is the only place a rename lasts.
        item(key = "name") { Group(footer = stringResource(R.string.rename_help)) { FieldRow(name, stringResource(R.string.name), capitals = true) { name = it } } }
        if (session.isAdmin) item(key = "owner") {
            Group(footer = stringResource(R.string.visibility_help)) {
                val none = stringResource(R.string.none)
                val names = (users.map { it.username } + listOf(owner)).filter { it.isNotEmpty() }.distinct()
                ChoiceRow(stringResource(R.string.owner), owner, listOf("" to none) + names.map { it to it }) { owner = it }
                SwitchRow(stringResource(R.string.visibility_public), public) { public = it }
            }
        }
        if (item.canRemove) item(key = "remove") {
            Group { ActionRow(remove, danger = true) { overlay.ask(question, null, Answer(cancel), Answer(remove, danger = true) { close(); onRemove() }) } }
        }
    }
}
