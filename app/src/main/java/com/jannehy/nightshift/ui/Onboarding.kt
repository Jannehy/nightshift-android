package com.jannehy.nightshift.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.jannehy.nightshift.R
import com.jannehy.nightshift.core.Api
import com.jannehy.nightshift.core.Session
import com.jannehy.nightshift.kit.*
import kotlinx.coroutines.launch

/** What the pages before the app have in common: the mark, what is asked for in the middle. */
@Composable
private fun Welcome(title: String, line: String?, content: @Composable ColumnScope.() -> Unit) {
    val palette = LocalPalette.current
    val focus = LocalFocusManager.current
    BoxWithConstraints(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { focus.clearFocus() } }.safeDrawingPadding()) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight).padding(horizontal = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.weight(1f).heightIn(min = 24.dp))
            NightshiftMark(Modifier.size(92.dp), palette.accent)
            Text(title, Modifier.padding(top = 12.dp), Type.largeTitle, align = TextAlign.Center)
            if (line != null) Text(line, Modifier.padding(top = 6.dp).widthIn(max = 420.dp), Type.footnote, palette.secondary, align = TextAlign.Center)
            Column(Modifier.padding(top = 26.dp).widthIn(max = 460.dp), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally, content = content)
            Spacer(Modifier.weight(1.3f).heightIn(min = 24.dp))
        }
    }
}

@Composable
private fun Field(content: @Composable () -> Unit) = Box(
    Modifier.fillMaxWidth().height(50.dp).clip(CircleShape).background(LocalPalette.current.card).padding(horizontal = 18.dp), contentAlignment = Alignment.CenterStart,
) { content() }

@Composable
private fun Trouble(session: Session) {
    session.errorMessage?.let { Text(errorText(it), style = Type.footnote, color = LocalPalette.current.red, align = TextAlign.Center) }
}

@Composable
fun ServerSetupScreen(session: Session) {
    var address by rememberSaveable { mutableStateOf(session.serverAddress) }
    val focus = LocalFocusManager.current
    val connect = { if (address.isNotBlank()) { focus.clearFocus(); session.scope.launch { session.connect(address.trim()) } } }
    Welcome("Nightshift", null) {
        Field { TypeField(address, stringResource(R.string.server_address_hint), { address = it }, Modifier.fillMaxWidth(), type = KeyboardType.Uri, action = ImeAction.Go, onAction = connect) }
        ProminentButton(stringResource(R.string.connect), Modifier.fillMaxWidth(), enabled = address.isNotBlank(), busy = session.busy, onClick = connect)
        Trouble(session)
        Text(stringResource(R.string.server_address_help), Modifier.padding(top = 4.dp, start = 8.dp, end = 8.dp), Type.caption, LocalPalette.current.secondary, align = TextAlign.Center)
    }
}

@Composable
fun SetupRequiredScreen(session: Session) {
    val context = LocalContext.current
    Welcome(stringResource(R.string.setup_unfinished), stringResource(R.string.setup_unfinished_body)) {
        Api.normalize(session.serverAddress)?.let { base ->
            ProminentButton(stringResource(R.string.open_setup), Modifier.fillMaxWidth(), Icons.external) {
                // A phone without a browser is no reason to fall over.
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(base.newBuilder().addPathSegment("setup").build().toString()))) }
            }
        }
        TintedButton(stringResource(R.string.check_again), Icons.refresh, Modifier.fillMaxWidth(), height = 46.dp) { session.scope.launch { session.bootstrap() } }
        WordButton(stringResource(R.string.use_other_server), style = Type.footnote) { session.scope.launch { session.logout(forgetServer = true) } }
    }
}

@Composable
fun LoginScreen(session: Session) {
    var username by rememberSaveable { mutableStateOf(session.prefs.username.orEmpty()) }
    var password by remember { mutableStateOf("") }
    val focus = LocalFocusManager.current
    val second = remember { FocusRequester() }
    val ready = username.isNotBlank() && password.isNotEmpty()
    val signIn = { if (ready) { focus.clearFocus(); session.scope.launch { session.login(username.trim(), password) } } }
    Welcome("Nightshift", session.serverAddress) {
        Field { TypeField(username, stringResource(R.string.username), { username = it }, Modifier.fillMaxWidth(), action = ImeAction.Next, onAction = { second.requestFocus() }) }
        Field { TypeField(password, stringResource(R.string.password), { password = it }, Modifier.fillMaxWidth().focusRequester(second), secret = true, action = ImeAction.Go, onAction = signIn) }
        ProminentButton(stringResource(R.string.sign_in), Modifier.fillMaxWidth(), enabled = ready, busy = session.busy, onClick = signIn)
        Trouble(session)
        WordButton(stringResource(R.string.use_other_server), style = Type.footnote) { session.scope.launch { session.logout(forgetServer = true) } }
    }
}
