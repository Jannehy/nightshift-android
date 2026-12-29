package com.jannehy.nightshift.core

/**
 * How a log line reads at a glance.
 *
 * A track the catalogue does not have is an outcome, not a failure; counting it
 * as an error made a finished run look broken. The cases match the web
 * interface, so the same run does not describe itself differently depending on
 * where it is watched.
 */
enum class LogKind { OK, WARNING, ERROR, PLAIN }

/** A line of a log, read once when it arrives instead of every time it is drawn. */
class LogLine(val text: String) {
    val kind: LogKind = logKindOf(text)
    /** A headline of the server's own ("=== DONE", "━━━"), quieter than the rest. */
    val rule: Boolean = text.startsWith("===") || text.startsWith("━")
    /** Repeats what was said before, so it is not counted again. */
    val summary: Boolean = isSummaryLine(text)
    /** The number the server itself states, where this line does. */
    val statedErrors: Int? = statedTotal(text, "Errors in this run")
    val statedMissing: Int? = statedTotal(text, "Not found")
}

/** What went wrong in a run. Where the server states a number, that number
 *  wins; counting the lines is only for a run still in progress. */
class LogTally(lines: List<LogLine>) {
    val errors: Int
    val missing: Int

    init {
        var red = 0
        var orange = 0
        var statedRed: Int? = null
        var statedOrange: Int? = null
        lines.forEach {
            if (!it.summary) {
                if (it.kind == LogKind.ERROR) red++ else if (it.kind == LogKind.WARNING) orange++
            }
            it.statedErrors?.let { n -> statedRed = n }
            it.statedMissing?.let { n -> statedOrange = n }
        }
        errors = statedRed ?: red
        missing = statedOrange ?: orange
    }
}

/**
 * `[2026-08-29 03:11:28]   Playlists failed:     0` - a closing statistic.
 *
 * The word "failed" makes such a line look like a failure while it is only a
 * count, so it is recognised by its shape instead: a short label, a colon, a
 * number, nothing else. The timestamp the server writes in front carries
 * colons of its own and has to be skipped, or the shape never matches.
 */
private val COUNT_LINE =
    Regex("""^[\s•-]*(\[[^\]]*\][\s•-]*)?[^:]{1,40}:\s*\d+\s*$""")

/**
 * Plain "error" also hides inside words that mean nothing here: a track by
 * "Absolute Terror" turned a clean run red, and the server then repeated the
 * invented entry in its closing summary, so one line was counted three times.
 * The word boundary rules those out.
 */
private val PROBLEM_WORD = Regex("""\b(?:error|failed)""", RegexOption.IGNORE_CASE)

/** What the boundary would otherwise lose: HTTPError, ConnectionError. */
private val COMPOUND_ERROR = Regex("""[A-Za-z]Error\b""")

/**
 * A run repairing itself is not a failure: the cookie fallback ("⚠ 40
 * track(s) refused while signed in – retrying without cookies", since 2.0
 * "↻ … retrying those with cookies"), an attempt about to be retried, and the
 * framed traceback spotDL passes through from a failed child. The server
 * leaves these out of its error count; counting them here made a run that
 * fetched every track say "1 error" on the phone but not in the browser.
 */
private val RECOVERY = Regex("""retrying (those )?with(out)? cookies|attempt \d+ (failed|/)""",
    RegexOption.IGNORE_CASE)
private val PASSTHROUGH = Regex("""^[|│╰╭┌└─❱]""")

/** The line without the timestamp the server writes in front. */
private fun body(line: String): String {
    val text = line.trimStart()
    if (!text.startsWith("[")) return text
    val close = text.indexOf(']')
    return if (close >= 0) text.substring(close + 1).trimStart() else text
}

private fun isRecovery(line: String): Boolean {
    val body = body(line)
    return body.startsWith("↻") || PASSTHROUGH.containsMatchIn(body) || RECOVERY.containsMatchIn(body)
}

/** "Errors in this run (N):" – N. */
private fun statedTotal(line: String, marker: String): Int? {
    val at = line.indexOf(marker)
    if (at < 0) return null
    val open = line.indexOf('(', at)
    val close = line.indexOf(')', open + 1)
    if (open < 0 || close < 0) return null
    return line.substring(open + 1, close).toIntOrNull()
}

/**
 * A run closes with "Errors in this run (N):" and repeats every entry as a
 * bullet underneath. Counting coloured lines therefore counts one failure
 * three times - where it happened, in the heading, in the bullet.
 */
private fun isSummaryLine(line: String): Boolean =
    body(line).startsWith("•") || line.contains("Errors in this run") || line.contains("Not found (")

private fun logKindOf(line: String): LogKind {
    val lower = line.lowercase()
    return when {
        line.startsWith("=== DONE") || line.startsWith("✓") -> LogKind.OK
        lower.contains("no results found") || lower.contains("lookuperror") ||
            lower.contains("could not be downloaded") -> LogKind.WARNING
        COUNT_LINE.matches(line) || isRecovery(line) -> LogKind.PLAIN
        line.startsWith("=== FAILED") || line.contains("✗") || line.contains("⚠") ||
            PROBLEM_WORD.containsMatchIn(line) ||
            COMPOUND_ERROR.containsMatchIn(line) -> LogKind.ERROR
        lower.contains("downloaded") -> LogKind.OK
        else -> LogKind.PLAIN
    }
}
