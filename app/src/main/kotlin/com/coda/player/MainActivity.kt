package com.coda.player

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import com.coda.player.core.online.listentogether.ListenTogetherCrypto
import com.coda.player.core.ui.theme.CodaTheme
import com.coda.player.navigation.CodaShell
import com.coda.player.navigation.IntentAudioExtractor
import com.coda.player.viewmodel.LibraryViewModel
import com.coda.player.viewmodel.OnlineAndSettingsViewModel
import com.coda.player.viewmodel.PlayerViewModel
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @OptIn(UnstableApi::class)
    private val libraryViewModel: LibraryViewModel by viewModels()

    @OptIn(UnstableApi::class)
    private val playerViewModel: PlayerViewModel by viewModels()

    @OptIn(UnstableApi::class)
    private val onlineAndSettingsViewModel: OnlineAndSettingsViewModel by viewModels()

    @OptIn(UnstableApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }

        if (savedInstanceState == null) {
            handleIncomingIntent(intent)
        }

        setContent {
            val artworkPalette by playerViewModel.artworkPalette.collectAsStateWithLifecycle()
            val themeConfig by onlineAndSettingsViewModel.themeConfig.collectAsStateWithLifecycle()

            CodaTheme(
                themeConfig = themeConfig,
                songAccent = artworkPalette.accent,
            ) {
                CodaShell(
                    libraryViewModel = libraryViewModel,
                    playerViewModel = playerViewModel,
                    onlineAndSettingsViewModel = onlineAndSettingsViewModel,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    @OptIn(UnstableApi::class)
    private fun handleIncomingIntent(intent: Intent?) {
        val uri = intent?.data
        if (intent?.action == Intent.ACTION_VIEW &&
            uri != null &&
            ListenTogetherCrypto.parseDeepLink(uri.toString()) != null
        ) {
            playerViewModel.handleListenTogetherDeepLink(uri.toString())
            return
        }
        val uris = IntentAudioExtractor.extractAudioUris(intent)
        if (uris.isNotEmpty()) {
            libraryViewModel.importExternalAudioBatch(uris, autoPlayFirst = true)
        }
    }
}
