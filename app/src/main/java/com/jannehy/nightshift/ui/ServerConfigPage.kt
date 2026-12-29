package com.jannehy.nightshift.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.jannehy.nightshift.R
import com.jannehy.nightshift.core.Session
import com.jannehy.nightshift.core.attempt
import com.jannehy.nightshift.kit.*
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull

/** One value from config.yaml. What is typed is kept beside it, as text. */
private class Field(val section: String, val key: String, val original: JsonPrimitive) {
    val id = "$section.$key"
    val isBool: Boolean = original.booleanOrNull != null && !original.isString

    val hasStoredSecret: Boolean = original.isString && original.content == "__SET__"

    /** The server replaces stored secrets with a sentinel instead of shipping
     *  them. An empty key or password is still one: typed in the clear it
     *  would sit on the screen for anyone looking over a shoulder. */
    val isSecret: Boolean = original.isString && (hasStoredSecret || key in setOf("password", "api_key", "ntfy_token"))

    val isNumeric: Boolean = !original.isString && !isBool

    /** What the field starts with. */
    val start: String = if (hasStoredSecret) "" else original.content

    /** Same texts as the web settings page; unknown keys show the key itself. */
    val labelRes: Int? = ConfigLabels.fields[id]
    val hintRes: Int? = ConfigLabels.hints[id]
    val fallbackLabel: String = key.replace('_', ' ').replaceFirstChar { it.uppercase() }

    fun isChanged(text: String?): Boolean = text != null && if (isSecret) text.isNotEmpty() && text != start else text != start

    /** Re-encoded in the kind the server sent, so an int stays an int in the YAML. */
    fun encode(text: String): JsonPrimitive = when {
        isBool -> JsonPrimitive(text == "true")
        original.isString -> JsonPrimitive(text)
        original.intOrNull != null -> text.toIntOrNull()?.let { JsonPrimitive(it) } ?: JsonPrimitive(text)
        original.doubleOrNull != null -> text.toDoubleOrNull()?.let { JsonPrimitive(it) } ?: JsonPrimitive(text)
        else -> JsonPrimitive(text)
    }
}

/** Order the web settings page uses; unknown sections follow alphabetically. */
private val SECTION_ORDER = listOf("server", "library", "downloads", "nightly", "sync", "navidrome", "beets", "ai", "discover", "notifications", "logging")

@Composable
fun ServerConfigPage(session: Session, back: () -> Unit) {
    val context = LocalContext.current
    val overlay = LocalOverlay.current
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    var sections by remember { mutableStateOf<List<Pair<String, List<Field>>>?>(null) }
    val typed = remember { mutableStateMapOf<String, String>() }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    suspend fun load() {
        attempt { session.api!!.config() }.onSuccess { config ->
            sections = config.entries
                .sortedWith(compareBy({ SECTION_ORDER.indexOf(it.key).takeIf { i -> i >= 0 } ?: 99 }, { it.key }))
                .map { (section, values) -> section to values.entries.sortedBy { it.key }.map { (key, raw) -> Field(section, key, raw) } }
            typed.clear()
        }.onFailure { error = errorText(context, it) }
    }
    LaunchedEffect(Unit) { load() }

    val changed = sections.orEmpty().flatMap { it.second }.filter { it.isChanged(typed[it.id]) }
    fun send(work: suspend () -> Unit) {
        focus.clearFocus()
        saving = true
        scope.launch {
            attempt { work() }
                .onSuccess { error = null; load(); session.refreshMe(); overlay.say(context.getString(R.string.saved), Icons.check) }
                .onFailure { error = errorText(context, it) }
            saving = false
        }
    }
    val question = stringResource(R.string.reset_q)
    val cancel = stringResource(R.string.cancel)
    val reset = stringResource(R.string.reset)

    Page(stringResource(R.string.server_settings), onBack = back, spacing = 0.dp, buttons = listOf(listOf(BarButton(null, stringResource(R.string.save), enabled = changed.isNotEmpty() && !saving) {
        val updates = changed.groupBy { it.section }.mapValues { (_, list) -> list.associate { it.key to it.encode(typed.getValue(it.id)) } }
        send { session.api!!.saveConfig(updates) }
    }))) {
        error?.let { item(key = "error") { ErrorBanner(it, Modifier.padding(bottom = 16.dp)) { error = null } } }
        val all = sections
        if (all == null) { if (error == null) waiting(); return@Page }
        items(all, key = { it.first }) { (section, fields) ->
            Group(ConfigLabels.sections[section]?.let { stringResource(it) } ?: section.replaceFirstChar { it.uppercase() }) {
                fields.forEach { field -> FieldEntry(field, typed[field.id] ?: field.start) { typed[field.id] = it } }
            }
        }
        item(key = "reset") {
            Group(footer = stringResource(R.string.config_footer)) {
                ActionRow(stringResource(R.string.reset_defaults), danger = true, enabled = !saving) {
                    overlay.ask(question, null, Answer(cancel), Answer(reset, danger = true) { send { session.api!!.resetConfig() } })
                }
            }
        }
    }
}

@Composable
private fun FieldEntry(field: Field, text: String, onText: (String) -> Unit) {
    val palette = LocalPalette.current
    val label = field.labelRes?.let { stringResource(it) } ?: field.fallbackLabel
    val hint = field.hintRes?.let { stringResource(it) }
    if (field.isBool) return SwitchRow(label, text == "true", hint) { onText(it.toString()) }
    FormRow {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            // A number stands at the end of its row, words need the whole width.
            if (field.isNumeric) Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(label, Modifier.weight(1f))
                TypeField(text, "0", onText, Modifier.widthIn(min = 40.dp, max = 90.dp), Type.body.copy(textAlign = TextAlign.End, color = palette.accent), type = KeyboardType.Decimal, action = ImeAction.Done)
            } else {
                Text(label, style = Type.footnote, color = palette.secondary)
                TypeField(text, if (field.hasStoredSecret) stringResource(R.string.unchanged) else "–", onText, Modifier.fillMaxWidth(), secret = field.isSecret, action = ImeAction.Done)
            }
            if (hint != null) Text(hint, style = Type.caption, color = palette.secondary)
        }
    }
}
