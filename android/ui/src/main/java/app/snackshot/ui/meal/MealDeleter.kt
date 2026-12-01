package app.snackshot.ui.meal

import app.snackshot.domain.meal.MealEntry
import app.snackshot.domain.meal.MealId
import app.snackshot.domain.meal.MealRepository
import app.snackshot.domain.sync.SyncRequester
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Deleting a meal with Undo (S-17 confirmation, S-18 snackbar; F-23). The meal is deleted at once,
 * so totals update immediately; Undo saves the same entry again, which the repository treats as
 * a restore (Health Connect sees a newer version). One app-wide holder, so the Undo snackbar
 * follows the user from S-15 back to History or Home.
 */
@Singleton
class MealDeleter @Inject constructor(private val meals: MealRepository, private val sync: SyncRequester = SyncRequester.NONE) {
    private val _deleted = MutableStateFlow<MealEntry?>(null)

    /** The meal whose Undo is still offered; a later delete replaces it and makes it final. */
    val deleted: StateFlow<MealEntry?> = _deleted.asStateFlow()

    /** Deletes the meal and returns it, or null when it was already gone. */
    suspend fun delete(id: MealId): MealEntry? {
        val entry = meals.getMeal(id) ?: return null
        meals.delete(id)
        _deleted.value = entry
        sync.requestSync()
        return entry
    }

    suspend fun undo(entry: MealEntry) {
        if (_deleted.value?.id != entry.id) return
        meals.save(entry)
        _deleted.update { if (it?.id == entry.id) null else it }
        sync.requestSync()
    }

    /** The snackbar closed without Undo: the deletion is final. */
    fun dismiss(entry: MealEntry) {
        _deleted.update { if (it?.id == entry.id) null else it }
    }
}
