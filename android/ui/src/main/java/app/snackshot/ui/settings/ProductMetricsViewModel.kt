package app.snackshot.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.snackshot.domain.metrics.MetricsStore
import app.snackshot.domain.settings.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The Settings switch for anonymous product metrics (doc 10 §4.12, WBS 10.2): on by default. */
@HiltViewModel
class ProductMetricsViewModel @Inject constructor(private val settings: SettingsRepository, private val store: MetricsStore) : ViewModel() {
    val enabled: StateFlow<Boolean?> = settings.settings
        .map { it.productMetricsEnabled }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    /** Switching off also deletes everything recorded and not yet sent. */
    fun setEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settings.setProductMetricsEnabled(enabled)
            if (!enabled) store.deleteAll()
        }
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}
