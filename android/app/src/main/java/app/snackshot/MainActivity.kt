package app.snackshot

import android.content.Context
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import app.snackshot.domain.EnvironmentConfig
import app.snackshot.domain.metrics.ProductMetrics
import app.snackshot.domain.settings.SettingsRepository
import app.snackshot.domain.settings.ThemePreference
import app.snackshot.domain.sync.SyncRequester
import app.snackshot.ui.SnackshotApp
import app.snackshot.ui.settings.AppLanguages
import app.snackshot.ui.theme.SnackshotTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.flow.map

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var environment: EnvironmentConfig

    @Inject lateinit var sync: SyncRequester

    @Inject lateinit var metrics: ProductMetrics

    @Inject lateinit var settings: SettingsRepository

    // Android 12 and earlier: the App language chosen in Settings (Android 13+ applies it itself).
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguages.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Health Connect's privacy-policy links (permissions rationale) open S-01A Privacy details.
        val showPrivacy = intent?.action in PRIVACY_ACTIONS
        setContent {
            // S-16 Theme: the phone's setting unless Light or Dark was chosen.
            val theme by remember { settings.settings.map { it.theme } }.collectAsState(initial = ThemePreference.SYSTEM)
            val dark = when (theme) {
                ThemePreference.SYSTEM -> isSystemInDarkTheme()
                ThemePreference.LIGHT -> false
                ThemePreference.DARK -> true
            }
            // The status and navigation bar icons follow the app's theme, not only the phone's.
            DisposableEffect(dark) {
                val style = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                onDispose {}
            }
            SnackshotTheme(darkTheme = dark) {
                SnackshotApp(environmentName = environment.name, openPrivacyDetails = showPrivacy)
            }
        }
    }

    /** Sync runs each time the app becomes active (F-20, doc 02 §4.6). */
    override fun onStart() {
        super.onStart()
        sync.requestSync()
        metrics.appOpened()
    }

    private companion object {
        val PRIVACY_ACTIONS = setOf("androidx.health.ACTION_SHOW_PERMISSIONS_RATIONALE", "android.intent.action.VIEW_PERMISSION_USAGE")
    }
}
