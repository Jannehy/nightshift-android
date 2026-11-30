package com.jannehy.nightshift.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class NightshiftUser(
    val username: String,
    val role: String = "user",
    /** The Navidrome account an admin picked for this login (server 2.0);
     *  empty means "the one with the same name". */
    @SerialName("navidrome_user") val navidromeUser: String = "",
) {
    val isAdmin: Boolean get() = role == "admin"
}

/** `/api/me` – everything the UI needs to decide what to show. */
@Serializable
data class MeInfo(
    val user: NightshiftUser,
    @SerialName("is_admin") val isAdmin: Boolean = false,
    @SerialName("sync_enabled") val syncEnabled: Boolean = false,
    @SerialName("navidrome_enabled") val navidromeEnabled: Boolean = false,
    /** Nightshift 2.0: admins always, users when an admin allowed it. Older
     *  servers leave it out and have no Discover page. */
    @SerialName("discover_allowed") val discoverAllowed: Boolean = false,
    @SerialName("nightly_schedule") val nightlySchedule: String? = null,
)

@Serializable
data class HealthInfo(val status: String, val configured: Boolean, val version: String? = null)

/** `/api/version` – open, so a client can identify a server before signing in. */
@Serializable
data class VersionInfo(val name: String? = null, val version: String) {
    val isSupported: Boolean get() = compare(version, MINIMUM) >= 0

    companion object {
        /** Oldest server this build understands: before 1.3 the download log
         *  is shared between all users. */
        const val MINIMUM = "1.3"

        fun compare(lhs: String, rhs: String): Int {
            val l = lhs.split(".").map { it.toIntOrNull() ?: 0 }
            val r = rhs.split(".").map { it.toIntOrNull() ?: 0 }
            for (i in 0 until maxOf(l.size, r.size)) {
                val a = l.getOrElse(i) { 0 }
                val b = r.getOrElse(i) { 0 }
                if (a != b) return if (a < b) -1 else 1
            }
            return 0
        }
    }
}

@Serializable
data class LoginResponse(val ok: Boolean = false, val user: NightshiftUser)

@Serializable
data class JobRef(
    @SerialName("job_id") val jobId: String,
    val position: Int = 0,
    @SerialName("track_count") val trackCount: Int? = null,
)

/** One server-sent event from `/stream/<job_id>`. */
@Serializable
data class JobEvent(
    val type: String,
    val message: String? = null,
    val line: String? = null,
    val progress: Int? = null,
    val current: Int? = null,
    val total: Int? = null,
    val track: String? = null,
    @SerialName("total_tracks") val totalTracks: Int? = null,
    /** A finished Discover playlist names itself, so the app can say it in
     *  its own language instead of the server's English message. */
    val title: String? = null,
    val count: Int? = null,
) {
    val isTerminal: Boolean get() = type == "done" || type == "error"

    val logLine: String?
        get() = when {
            !line.isNullOrEmpty() -> line
            type == "progress" && !track.isNullOrEmpty() -> "♪ $track"
            !message.isNullOrEmpty() -> message
            else -> null
        }
}

private val PROBE_TOTAL = Regex("""\((\d+) tracks\)""")
private val SPOTDL_TOTAL = Regex("""(\d+) tracks found""")
private val DONE_LINE = Regex("""^(✓ |Downloaded |Skipping )""", RegexOption.MULTILINE)

/** `/download-log` and `/nightly-log` – lets the UI restore after a cold start. */
@Serializable
data class LogState(
    val log: String = "",
    val mtime: Double = 0.0,
    val finished: Boolean = false,
    val failed: Boolean = false,
    val running: Boolean = false,
) {
    val lines: List<String> get() = log.split("\n")

    /** Track counts read out of the log text.
     *
     *  While the app polls the log – after a cold start, or when a job was
     *  begun elsewhere – no progress events arrive, so the percentage is
     *  derived the same way the web UI derives it. */
    data class Counts(val done: Int, val total: Int) {
        /** The same 5 … 95 % window the web UI uses, so both agree. */
        val fraction: Float get() = minOf(0.95f, 0.05f + done.toFloat() / total * 0.90f)
    }

    val counts: Counts?
        get() {
            var total = PROBE_TOTAL.find(log)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            SPOTDL_TOTAL.find(log)?.groupValues?.get(1)?.toIntOrNull()?.let {
                total = maxOf(total, it)
            }
            if (total <= 0) return null
            val done = DONE_LINE.findAll(log).count()
            return Counts(minOf(done, total), total)
        }

}

@Serializable
data class QueueEntry(@SerialName("job_id") val jobId: String? = null, val label: String = "")

