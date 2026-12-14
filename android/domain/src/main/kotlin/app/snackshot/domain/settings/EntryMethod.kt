package app.snackshot.domain.settings

import kotlinx.coroutines.flow.Flow

/** The ways to log a meal from the Home entry carousel (doc 10 §4.4). */
enum class EntryMethod { TAKE_PHOTO, SEARCH_FOOD, GALLERY, MANUAL_ADD }

/**
 * The entry action the user chose last (F-35): the Home carousel starts on it, so a tap opens it.
 * Kept on the device only.
 */
interface EntryMethodStore {
    /** The remembered action; [EntryMethod.TAKE_PHOTO] until the user chooses another. */
    val default: Flow<EntryMethod>

    suspend fun remember(method: EntryMethod)
}
