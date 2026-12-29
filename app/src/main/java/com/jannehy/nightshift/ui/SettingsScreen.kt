package com.jannehy.nightshift.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.jannehy.nightshift.R
import com.jannehy.nightshift.core.Accents
import com.jannehy.nightshift.core.AppIcon
import com.jannehy.nightshift.core.Session
import com.jannehy.nightshift.core.attempt
import com.jannehy.nightshift.kit.*
import kotlinx.coroutines.launch

private enum class Place { USERS, SERVER }

@Composable
fun SettingsScreen(session: Session, seen: Boolean, state: LazyListState) {
    val pushed = remember { Pushed<Place>() }
    PushStack(pushed, { SettingsPage(session, seen, state, pushed::push) }, active = seen) { place, back ->
        when (place) {
            Place.USERS -> UsersPage(session, back)
            Place.SERVER -> ServerConfigPage(session, back)
        }
    }
}

@Composable
private fun SettingsPage(session: Session, seen: Boolean, state: LazyListState, open: (Place) -> Unit) {
    val scope = rememberCoroutineScope()
    val overlay = LocalOverlay.current
    val sheets = LocalSheets.current
    val question = stringResource(R.string.sign_out_q)
    val cancel = stringResource(R.string.cancel)
    val signOut = stringResource(R.string.sign_out)

    // The version shown here came from sign-in; ask again when the page opens
    // so a server update does not stay invisible until the next launch.
    WhileSeen(seen) { session.refreshVersion() }

    Page(stringResource(R.string.tab_settings), state = state, spacing = 0.dp) {
        item(key = "account") {
            Group(stringResource(R.string.account)) {
                ValueRow(stringResource(R.string.user), session.me?.user?.username ?: "–")
                ValueRow(stringResource(R.string.role), stringResource(if (session.isAdmin) R.string.administrator else R.string.user))
                ActionRow(stringResource(R.string.change_password)) { sheets.show { close -> PasswordSheet(session, null, close) } }
            }
        }
        item(key = "look") { Group(stringResource(R.string.appearance), stringResource(R.string.app_icon_hint)) {
            AccentRow(session)
            IconRow(session)
        } }
        item(key = "server") {
            Group(stringResource(R.string.server), footer = if (session.serverVersion?.isSupported != true) stringResource(R.string.old_server_warning) else null) {
                ValueRow(stringResource(R.string.address), session.serverAddress)
                ValueRow(stringResource(R.string.version), session.serverVersion?.version ?: stringResource(R.string.older_than_13))
                ValueRow(stringResource(R.string.tab_sync), stringResource(if (session.syncEnabled) R.string.state_on else R.string.state_off))
                ValueRow("Navidrome", stringResource(if (session.navidromeEnabled) R.string.connected else R.string.state_off))
            }
        }
        if (session.isAdmin) item(key = "admin") {
            Group(stringResource(R.string.administration)) {
                LinkRow(stringResource(R.string.users), Icons.people) { open(Place.USERS) }
                LinkRow(stringResource(R.string.server_settings), Icons.server) { open(Place.SERVER) }
            }
        }
        item(key = "leave") {
            Group {
                ActionRow(signOut, danger = true) { overlay.ask(question, null, Answer(cancel), Answer(signOut, danger = true) { scope.launch { session.logout() } }) }
                ActionRow(stringResource(R.string.sign_out_forget), danger = true) {
                    overlay.ask(question, null, Answer(cancel), Answer(signOut, danger = true) { scope.launch { session.logout(forgetServer = true) } })
                }
            }
        }
    }
}

// ------------------------------------------------------------------- colour

@Composable
private fun AccentRow(session: Session) {
    val palette = LocalPalette.current
    val sheets = LocalSheets.current
    val chosen = session.accentHex
    FreeRow {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(stringResource(R.string.accent_colour))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Accents.swatches.forEach { (name, hex) ->
                    val on = hex.equals(chosen, ignoreCase = true)
                    Box(
                        Modifier.size(32.dp).semantics { contentDescription = name; selected = on }.tap { session.setAccent(hex) }.clip(CircleShape).background(colorFromHex(hex)),
                        Alignment.Center,
                    ) { if (on) Symbol(Icons.check, 19.dp, Color.White) }
                }
            }
        }
    }
    val own = Accents.swatches.none { it.second.equals(chosen, ignoreCase = true) }
    FormRow(onClick = { sheets.show { close -> ColourSheet(chosen, close) { session.setAccent(it) } } }) {
        Text(stringResource(R.string.custom_colour), Modifier.weight(1f))
        if (own) Box(Modifier.size(24.dp).clip(CircleShape).background(palette.accent))
        Symbol(Icons.chevronRight, 19.dp, palette.tertiary)
    }
}

