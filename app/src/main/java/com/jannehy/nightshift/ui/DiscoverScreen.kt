package com.jannehy.nightshift.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.jannehy.nightshift.R
import com.jannehy.nightshift.core.ApiException
import com.jannehy.nightshift.core.DiscoverPlaylist
import com.jannehy.nightshift.core.DiscoverProfile
import com.jannehy.nightshift.core.ExpandState
import com.jannehy.nightshift.core.Session
import com.jannehy.nightshift.core.attempt
import com.jannehy.nightshift.kit.*
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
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

    val icon: ImageVector
        get() = when (this) {
            GENRE -> Icons.star
            PROMPT -> Icons.quote
            MONTHLY -> Icons.calendar
            WEEKLY -> Icons.sparkles
            REDISCOVER -> Icons.history
            ROTATION -> Icons.loop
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

/** The server logs `{k: key, ...}`; previews from before 2.0 kept plain text. */
private fun logLine(context: Context, entry: JsonElement): String {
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

/** What became of the last playlist that was asked for. */
private class Built(val text: String, val kind: Kind) { enum class Kind { BUSY, DONE, FAILED } }

/** Discover (server 2.0): profile, rules, growing the library, AI playlists. */
@Composable
fun DiscoverScreen(session: Session, seen: Boolean, state: LazyListState) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val overlay = LocalOverlay.current
    val scope = rememberCoroutineScope()
    var account by rememberSaveable { mutableStateOf<String?>(null) }
    var profile by remember { mutableStateOf<DiscoverProfile?>(null) }
    var denied by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var expand by remember { mutableStateOf<ExpandState?>(null) }
    var playlists by remember { mutableStateOf<List<DiscoverPlaylist>>(emptyList()) }
    var rules by remember { mutableStateOf("") }
    var rulesSaved by remember { mutableStateOf(false) }
    var count by rememberSaveable { mutableIntStateOf(100) }
    var built by remember { mutableStateOf<Built?>(null) }

    suspend fun loadPlaylists() { attempt { session.api?.discoverPlaylists(account) }.getOrNull()?.let { playlists = it.playlists } }
    suspend fun loadExpand() { attempt { session.api?.expandState(account) }.getOrNull()?.let { expand = it } }

    suspend fun load() {
        val api = session.api ?: return
        try {
            val p = api.discoverProfile(account)
            // Rules someone is still writing are not overwritten by a look at the page.
            if (profile?.user != p.user) rules = p.rules
            profile = p
            account = p.user
            denied = null
            error = null
            count = count.coerceIn(0, p.maxSongs)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: ApiException.Unauthorized) {
            session.handleUnauthorized()
            return
        } catch (e: ApiException.Coded) {
            denied = errorText(context, e)
            return
        } catch (e: Exception) {
            error = errorText(context, e)
            return
        }
        coroutineScope {
            launch { loadExpand() }
            launch { loadPlaylists() }
        }
    }

    WhileSeen(seen, account) { load() }
    WhileSeen(seen) { session.watchRuns() }
    // The search runs on the server; follow it while it does.
    WhileSeen(seen, expand?.running, account) {
        while (expand?.running == true) {
            delay(2_500)
            loadExpand()
        }
    }

    /** The playlist is built in the queue; its events say when it is done. */
    suspend fun follow(jobId: String) {
        val api = session.api ?: return
        while (true) {
            delay(3_000)
            val res = attempt { api.discoverJob(jobId) }.getOrNull() ?: continue
            val end = res.events.firstOrNull { it.isTerminal }
            if (end != null) built =
                if (end.type == "done") Built(end.title?.let { context.getString(R.string.playlist_done, it, end.count ?: 0) } ?: end.message.orEmpty(), Built.Kind.DONE)
                else Built(end.message.orEmpty(), Built.Kind.FAILED)
            else if (res.gone) built = null
            if (end != null || res.gone) { loadPlaylists(); return }
        }
    }
    fun building() { built = Built(context.getString(R.string.building), Built.Kind.BUSY) }
    fun failed(e: Throwable) { built = Built(errorText(context, e), Built.Kind.FAILED) }

    val anchor = rememberAnchor()
    val p = profile
    val accounts = p?.users.orEmpty()
    val buttons = if (accounts.size > 1) listOf(listOf(BarButton(Icons.account, account ?: stringResource(R.string.account), anchor) {
        overlay.menu(anchor, accounts.map { name -> MenuItem(name, checked = name == (account ?: p?.user)) { if (name != account) { profile = null; expand = null; playlists = emptyList(); built = null; account = name } } })
    })) else emptyList()

    Page(stringResource(R.string.tab_discover), state = state, spacing = 16.dp, buttons = buttons, refresh = { load(); session.refreshRuns() }) {
        denied?.let { item(key = "denied") { Empty(Icons.sparkles, it, Modifier.padding(top = 60.dp)) } }
        error?.let { item(key = "error") { ErrorBanner(it) { error = null } } }
        if (denied != null) return@Page
        if (p == null) {
            if (error == null) waiting()
            return@Page
        }
        if (!p.ai) item(key = "noai") { InfoBanner(stringResource(if (p.admin) R.string.disc_noai else R.string.disc_noai_user)) }
        item(key = "profile") { ProfileCard(p) }
        item(key = "rules") {
            RulesCard(rules, rulesSaved, { rules = it.take(1000); rulesSaved = false }) {
                focus.clearFocus()
                scope.launch {
                    attempt { session.api?.saveDiscoverRules(rules, account) }
                        .onSuccess { rules = it ?: rules; rulesSaved = true }
                        .onFailure { error = errorText(context, it) }
                }
            }
        }
        item(key = "grow") {
            GrowCard(p, count, { count = it }, expand, onFind = {
                scope.launch {
                    attempt { session.api?.startExpand(count, account) }.onSuccess { loadExpand() }.onFailure { error = errorText(context, it) }
                }
            }, onDrop = { index ->
                scope.launch { attempt { session.api?.dropPick(index, account) }; loadExpand() }
            }, onConfirm = {
                scope.launch { attempt { session.api?.confirmExpand(account) }.onFailure { error = errorText(context, it) }; loadExpand(); session.refreshRuns() }
            })
        }
        if (session.runs.isNotEmpty()) item(key = "runs") { DiscoverRunsCard(session.runs) }
        item(key = "playlists") {
            PlaylistsCard(p, playlists, built, onCreate = { kind, genre, prompt, size, schedule ->
                building()
                scope.launch {
                    attempt { session.api?.createDiscoverPlaylist(kind.key, genre, prompt, size, schedule, account, Locale.getDefault().language.take(2)) }
                        .onSuccess { res -> loadPlaylists(); res?.jobId?.let { follow(it) } }
                        .onFailure(::failed)
                }
            }, onRebuild = { pl ->
                building()
                scope.launch { attempt { session.api?.rebuildDiscoverPlaylist(pl.id) }.onSuccess { job -> job?.let { follow(it.jobId) } }.onFailure(::failed) }
            }, onSchedule = { pl, schedule ->
                playlists = playlists.map { if (it.id == pl.id) it.copy(schedule = schedule) else it }
                scope.launch { attempt { session.api?.updateDiscoverPlaylist(pl.id, schedule) }.onFailure { error = errorText(context, it) }; loadPlaylists() }
            }, onDelete = { pl ->
                scope.launch { attempt { session.api?.deleteDiscoverPlaylist(pl.id) }.onFailure { error = errorText(context, it) }; loadPlaylists() }
            })
        }
        item(key = "cost") { Text(stringResource(R.string.disc_usage, p.usageMonth), Modifier.fillMaxWidth(), Type.footnote, LocalPalette.current.secondary, align = TextAlign.Center) }
    }
}

@Composable
private fun ProfileCard(profile: DiscoverProfile) {
    val context = LocalContext.current
    val palette = LocalPalette.current
    val top = profile.profile.take(12)
    val most = top.firstOrNull()?.share?.takeIf { it > 0 } ?: 1.0
    Card(spacing = 14.dp) {
        Text(stringResource(R.string.disc_profile), style = Type.headline)
        top.forEach { family ->
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(familyName(context, family.family), Modifier.weight(1f), Type.subheadline.medium(), maxLines = 1)
                    Text("%.1f %%".format(family.share * 100), style = Type.caption.digits(), color = palette.secondary)
                }
                Bar((family.share / most).toFloat(), height = 6.dp)
                if (family.artists.isNotEmpty()) Text(family.artists.take(5).joinToString(" · "), style = Type.caption, color = palette.secondary, maxLines = 1)
            }
        }
        Text(stringResource(R.string.disc_profile_hint, profile.songs, profile.untagged), style = Type.caption, color = palette.secondary)
    }
}

