package app.snackshot.datalocal.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import app.snackshot.domain.access.PendingPictureReports
import javax.inject.Inject
import kotlinx.coroutines.flow.first

/** Unsent picture report ids in the settings DataStore; ids only, nothing about the meal. */
class DataStorePendingPictureReports @Inject constructor(@SettingsStore private val settings: DataStore<Preferences>) :
    PendingPictureReports {
    override suspend fun all(): Set<String> = settings.data.first()[KEY].orEmpty()

    override suspend fun add(requestId: String) {
        settings.edit { it[KEY] = (it[KEY].orEmpty() + requestId).toList().takeLast(MAX).toSet() }
    }

    override suspend fun remove(requestId: String) {
        settings.edit { it[KEY] = it[KEY].orEmpty() - requestId }
    }

    private companion object {
        val KEY = stringSetPreferencesKey("pending_picture_reports")

        /** Far more than a day offline can produce; older ids are dropped. */
        const val MAX = 100
    }
}
