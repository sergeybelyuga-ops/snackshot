package app.snackshot.ui.history

import android.text.format.DateFormat
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.snackshot.domain.meal.MealEntry
import app.snackshot.domain.meal.MealId
import app.snackshot.domain.meal.MealType
import app.snackshot.ui.R
import app.snackshot.ui.home.formatInt
import app.snackshot.ui.home.mealTypeLabel
import app.snackshot.ui.meal.DeleteMealDialog
import app.snackshot.ui.meal.DeletedMealSnackbar
import app.snackshot.ui.meal.MealListItem
import app.snackshot.ui.meal.MealRow
import app.snackshot.ui.meal.MealRowMenu
import app.snackshot.ui.meal.MealRowSkeleton
import app.snackshot.ui.state.EmptyState
import app.snackshot.ui.state.ErrorState
import app.snackshot.ui.state.SnackshotSnackbarHost
import app.snackshot.ui.state.UiError
import app.snackshot.ui.state.UiState
import app.snackshot.ui.theme.GoogleSansFontFamily
import app.snackshot.ui.theme.Size
import app.snackshot.ui.theme.Spacing
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.roundToInt

@Composable
fun HistoryRoute(
    viewModel: HistoryViewModel,
    editedMealId: MealId?,
    onEditedMealConsumed: () -> Unit,
    onOpenMeal: (MealId) -> Unit,
    onQuickAdd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val highlighted by viewModel.highlighted.collectAsStateWithLifecycle()
    val deleted by viewModel.deleted.collectAsStateWithLifecycle()
    val changesSaved by viewModel.changesSaved.collectAsStateWithLifecycle()
    LaunchedEffect(editedMealId) {
        if (editedMealId != null) {
            viewModel.onMealEdited(editedMealId)
            onEditedMealConsumed()
        }
    }
    HistoryScreen(
        state = state,
        highlighted = highlighted,
        actions = HistoryActions(
            onType = viewModel::setTypeFilter,
            onDay = viewModel::setDayFilter,
            onClearFilters = viewModel::clearFilters,
            onLoadOlder = viewModel::loadOlder,
            onRetry = viewModel::retry,
            onOpen = onOpenMeal,
            onDelete = viewModel::delete,
            onQuickAdd = onQuickAdd,
        ),
        deleted = deleted,
        onUndoDelete = viewModel::undoDelete,
        onDeleteDismissed = viewModel::deleteDismissed,
        changesSaved = changesSaved,
        onChangesSavedShown = viewModel::changesSavedShown,
        modifier = modifier,
    )
}

class HistoryActions(
    val onType: (MealType?) -> Unit = {},
    val onDay: (LocalDate?) -> Unit = {},
    val onClearFilters: () -> Unit = {},
    val onLoadOlder: () -> Unit = {},
    val onRetry: () -> Unit = {},
    val onOpen: (MealId) -> Unit = {},
    val onDelete: (MealId) -> Unit = {},
    val onQuickAdd: () -> Unit = {},
)

