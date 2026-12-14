package app.snackshot.ui.food

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.snackshot.domain.food.CustomFood
import app.snackshot.domain.food.CustomFoodRepository
import app.snackshot.domain.food.FoodChoice
import app.snackshot.domain.food.FoodMatch
import app.snackshot.domain.food.FoodSearch
import app.snackshot.domain.meal.MealDraft
import app.snackshot.domain.meal.MealEntry
import app.snackshot.domain.meal.MealId
import app.snackshot.domain.meal.MealRepository
import app.snackshot.domain.meal.MealType
import app.snackshot.domain.nutrition.Atwater
import app.snackshot.domain.nutrition.GoalsRepository
import app.snackshot.domain.nutrition.NutritionGoals
import app.snackshot.domain.nutrition.NutritionValues
import app.snackshot.ui.meal.MealSaver
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import javax.inject.Inject
import javax.inject.Provider
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What S-08 lists: the start view (Recent, My foods) for a blank query, matches otherwise. */
data class FoodSearchContent(
    val query: String = "",
    val recent: List<FoodChoice.Recent> = emptyList(),
    val saved: List<CustomFood> = emptyList(),
    val matches: List<FoodMatch> = emptyList(),
    /** The lists are being read for the first time. */
    val loading: Boolean = true,
) {
    val searching: Boolean get() = query.isNotBlank()
}

enum class PortionError { EMPTY, NOT_A_NUMBER, ZERO, TOO_HIGH }

/**
 * The portion sheet for a chosen food. [amount] is grams when the food's weight is known and
 * servings otherwise ([byServing]); [values] are for the typed amount, or null while it is invalid.
 */
data class PortionState(
    val choice: FoodChoice,
    val amount: String,
    val error: PortionError?,
    val values: NutritionValues?,
    /** "Save to My foods", offered for a meal that is not saved as a food yet. */
    val saveFood: Boolean,
    val now: ZonedDateTime,
    val saving: Boolean = false,
) {
    val byServing: Boolean get() = choice.grams == null
    val canSaveFood: Boolean get() = choice is FoodChoice.Recent
    val parsedAmount: Double? get() = parse(amount)
}

/** Today's calories and the goals, for "Today after saving". */
data class DayContext(val todayKcal: Double, val goals: NutritionGoals)