@Composable
private fun RulesCard(rules: String, saved: Boolean, onRules: (String) -> Unit, onSave: () -> Unit) {
    val palette = LocalPalette.current
    Card(spacing = 12.dp) {
        Text(stringResource(R.string.disc_rules), style = Type.headline)
        Text(stringResource(R.string.disc_rules_hint), style = Type.footnote, color = palette.secondary)
        FieldBox(Modifier.fillMaxWidth()) { TypeField(rules, stringResource(R.string.disc_rules_ph), onRules, Modifier.fillMaxWidth(), capitals = true, lines = 3) }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ProminentButton(stringResource(R.string.save), small = true, onClick = onSave)
            if (saved) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Symbol(Icons.check, 16.dp, palette.green)
                Text(stringResource(R.string.saved), style = Type.footnote, color = palette.green)
            }
        }
    }
}

@Composable
private fun GrowCard(profile: DiscoverProfile, count: Int, onCount: (Int) -> Unit, state: ExpandState?, onFind: () -> Unit, onDrop: (Int) -> Unit, onConfirm: () -> Unit) {
    val context = LocalContext.current
    val palette = LocalPalette.current
    val step = if (profile.maxSongs > 1000) 50 else 10
    val parts = remember(profile, count) { profile.split(count) }
    val title = stringResource(R.string.disc_expand)
    Card(spacing = 12.dp) {
        Text(title, style = Type.headline)
        Text(stringResource(R.string.disc_expand_hint), style = Type.footnote, color = palette.secondary)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Slider(count.toFloat(), 0f..maxOf(profile.maxSongs, step).toFloat(), step.toFloat(), Modifier.weight(1f), title) { onCount(it.toInt()) }
            Text("$count", Modifier.widthIn(min = 52.dp), Type.title2.digits(), palette.accent, align = TextAlign.End)
        }
        if (parts.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            parts.forEach { (family, n) ->
                Box(Modifier.clip(CircleShape).background(palette.fill).padding(horizontal = 10.dp, vertical = 5.dp)) {
                    Text(buildAnnotatedString {
                        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append("$n ") }
                        append(familyName(context, family.family))
                    }, style = Type.caption, maxLines = 1)
                }
            }
        }
        ProminentButton(stringResource(R.string.disc_find), Modifier.fillMaxWidth(), Icons.search, enabled = count > 0 && profile.ai && state?.running != true, onClick = onFind)
        if (state != null) ExpandStatus(state, onDrop, onConfirm)
    }
}

