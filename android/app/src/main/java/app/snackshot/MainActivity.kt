package app.snackshot

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import app.snackshot.domain.EnvironmentConfig
import app.snackshot.domain.metrics.ProductMetrics
import app.snackshot.domain.sync.SyncRequester
import app.snackshot.ui.SnackshotApp
import app.snackshot.ui.theme.SnackshotTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject lateinit var environment: EnvironmentConfig

    @Inject lateinit var sync: SyncRequester

    @Inject lateinit var metrics: ProductMetrics

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Health Connect's privacy-policy links (permissions rationale) open S-01A Privacy details.
        val showPrivacy = intent?.action in PRIVACY_ACTIONS
        setContent {
            SnackshotTheme {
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