/** S-14 Meal history (prototype `s14_history_feed.html`, F-23). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    state: UiState<HistoryContent>,
    highlighted: MealId?,
    actions: HistoryActions,
    modifier: Modifier = Modifier,
    deleted: MealEntry? = null,
    onUndoDelete: (MealEntry) -> Unit = {},
    onDeleteDismissed: (MealEntry) -> Unit = {},
    changesSaved: Boolean = false,
    onChangesSavedShown: () -> Unit = {},
) {
    val snackbar = remember { SnackbarHostState() }
    DeletedMealSnackbar(deleted, snackbar, onUndoDelete, onDeleteDismissed)
    val savedText = stringResource(R.string.meal_changes_saved)
    LaunchedEffect(changesSaved) {
        if (!changesSaved) return@LaunchedEffect
        // Marked shown only afterwards: clearing the flag first would cancel this effect, and the snackbar with it.
        snackbar.showSnackbar(savedText)
        onChangesSavedShown()
    }
    var picking by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<MealListItem?>(null) }
    val content = (state as? UiState.Success)?.data

    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.nav_history), modifier = Modifier.semantics { heading() }) },
                actions = {
                    IconButton(onClick = { picking = true }, enabled = content != null) {
                        Icon(
                            painterResource(R.drawable.ic_calendar_month),
                            contentDescription =
                            content?.dayFilter?.let { stringResource(R.string.history_date_change, dayTitle(it, content.today)) }
                                ?: stringResource(R.string.history_date_filter),
                        )
                    }
                },
            )
        },
        snackbarHost = { SnackshotSnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (content != null) Filters(content, actions, onPickDate = { picking = true })
            when (state) {
                is UiState.Loading -> LoadingFeed()
                UiState.Empty -> EmptyState(
                    title = stringResource(R.string.history_empty_title),
                    message = stringResource(R.string.history_empty_text),
                    actionLabel = stringResource(R.string.quick_add_title),
                    onAction = actions.onQuickAdd,
                )
                is UiState.Error -> ErrorState(
                    error = UiError(stringResource(R.string.history_error), stringResource(R.string.home_error_detail)),
                    onRetry = actions.onRetry,
                )
                is UiState.Success -> if (state.data.days.isEmpty() && !state.data.hasOlder) {
                    FilteredEmpty(state.data, actions.onClearFilters)
                } else {
                    Feed(state.data, highlighted, actions, onDelete = { confirmDelete = it })
                }
            }
        }
    }

    if (picking && content != null) {
        DayPicker(
            initial = content.dayFilter ?: content.today,
            today = content.today,
            onPick = {
                picking = false
                actions.onDay(it)
            },
            onDismiss = { picking = false },
        )
    }
    confirmDelete?.let { meal ->
        DeleteMealDialog(
            name = meal.name,
            summary = deleteSummary(meal, content),
            onConfirm = {
                confirmDelete = null
                actions.onDelete(meal.id)
            },
            onDismiss = { confirmDelete = null },
        )
    }
}

@Composable
private fun Filters(content: HistoryContent, actions: HistoryActions, onPickDate: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.small), modifier = Modifier.padding(bottom = Spacing.small)) {
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Spacing.content),
            horizontalArrangement = Arrangement.spacedBy(Spacing.small),
        ) {
            FilterChip(
                selected = content.typeFilter == null,
                onClick = { actions.onType(null) },
                label = { Text(stringResource(R.string.history_filter_all)) },
            )
            MealType.entries.forEach { type ->
                FilterChip(
                    selected = content.typeFilter == type,
                    onClick = { actions.onType(if (content.typeFilter == type) null else type) },
                    label = { Text(stringResource(mealTypeLabel(type))) },
                )
            }
        }
        val day = content.dayFilter ?: return@Column
        Row(
            Modifier.padding(horizontal = Spacing.content),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.small),
        ) {
            Text(
                stringResource(R.string.history_showing),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            InputChip(
                selected = true,
                onClick = onPickDate,
                label = { Text(dayChipLabel(day, content.today)) },
                trailingIcon = {
                    IconButton(onClick = { actions.onDay(null) }, modifier = Modifier.size(24.dp)) {
                        Icon(
                            painterResource(R.drawable.ic_close),
                            contentDescription = stringResource(R.string.history_date_clear),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                },
            )
        }
    }
}

@Composable
private fun Feed(content: HistoryContent, highlighted: MealId?, actions: HistoryActions, onDelete: (MealListItem) -> Unit) {
    LazyColumn(
        contentPadding = PaddingValues(start = Spacing.content, end = Spacing.content, bottom = Spacing.section),
        verticalArrangement = Arrangement.spacedBy(Spacing.small),
        modifier = Modifier.fillMaxSize(),
    ) {
        content.days.forEach { day ->
            item(key = "day-${day.date}") { DayHeader(day, content.today) }
            items(day.meals, key = { it.id.value }) { meal ->
                MealRow(
                    meal = meal,
                    highlighted = meal.id == highlighted,
                    showGrams = true,
                    onOpen = { actions.onOpen(meal.id) },
                    menu = MealRowMenu(onEdit = { actions.onOpen(meal.id) }, onDelete = { onDelete(meal) }),
                    modifier = Modifier.animateItem(),
                )
            }
        }
        if (content.dayFilter == null) {
            item(key = "footer") {
                if (content.hasOlder) {
                    // Reaching the end loads 7 more days; local data, so it is near-instant.
                    LaunchedEffect(content.days.size, content.days.lastOrNull()?.date) { actions.onLoadOlder() }
                    val loading = stringResource(R.string.history_loading_older)
                    Column(
                        verticalArrangement = Arrangement.spacedBy(Spacing.small),
                        modifier = Modifier.clearAndSetSemantics { contentDescription = loading },
                    ) {
                        repeat(2) { MealRowSkeleton() }
                    }
                } else if (content.days.isNotEmpty()) {
                    Text(
                        stringResource(R.string.history_start),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(vertical = Spacing.content),
                    )
                }
            }
        }
    }
}

@Composable
private fun DayHeader(day: HistoryDay, today: LocalDate) {
    val title = dayTitle(day.date, today)
    val sub = if (day.date >= today.minusDays(1)) {
        longDate(day.date)
    } else {
        pluralStringResource(R.plurals.history_meal_count, day.mealCount, day.mealCount)
    }
    val shown = formatInt(day.shownKcal.roundToInt())
    val total = formatInt(day.dayKcal.roundToInt())
    val kcal = stringResource(R.string.unit_kcal)
    val totalLabel = if (day.partial) {
        stringResource(R.string.history_day_total_partial_a11y, shown, total)
    } else {
        stringResource(R.string.history_day_total_a11y, total)
    }
    Row(Modifier.fillMaxWidth().padding(top = Spacing.content, bottom = Spacing.grid), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
            Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(
            buildAnnotatedString {
                val number = SpanStyle(fontFamily = GoogleSansFontFamily, fontSize = 18.sp)
                val small = SpanStyle(fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (day.partial) {
                    withStyle(number) { append(shown) }
                    withStyle(small) { append(" " + stringResource(R.string.history_of) + " ") }
                }
                withStyle(number) { append(total) }
                withStyle(small) { append(" $kcal") }
            },
            modifier = Modifier.clearAndSetSemantics { contentDescription = totalLabel },
        )
    }
}

@Composable
private fun LoadingFeed() {
    val loading = stringResource(R.string.history_loading)
    Column(
        Modifier.padding(horizontal = Spacing.content).clearAndSetSemantics { contentDescription = loading },
        verticalArrangement = Arrangement.spacedBy(Spacing.small),
    ) {
        repeat(4) { MealRowSkeleton() }
    }
}

@Composable
private fun FilteredEmpty(content: HistoryContent, onClear: () -> Unit) {
    val type = content.typeFilter?.let { stringResource(mealTypeLabel(it)) }
    val day = content.dayFilter
    val text = when {
        type != null && day != null -> stringResource(R.string.history_filtered_type_day, type, dayPhrase(day, content.today))
        type != null -> stringResource(R.string.history_filtered_type, type)
        day != null -> stringResource(R.string.history_filtered_day, dayPhrase(day, content.today))
        else -> stringResource(R.string.history_filtered_none)
    }
    Column(
        Modifier.fillMaxWidth().padding(Spacing.section),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.medium),
    ) {
        Icon(painterResource(R.drawable.ic_state_empty), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(text, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
        Button(onClick = onClear, modifier = Modifier.heightIn(min = Size.minTouchTarget)) {
            Text(stringResource(R.string.history_clear_filters))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DayPicker(initial: LocalDate, today: LocalDate, onPick: (LocalDate) -> Unit, onDismiss: () -> Unit) {
    // The Material date picker works in UTC milliseconds of the day's start.
    val todayMillis = today.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    val picker = rememberDatePickerState(
        initialSelectedDateMillis = initial.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis <= todayMillis

            override fun isSelectableYear(year: Int) = year <= today.year
        },
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                picker.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) } ?: onDismiss()
            }) { Text(stringResource(R.string.action_ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    ) {
        DatePicker(state = picker)
    }
}

@Composable
private fun dayTitle(date: LocalDate, today: LocalDate): String = when (date) {
    today -> stringResource(R.string.review_today)
    today.minusDays(1) -> stringResource(R.string.review_yesterday)
    else -> longDate(date)
}

@Composable
private fun dayChipLabel(date: LocalDate, today: LocalDate): String =
    if (date >= today.minusDays(1)) "${dayTitle(date, today)}, ${longDate(date)}" else longDate(date)

/** "today", "yesterday" or "on Tue, Sep 22", for the filtered-empty sentence. */
@Composable
private fun dayPhrase(date: LocalDate, today: LocalDate): String = when (date) {
    today -> stringResource(R.string.history_phrase_today)
    today.minusDays(1) -> stringResource(R.string.history_phrase_yesterday)
    else -> stringResource(R.string.history_phrase_on, longDate(date))
}

/** "Tue, Sep 22" in the user's locale. */
@Composable
private fun longDate(date: LocalDate): String {
    val locale = LocalConfiguration.current.locales[0]
    val pattern = remember(locale) { DateFormat.getBestDateTimePattern(locale, "EEEMMMd") }
    return date.format(DateTimeFormatter.ofPattern(pattern, locale))
}

@Composable
private fun deleteSummary(meal: MealListItem, content: HistoryContent?): String? {
    content ?: return null
    val day = content.days.firstOrNull { d -> d.meals.any { it.id == meal.id } }?.date ?: return null
    val time = meal.time.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
    return stringResource(
        R.string.history_delete_summary,
        stringResource(mealTypeLabel(meal.mealType)),
        dayTitle(day, content.today),
        time,
        formatInt(meal.energyKcal.roundToInt()),
    )
}
