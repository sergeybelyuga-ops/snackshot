package app.snackshot.ui.food

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.snackshot.domain.food.CustomFood
import app.snackshot.domain.food.FoodChoice
import app.snackshot.domain.food.FoodMatch
import app.snackshot.domain.meal.MealId
import app.snackshot.ui.R
import app.snackshot.ui.home.formatInt
import app.snackshot.ui.home.mealTypeLabel
import app.snackshot.ui.meal.MacroDots
import app.snackshot.ui.theme.GoogleSansFontFamily
import app.snackshot.ui.theme.SnackshotTheme
import app.snackshot.ui.theme.Spacing
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.roundToInt

/** S-08 Manual food search (doc 10 §4.8, F-10): wired to its view model and navigation. */
@Composable
fun FoodSearchScreenRoute(viewModel: FoodSearchViewModel, onSaved: (MealId) -> Unit, onQuickAdd: () -> Unit, onBack: () -> Unit) {
    val content by viewModel.content.collectAsStateWithLifecycle()
    val portion by viewModel.portion.collectAsStateWithLifecycle()
    val day by viewModel.day.collectAsStateWithLifecycle()
    val saved by viewModel.saved.collectAsStateWithLifecycle()
    LaunchedEffect(saved) { saved?.let(onSaved) }
    FoodSearchScreen(
        content = content,
        onQuery = viewModel::onQuery,
        onChoose = viewModel::choose,
        onQuickAdd = onQuickAdd,
        onBack = onBack,
    )
    portion?.let { p ->
        PortionSheet(
            portion = p,
            day = day,
            onAmount = viewModel::onAmount,
            onStep = viewModel::step,
            onSaveFood = viewModel::onSaveFood,
            onSave = viewModel::save,
            onClose = viewModel::closePortion,
        )
    }
}

@Composable
fun FoodSearchScreen(
    content: FoodSearchContent,
    onQuery: (String) -> Unit,
    onChoose: (FoodChoice) -> Unit,
    onQuickAdd: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Scaffold(modifier = modifier, contentWindowInsets = WindowInsets.safeDrawing) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().imePadding()) {
            SearchBar(content.query, onQuery, onBack, Modifier.padding(horizontal = Spacing.content, vertical = Spacing.small))
            val list = PaddingValues(start = Spacing.content, end = Spacing.content, bottom = Spacing.section)
            when {
                content.loading -> Unit
                !content.searching -> LazyColumn(contentPadding = list, verticalArrangement = Arrangement.spacedBy(Spacing.small)) {
                    item { QuickAddCard(onQuickAdd) }
                    section(R.string.search_recent, R.string.search_recent_meta)
                    if (content.recent.isEmpty()) hint(R.string.search_recent_empty)
                    items(content.recent, key = { "r-" + it.meal.id.value }) { ChoiceRow(it, null, onChoose) }
                    section(R.string.foods_title, R.string.search_saved_meta)
                    if (content.saved.isEmpty()) hint(R.string.search_saved_empty)
                    items(content.saved, key = { "s-" + it.id.value }) { ChoiceRow(FoodChoice.Saved(it), null, onChoose) }
                }
                content.matches.isEmpty() -> NoResults(content.query, onQuickAdd, onClear = { onQuery("") })
                else -> LazyColumn(contentPadding = list, verticalArrangement = Arrangement.spacedBy(Spacing.small)) {
                    item {
                        val n = content.matches.size
                        Text(
                            pluralStringResource(R.plurals.search_results_count, n, n, content.query.trim()),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = Spacing.small),
                        )
                    }
                    items(content.matches, key = { keyOf(it.choice) }) { ChoiceRow(it.choice, it, onChoose) }
                    item { CantFind(onQuickAdd) }
                }
            }
        }
    }
}

private fun keyOf(choice: FoodChoice) = when (choice) {
    is FoodChoice.Saved -> "s-" + choice.food.id.value
    is FoodChoice.Recent -> "r-" + choice.meal.id.value
}

/** The pill search field: back, "What did you eat?", clear or the search icon. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchBar(query: String, onQuery: (String) -> Unit, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val focus = LocalFocusManager.current
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(28.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.search_back))
        }
        TextField(
            value = query,
            onValueChange = onQuery,
            placeholder = { Text(stringResource(R.string.search_hint)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Color.Transparent,
                unfocusedContainerColor = Color.Transparent,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
            modifier = Modifier.weight(1f),
        )
        if (query.isNotEmpty()) {
            IconButton(onClick = { onQuery("") }) {
                Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.foods_clear_search))
            }
        } else {
            Icon(
                painterResource(R.drawable.ic_search),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(end = Spacing.content),
            )
        }
    }
}

@Composable
private fun QuickAddCard(onQuickAdd: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .clickable(onClick = onQuickAdd)
            .padding(horizontal = Spacing.content, vertical = Spacing.medium),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.content),
    ) {
        Icon(painterResource(R.drawable.ic_bolt), contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(R.string.quick_add_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Text(
                stringResource(R.string.search_quick_add_text),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
        Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
    }
}

private fun LazyListScope.section(title: Int, meta: Int) = item(key = "h-$title") {
    Row(Modifier.fillMaxWidth().padding(top = Spacing.content), verticalAlignment = Alignment.Bottom) {
        Text(
            stringResource(title),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        Text(stringResource(meta), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun LazyListScope.hint(text: Int) = item(key = "e-$text") {
    Text(
        stringResource(text),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(vertical = Spacing.small),
    )
}

/** A food or meal: icon, name (the match in bold), what the values are for, macro dots, kcal. */
@Composable
private fun ChoiceRow(choice: FoodChoice, match: FoodMatch?, onChoose: (FoodChoice) -> Unit) {
    val kcal = choice.values.energyKcal?.roundToInt()
    val meta = choiceMeta(choice)
    val description = stringResource(
        R.string.search_a11y_row,
        choice.name,
        kcal?.let(::formatInt) ?: stringResource(R.string.value_unknown),
        meta,
    )
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
            .clickable { onChoose(choice) }
            .clearAndSetSemantics { contentDescription = description }
            .padding(horizontal = Spacing.medium, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.medium),
    ) {
        Box(
            Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(iconOf(choice)), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                buildAnnotatedString {
                    val name = choice.name
                    if (match == null || match.at + match.length > name.length) {
                        append(name)
                    } else {
                        append(name.substring(0, match.at))
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold, background = MaterialTheme.colorScheme.primaryContainer)) {
                            append(name.substring(match.at, match.at + match.length))
                        }
                        append(name.substring(match.at + match.length))
                    }
                },
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            MacroDots(
                choice.values.carbsGrams?.roundToInt(),
                choice.values.fatGrams?.roundToInt(),
                choice.values.proteinGrams?.roundToInt(),
            )
        }
        if (kcal != null) Kcal(kcal)
    }
}

@DrawableRes
private fun iconOf(choice: FoodChoice) = when (choice) {
    is FoodChoice.Saved -> R.drawable.ic_bookmark
    is FoodChoice.Recent -> R.drawable.ic_nav_history
}

/** "Lunch · Today 11:02 · 350 g" for a meal; "Per 100 g" or "Per serving · 250 g" for a saved food. */
@Composable
private fun choiceMeta(choice: FoodChoice): String = when (choice) {
    is FoodChoice.Saved -> servingLabel(choice.food)
    is FoodChoice.Recent -> {
        val meal = choice.meal
        val at = meal.eatenAt.atZone(ZoneId.systemDefault())
        val today = LocalDate.now()
        val day = when (at.toLocalDate()) {
            today -> stringResource(R.string.home_today)
            today.minusDays(1) -> stringResource(R.string.home_yesterday)
            else -> at.toLocalDate().format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
        }
        val time = at.toLocalTime().format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
        listOfNotNull(
            stringResource(mealTypeLabel(meal.mealType)),
            "$day $time",
            choice.grams?.let { "${formatAmount(it)} ${stringResource(R.string.unit_g)}" },
        ).joinToString(" · ")
    }
}

@Composable
private fun servingLabel(food: CustomFood): String {
    val g = food.servingGrams
    return when {
        g == null -> stringResource(R.string.search_per_serving)
        g == 100.0 -> stringResource(R.string.search_per_100g)
        else -> stringResource(R.string.search_per_serving_g, formatAmount(g))
    }
}

