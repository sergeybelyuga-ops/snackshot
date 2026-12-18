package app.snackshot.ui.review

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.snackshot.domain.meal.MealDraft
import app.snackshot.domain.meal.MealId
import app.snackshot.domain.meal.MealImageStore
import app.snackshot.domain.meal.MealRepository
import app.snackshot.domain.meal.MealType
import app.snackshot.domain.meal.NutritionEstimate
import app.snackshot.domain.meal.PendingMeal
import app.snackshot.domain.meal.PendingMealStore
import app.snackshot.domain.nutrition.NutrientField
import app.snackshot.domain.nutrition.NutritionValues
import app.snackshot.ui.food.FoodSaver
import app.snackshot.ui.meal.MealDeleter
import app.snackshot.ui.meal.MealSaver
import app.snackshot.ui.quickadd.parseAmount
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import java.time.Clock
import java.time.LocalTime
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Provider
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ReviewState(
    /** Null while the pending draft is read. */
    val draft: MealDraft? = null,
    val image: File? = null,
    /** The portion as typed; the draft follows it whenever it is a valid number. */
    val gramsText: String = "",
    val gramsInvalid: Boolean = false,
    /** Values typed for the fields the recognition didn't return (partial result). */
    val missingText: Map<NutrientField, String> = emptyMap(),
    val saving: Boolean = false,
    val saved: MealId? = null,
    /** Discarded, or there is no draft to review: S-15 closes. */
    val closed: Boolean = false,
    /** Saved mode: the meal as it was opened, for "Save changes" and reset (prototype `?mode=saved`). */
    val initial: MealDraft? = null,
    /** Saved mode: the meal no longer exists ("This meal isn't available"). */
    val unavailable: Boolean = false,
    /** Saved mode: the meal was deleted; S-15 closes and the previous screen offers Undo. */
    val deleted: Boolean = false,
    /** "Save to My foods" is running. */
    val savingFood: Boolean = false,
    /** The answer to "Save to My foods", shown once in a snackbar. */
    val foodSaved: FoodSaved? = null,
    /** Saved to My foods while this screen is open: the icon shows it. */
    val savedAsFood: Boolean = false,
) {
    /** The meal has a name to save it to My foods under. */
    val canSaveFood: Boolean get() = draft?.name?.isNotBlank() == true && !savingFood

    /** Editing a saved meal from History or Home, not a new recognition. */
    val savedMode: Boolean get() = initial != null || unavailable

    /** Saved mode: something differs from the meal as it was opened. */
    val changed: Boolean get() = initial != null && draft != initial

    val confidencePercent: Int? get() = draft?.confidence?.let { (it * 100).roundToInt() }

    /** Below the 80 % threshold: the review is emphasized (doc 10 §4.7). */
    val lowConfidence: Boolean get() = (draft?.confidence ?: 1.0) < NutritionEstimate.HIGH_CONFIDENCE

    /** The fields LogMeal didn't return; the user types them inline to save. Quick add values are optional. */
    val missingFields: Set<NutrientField>
        get() = draft?.takeIf { it.source.isAiRecognition }?.basis?.values?.missingFields().orEmpty()

    val canSave: Boolean get() = draft != null && !gramsInvalid && !saving && draft.canSave

    /** The portion differs from the estimate (or, in saved mode, from the saved meal): reset is offered. */
    val canReset: Boolean
        get() = when {
            draft == null -> false
            initial != null -> changed
            else -> draft.grams != draft.basis?.grams || !draft.overrides.isEmpty || draft.name != draft.originalName
        }
}

enum class FoodSaved { SAVED, FAILED }

/** What the S-07 edit sheet applies; every number is as typed. */
data class NutritionEdit(
    val name: String,
    val mealType: MealType,
    val time: LocalTime,
    val grams: String,
    val energy: String,
    val carbs: String,
    val fat: String,
    val protein: String,
)

/**
 * S-15 Meal review and the S-07 edit sheet (doc 10 §4.7).
 *
 * - New mode: the pending photo or gallery result. Every change is saved to the pending draft at
 *   once, so it survives process death.
 * - Saved mode ([ARG_MEAL_ID]): a meal opened from History or Home (F-23, WBS 7.1). Changes stay in
 *   memory until "Save changes"; Delete asks first and leaves Undo to the previous screen.
 *
 * Values follow the grams by scaling (doc 02 §6.1–6.4) unless the user typed them.
 */
