package com.jannehy.nightshift.core

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.snapshots.Snapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Drives one of the server's two live logs.
 *
 * While the app owns a job id it reads the SSE stream; after a cold start – or
 * when a download begun elsewhere is still running – it falls back to polling
 * the log endpoint, which is what the web UI does to restore its view.
 */
class JobMonitor(private val session: Session, private val source: Source) {

    enum class Source { DOWNLOAD, NIGHTLY }

    sealed class State {
        object Idle : State()
        data class Queued(val position: Int) : State()
        object Running : State()
        data class Finished(val message: String) : State()
        data class Failed(val message: String) : State()

        val isBusy: Boolean get() = this is Queued || this is Running
    }

    val lines = mutableStateListOf<LogLine>()
    /** What went wrong so far; counted when the log changes, not when it is drawn. */
    val tally by derivedStateOf { LogTally(lines) }
    var state by mutableStateOf<State>(State.Idle)
        private set
    var statusMessage by mutableStateOf<String?>(null)
        private set
    var progress by mutableStateOf<Float?>(null)
        private set
    var trackCounter by mutableStateOf<String?>(null)
        private set
    var queue by mutableStateOf<QueueStatus?>(null)
        private set
    /** Why a job could not even be started. */
    var trouble by mutableStateOf<Throwable?>(null)

    private var streamJob: Job? = null
    private var pollJob: Job? = null
    /** Goes up with every job begun here: a log asked for before it is of no use any more. */
    private var turn = 0

    private val api: Api? get() = session.api

    /** Runs the given endpoint call and attaches to the job it returns. */
    fun start(makeJob: suspend () -> JobRef) {
        if (state.isBusy) return
        turn += 1
        trouble = null
        lines.clear()
        progress = null
        trackCounter = null
        statusMessage = null
        state = State.Queued(0)
        session.scope.launch {
            try {
                attach(makeJob())
            } catch (e: ApiException.Unauthorized) {
                state = State.Idle
                session.handleUnauthorized()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                state = State.Failed("")
                trouble = e
            }
            refreshQueue()
        }
    }

    private fun attach(job: JobRef) {
        state = if (job.position > 0) State.Queued(job.position) else State.Running
        listen(job.jobId)
    }

    private fun listen(jobId: String) {
        streamJob?.cancel()
        pollJob?.cancel()
        val client = api ?: return
        streamJob = session.scope.launch {
            try {
                follow(client, jobId)
                streamJob = null
                // Stream ended without a terminal event (server restart, timeout):
                // fall back to the log file so the UI does not hang on "running".
                if (state.isBusy) restore()
            } catch (e: ApiException.Unauthorized) {
                streamJob = null
                session.handleUnauthorized()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                streamJob = null
                restore()
            }
        }
    }

    /**
     * Shows what the stream says, at most ten times a second: a busy download
     * sends dozens of events a second, and each on its own would draw the page
     * anew.
     */
    private suspend fun follow(client: Api, jobId: String) = coroutineScope {
        val waiting = Channel<JobEvent>(Channel.UNLIMITED)
        launch {
            try {
                client.events(jobId).collect { waiting.send(it) }
                waiting.close()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Handed on behind the events that did arrive.
                waiting.close(e)
            }
        }
        for (first in waiting) {
            val batch = mutableListOf(first)
            while (true) batch += waiting.tryReceive().getOrNull() ?: break
            Snapshot.withMutableSnapshot { batch.forEach(::apply) }
            if (batch.none { it.isTerminal }) delay(100)
        }
    }

    private fun apply(event: JobEvent) {
        if (state is State.Queued) state = State.Running
        event.logLine?.let { append(it) }
        when (event.type) {
            "status" -> {
                statusMessage = event.message
                event.progress?.let { progress = it / 100f }
            }
            "progress" -> {
                event.progress?.let { progress = it / 100f }
                val current = event.current
                val total = event.total
                if (current != null && total != null && total > 0) {
                    trackCounter = "$current/$total"
                }
            }
            "done" -> {
                progress = 1f
                statusMessage = event.message
                state = State.Finished(event.message ?: "")
            }
            "error" -> {
                statusMessage = event.message
                state = State.Failed(event.message ?: "")
            }
        }
    }