@Composable
private fun ExpandStatus(state: ExpandState, onDrop: (Int) -> Unit, onConfirm: () -> Unit) {
    val context = LocalContext.current
    val palette = LocalPalette.current
    val log = remember(state.log) { state.log.takeLast(8).map { logLine(context, it) } }
    when {
        state.running -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.disc_searching), Modifier.weight(1f), Type.footnote)
                Text("${(state.progress * 100).toInt()} %", style = Type.footnote.digits(), color = palette.secondary)
            }
            Bar(state.progress.toFloat())
            LogLines(log)
        }
        !state.error.isNullOrEmpty() -> ErrorBanner(state.error)
        state.picks.isNotEmpty() -> {
            Text(stringResource(R.string.disc_found, state.picks.size, state.cost), style = Type.footnote)
            ProminentButton(stringResource(R.string.disc_load_all), Modifier.fillMaxWidth(), Icons.downloads, onClick = onConfirm)
            Column {
                state.picks.forEachIndexed { index, pick ->
                    if (index > 0) Line()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(vertical = 7.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text("${pick.artist} – ${pick.title}", style = Type.footnote, maxLines = 1)
                            pick.family?.let { Text(familyName(context, it), style = Type.caption2, color = palette.secondary, maxLines = 1) }
                        }
                        IconButton(Icons.xCircle, stringResource(R.string.remove), size = 20.dp, color = palette.secondary) { onDrop(index) }
                    }
                }
            }
        }
        state.queued > 0 -> Text(stringResource(R.string.disc_inqueue, state.queued), style = Type.footnote, color = palette.secondary)
        log.isNotEmpty() -> LogLines(log)
    }
}

