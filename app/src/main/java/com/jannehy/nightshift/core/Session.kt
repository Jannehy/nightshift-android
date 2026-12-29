package com.jannehy.nightshift.core

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json

/** [runCatching] for suspending work: being called off is not a failure. */
suspend fun <T> attempt(block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Result.failure(e)
}

/**
 * App-wide auth and connection state: which server, who is signed in, and which
 * optional server features the UI may show. Mirrors the server's access gate:
 * no server -> setup -> login -> app. Outlives the activity, with the two logs.
 */
class Session(context: Context) : ViewModel() {

    enum class Phase { LAUNCHING, NEEDS_SERVER, NEEDS_SETUP, NEEDS_LOGIN, READY }

    val prefs = Prefs(context.applicationContext)
    val scope: CoroutineScope get() = viewModelScope

    var phase by mutableStateOf(Phase.LAUNCHING)
        private set
    var me by mutableStateOf<MeInfo?>(null)
        private set
    var serverVersion by mutableStateOf<VersionInfo?>(null)
        private set
    var serverAddress by mutableStateOf(prefs.serverAddress)
        private set
    var errorMessage by mutableStateOf<String?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var accentHex by mutableStateOf(prefs.accentHex)
        private set

    var api: Api? = null
        private set

    /** Whether the app is on the screen; nothing is polled while it is not. */
    val visible = MutableStateFlow(false)

    val downloads = JobMonitor(this, JobMonitor.Source.DOWNLOAD)
    val nightly = JobMonitor(this, JobMonitor.Source.NIGHTLY)

    /** Library-growth runs as a whole, shown on two pages. */
    var runs by mutableStateOf<List<DiscoverRun>>(emptyList())
        private set

    val isAdmin: Boolean get() = me?.isAdmin == true
    val syncEnabled: Boolean get() = me?.syncEnabled == true
    val navidromeEnabled: Boolean get() = me?.navidromeEnabled == true
    val discoverAllowed: Boolean get() = me?.discoverAllowed == true

    fun setAccent(hex: String) {
        accentHex = hex
        prefs.accentHex = hex
    }

    suspend fun bootstrap() {
        val url = Api.normalize(serverAddress)
        if (url == null) {
            phase = Phase.NEEDS_SERVER
            return
        }
        api = Api(url, prefs.cookies)
        // Who was signed in last time sees the pages while the server is asked.
        val known = prefs.me?.let { runCatching { json.decodeFromString<MeInfo>(it) }.getOrNull() }
        if (known != null) enter(known)
        refreshPhase()
    }

    suspend fun connect(address: String): Boolean {
        val url = Api.normalize(address)
        if (url == null) {
            errorMessage = "invalid"
            return false
        }
        busy = true
        try {
            val candidate = Api(url, prefs.cookies)
            // A successful /health proves the server is reachable. Everything
            // after this point can only fail for auth reasons, so it must never
            // send the user back to the server screen with "unreachable".
            val health = candidate.health()
            serverAddress = address
            prefs.serverAddress = address
            api = candidate
            errorMessage = null
            serverVersion = candidate.version()
            when {
                !health.configured -> phase = Phase.NEEDS_SETUP
                !restoreSession() -> phase = Phase.NEEDS_LOGIN
            }
            return true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            errorMessage = describe(e)
            return false
        } finally {
            busy = false
        }
    }

    /** Re-reads the server's version.
     *
     *  Called when the settings page opens, not only while the session is
     *  built: the page showed whatever the server answered at sign-in, so an
     *  update on the server went unnoticed until the next launch. */
    suspend fun refreshVersion() {
        serverVersion = api?.version() ?: serverVersion
    }

    private suspend fun refreshPhase() {
        val client = api ?: run { phase = Phase.NEEDS_SERVER; return }
        coroutineScope {
            async { serverVersion = client.version() }
            try {
                enter(client.me())
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException.Unauthorized) {
                if (!attemptStoredLogin()) determineSetupOrLogin(client)
            } catch (e: Exception) {
                determineSetupOrLogin(client)
            }
        }
    }