/** The icons to choose from, shown as the artwork itself. */
@Composable
private fun IconRow(session: Session) {
    val context = LocalContext.current
    val palette = LocalPalette.current
    var chosen by remember { mutableStateOf(session.prefs.icon ?: AppIcon.worn(context)) }
    val shape = remember { RoundedCornerShape(13.dp) }
    FreeRow {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(stringResource(R.string.app_icon))
            Accents.swatches.chunked(4).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    row.forEach { (name, hex) ->
                        val on = name == chosen
                        Box(
                            Modifier.size(56.dp).semantics { contentDescription = name; selected = on }.tap { session.prefs.icon = name; chosen = name }
                                .clip(shape).background(Color.Black).border(if (on) 2.5.dp else 1.dp, if (on) palette.accent else palette.separator, shape),
                            Alignment.Center,
                        ) { NightshiftMark(Modifier.size(42.dp), colorFromHex(hex)) }
                    }
                }
            }
        }
    }
}

private const val HUES = 12

/** Tones by hue, from dark to light, as in the grid of iOS' colour picker. */
private val grid: List<List<Color>> = listOf(1f to 0.45f, 1f to 0.6f, 1f to 0.75f, 0.95f to 0.88f, 0.85f to 1f, 0.7f to 1f, 0.55f to 1f, 0.4f to 1f)
    .map { (saturation, value) -> List(HUES) { Color.hsv(it * 360f / HUES, saturation, value) } }

@Composable
private fun ColourSheet(chosen: String, close: () -> Unit, onChoose: (String) -> Unit) {
    var now by remember { mutableStateOf(chosen) }
    val ring = LocalPalette.current.label
    SheetPage(stringResource(R.string.custom_colour), right = doneButton(close)) {
        item(key = "grid") {
            // Drawn in one piece: fields side by side would show the page between them.
            Canvas(
                Modifier.fillMaxWidth().aspectRatio(HUES / (grid.size * 1.25f)).clip(RoundedCornerShape(14.dp)).pointerInput(Unit) {
                    fun choose(at: Offset) {
                        val row = (at.y / size.height * grid.size).toInt().coerceIn(grid.indices)
                        val hex = "%06X".format(grid[row][(at.x / size.width * HUES).toInt().coerceIn(0, HUES - 1)].toArgb() and 0xFFFFFF)
                        if (hex != now) { now = hex; onChoose(hex) }
                    }
                    detectTapGestures { choose(it) }
                },
            ) {
                val cell = Size(size.width / HUES, size.height / grid.size)
                var mark: Offset? = null
                grid.forEachIndexed { y, row ->
                    row.forEachIndexed { x, color ->
                        val at = Offset(x * cell.width, y * cell.height)
                        drawRect(color, at, Size(cell.width + 1, cell.height + 1))
                        if ("%06X".format(color.toArgb() and 0xFFFFFF).equals(now, ignoreCase = true)) mark = at
                    }
                }
                val line = 3.dp.toPx()
                mark?.let { drawRect(ring, it + Offset(line / 2, line / 2), Size(cell.width - line, cell.height - line), style = Stroke(line)) }
            }
        }
        item(key = "now") {
            Box(Modifier.fillMaxWidth().height(46.dp).clip(CircleShape).background(colorFromHex(now)), Alignment.Center) { Text("#" + now.uppercase(), style = Type.headline, color = Color.White) }
        }
    }
}

// ----------------------------------------------------------------- password

/** For [username], or for whoever is signed in. */
@Composable
fun PasswordSheet(session: Session, username: String?, close: () -> Unit) {
    val context = LocalContext.current
    val overlay = LocalOverlay.current
    val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val ready = password.length >= 4 && password == repeat && !busy
    val save = {
        if (ready) {
            busy = true
            scope.launch {
                attempt { session.api!!.changePassword(username, password) }.onSuccess {
                    // The app signs in by itself with what it has stored.
                    val own = session.me?.user?.username
                    if (own != null && (username == null || username == own)) session.prefs.savePassword(own, password)
                    close()
                    overlay.say(context.getString(R.string.saved), Icons.check)
                }.onFailure { error = errorText(context, it) }
                busy = false
            }
        }
    }
    SheetPage(stringResource(R.string.change_password), BarButton(null, stringResource(R.string.cancel), run = close), BarButton(null, stringResource(R.string.save), enabled = ready, run = save), spacing = 0.dp) {
        error?.let { item(key = "error") { ErrorBanner(it, Modifier.padding(bottom = 16.dp)) { error = null } } }
        item(key = "fields") {
            val rule = stringResource(R.string.password_min)
            Group(footer = if (username != null) stringResource(R.string.password_for, username) + " " + rule else rule) {
                FieldRow(password, stringResource(R.string.new_password), secret = true) { password = it }
                FieldRow(repeat, stringResource(R.string.repeat_password), secret = true, action = ImeAction.Done, onAction = save) { repeat = it }
            }
        }
    }
}