@Composable
private fun LogLines(lines: List<String>) = Column(verticalArrangement = Arrangement.spacedBy(2.dp)) { lines.forEach { Text(it, style = Type.mono, color = LocalPalette.current.secondary) } }

@Composable
private fun PlaylistsCard(
    profile: DiscoverProfile, playlists: List<DiscoverPlaylist>, built: Built?,
    onCreate: (DiscoverKind, String, String, Int, String) -> Unit, onRebuild: (DiscoverPlaylist) -> Unit,
    onSchedule: (DiscoverPlaylist, String) -> Unit, onDelete: (DiscoverPlaylist) -> Unit,
) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val palette = LocalPalette.current
    var kind by rememberSaveable { mutableStateOf<DiscoverKind?>(null) }
    var genre by rememberSaveable(profile.user) { mutableStateOf(profile.splitFamilies.firstOrNull()?.family ?: "") }
    var prompt by rememberSaveable { mutableStateOf("") }
    var size by rememberSaveable { mutableIntStateOf(50) }
    var schedule by rememberSaveable { mutableStateOf("once") }
    val schedules = scheduleOptions(context)

    Card(spacing = 12.dp) {
        Text(stringResource(R.string.disc_playlists), style = Type.headline)
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            DiscoverKind.entries.chunked(2).forEach { pair ->
                Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    pair.forEach { k -> KindTile(k, kind == k, Modifier.weight(1f).fillMaxHeight()) { if (kind == k) kind = null else { kind = k; schedule = k.defaultSchedule } } }
                }
            }
        }
        kind?.let { k ->
            if (k == DiscoverKind.GENRE) CardChoice(stringResource(R.string.genre), genre, profile.splitFamilies.map { it.family to familyName(context, it.family) }) { genre = it }
            if (k == DiscoverKind.PROMPT) FieldBox(Modifier.fillMaxWidth()) {
                TypeField(prompt, stringResource(R.string.disc_prompt_ph), { prompt = it.take(300) }, Modifier.fillMaxWidth(), action = ImeAction.Done, capitals = true, onAction = { focus.clearFocus() })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.songs_n, size), Modifier.weight(1f))
                Stepper({ size = (size - 10).coerceAtLeast(10) }, { size = (size + 10).coerceAtMost(300) }, size > 10, size < 300)
            }
            CardChoice(stringResource(R.string.refresh_schedule), schedule, schedules) { schedule = it }
            ProminentButton(stringResource(R.string.create_playlist), Modifier.fillMaxWidth(), enabled = (!k.needsAi || profile.ai) && (k != DiscoverKind.PROMPT || prompt.isNotBlank())) {
                focus.clearFocus()
                onCreate(k, genre, prompt.trim(), size, schedule)
            }
        }
        built?.let {
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                when (it.kind) {
                    Built.Kind.BUSY -> Spinner(16.dp)
                    Built.Kind.DONE -> Symbol(Icons.checkCircle, 17.dp, palette.green)
                    Built.Kind.FAILED -> Symbol(Icons.warning, 17.dp, palette.red)
                }
                Text(it.text, Modifier.weight(1f), Type.footnote, if (it.kind == Built.Kind.FAILED) palette.red else palette.secondary)
            }
        }
        playlists.forEach { pl -> PlaylistEntry(pl, profile.ai, schedules, { onRebuild(pl) }, { onSchedule(pl, it) }) { onDelete(pl) } }
    }
}