    /** In: [phase] only turns once, the pages stay when they are already there. */
    private fun enter(info: MeInfo) {
        val first = phase != Phase.READY
        if (me != info) {
            me = info
            prefs.me = json.encodeToString(MeInfo.serializer(), info)
        }
        phase = Phase.READY
        if (first) {
            scope.launch { downloads.restore() }
            scope.launch { nightly.restore() }
        }
    }

    private suspend fun determineSetupOrLogin(client: Api) {
        val health = attempt { client.health() }.getOrNull()
        if (health == null) {
            phase = Phase.NEEDS_SERVER
            errorMessage = "unreachable"
        } else {
            phase = if (health.configured) Phase.NEEDS_LOGIN else Phase.NEEDS_SETUP
        }
    }

    /** Picks up an existing session, or signs in again from the stored credentials. */
    private suspend fun restoreSession(): Boolean {
        val client = api ?: return false
        return attempt { enter(client.me()) }.isSuccess || attemptStoredLogin()
    }

    /** One sign-in at a time, however many requests found the session gone. */
    private val door = Mutex()

    private suspend fun attemptStoredLogin(): Boolean {
        val client = api ?: return false
        val name = prefs.username ?: return false
        val password = prefs.password(name) ?: return false
        return door.withLock {
            attempt {
                client.login(name, password)
                enter(client.me())
            }.isSuccess
        }
    }

    suspend fun login(username: String, password: String) {
        val client = api ?: return
        busy = true
        errorMessage = null
        try {
            client.login(username, password)
            val info = client.me()
            prefs.username = username
            prefs.savePassword(username, password)
            enter(info)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            errorMessage = describe(e)
        } finally {
            busy = false
        }
    }

    /** Turns an exception into a key the UI can phrase in the user's language.
     *  Server-sent messages are passed through as they are already meaningful. */
    private fun describe(e: Throwable): String = when (e) {
        is ApiException.Unauthorized -> "auth"
        is ApiException.Transport -> when (e.kind) {
            ApiException.Transport.Kind.UNKNOWN_HOST -> "host"
            ApiException.Transport.Kind.REFUSED -> "refused"
            ApiException.Transport.Kind.TIMEOUT -> "timeout"
            ApiException.Transport.Kind.TLS -> "tls"
            ApiException.Transport.Kind.OTHER -> "unreachable"
        }
        else -> e.message ?: "unreachable"
    }

    suspend fun logout(forgetServer: Boolean = false) {
        attempt { api?.logout() }
        downloads.clear()
        nightly.clear()
        runs = emptyList()
        errorMessage = null
        prefs.clearCredentials()
        me = null
        if (forgetServer) {
            serverAddress = ""
            prefs.serverAddress = ""
            api = null
            serverVersion = null
            phase = Phase.NEEDS_SERVER
        } else {
            phase = Phase.NEEDS_LOGIN
        }
    }

    suspend fun refreshMe() {
        attempt { api?.me() }.getOrNull()?.let { enter(it) }
    }

    /** Any screen that hits a 401 routes through here, so the whole app agrees
     *  on the auth state instead of each showing its own error. */
    suspend fun handleUnauthorized() {
        if (attemptStoredLogin()) return
        me = null
        prefs.me = null
        phase = Phase.NEEDS_LOGIN
    }

    suspend fun refreshRuns() {
        if (!discoverAllowed) { runs = emptyList(); return }
        attempt { api?.discoverRuns() }.getOrNull()?.let { all -> runs = all.filter { it.total > 0 } }
    }

    /** While a page that shows them is in front: every 15 s while something
     *  moves, every minute otherwise. */
    suspend fun watchRuns() {
        while (discoverAllowed) {
            refreshRuns()
            delay(if (runs.any { !it.isFinished && !it.stalled }) 15_000 else 60_000)
        }
    }

    // Last, once everything above is there: it begins at once.
    init { scope.launch { bootstrap() } }

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
    }
}
