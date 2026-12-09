package com.nimaa.hidara

import android.content.Intent
import android.content.res.Configuration
import com.nimaa.hidara.display.HighRefreshWindow
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.nimaa.hidara.ui.startup.HarmonIntro
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.nimaa.hidara.ui.shell.HidaraShell
import com.nimaa.hidara.ui.shell.Incoming
import com.nimaa.hidara.ui.theme.HidaraColors
import com.nimaa.hidara.ui.theme.HidaraTheme

class MainActivity : ComponentActivity() {
    companion object {
        /** Set by the playback notification: open straight to Now Playing. */
        const val OPEN_PLAYER = "open_player"

        /** Set by the update notification: install the new version. */
        const val OPEN_UPDATE = "open_update"

    }

    private var highRefresh: HighRefreshWindow? = null
    private var nativeSplashExited by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        // Hold the splash until the settings are read, so the right first screen shows
        splash.setKeepOnScreenCondition { !graph.settings.ready.value }
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        highRefresh = HighRefreshWindow(window)
        if (savedInstanceState == null) Incoming.value = intent
        graph.updater.start()
        // Harmon has no owner-operated hold endpoint; do not poll the upstream switch.
        // A fresh ordinary launch gets the intro. Restored activities and direct
        // playback/update notification links are not delayed by branding.
        val animateLaunch = savedInstanceState == null &&
            !intent.getBooleanExtra(OPEN_PLAYER, false) && !intent.getBooleanExtra(OPEN_UPDATE, false)
        if (animateLaunch) {
            // Start tracing only after the native splash is removed; otherwise a
            // slow settings read can hide the first letters of the animation.
            splash.setOnExitAnimationListener { provider ->
                provider.remove()
                nativeSplashExited = true
            }
        }
        setContent {
            var showIntro by remember { mutableStateOf(animateLaunch) }
            val rootView = LocalView.current
            SideEffect { highRefresh?.bindContentView(rootView) }
            val prefs by graph.settings.prefs.collectAsState()
            // Dark (the default), light, or as the phone is; and the tint the person picked
            val light = when (prefs.appearance) {
                "light" -> true
                "system" -> !androidx.compose.foundation.isSystemInDarkTheme()
                else -> false
            }
            val accent = prefs.accentColor.takeIf { it != 0 }?.let { androidx.compose.ui.graphics.Color(it) }
            val colors = remember(light, accent, prefs.pinkMode) { if (prefs.pinkMode) HidaraColors.pink(light) else if (light) HidaraColors.light(accent) else HidaraColors.dark(accent) }
            // Status and navigation bar icons: dark on the light pages
            LaunchedEffect(light, showIntro) {
                val style = if (light && !showIntro) SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT) else SystemBarStyle.dark(Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            HidaraTheme(colors) {
                Box(Modifier.fillMaxSize()) {
                    HidaraShell()
                    if (showIntro) HarmonIntro(start = nativeSplashExited, onFinished = { showIntro = false })
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        highRefresh?.start()
    }

    override fun onResume() {
        super.onResume()
        highRefresh?.refresh()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) highRefresh?.refresh()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        highRefresh?.refresh()
    }

    override fun onStop() {
        highRefresh?.stop()
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        Incoming.value = intent
    }
}