/**
 * S-08 Manual food search (F-10): find a saved food or a meal logged before, choose the portion
 * and log it. Local only, so it works offline and without AI access. A meal logged here is a
 * manual entry (no AI), saved through the shared save path.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class FoodSearchViewModel @Inject constructor(
    private val meals: MealRepository,
    private val foods: CustomFoodRepository,
    private val goals: GoalsRepository,
    private val saver: MealSaver,
    private val clock: Clock,
    private val zone: Provider<ZoneId>,
) : ViewModel() {
    private val query = MutableStateFlow("")

    private val recentMeals = meals.observeMeals(clock.instant().minus(RECENT_WINDOW), clock.instant().plus(Duration.ofDays(1)))
        .map(FoodSearch::recent)

    val content: StateFlow<FoodSearchContent> = combine(query, foods.search(""), recentMeals) { q, saved, recent ->
        FoodSearchContent(
            query = q,
            recent = recent.take(FoodSearch.RECENT_LIMIT),
            saved = saved,
            matches = FoodSearch.match(q, saved, recent),
            loading = false,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), FoodSearchContent())

    val day: StateFlow<DayContext?> = combine(todayMeals(), goals.goals) { today, g ->
        DayContext(today.sumOf { it.energyKcal }, g)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    private val _portion = MutableStateFlow<PortionState?>(null)
    val portion: StateFlow<PortionState?> = _portion.asStateFlow()

    private val _saved = MutableStateFlow<MealId?>(null)

    /** Set once the meal is saved; the screen then returns to Home. */
    val saved: StateFlow<MealId?> = _saved.asStateFlow()

    fun onQuery(value: String) {
        query.value = value
    }

    /** Opens the portion sheet: the food's serving or the meal's last portion, one serving without a weight. */
    fun choose(choice: FoodChoice) {
        val start = choice.grams?.let(::formatAmount) ?: "1"
        _portion.value = portionOf(choice, start, saveFood = false)
    }

    fun onAmount(value: String) = _portion.update { p -> p?.let { portionOf(it.choice, value, it.saveFood) } }

    /** −/+ in the sheet: 10 g, or half a serving. */
    fun step(up: Boolean) = _portion.update { p ->
        p ?: return@update null
        val unit = if (p.byServing) SERVING_STEP else GRAMS_STEP
        val max = if (p.byServing) MAX_SERVINGS else MealDraft.MAX_GRAMS
        val next = ((p.parsedAmount ?: 0.0) + if (up) unit else -unit).coerceIn(unit, max)
        portionOf(p.choice, formatAmount(next), p.saveFood)
    }

    fun onSaveFood(save: Boolean) = _portion.update { it?.copy(saveFood = save) }

    fun closePortion() {
        if (_portion.value?.saving != true) _portion.value = null
    }

    fun save() {
        val p = _portion.value ?: return
        if (p.saving || _saved.value != null) return
        val draft = draftOf(p) ?: return
        _portion.value = p.copy(saving = true)
        viewModelScope.launch {
            try {
                val meal = saver.save(draft)
                remember(p, draft)
                _saved.value = meal.id
            } finally {
                _portion.update { it?.copy(saving = false) }
            }
        }
    }

    /** A saved food moves up in My foods; a meal is saved as a food when asked, with this portion. */
    private suspend fun remember(p: PortionState, draft: MealDraft) {
        try {
            when (val choice = p.choice) {
                is FoodChoice.Saved -> foods.markUsed(choice.food.id)
                is FoodChoice.Recent -> if (p.saveFood) {
                    foods.markUsed(foods.save(choice.name, draft.grams, draft.values).id)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The meal is saved; a food that couldn't be stored is not worth failing the save for.
        }
    }

    private fun draftOf(p: PortionState): MealDraft? {
        val amount = p.parsedAmount ?: return null
        val values = p.choice.valuesFor(amount).let { v -> v.copy(energyKcal = v.energyKcal ?: Atwater.energyFromMacros(v)) }
        val now = clock.instant()
        val z = zone.get()
        return MealDraft.quickAdd(now, z.rules.getOffset(now), MealType.suggestFor(now.atZone(z).toLocalTime()))
            .withName(p.choice.name)
            .withGrams(if (p.byServing) null else amount)
            .withOverrides(values)
            .takeIf { it.canSave }
    }

    private fun portionOf(choice: FoodChoice, amount: String, saveFood: Boolean): PortionState {
        val byServing = choice.grams == null
        val parsed = parse(amount)
        val error = when {
            amount.isBlank() -> PortionError.EMPTY
            parsed == null -> PortionError.NOT_A_NUMBER
            parsed <= 0.0 -> PortionError.ZERO
            parsed > (if (byServing) MAX_SERVINGS else MealDraft.MAX_GRAMS) -> PortionError.TOO_HIGH
            else -> null
        }
        val base = PortionState(choice, amount, error, values = null, saveFood = saveFood, now = clock.instant().atZone(zone.get()))
        if (error != null) return base
        // Values a meal can't hold (over 10,000 kcal, for example) are too much as well.
        return if (draftOf(base) == null) base.copy(error = PortionError.TOO_HIGH) else base.copy(values = choice.valuesFor(parsed!!))
    }

    private fun todayMeals(): Flow<List<MealEntry>> {
        val z = zone.get()
        val today = LocalDate.now(clock.withZone(z))
        return meals.observeMeals(today.atStartOfDay(z).toInstant(), today.plusDays(1).atStartOfDay(z).toInstant())
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
        const val GRAMS_STEP = 10.0
        const val SERVING_STEP = 0.5
        const val MAX_SERVINGS = 50.0

        /** How far back meals are offered again. */
        val RECENT_WINDOW: Duration = Duration.ofDays(90)
    }
}

private fun parse(text: String): Double? = text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }
