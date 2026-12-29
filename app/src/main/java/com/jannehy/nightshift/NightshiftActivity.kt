package com.jannehy.nightshift

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import com.jannehy.nightshift.core.AppIcon
import com.jannehy.nightshift.core.Session
import com.jannehy.nightshift.kit.KitHost
import com.jannehy.nightshift.kit.LocalPalette
import com.jannehy.nightshift.kit.SystemBars
import com.jannehy.nightshift.ui.LoginScreen
import com.jannehy.nightshift.ui.MainScreen
import com.jannehy.nightshift.ui.NightshiftMark
import com.jannehy.nightshift.ui.NightshiftTheme
import com.jannehy.nightshift.ui.ServerSetupScreen
import com.jannehy.nightshift.ui.SetupRequiredScreen
import okhttp3.Call
import okhttp3.OkHttpClient

class NightshiftActivity : ComponentActivity() {

    private lateinit var session: Session

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        session = ViewModelProvider(this, object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = Session(applicationContext) as T
        })[Session::class.java]

        val signedIn = session
        SingletonImageLoader.setSafe { context ->
            // Playlist covers come from the server, behind its session; artwork from elsewhere gets no cookies.
            val bare = OkHttpClient()
            val calls = Call.Factory { request ->
                val own = signedIn.api?.takeIf { it.server.host == request.url.host }
                (own?.http ?: bare).newCall(request)
            }
            ImageLoader.Builder(context)
                .components { add(OkHttpNetworkFetcherFactory(callFactory = { calls })) }
                .crossfade(180)
                .build()
        }

        setContent {
            // The colour is read here, so the whole tree redraws when Settings changes it.
            NightshiftTheme(session.accentHex) {
                val palette = LocalPalette.current
                SystemBars(palette.dark)
                KitHost {
                    Box(Modifier.fillMaxSize().background(palette.page)) {
                        // Mirrors the server's access gate: no server -> setup -> login -> app.
                        when (session.phase) {
                            Session.Phase.LAUNCHING -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                                NightshiftMark(Modifier.size(104.dp), palette.accent)
                            }
                            Session.Phase.NEEDS_SERVER -> ServerSetupScreen(session)
                            Session.Phase.NEEDS_SETUP -> SetupRequiredScreen(session)
                            Session.Phase.NEEDS_LOGIN -> LoginScreen(session)
                            Session.Phase.READY -> MainScreen(session)
                        }
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        session.visible.value = true
    }

    override fun onStop() {
        session.visible.value = false
        super.onStop()
        if (!isChangingConfigurations) session.prefs.icon?.let { AppIcon.wear(this, it) }
    }
}