@HiltViewModel
class MealReviewViewModel @Inject constructor(
    private val handle: SavedStateHandle,
    private val meals: MealRepository,
    private val deleter: MealDeleter,
    private val pending: PendingMealStore,
    private val images: MealImageStore,
    private val saver: MealSaver,
    private val clock: Clock,
    private val foodSaver: FoodSaver,
    private val zone: Provider<ZoneId>,
) : ViewModel() {
    private val _state = MutableStateFlow(ReviewState())
    val state: StateFlow<ReviewState> = _state.asStateFlow()

    val zoneId: ZoneId get() = zone.get()

    init {
        viewModelScope.launch {
            val mealId = handle.get<String>(ARG_MEAL_ID)
            if (mealId != null) {
                val entry = meals.getMeal(MealId(mealId))
                if (entry == null) {
                    _state.update { it.copy(unavailable = true) }
                } else {
                    val draft = MealDraft.fromEntry(entry)
                    _state.update {
                        it.copy(
                            draft = draft,
                            initial = draft,
                            image = draft.imageRef?.let(images::fileFor),
                            gramsText = gramsText(draft.grams),
                        )
                    }
                }
                return@launch
            }
            val draft = (pending.pending.first() as? PendingMeal.Reviewing)?.draft
            if (draft == null) {
                _state.update { it.copy(closed = true) }
                return@launch
            }
            _state.update {
                it.copy(draft = draft, image = draft.imageRef?.let(images::fileFor), gramsText = gramsText(draft.grams))
            }
        }
    }

    fun onGrams(text: String) {
        // A Quick add meal may have no serving size (F-11); an AI result always has one.
        if (text.isBlank() && _state.value.draft?.source?.isAiRecognition == false) {
            _state.update { it.copy(gramsText = text, gramsInvalid = false) }
            change { it.withGrams(null) }
            return
        }
        val grams = parseAmount(text).value
        val valid = grams != null && grams in MealDraft.MIN_GRAMS..MealDraft.MAX_GRAMS
        _state.update { it.copy(gramsText = text, gramsInvalid = !valid) }
        if (valid) change { it.withGrams(grams) }
    }

    /** −/+ beside the portion, in [GRAMS_STEP] g steps within 1–5,000 g. */
    fun stepGrams(up: Boolean) {
        val current = _state.value.draft?.grams ?: return
        val next = (if (up) current + GRAMS_STEP else current - GRAMS_STEP).coerceIn(MealDraft.MIN_GRAMS, MealDraft.MAX_GRAMS)
        _state.update { it.copy(gramsText = gramsText(next), gramsInvalid = false) }
        change { it.withGrams(next) }
    }

    fun onMealType(type: MealType) = change { it.withMealType(type) }

    /** A mixed plate: ticks or unticks one of its foods; the portion follows. */
    fun onPlateItem(index: Int, included: Boolean) {
        change { it.withItem(index, included) }
        _state.update { s -> s.copy(gramsText = gramsText(s.draft?.grams), gramsInvalid = false) }
    }

    /** A value LogMeal didn't return, typed inline on S-15. */
    fun onMissingValue(field: NutrientField, text: String) {
        _state.update { it.copy(missingText = it.missingText + (field to text)) }
        val value = parseAmount(text).value
        change { d -> d.withOverrides(d.overrides.with(field, value)) }
    }

    /**
     * S-07 Apply. Returns false and changes nothing when a number can't be read. A value is kept as
     * the user's own only when it differs from what the sheet showed; otherwise it keeps scaling.
     */
    fun applyEdit(edit: NutritionEdit): Boolean {
        val draft = _state.value.draft ?: return false
        val grams = parseAmount(edit.grams)
        val numbers = listOf(edit.energy, edit.carbs, edit.fat, edit.protein).map(::parseAmount)
        val gramsValue = grams.value
        val noServing = gramsValue == null && grams.error == null && !draft.source.isAiRecognition
        val gramsOk = gramsValue != null && grams.error == null && gramsValue in MealDraft.MIN_GRAMS..MealDraft.MAX_GRAMS
        if (!noServing && !gramsOk) return false
        if (numbers.any { it.error != null }) return false

        val z = zone.get()
        val date = draft.eatenAt.atZone(z).toLocalDate()
        val requested = date.atTime(edit.time).atZone(z).toInstant()
        val eatenAt = minOf(requested, clock.instant())

        val rescaled = draft.withGrams(gramsValue)
        val shown = rescaled.values
        val typed = NutritionValues(numbers[0].value, numbers[3].value, numbers[1].value, numbers[2].value)
        var overrides = draft.overrides
        NutrientField.entries.forEach { field ->
            val value = typed.of(field)
            if (value == null) {
                overrides = overrides.with(field, null)
            } else if (shown.of(field)?.let { display(it) } != display(value)) {
                overrides = overrides.with(field, value)
            }
        }
        val next = rescaled
            .withName(edit.name)
            .withMealType(edit.mealType)
            .withOverrides(overrides)
            .copy(eatenAt = eatenAt, zoneOffset = z.rules.getOffset(eatenAt))
        _state.update { it.copy(gramsText = gramsText(gramsValue), gramsInvalid = false, missingText = emptyMap()) }
        change { next }
        return true
    }

    /** Back to the recognized name, grams and values; in saved mode, back to the meal as it was opened. */
    fun reset() {
        _state.update { it.copy(missingText = emptyMap()) }
        val initial = _state.value.initial
        change { initial ?: it.reset() }
        _state.update { s -> s.copy(gramsText = gramsText(s.draft?.grams), gramsInvalid = false) }
    }

    fun save() {
        val s = _state.value
        val draft = s.draft ?: return
        if (!s.canSave || s.saved != null) return
        if (s.savedMode && !s.changed) {
            // "No changes to save": nothing is written, so Health Connect sees no new version.
            _state.update { it.copy(saved = draft.editing?.id) }
            return
        }
        _state.update { it.copy(saving = true) }
        viewModelScope.launch {
            try {
                val entry = saver.save(draft)
                if (!s.savedMode) pending.complete()
                _state.update { it.copy(saved = entry.id) }
            } finally {
                _state.update { it.copy(saving = false) }
            }
        }
    }

    /**
     * The meal's food is saved to My foods (F-13) as shown: name, grams, values and a copy of the
     * photo. Saving the same name again updates that food.
     */
    fun saveToMyFoods() {
        val draft = _state.value.draft ?: return
        if (draft.name.isBlank() || _state.value.savingFood) return
        _state.update { it.copy(savingFood = true) }
        viewModelScope.launch {
            try {
                foodSaver.saveMeal(draft.name, draft.grams, draft.values, draft.imageRef)
                _state.update { it.copy(foodSaved = FoodSaved.SAVED, savedAsFood = true) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _state.update { it.copy(foodSaved = FoodSaved.FAILED) }
            } finally {
                _state.update { it.copy(savingFood = false) }
            }
        }
    }

    fun foodSavedShown() = _state.update { it.copy(foodSaved = null) }

    /** Discard (after the dialog) and Retake: the draft and its photo are deleted. */
    fun discard() {
        viewModelScope.launch {
            pending.discard()
            _state.update { it.copy(closed = true) }
        }
    }

    /** Saved mode, after the S-17 confirmation. */
    fun delete() {
        val id = _state.value.initial?.editing?.id ?: return
        viewModelScope.launch {
            deleter.delete(id)
            _state.update { it.copy(deleted = true) }
        }
    }

    private fun change(transform: (MealDraft) -> MealDraft) {
        val draft = _state.value.draft ?: return
        val next = transform(draft)
        _state.update { it.copy(draft = next) }
        // Saved mode keeps edits in memory until "Save changes"; only a new result is a pending draft.
        if (!_state.value.savedMode) viewModelScope.launch { pending.save(PendingMeal.Reviewing(next)) }
    }

    private fun gramsText(grams: Double?) = grams?.let { if (it % 1.0 == 0.0) it.toInt().toString() else it.toString() }.orEmpty()

    companion object {
        const val GRAMS_STEP = 10.0

        /** The saved meal to edit (`MealReviewRoute.mealId`); absent for a new recognition. */
        const val ARG_MEAL_ID = "mealId"

        /** Values are shown rounded to whole units; the sheet compares them the same way. */
        fun display(value: Double): Int = value.roundToInt()
    }
}

internal fun NutritionValues.of(field: NutrientField): Double? = when (field) {
    NutrientField.ENERGY -> energyKcal
    NutrientField.PROTEIN -> proteinGrams
    NutrientField.CARBS -> carbsGrams
    NutrientField.FAT -> fatGrams
}

internal fun NutritionValues.with(field: NutrientField, value: Double?): NutritionValues = when (field) {
    NutrientField.ENERGY -> copy(energyKcal = value)
    NutrientField.PROTEIN -> copy(proteinGrams = value)
    NutrientField.CARBS -> copy(carbsGrams = value)
    NutrientField.FAT -> copy(fatGrams = value)
}