@Serializable
data class QueueStatus(val running: QueueEntry? = null, val pending: List<QueueEntry> = emptyList()) {
    val count: Int get() = (if (running == null) 0 else 1) + pending.size
    val isEmpty: Boolean get() = running == null && pending.isEmpty()
}

@Serializable
data class NightlyStatus(val running: Boolean = false)

enum class SearchEntity(val value: String) { SONG("song"), ALBUM("album"), ARTIST("musicArtist") }

@Serializable
data class SearchResult(
    val kind: String,
    val id: Long? = null,
    val title: String = "",
    val artist: String = "",
    val album: String? = null,
    val artwork: String? = null,
    val preview: String? = null,
    @SerialName("duration_ms") val durationMs: Long? = null,
    @SerialName("release_date") val releaseDate: String? = null,
    @SerialName("track_count") val trackCount: Int? = null,
    val genre: String? = null,
    val query: String = "",
) {
    val stableId: String get() = id?.toString() ?: "$kind:$query"

    val durationText: String?
        get() = durationMs?.takeIf { it > 0 }?.let {
            val seconds = it / 1000
            "%d:%02d".format(seconds / 60, seconds % 60)
        }

    val releaseYear: String? get() = releaseDate?.takeIf { it.length >= 4 }?.substring(0, 4)
}

@Serializable
data class SearchResponse(val results: List<SearchResult> = emptyList(), val error: String? = null)

@Serializable
data class SyncItem(
    val url: String? = null,
    val source: String = "spotify",
    val name: String = "?",
    val file: String? = null,
    val owner: String? = null,
    @SerialName("public") val isPublic: Boolean = true,
    @SerialName("can_remove") val canRemove: Boolean = false,
) {
    val id: String get() = url?.takeIf { it.isNotEmpty() } ?: file ?: name

    val sourceLabel: String
        get() = when (source) {
            "spotify" -> "Spotify"
            "soundcloud" -> "SoundCloud"
            "youtube" -> "YouTube"
            else -> source.replaceFirstChar { it.uppercase() }
        }
}

@Serializable
data class SyncListResponse(val entries: List<SyncItem> = emptyList(), val enabled: Boolean = false)

@Serializable
data class NavidromeUser(val id: String, val userName: String = "", val name: String = "")

@Serializable
data class NavidromeUsersResponse(
    val users: List<NavidromeUser> = emptyList(),
    val enabled: Boolean = false,
    val error: String? = null,
    /** The Navidrome account belonging to whoever is signed in, when the
     *  server can place them. Null keeps the picker on "public". */
    @SerialName("default_owner") val defaultOwner: String? = null,
)

@Serializable
data class UsersResponse(
    val users: List<NightshiftUser> = emptyList(),
    /** Navidrome accounts Discover can work with (server 2.0, admins). */
    @SerialName("navidrome_accounts") val navidromeAccounts: List<String> = emptyList(),
)

/**
 * How a cookie file is doing.
 *
 * The expiry date in the file is a poor warning on its own: one whose login
 * cookie claimed 294 days left was already being turned away after six,
 * because the site revokes sessions long before the stamps run out. The server
 * therefore checks against the site itself and reports [signedIn].
 */
@Serializable
data class CookieStatus(
    val kind: String,
    val state: String,
    @SerialName("days_left") val daysLeft: Double? = null,
    @SerialName("signed_in") val signedIn: Boolean? = null,
) {
    val needsAttention: Boolean
        get() = state in setOf("signed_out", "expired", "soon", "missing")

    /** Something is broken now, as opposed to a date approaching. */
    val isUrgent: Boolean
        get() = state in setOf("signed_out", "expired", "missing")
}

@Serializable
data class CookieStatusResponse(val cookies: List<CookieStatus> = emptyList())

// ------------------------------------------------------------ Discover (2.0)

@Serializable
data class FamilyShare(
    val family: String,
    val plays: Int = 0,
    val share: Double = 0.0,
    val artists: List<String> = emptyList(),
)

/** `/api/discover/profile` – the listening profile plus what the page needs. */
@Serializable
data class DiscoverProfile(
    val user: String,
    val profile: List<FamilyShare> = emptyList(),
    val songs: Int = 0,
    val untagged: Int = 0,
    val users: List<String> = emptyList(),
    @SerialName("max_songs") val maxSongs: Int = 500,
    val ai: Boolean = false,
    @SerialName("usage_month") val usageMonth: Double = 0.0,
    val rules: String = "",
    val admin: Boolean = false,
) {
    /** The families a library search is split over: top twelve, no catch-all. */
    val splitFamilies: List<FamilyShare> get() = profile.filter { it.family != "Other" }.take(12)

    /** Songs per family for [count] – largest remainder, like the server. */
    fun split(count: Int): List<Pair<FamilyShare, Int>> {
        val fams = splitFamilies
        val total = fams.sumOf { it.share }
        if (total <= 0 || count <= 0) return emptyList()
        val raw = fams.map { count * it.share / total }
        val out = raw.map { it.toInt() }.toMutableList()
        var rest = count - out.sum()
        for (i in raw.indices.sortedByDescending { raw[it] - out[it] }) {
            if (rest <= 0) break
            out[i] += 1
            rest -= 1
        }
        return fams.zip(out).filter { it.second > 0 }
    }
}

