package com.jannehy.nightshift.ui

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.jannehy.nightshift.R
import com.jannehy.nightshift.core.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/** Playlist kinds; the first four need Claude, the last two only play data. */
enum class DiscoverKind(val key: String, val title: Int, val detail: Int, val needsAi: Boolean) {
    GENRE("genre", R.string.kind_genre, R.string.kind_genre_d, true),
    PROMPT("prompt", R.string.kind_prompt, R.string.kind_prompt_d, true),
    MONTHLY("monthly", R.string.kind_monthly, R.string.kind_monthly_d, true),
    WEEKLY("weekly", R.string.kind_weekly, R.string.kind_weekly_d, true),
    REDISCOVER("rediscover", R.string.kind_rediscover, R.string.kind_rediscover_d, false),
    ROTATION("rotation", R.string.kind_rotation, R.string.kind_rotation_d, false);

    /** What the web page preselects for the kind. */
    val defaultSchedule: String
        get() = when (this) {
            MONTHLY -> "monthly"
            WEEKLY, ROTATION -> "weekly"
            else -> "once"
        }

    companion object {
        fun of(key: String) = entries.firstOrNull { it.key == key }
    }
}

/** Family names are identifiers; the two that are words get translated. */
fun familyName(context: Context, family: String): String = when (family) {
    "Classical & Film" -> context.getString(R.string.family_classical)
    "Other" -> context.getString(R.string.family_other)
    else -> family
}

/** Nightshift 2.0 names its errors; the known ones are said in the app's language. */
fun errorText(context: Context, e: Throwable): String {
    val code = (e as? ApiException.Coded)?.code ?: return e.message ?: ""
    val res = when (code) {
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
        else -> return e.message ?: code
    }
    return context.getString(res)
}

/** The server logs `{k: key, ...}`; previews from before 2.0 kept plain text. */
private fun logLine(context: Context, entry: kotlinx.serialization.json.JsonElement): String {
    if (entry is JsonPrimitive) return entry.contentOrNull ?: ""
    val fields = entry as? JsonObject ?: return entry.toString()
    fun v(name: String) = (fields[name] as? JsonPrimitive)?.contentOrNull ?: ""
    return when (v("k")) {
        "split" -> context.getString(R.string.dlog_split, v("split"))
        "artists" -> context.getString(R.string.dlog_artists, familyName(context, v("fam")), v("n"))
        "none" -> context.getString(R.string.dlog_none, familyName(context, v("fam")))
        "chosen" -> context.getString(R.string.dlog_chosen, familyName(context, v("fam")), v("n"), v("of"))
        "done" -> context.getString(R.string.dlog_done, v("n"))
        "queued" -> context.getString(R.string.dlog_queued, v("n"))
        else -> v("k")
    }
}