@Composable
private fun Kcal(kcal: Int, big: Boolean = false, unit: String = stringResource(R.string.unit_kcal)) {
    Text(
        buildAnnotatedString {
            append(formatInt(kcal))
            withStyle(
                SpanStyle(
                    fontFamily = MaterialTheme.typography.bodySmall.fontFamily,
                    fontSize = if (big) 14.sp else 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            ) { append(" $unit") }
        },
        style = MaterialTheme.typography.titleMedium.copy(
            fontFamily = GoogleSansFontFamily,
            fontSize = if (big) 32.sp else 18.sp,
            lineHeight = if (big) 40.sp else 24.sp,
        ),
    )
}

@Composable
private fun CantFind(onQuickAdd: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(top = Spacing.section),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.small),
    ) {
        Text(stringResource(R.string.search_cant_find), style = MaterialTheme.typography.bodyMedium)
        OutlinedButton(onClick = onQuickAdd) {
            Icon(painterResource(R.drawable.ic_bolt), contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(Spacing.small))
            Text(stringResource(R.string.search_quick_add_calories))
        }
    }
}

@Composable
private fun NoResults(query: String, onQuickAdd: () -> Unit, onClear: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(Spacing.section),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.medium),
    ) {
        Icon(painterResource(R.drawable.ic_search), contentDescription = null, modifier = Modifier.size(40.dp))
        Text(
            stringResource(R.string.search_no_results_title, query.trim()),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            stringResource(R.string.search_no_results_text),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Button(onClick = onQuickAdd) {
            Icon(painterResource(R.drawable.ic_bolt), contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(Spacing.small))
            Text(stringResource(R.string.quick_add_title))
        }
        TextButton(onClick = onClear) { Text(stringResource(R.string.foods_clear_search)) }
    }
}

/** The portion sheet: grams (or servings), presets, the totals for it, and Save to log. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun PortionSheet(
    portion: PortionState,
    day: DayContext?,
    onAmount: (String) -> Unit,
    onStep: (Boolean) -> Unit,
    onSaveFood: (Boolean) -> Unit,
    onSave: () -> Unit,
    onClose: () -> Unit,
) {
    val choice = portion.choice
    val g = stringResource(R.string.unit_g)
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = Spacing.section).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(Spacing.medium),
        ) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(choice.name, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
                    Text(
                        sheetMeta(portion),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onClose) {
                    Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.search_close_portion))
                }
            }

            val byServing = portion.byServing
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.medium)) {
                val amount = portion.parsedAmount ?: 0.0
                FilledTonalIconButton(onClick = { onStep(false) }, enabled = amount > (if (byServing) 0.5 else 10.0)) {
                    Icon(
                        painterResource(R.drawable.ic_remove),
                        contentDescription = stringResource(
                            if (byServing) R.string.search_decrease_serving else R.string.search_decrease_g,
                        ),
                    )
                }
                OutlinedTextField(
                    value = portion.amount,
                    onValueChange = onAmount,
                    label = { Text(stringResource(if (byServing) R.string.search_servings else R.string.search_portion)) },
                    suffix = if (byServing) null else ({ Text(g) }),
                    singleLine = true,
                    isError = portion.error != null,
                    supportingText = {
                        Text(
                            portion.error?.let { stringResource(errorText(it)) }
                                ?: stringResource(if (byServing) R.string.search_servings_help else R.string.search_portion_help),
                        )
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                    modifier = Modifier.weight(1f),
                )
                FilledTonalIconButton(onClick = { onStep(true) }) {
                    Icon(
                        painterResource(R.drawable.ic_add),
                        contentDescription = stringResource(
                            if (byServing) R.string.search_increase_serving else R.string.search_increase_g,
                        ),
                    )
                }
            }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.small)) {
                presets(choice).forEach { (label, value) ->
                    val selected = portion.parsedAmount == value
                    FilterChip(
                        selected = selected,
                        onClick = { onAmount(formatAmount(value)) },
                        label = { Text(label) },
                        leadingIcon = if (selected) ({ Icon(painterResource(R.drawable.ic_check), null, Modifier.size(18.dp)) }) else null,
                    )
                }
            }

            Totals(portion, day)

            if (portion.canSaveFood) {
                Row(
                    Modifier.fillMaxWidth().clickable { onSaveFood(!portion.saveFood) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.foods_save), style = MaterialTheme.typography.bodyLarge)
                        Text(
                            stringResource(R.string.foods_save_support),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = portion.saveFood, onCheckedChange = onSaveFood)
                }
            }

            Row(
                Modifier.fillMaxWidth().padding(bottom = Spacing.content),
                horizontalArrangement = Arrangement.spacedBy(Spacing.small, Alignment.End),
            ) {
                TextButton(onClick = onClose) { Text(stringResource(R.string.action_cancel)) }
                Button(onClick = onSave, enabled = portion.values != null && !portion.saving) {
                    Icon(painterResource(R.drawable.ic_check), contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(Spacing.small))
                    Text(stringResource(R.string.search_save_to_log))
                }
            }
        }
    }
}

private fun errorText(error: PortionError) = when (error) {
    PortionError.EMPTY -> R.string.search_error_empty
    PortionError.NOT_A_NUMBER -> R.string.search_error_number
    PortionError.ZERO -> R.string.search_error_zero
    PortionError.TOO_HIGH -> R.string.search_error_high
}

/** "97 kcal per 100 g · logged now, 11:17", or per serving for a food without a weight. */
@Composable
private fun sheetMeta(portion: PortionState): String {
    val time = portion.now.toLocalTime().format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
    val choice = portion.choice
    return if (choice.grams != null) {
        val per100 = choice.valuesFor(100.0).energyKcal?.roundToInt() ?: 0
        stringResource(R.string.search_kcal_per_100g, formatInt(per100), time)
    } else {
        stringResource(R.string.search_kcal_per_serving, formatInt(choice.values.energyKcal?.roundToInt() ?: 0), time)
    }
}

