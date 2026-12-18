package app.snackshot.datalocal

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import app.snackshot.datalocal.db.SnackshotDatabase
import app.snackshot.datalocal.images.ImageDirectories
import app.snackshot.datalocal.settings.SecretsStore
import app.snackshot.datalocal.settings.SettingsStore
import app.snackshot.domain.meal.PendingMealStore
import app.snackshot.domain.settings.LocalDataEraser
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * "Delete all data" on the device (S-17): every Room table (meals, goals, sync state, product
 * metrics, My foods), the meal and food photos and captures, the meal draft, the settings and the secrets (the LogMeal
 * token). Afterwards the app starts as on a new install, at Welcome.
 */
class DeviceDataEraser @Inject constructor(
    private val db: SnackshotDatabase,
    private val dirs: ImageDirectories,
    private val pending: PendingMealStore,
    @SettingsStore private val settings: DataStore<Preferences>,
    @SecretsStore private val secrets: DataStore<Preferences>,
) : LocalDataEraser {
    override suspend fun eraseAll(): Unit = withContext(Dispatchers.IO) {
        db.clearAllTables()
        pending.discard()
        listOf(dirs.processed, dirs.captures, dirs.foods).forEach { dir -> dir.listFiles().orEmpty().forEach { it.deleteRecursively() } }
        settings.edit { it.clear() }
        secrets.edit { it.clear() }
        Unit
    }
}