/** Discover (server 2.0): profile, rules, growing the library, AI playlists. */
@Composable
fun DiscoverScreen(session: Session) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    var account by remember { mutableStateOf<String?>(null) }
    var profile by remember { mutableStateOf<DiscoverProfile?>(null) }
    var denied by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var expand by remember { mutableStateOf<ExpandState?>(null) }
    var playlists by remember { mutableStateOf<List<DiscoverPlaylist>>(emptyList()) }
    var rules by remember { mutableStateOf("") }
    var rulesSaved by remember { mutableStateOf(false) }
    var count by remember { mutableIntStateOf(100) }
    var playlistStatus by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    val runs by rememberDiscoverRuns(session)

    suspend fun loadPlaylists() {
        runCatching { session.api?.discoverPlaylists(account) }.getOrNull()?.let {
            playlists = it.playlists
        }
    }

    LaunchedEffect(account, reload) {
        val api = session.api ?: return@LaunchedEffect
        try {
            val p = api.discoverProfile(account)
            if (profile?.user != p.user) rules = p.rules
            profile = p
            account = p.user
            denied = null
            count = count.coerceIn(0, p.maxSongs)
        } catch (e: ApiException.Unauthorized) {
            session.handleUnauthorized()
            return@LaunchedEffect
        } catch (e: ApiException.Coded) {
            denied = errorText(context, e)
            return@LaunchedEffect
        } catch (e: Exception) {
            error = e.message
            return@LaunchedEffect
        }
        expand = runCatching { api.expandState(account) }.getOrNull()
        loadPlaylists()
    }

    // The search runs on the server; follow it while it does.
    LaunchedEffect(expand?.running, account) {
        while (expand?.running == true) {
            delay(2_500)
            runCatching { session.api?.expandState(account) }.getOrNull()?.let { expand = it }
        }
    }

    /** The playlist is built in the queue; its events say when it is done. */
    suspend fun follow(jobId: String) {
        val api = session.api ?: return
        while (true) {
            delay(3_000)
            val res = runCatching { api.discoverJob(jobId) }.getOrNull() ?: continue
            res.events.firstOrNull { it.type == "done" || it.type == "error" }?.let { ev ->
                playlistStatus = if (ev.type == "done") {
                    "✓ " + (ev.title?.let { context.getString(R.string.playlist_done, it, ev.count ?: 0) }
                        ?: ev.message.orEmpty())
                } else "⚠ " + ev.message.orEmpty()
                loadPlaylists()
                return
            }
            if (res.gone) { loadPlaylists(); return }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.tab_discover),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.weight(1f))
            profile?.takeIf { it.users.size > 1 }?.let { p ->
                AccountPicker(p.users, account ?: p.user) {
                    account = it
                    profile = null
                    expand = null
                }
            }
        }

        denied?.let {
            SectionCard {
                Icon(Icons.Default.AutoAwesome, null, tint = MaterialTheme.colorScheme.primary)
                Text(it, style = MaterialTheme.typography.bodyMedium)
            }
        }
        error?.let { ErrorBanner(it) { error = null } }

        val p = profile
        if (p == null) {
            if (denied == null && error == null) {
                Box(Modifier.fillMaxWidth().padding(40.dp), Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            return@Column
        }

        if (!p.ai) {
            InfoBanner(stringResource(if (p.admin) R.string.disc_noai else R.string.disc_noai_user))
        }

        // ---------------------------------------------------------- profile
        SectionCard {
            Text(stringResource(R.string.disc_profile), style = MaterialTheme.typography.titleMedium)
            val top = p.profile.take(12)
            val maxShare = top.firstOrNull()?.share ?: 1.0
            top.forEach { fam ->
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row {
                        Text(familyName(context, fam.family), Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium)
                        Text("%.1f %%".format(fam.share * 100),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    LinearProgressIndicator(
                        progress = { (fam.share / maxShare).toFloat() },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (fam.artists.isNotEmpty()) {
                        Text(fam.artists.take(5).joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Text(stringResource(R.string.disc_profile_hint, p.songs, p.untagged),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        // ------------------------------------------------------------ rules
        SectionCard {
            Text(stringResource(R.string.disc_rules), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.disc_rules_hint), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(
                value = rules,
                onValueChange = { rules = it.take(1000); rulesSaved = false },
                placeholder = { Text(stringResource(R.string.disc_rules_ph)) },
                minLines = 3,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = {
                    focusManager.clearFocus()
                    scope.launch {
                        runCatching { session.api?.saveDiscoverRules(rules, account) }
                            .onSuccess { rules = it ?: rules; rulesSaved = true }
                            .onFailure { error = errorText(context, it) }
                    }
                }) { Text(stringResource(R.string.save)) }
                if (rulesSaved) {
                    Text("✓ " + stringResource(R.string.saved),
                        style = MaterialTheme.typography.bodySmall, color = Color(0xFF4CAF50))
                }
            }
        }

        // ----------------------------------------------------- grow library
        SectionCard {
            Text(stringResource(R.string.disc_expand), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.disc_expand_hint), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            val step = if (p.maxSongs > 1000) 50 else 10
            val maxValue = maxOf(p.maxSongs, step)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Slider(
                    value = count.toFloat(),
                    onValueChange = { count = (it / step).toInt() * step },
                    valueRange = 0f..maxValue.toFloat(),
                    steps = maxOf(maxValue / step - 1, 0),
                    modifier = Modifier.weight(1f),
                )
                Text("$count", style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 12.dp))
            }
            FlowRowCompat {
                p.split(count).forEach { (fam, n) ->
                    Text(
                        buildAnnotatedString {
                            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("$n ") }
                            append(familyName(context, fam.family))
                        },
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
            }
            val state = expand
            Button(
                onClick = {
                    scope.launch {
                        runCatching { session.api?.startExpand(count, account) }
                            .onSuccess {
                                expand = runCatching { session.api?.expandState(account) }.getOrNull()
                            }
                            .onFailure { error = errorText(context, it) }
                    }
                },
                enabled = count > 0 && p.ai && state?.running != true,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Default.Search, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.disc_find))
            }
            if (state != null) {
                ExpandStatus(state, context,
                    onDrop = { index ->
                        scope.launch {
                            runCatching { session.api?.dropPick(index, account) }
                            expand = runCatching { session.api?.expandState(account) }.getOrNull()
                        }
                    },
                    onConfirm = {
                        scope.launch {
                            runCatching { session.api?.confirmExpand(account) }
                                .onFailure { error = errorText(context, it) }
                            expand = runCatching { session.api?.expandState(account) }.getOrNull()
                        }
                    })
            }
        }

        DiscoverRunsCard(runs)

        // -------------------------------------------------------- playlists
        PlaylistsSection(
            profile = p,
            playlists = playlists,
            status = playlistStatus,
            onCreate = { kind, genre, prompt, size, schedule ->
                scope.launch {
                    val lang = Locale.getDefault().language.take(2)
                    runCatching {
                        session.api?.createDiscoverPlaylist(kind.key, genre, prompt, size,
                            schedule, account, lang)
                    }.onSuccess { res ->
                        playlistStatus = context.getString(R.string.building)
                        loadPlaylists()
                        res?.jobId?.let { follow(it) }
                    }.onFailure { playlistStatus = "⚠ " + errorText(context, it) }
                }
            },
            onRebuild = { pl ->
                scope.launch {
                    runCatching { session.api?.rebuildDiscoverPlaylist(pl.id) }
                        .onSuccess { job ->
                            playlistStatus = context.getString(R.string.building)
                            job?.let { follow(it.jobId) }
                        }
                        .onFailure { playlistStatus = "⚠ " + errorText(context, it) }
                }
            },
            onSchedule = { pl, schedule ->
                scope.launch {
                    runCatching { session.api?.updateDiscoverPlaylist(pl.id, schedule) }
                    loadPlaylists()
                }
            },
            onDelete = { pl ->
                scope.launch {
                    runCatching { session.api?.deleteDiscoverPlaylist(pl.id) }
                    loadPlaylists()
                }
            },
        )

        Text(stringResource(R.string.disc_usage, p.usageMonth),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp))
        TextButton(onClick = { reload++ }) { Text(stringResource(R.string.refresh)) }
    }
}

@Composable
private fun AccountPicker(users: List<String>, current: String, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) {
            Icon(Icons.Default.Person, null, Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text(current)
        }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            users.forEach { name ->
                DropdownMenuItem(text = { Text(name) }, onClick = { open = false; onPick(name) })
            }
        }
    }
}

@Composable
fun InfoBanner(text: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f))
            .padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.Default.Info, null, tint = MaterialTheme.colorScheme.primary)
        Text(text, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun ExpandStatus(
    state: ExpandState,
    context: Context,
    onDrop: (Int) -> Unit,
    onConfirm: () -> Unit,
) {
    val logLines = state.log.map { logLine(context, it) }
    when {
        state.running -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row {
                Text(stringResource(R.string.disc_searching), Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium)
                Text("${(state.progress * 100).toInt()} %", style = MaterialTheme.typography.labelMedium)
            }
            LinearProgressIndicator(progress = { state.progress.toFloat() },
                modifier = Modifier.fillMaxWidth())
            LogLines(logLines)
        }
        !state.error.isNullOrEmpty() -> ErrorBanner(state.error)
        state.picks.isNotEmpty() -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.disc_found, state.picks.size, state.cost),
                style = MaterialTheme.typography.bodyMedium)
            Button(onClick = onConfirm, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Download, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.disc_load_all))
            }
            state.picks.forEachIndexed { index, pick ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${pick.artist} – ${pick.title}", maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall)
                        pick.family?.let {
                            Text(familyName(context, it), style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    IconButton(onClick = { onDrop(index) }) {
                        Icon(Icons.Default.Close, stringResource(R.string.remove),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                HorizontalDivider()
            }
        }
        state.queued > 0 -> Text(stringResource(R.string.disc_inqueue, state.queued),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        logLines.isNotEmpty() -> LogLines(logLines)
    }
}

@Composable
private fun LogLines(lines: List<String>) {
    Column {
        lines.takeLast(8).forEach {
            Text(it, fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun PlaylistsSection(
    profile: DiscoverProfile,
    playlists: List<DiscoverPlaylist>,
    status: String?,
    onCreate: (DiscoverKind, String, String, Int, String) -> Unit,
    onRebuild: (DiscoverPlaylist) -> Unit,
    onSchedule: (DiscoverPlaylist, String) -> Unit,
    onDelete: (DiscoverPlaylist) -> Unit,
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    var kind by remember { mutableStateOf<DiscoverKind?>(null) }
    var genre by remember { mutableStateOf(profile.splitFamilies.firstOrNull()?.family ?: "") }
    var prompt by remember { mutableStateOf("") }
    var size by remember { mutableIntStateOf(50) }
    var schedule by remember { mutableStateOf("once") }
    var deleting by remember { mutableStateOf<DiscoverPlaylist?>(null) }

    SectionCard {
        Text(stringResource(R.string.disc_playlists), style = MaterialTheme.typography.titleMedium)
        DiscoverKind.entries.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                pair.forEach { k ->
                    val selected = kind == k
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 84.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .then(if (selected) Modifier.background(
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)) else Modifier)
                            .clickable {
                                kind = k
                                schedule = k.defaultSchedule
                            }
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(stringResource(k.title), style = MaterialTheme.typography.titleSmall,
                            color = if (selected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurface)
                        Text(stringResource(k.detail), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }

        kind?.let { k ->
            if (k == DiscoverKind.GENRE) {
                Choice(stringResource(R.string.genre),
                    profile.splitFamilies.map { it.family to familyName(context, it.family) },
                    genre) { genre = it }
            }
            if (k == DiscoverKind.PROMPT) {
                OutlinedTextField(prompt, { prompt = it.take(300) },
                    placeholder = { Text(stringResource(R.string.disc_prompt_ph)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                    modifier = Modifier.fillMaxWidth())
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.songs_n, size), Modifier.weight(1f))
                IconButton(onClick = { size = (size - 10).coerceAtLeast(10) }) {
                    Icon(Icons.Default.Remove, null)
                }
                IconButton(onClick = { size = (size + 10).coerceAtMost(300) }) {
                    Icon(Icons.Default.Add, null)
                }
            }
            Choice(stringResource(R.string.refresh_schedule), scheduleOptions(context), schedule) {
                schedule = it
            }
            Button(
                onClick = {
                    focusManager.clearFocus()
                    onCreate(k, genre, prompt, size, schedule)
                },
                enabled = (!k.needsAi || profile.ai) &&
                    (k != DiscoverKind.PROMPT || prompt.isNotBlank()),
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.create_playlist)) }
        }

        status?.let {
            Text(it, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        playlists.forEach { pl ->
            HorizontalDivider()
            val kindOf = DiscoverKind.of(pl.kind)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(pl.lastTitle?.takeIf { it.isNotEmpty() }
                    ?: pl.title?.takeIf { it.isNotEmpty() }
                    ?: kindOf?.let { stringResource(it.title) } ?: pl.kind,
                    style = MaterialTheme.typography.titleSmall)
                Text(playlistInfo(context, pl), style = MaterialTheme.typography.bodySmall,
                    color = if (pl.lastError.isNullOrEmpty()) MaterialTheme.colorScheme.onSurfaceVariant
                            else MaterialTheme.colorScheme.error)
                if (!pl.lastNote.isNullOrEmpty() && pl.lastError.isNullOrEmpty()) {
                    Text(pl.lastNote, style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3,
                        overflow = TextOverflow.Ellipsis)
                }
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f)) {
                        Choice(null, scheduleOptions(context), pl.schedule ?: "once") {
                            onSchedule(pl, it)
                        }
                    }
                    OutlinedButton(onClick = { onRebuild(pl) },
                        enabled = profile.ai || kindOf?.needsAi == false) {
                        Text(stringResource(R.string.rebuild))
                    }
                    IconButton(onClick = { deleting = pl }) {
                        Icon(Icons.Default.Delete, stringResource(R.string.delete),
                            tint = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }

    deleting?.let { pl ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.delete_playlist_q,
                pl.lastTitle ?: pl.title ?: pl.kind)) },
            confirmButton = {
                TextButton(onClick = { onDelete(pl); deleting = null }) {
                    Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

private fun scheduleOptions(context: Context) = listOf(
    "once" to context.getString(R.string.sched_once),
    "weekly" to context.getString(R.string.sched_weekly),
    "monthly" to context.getString(R.string.sched_monthly),
)

private fun playlistInfo(context: Context, pl: DiscoverPlaylist): String {
    pl.lastError?.takeIf { it.isNotEmpty() }?.let { return "⚠ $it" }
    val run = pl.lastRun ?: return context.getString(R.string.pl_pending)
    if (run <= 0) return context.getString(R.string.pl_pending)
    val whenText = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
        .format(Date((run * 1000).toLong()))
    return pl.lastCount?.takeIf { it > 0 }
        ?.let { context.getString(R.string.pl_info, it, whenText) } ?: whenText
}

/** A labelled drop-down over (value, label) pairs. */
@Composable
private fun Choice(label: String?, options: List<Pair<String, String>>, value: String,
                   onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val current = options.firstOrNull { it.first == value }?.second ?: value
    Box {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            Text(if (label != null) "$label: $current" else current, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            options.forEach { (key, text) ->
                DropdownMenuItem(text = { Text(text) }, onClick = { open = false; onPick(key) })
            }
        }
    }
}

/** Chips that wrap; FlowRow is still experimental in this Compose version. */
@Composable
private fun FlowRowCompat(content: @Composable () -> Unit) {
    androidx.compose.ui.layout.Layout(content = content) { measurables, constraints ->
        val spacing = 6.dp.roundToPx()
        val placeables = measurables.map { it.measure(constraints.copy(minWidth = 0)) }
        var x = 0
        var y = 0
        var rowHeight = 0
        val positions = placeables.map { pl ->
            if (x > 0 && x + pl.width > constraints.maxWidth) {
                x = 0
                y += rowHeight + spacing
                rowHeight = 0
            }
            val pos = x to y
            x += pl.width + spacing
            rowHeight = maxOf(rowHeight, pl.height)
            pos
        }
        layout(constraints.maxWidth, y + rowHeight) {
            placeables.forEachIndexed { i, pl -> pl.place(positions[i].first, positions[i].second) }
        }
    }
}