@Serializable
data class DiscoverPick(val artist: String = "", val title: String = "", val family: String? = null)

/** The open search or preview of one Navidrome account. The log holds
 *  `{k: key, ...}` entries since 2.0, plain text before. */
@Serializable
data class ExpandState(
    val running: Boolean = false,
    val user: String? = null,
    val count: Int? = null,
    val picks: List<DiscoverPick> = emptyList(),
    val cost: Double = 0.0,
    val queued: Int = 0,
    val progress: Double = 0.0,
    val error: String? = null,
    val log: List<kotlinx.serialization.json.JsonElement> = emptyList(),
)

@Serializable
data class DiscoverPlaylist(
    val id: String,
    val kind: String,
    val user: String = "",
    val genre: String? = null,
    val prompt: String? = null,
    val title: String? = null,
    val size: Int? = null,
    val schedule: String? = null,
    @SerialName("last_run") val lastRun: Double? = null,
    @SerialName("last_title") val lastTitle: String? = null,
    @SerialName("last_note") val lastNote: String? = null,
    @SerialName("last_count") val lastCount: Int? = null,
    @SerialName("last_error") val lastError: String? = null,
)

@Serializable
data class DiscoverPlaylistsResponse(val playlists: List<DiscoverPlaylist> = emptyList())

@Serializable
data class DiscoverPlaylistCreated(
    val playlist: DiscoverPlaylist,
    @SerialName("job_id") val jobId: String? = null,
)

/** A library-growth run: every package of 40 adds to it. */
@Serializable
data class DiscoverRun(
    val id: String,
    val user: String? = null,
    val account: String? = null,
    val total: Int = 0,
    val packages: Int = 0,
    @SerialName("done_packages") val donePackages: Int = 0,
    val checked: Int = 0,
    val loaded: Int = 0,
    val missing: Int = 0,
    val finished: Double? = null,
    @SerialName("current_started") val currentStarted: Double? = null,
    @SerialName("package_times") val packageTimes: List<Double> = emptyList(),
    val stalled: Boolean = false,
    val waiting: Boolean = false,
) {
    val fraction: Float get() = if (total > 0) checked.toFloat() / total else 0f
    val isFinished: Boolean get() = finished != null

    /** When the run should be through (epoch millis), from the average package time. */
    val etaMillis: Long?
        get() {
            if (isFinished || stalled || waiting || packageTimes.isEmpty()) return null
            val avg = packageTimes.average()
            var left = (packages - donePackages) * avg
            currentStarted?.let { left -= minOf(System.currentTimeMillis() / 1000.0 - it, avg) }
            return System.currentTimeMillis() + (maxOf(left, 0.0) * 1000).toLong()
        }
}

@Serializable
data class DiscoverRunsResponse(val runs: List<DiscoverRun> = emptyList())

@Serializable
data class DiscoverJobEvents(val events: List<JobEvent> = emptyList(), val gone: Boolean = false)

@Serializable
data class RulesSaved(val rules: String = "")

// ------------------------------------------------- Navidrome playlists (1.9)

@Serializable
data class NdPlaylist(
    val id: String,
    val name: String = "",
    val comment: String = "",
    val ownerId: String = "",
    val ownerName: String = "",
    @SerialName("public") val isPublic: Boolean = false,
    val file: String = "",
    val smart: Boolean = false,
    val nightshift: Boolean = false,
    val songCount: Int = 0,
    val duration: Double = 0.0,
    val updatedAt: String = "",
) {
    val durationText: String
        get() {
            val minutes = duration.toInt() / 60
            return if (minutes >= 60) "%d h %02d min".format(minutes / 60, minutes % 60)
            else "$minutes min"
        }
}

@Serializable
data class NdPlaylistUser(val id: String, val userName: String = "")

@Serializable
data class NdPlaylistsResponse(
    val playlists: List<NdPlaylist> = emptyList(),
    val users: List<NdPlaylistUser> = emptyList(),
)

@Serializable
data class NdPlaylistUpdate(val playlist: NdPlaylist)

@Serializable
data class NdPlaylistDeleted(val moved: String? = null, val error: String? = null)
