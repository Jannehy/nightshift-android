package com.jannehy.nightshift.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.jannehy.nightshift.R
import com.jannehy.nightshift.core.NightshiftUser
import com.jannehy.nightshift.core.Session
import com.jannehy.nightshift.core.attempt
import com.jannehy.nightshift.kit.*
import kotlinx.coroutines.launch

/** Who may sign in to Nightshift. */
@Composable
fun UsersPage(session: Session, back: () -> Unit) {
    val context = LocalContext.current
    val sheets = LocalSheets.current
    val scope = rememberCoroutineScope()
    var users by remember { mutableStateOf<List<NightshiftUser>?>(null) }
    var accounts by remember { mutableStateOf<List<String>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }

    suspend fun load() {
        attempt { session.api!!.usersWithAccounts() }
            .onSuccess { users = it.users; accounts = it.navidromeAccounts; error = null }
            .onFailure { error = errorText(context, it) }
    }
    LaunchedEffect(Unit) { load() }

    Page(stringResource(R.string.users), onBack = back, spacing = 0.dp, refresh = { load() }, buttons = listOf(listOf(BarButton(Icons.personAdd, stringResource(R.string.new_user)) {
        sheets.show { close -> NewUserSheet(session, close) { scope.launch { load() } } }
    }))) {
        error?.let { item(key = "error") { ErrorBanner(it, Modifier.padding(bottom = 16.dp)) { error = null } } }
        val all = users
        if (all == null) { if (error == null) waiting(); return@Page }
        item(key = "users") {
            Group {
                all.forEach { user ->
                    FormRow(icon = if (user.isAdmin) Icons.key else Icons.person, onClick = { sheets.show { close -> UserSheet(session, user, accounts, close) { scope.launch { load() } } } }) {
                        Column(Modifier.weight(1f)) {
                            Text(user.username, maxLines = 1)
                            Text(stringResource(if (user.isAdmin) R.string.administrator else R.string.user), Modifier.padding(top = 1.dp), Type.caption, LocalPalette.current.secondary)
                        }
                        Symbol(Icons.chevronRight, 19.dp, LocalPalette.current.tertiary)
                    }
                }
            }
        }
    }
}

@Composable
private fun UserSheet(session: Session, user: NightshiftUser, accounts: List<String>, close: () -> Unit, changed: () -> Unit) {
    val context = LocalContext.current
    val overlay = LocalOverlay.current
    val sheets = LocalSheets.current
    val scope = rememberCoroutineScope()
    var account by remember { mutableStateOf(user.navidromeUser) }
    var error by remember { mutableStateOf<String?>(null) }
    val question = stringResource(R.string.delete_user_q, user.username)
    val cancel = stringResource(R.string.cancel)
    val delete = stringResource(R.string.delete)

    SheetPage(user.username, right = doneButton(close), spacing = 0.dp) {
        error?.let { item(key = "error") { ErrorBanner(it, Modifier.padding(bottom = 16.dp)) { error = null } } }
        item(key = "facts") {
            Group {
                ValueRow(stringResource(R.string.role), stringResource(if (user.isAdmin) R.string.administrator else R.string.user))
                // The Navidrome account Discover uses for a login: the one of
                // the same name unless an admin picks another.
                if (accounts.isNotEmpty()) {
                    val same = accounts.firstOrNull { it.equals(user.username, ignoreCase = true) }
                    val automatic = same?.let { stringResource(R.string.nd_auto, it) } ?: stringResource(R.string.nd_none)
                    ChoiceRow("Navidrome", account, listOf("" to automatic) + accounts.map { it to it }) { choice ->
                        val before = account
                        account = choice
                        scope.launch {
                            attempt { session.api!!.setNavidromeAccount(user.username, choice) }.onSuccess { changed() }.onFailure { account = before; error = errorText(context, it) }
                        }
                    }
                }
            }
        }
        item(key = "password") { Group { ActionRow(stringResource(R.string.change_password)) { sheets.show { done -> PasswordSheet(session, user.username, done) } } } }
        item(key = "delete") {
            Group {
                ActionRow(delete, danger = true) {
                    overlay.ask(question, null, Answer(cancel), Answer(delete, danger = true) {
                        scope.launch { attempt { session.api!!.deleteUser(user.username) }.onSuccess { changed(); close() }.onFailure { error = errorText(context, it) } }
                    })
                }
            }
        }
    }
}

@Composable
private fun NewUserSheet(session: Session, close: () -> Unit, created: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var admin by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val ready = username.isNotBlank() && password.length >= 4 && !busy
    val create = {
        if (ready) {
            busy = true
            scope.launch {
                attempt { session.api!!.createUser(username.trim(), password, if (admin) "admin" else "user") }
                    .onSuccess { created(); close() }.onFailure { error = errorText(context, it) }
                busy = false
            }
        }
    }
    SheetPage(stringResource(R.string.new_user), BarButton(null, stringResource(R.string.cancel), run = close), BarButton(null, stringResource(R.string.create), enabled = ready, run = create), spacing = 0.dp) {
        error?.let { item(key = "error") { ErrorBanner(it, Modifier.padding(bottom = 16.dp)) { error = null } } }
        item(key = "fields") {
            Group(footer = stringResource(R.string.password_min)) {
                FieldRow(username, stringResource(R.string.username)) { username = it }
                FieldRow(password, stringResource(R.string.password), secret = true, action = ImeAction.Done, onAction = create) { password = it }
            }
        }
        item(key = "role") { Group { SwitchRow(stringResource(R.string.administrator), admin) { admin = it } } }
    }
}
