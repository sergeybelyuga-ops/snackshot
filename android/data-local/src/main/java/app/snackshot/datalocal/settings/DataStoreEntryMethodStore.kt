package app.snackshot.datalocal.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import app.snackshot.domain.settings.EntryMethod
import app.snackshot.domain.settings.EntryMethodStore
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** The remembered Home entry action (F-35) in the settings DataStore; "Delete all data" clears it. */
class DataStoreEntryMethodStore @Inject constructor(@SettingsStore private val settings: DataStore<Preferences>) : EntryMethodStore {
    // An unknown value (written by a newer build) falls back to the default.
    override val default: Flow<EntryMethod> = settings.data
        .map { prefs -> prefs[ENTRY]?.let { name -> EntryMethod.entries.firstOrNull { it.name == name } } ?: EntryMethod.TAKE_PHOTO }
        .distinctUntilChanged()

    override suspend fun remember(method: EntryMethod) {
        settings.edit { it[ENTRY] = method.name }
    }

    private companion object {
        val ENTRY = stringPreferencesKey("entry_action")
    }
}
