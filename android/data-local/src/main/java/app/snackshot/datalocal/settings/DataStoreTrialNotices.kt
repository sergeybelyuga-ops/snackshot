package app.snackshot.datalocal.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import app.snackshot.domain.access.TrialNotices
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** The trial heads-up flag in the settings DataStore. */
class DataStoreTrialNotices @Inject constructor(@SettingsStore private val settings: DataStore<Preferences>) : TrialNotices {
    override val headsUpShown: Flow<Boolean> = settings.data.map { it[HEADS_UP_SHOWN] ?: false }.distinctUntilChanged()

    override suspend fun markHeadsUpShown() {
        settings.edit { it[HEADS_UP_SHOWN] = true }
    }

    private companion object {
        val HEADS_UP_SHOWN = booleanPreferencesKey("trial_heads_up_shown")
    }
}