/** 100 g and the food's own serving (or last portion); 150 and 200 g for a per-100 g food; 1 and 2 servings without a weight. */
@Composable
private fun presets(choice: FoodChoice): List<Pair<String, Double>> {
    val grams = choice.grams ?: return listOf(stringResource(R.string.search_chip_one_serving) to 1.0, "×2" to 2.0)
    val hundred = stringResource(R.string.search_chip_grams, "100") to 100.0
    return when {
        grams == 100.0 -> listOf(hundred) + listOf(150.0, 200.0).map { stringResource(R.string.search_chip_grams, formatAmount(it)) to it }
        choice is FoodChoice.Recent -> listOf(hundred, stringResource(R.string.search_chip_last, formatAmount(grams)) to grams)
        else -> listOf(hundred, stringResource(R.string.search_chip_serving, formatAmount(grams)) to grams)
    }
}

@Composable
private fun Totals(portion: PortionState, day: DayContext?) {
    val values = portion.values
    if (values == null) {
        Text(stringResource(R.string.search_enter_valid), style = MaterialTheme.typography.bodyMedium)
        return
    }
    val kcal = values.energyKcal?.roundToInt() ?: 0
    val amount = formatAmount(portion.parsedAmount ?: 0.0)
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.small)) {
        Kcal(
            kcal,
            big = true,
            unit = stringResource(if (portion.byServing) R.string.search_kcal_for_servings else R.string.search_kcal_for_grams, amount),
        )
        if (day != null) {
            val after = formatInt((day.todayKcal + kcal).roundToInt())
            val goal = day.goals.calories?.targetKcal
            Text(
                if (goal != null) {
                    stringResource(R.string.search_today_after_goal, after, formatInt(goal))
                } else {
                    stringResource(R.string.search_today_after, after)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val colors = SnackshotTheme.colors
        val goals = day?.goals
        MacroLine(R.string.macro_carbs, values.carbsGrams, goals?.carbsGrams, colors.macroCarbs)
        MacroLine(R.string.macro_fat, values.fatGrams, goals?.fatGrams, colors.macroFat)
        MacroLine(R.string.macro_protein, values.proteinGrams, goals?.proteinGrams, colors.macroProtein)
        if (goals != null && (goals.carbsGrams != null || goals.fatGrams != null || goals.proteinGrams != null)) {
            Text(
                stringResource(R.string.search_macro_caption),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** "Carbs · 12% · 26 of 220 g" with a bar when there is a goal; "Carbs · 26 g" otherwise. */
@Composable
private fun MacroLine(label: Int, grams: Double?, goal: Int?, color: Color) {
    val name = stringResource(label)
    val value = grams?.let(::formatAmount) ?: stringResource(R.string.value_unknown)
    if (goal == null || grams == null) {
        Text(stringResource(R.string.search_macro, name, value), style = MaterialTheme.typography.bodyMedium)
        return
    }
    val pct = (grams / goal * 100).roundToInt()
    val text = stringResource(R.string.search_macro_goal, name, pct, value, goal)
    Column(Modifier.semantics(mergeDescendants = true) { stateDescription = text }) {
        Text(text, style = MaterialTheme.typography.bodyMedium)
        LinearProgressIndicator(
            progress = { (grams / goal).toFloat().coerceIn(0f, 1f) },
            color = color,
            modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
        )
    }
}
