package app.dinle

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import app.dinle.core.tts.PlaybackStatus
import app.dinle.locale.AppLocaleController
import app.dinle.playback.PlaybackService
import app.dinle.ui.models.ModelsScreen
import app.dinle.ui.nav.NavHost
import app.dinle.ui.nav.Route
import app.dinle.ui.nav.rememberNavigator
import app.dinle.ui.navigation.MainShell
import app.dinle.ui.navigation.MainTab
import app.dinle.ui.navigation.TrackedReader
import app.dinle.ui.pronunciation.PronunciationScreen
import app.dinle.ui.quotes.QuotesScreen
import app.dinle.ui.reader.ReaderScreen
import app.dinle.ui.settings.LicensesScreen
import app.dinle.ui.settings.SettingsScreen
import app.dinle.ui.theme.DinleTheme
import app.dinle.ui.theme.LocalAppPalette
import app.dinle.ui.theme.SystemBarsAppearance
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var askedForNotifications = false
    private lateinit var notificationPermission: ActivityResultLauncher<String>

    /** API < 33: the in-app language (no per-app locale there); a no-op on 33+, where the framework applies it. */
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocaleController.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as DinleApp).container
        // Denying only hides the notification; playback still runs as a foreground service.
        notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
        // §3.3 process topology: the UI talks to the PlaybackController directly; this connection only keeps the
        // MediaSessionService (and so the notification, focus and media buttons) alive while the app is open.
        controllerFuture = MediaController.Builder(this, SessionToken(this, ComponentName(this, PlaybackService::class.java)))
            .buildAsync()
        lifecycleScope.launch {
            container.playback.state.collect { if (it.status == PlaybackStatus.PREPARING) askForNotificationsOnce() }
        }
        setContent {
            // v1.5.2 §2.2. Null only on a cold start until DataStore's first read (a few ms): drawing nothing keeps the
            // window background up instead of flashing the System palette at someone who picked Night or AMOLED.
            val appTheme = container.appTheme.collectAsStateWithLifecycle().value ?: return@setContent
            val accent = container.accentPalette.collectAsStateWithLifecycle().value ?: return@setContent
            DinleTheme(appTheme, accent) {
                SystemBarsAppearance(light = LocalAppPalette.current.isLight)
                val navigator = rememberNavigator()
                // Above the NavHost, so a trip to the reader (or Settings) and back keeps the tab and its scroll.
                var tab by rememberSaveable { mutableStateOf(MainTab.NOW) }
                val tabStates = rememberSaveableStateHolder()
                NavHost(navigator) { route ->
                    when (route) {
                        Route.Main -> MainShell(container, navigator, tab, onTab = { tab = it }, tabStates = tabStates)
                        Route.Settings -> SettingsScreen(
                            container,
                            onBack = navigator::pop,
                            onLicenses = { navigator.push(Route.Licenses) },
                            onModels = { navigator.push(Route.Models) },
                            onPronunciation = { navigator.push(Route.Pronunciation) },
                        )
                        Route.Licenses -> LicensesScreen(onBack = navigator::pop)
                        is Route.Reader -> TrackedReader(container.readingSessionTracker, route.bookId) {
                            ReaderScreen(
                                container,
                                route.bookId,
                                onBack = navigator::pop,
                                onOpenModels = { navigator.push(Route.Models) },
                                jump = route.jump,
                            )
                        }
                        Route.Models -> ModelsScreen(container, onBack = navigator::pop)
                        Route.Quotes -> QuotesScreen(
                            container,
                            onBack = navigator::pop,
                            onOpenInBook = { id, jump -> navigator.push(Route.Reader(id, jump)) },
                        )
                        Route.Pronunciation -> PronunciationScreen(container, onBack = navigator::pop)
                    }
                }
            }
        }
    }

    /** §3.3: POST_NOTIFICATIONS is requested at the first play, not at launch. */
    private fun askForNotificationsOnce() {
        if (askedForNotifications || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        askedForNotifications = true
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    /** v1.1 §3.6: the reader only counts as READ time while the Activity is visible. */
    override fun onStart() {
        super.onStart()
        (application as DinleApp).container.readingSessionTracker.setForeground(true)
    }

    /** §3.1: positions are flushed when the Activity stops, so a kill right after never loses one. Same for v1.1 time. */
    override fun onStop() {
        super.onStop()
        val container = (application as DinleApp).container
        container.readingSessionTracker.setForeground(false)
        container.appScope.launch { container.positionRepository.flush() }
        container.appScope.launch { container.readingSessionTracker.flush() }
    }

    override fun onDestroy() {
        controllerFuture?.let(MediaController::releaseFuture)
        controllerFuture = null
        super.onDestroy()
    }
}
