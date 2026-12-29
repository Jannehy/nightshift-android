package com.jannehy.nightshift.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.jannehy.nightshift.R
import com.jannehy.nightshift.core.Session
import com.jannehy.nightshift.kit.BarTab
import com.jannehy.nightshift.kit.Icons
import com.jannehy.nightshift.kit.Tabs
import kotlinx.coroutines.launch

/**
 * Five tabs, like the web navigation with two pages folded in: the nightly
 * sync is a card on the download page, and Sync and the Navidrome playlist
 * manager share the Playlists tab.
 */
@Composable
fun MainScreen(session: Session) {
    var chosen by rememberSaveable { mutableStateOf("downloads") }
    val names = listOf(R.string.tab_downloads, R.string.tab_search, R.string.tab_discover, R.string.tab_playlists, R.string.tab_settings).map { stringResource(it) }
    val showsPlaylists = session.syncEnabled || (session.isAdmin && session.navidromeEnabled)
    val tabs = remember(names, showsPlaylists, session.discoverAllowed) {
        listOfNotNull(
            BarTab("downloads", names[0], Icons.downloads),
            BarTab("search", names[1], Icons.search),
            if (session.discoverAllowed) BarTab("discover", names[2], Icons.sparkles) else null,
            if (showsPlaylists) BarTab("playlists", names[3], Icons.queueMusic) else null,
            BarTab("settings", names[4], Icons.gear),
        )
    }
    val tab = if (tabs.any { it.key == chosen }) chosen else "downloads"
    val scope = rememberCoroutineScope()
    // Where each page stands: touching the tab one is on goes back to its top.
    val places = remember { mapOf("downloads" to LazyListState(), "search" to LazyListState(), "discover" to LazyListState(), "playlists" to LazyListState(), "settings" to LazyListState()) }

    Tabs(tabs, tab, { if (it == tab) scope.launch { places.getValue(it).animateScrollToItem(0) } else chosen = it }) { page ->
        val seen = page == tab
        val state = places.getValue(page)
        when (page) {
            "downloads" -> DownloadsScreen(session, seen, state)
            "search" -> SearchScreen(session, seen, state) { chosen = "downloads" }
            "discover" -> DiscoverScreen(session, seen, state)
            "playlists" -> PlaylistsScreen(session, seen, state)
            else -> SettingsScreen(session, seen, state)
        }
    }
}