    private fun append(line: String) {
        lines.add(LogLine(line))
        if (lines.size > MAX_LINES) lines.removeRange(0, lines.size - MAX_LINES)
    }

    /** Reads the server-side log and, if work is still in flight, keeps polling. */
    suspend fun restore() {
        val client = api ?: return
        try {
            val asked = turn
            val log = fetchLog(client)
            applyLogState(log, asked)
            if (log.running && streamJob == null) startPolling()
        } catch (e: ApiException.Unauthorized) {
            session.handleUnauthorized()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // A missing log is normal on a fresh server – stay quiet.
        }
        refreshQueue()
    }

    /** A finished run stops the polling. Discover queues one job per package
     *  of 40, so without this the screen stayed on "Done" of the last package
     *  until it was opened again. Called every few seconds while the screen
     *  is visible; cheap when nothing new has started. */
    suspend fun pickUpNext() {
        if (state.isBusy || streamJob != null) return
        val client = api ?: return
        val asked = turn
        val log = attempt { fetchLog(client) }.getOrNull() ?: return
        if (!log.running || asked != turn) return
        applyLogState(log, asked)
        startPolling()
        refreshQueue()
    }

    private suspend fun fetchLog(client: Api): LogState = when (source) {
        Source.DOWNLOAD -> client.downloadLog()
        Source.NIGHTLY -> client.nightlyLog()
    }

    private suspend fun applyLogState(log: LogState, asked: Int) {
        // Only adopt the file while no live stream is feeding the view.
        if (asked != turn || streamJob != null && lines.isNotEmpty()) return
        val before = lines.map { it.text }
        // Usually the log has only grown: what is on the screen stays, and only
        // the new lines are read.
        val (grown, fresh) = withContext(Dispatchers.Default) {
            val incoming = log.lines.filter { it.isNotEmpty() }.takeLast(MAX_LINES)
            val grown = incoming.size >= before.size && before.isNotEmpty() && incoming.subList(0, before.size) == before
            grown to incoming.drop(if (grown) before.size else 0).map { LogLine(it) }
        }
        val counts = if (log.running) withContext(Dispatchers.Default) { log.counts } else null
        if (asked != turn || streamJob != null && lines.isNotEmpty()) return
        if (!grown) lines.clear()
        lines.addAll(fresh)
        state = when {
            log.failed -> State.Failed("")
            log.finished -> { progress = 1f; State.Finished("") }
            log.running -> {
                // No stream, so no progress events – read the counts off the log.
                counts?.let {
                    progress = it.fraction
                    trackCounter = "${it.done}/${it.total}"
                }
                State.Running
            }
            else -> State.Idle
        }
    }

    private fun startPolling() {
        pollJob?.cancel()
        pollJob = session.scope.launch {
            while (true) {
                delay(2500)
                // Nobody is looking: wait until somebody is.
                session.visible.first { it }
                val client = api ?: return@launch
                val asked = turn
                val log = attempt { fetchLog(client) }.getOrNull() ?: continue
                applyLogState(log, asked)
                if (!log.running) return@launch
            }
        }
    }

    suspend fun refreshQueue() {
        queue = attempt { api?.queue() }.getOrNull()
    }

    /** Detaches from the current job without cancelling server-side work – the
     *  server has no cancel endpoint, so this only clears the view. */
    fun clear() {
        streamJob?.cancel()
        pollJob?.cancel()
        streamJob = null
        pollJob = null
        lines.clear()
        state = State.Idle
        progress = null
        statusMessage = null
        trackCounter = null
        queue = null
        trouble = null
    }

    companion object {
        private const val MAX_LINES = 2000
    }
}
