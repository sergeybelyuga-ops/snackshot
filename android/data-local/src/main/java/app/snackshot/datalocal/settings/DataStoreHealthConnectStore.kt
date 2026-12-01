package app.snackshot.datalocal.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import app.snackshot.domain.sync.HealthConnectChoice
import app.snackshot.domain.sync.HealthConnectState
import app.snackshot.domain.sync.HealthConnectStateStore
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** The Health Connect choice, changes token and last sync in the settings DataStore (not secret, not backed up). */
class DataStoreHealthConnectStore @Inject constructor(@SettingsStore private val store: DataStore<Preferences>) : HealthConnectStateStore {
    override val state: Flow<HealthConnectState> = store.data.map { it.toState() }.distinctUntilChanged()

    override suspend fun update(transform: (HealthConnectState) -> HealthConnectState) {
        store.edit { prefs ->
            val next = transform(prefs.toState())
            prefs[CHOICE] = next.choice.name
            next.changesToken?.let { prefs[TOKEN] = it } ?: prefs.remove(TOKEN)
            next.lastSyncAt?.let { prefs[LAST_SYNC] = it.toEpochMilli() } ?: prefs.remove(LAST_SYNC)
        }
    }

    private fun Preferences.toState() = HealthConnectState(
        // An unknown value (a newer build) counts as not decided yet.
        choice = this[CHOICE]?.let { name -> HealthConnectChoice.entries.firstOrNull { it.name == name } } ?: HealthConnectChoice.UNDECIDED,
        changesToken = this[TOKEN],
        lastSyncAt = this[LAST_SYNC]?.let(Instant::ofEpochMilli),
    )

    private companion object {
        val CHOICE = stringPreferencesKey("health_connect_choice")
        val TOKEN = stringPreferencesKey("health_connect_changes_token")
        val LAST_SYNC = longPreferencesKey("health_connect_last_sync")
    }
}