@Composable
private fun KindTile(kind: DiscoverKind, chosen: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val palette = LocalPalette.current
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier.clip(shape).background(palette.fill)
            .then(if (chosen) Modifier.background(palette.accent.copy(alpha = 0.14f)).border(1.5.dp, palette.accent, shape) else Modifier)
            .selectable(chosen, remember { MutableInteractionSource() }, null, role = Role.RadioButton, onClick = onClick).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Symbol(kind.icon, 22.dp, palette.accent)
        Text(stringResource(kind.title), Modifier.padding(top = 2.dp), Type.subheadline.semibold().copy(hyphens = Hyphens.Auto, lineBreak = LineBreak.Paragraph), maxLines = 2)
        Text(stringResource(kind.detail), style = Type.caption, color = palette.secondary)
    }
}

@Composable
private fun PlaylistEntry(pl: DiscoverPlaylist, ai: Boolean, schedules: List<Pair<String, String>>, onRebuild: () -> Unit, onSchedule: (String) -> Unit, onDelete: () -> Unit) {
    val context = LocalContext.current
    val palette = LocalPalette.current
    val overlay = LocalOverlay.current
    val anchor = rememberAnchor()
    val kind = DiscoverKind.of(pl.kind)
    val name = pl.lastTitle?.takeIf { it.isNotEmpty() } ?: pl.title?.takeIf { it.isNotEmpty() } ?: kind?.let { stringResource(it.title) } ?: pl.kind
    val failed = !pl.lastError.isNullOrEmpty()
    val question = stringResource(R.string.delete_playlist_q, name)
    val cancel = stringResource(R.string.cancel)
    val delete = stringResource(R.string.delete)
    val schedule = pl.schedule ?: "once"
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Line(Modifier.padding(bottom = 7.dp))
        Text(name, style = Type.subheadline.semibold())
        Text(playlistInfo(context, pl), style = Type.caption, color = if (failed) palette.red else palette.secondary)
        if (!pl.lastNote.isNullOrEmpty() && !failed) Text(pl.lastNote, style = Type.caption, color = palette.secondary, maxLines = 3)
        Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                Modifier.weight(1f).tap { overlay.menu(anchor, schedules.map { (key, text) -> MenuItem(text, checked = key == schedule) { if (key != schedule) onSchedule(key) } }) }.padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(Modifier.anchor(anchor), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Symbol(Icons.calendar, 18.dp, palette.secondary)
                    Text(schedules.firstOrNull { it.first == schedule }?.second ?: schedule, style = Type.footnote, color = palette.secondary, maxLines = 1)
                    Symbol(Icons.upDown, 15.dp, palette.secondary)
                }
            }
            TintedButton(stringResource(R.string.rebuild), enabled = ai || kind?.needsAi == false, onClick = onRebuild)
            TintedButton(null, Icons.trash, label = delete, color = palette.red) { overlay.ask(question, null, Answer(cancel), Answer(delete, danger = true, run = onDelete)) }
        }
    }
}

private fun scheduleOptions(context: Context) = listOf(
    "once" to context.getString(R.string.sched_once),
    "weekly" to context.getString(R.string.sched_weekly),
    "monthly" to context.getString(R.string.sched_monthly),
)

private fun playlistInfo(context: Context, pl: DiscoverPlaylist): String {
    pl.lastError?.takeIf { it.isNotEmpty() }?.let { return it }
    val run = pl.lastRun?.takeIf { it > 0 } ?: return context.getString(R.string.pl_pending)
    val at = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date((run * 1000).toLong()))
    return pl.lastCount?.takeIf { it > 0 }?.let { context.getString(R.string.pl_info, it, at) } ?: at
}
