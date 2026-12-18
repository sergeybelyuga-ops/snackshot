package app.snackshot.ui.food

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.snackshot.domain.food.CustomFood
import app.snackshot.ui.R
import app.snackshot.ui.home.formatInt
import app.snackshot.ui.meal.MealPhoto
import app.snackshot.ui.theme.Size
import app.snackshot.ui.theme.Spacing
import java.io.File
import kotlin.math.roundToInt

/** "97 kcal · 100 g", or "97 kcal · one serving" without a weight. */
@Composable
internal fun foodSummary(food: CustomFood): String {
    val kcal = food.values.energyKcal?.let { "${formatInt(it.roundToInt())} ${stringResource(R.string.unit_kcal)}" }
    val serving = food.servingGrams?.let { "${formatAmount(it)} ${stringResource(R.string.unit_g)}" }
        ?: stringResource(R.string.foods_one_serving)
    return listOfNotNull(kcal, serving).joinToString(" · ")
}

/** "Carbs 4 g · Fat 5 g · Protein 9 g", the known macros only. */
@Composable
internal fun foodMacros(food: CustomFood): String? {
    val g = stringResource(R.string.unit_g)
    return listOfNotNull(
        food.values.carbsGrams?.let { "${stringResource(R.string.macro_carbs)} ${formatAmount(it)} $g" },
        food.values.fatGrams?.let { "${stringResource(R.string.macro_fat)} ${formatAmount(it)} $g" },
        food.values.proteinGrams?.let { "${stringResource(R.string.macro_protein)} ${formatAmount(it)} $g" },
    ).joinToString(" · ").ifEmpty { null }
}

/** A typed-style amount: "100", "9.5"; at most one decimal. */
internal fun formatAmount(value: Double): String {
    val tenths = (value * 10).roundToInt()
    return if (tenths % 10 == 0) (tenths / 10).toString() else (tenths / 10.0).toString()
}

/** One saved food: its photo when it has one, name, calories and serving, macros; [trailing] for row actions. */
@Composable
internal fun FoodRow(
    food: CustomFood,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    photo: File? = null,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = Spacing.content, vertical = Spacing.small),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.medium),
    ) {
        if (food.photoRef != null) {
            MealPhoto(photo, null, RoundedCornerShape(10.dp), Modifier.size(48.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(food.name, style = MaterialTheme.typography.bodyLarge)
            Text(foodSummary(food), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            foodMacros(food)?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        trailing()
    }
}

/** The search field over the food list. */
@Composable
internal fun FoodSearchField(query: String, onQuery: (String) -> Unit, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = query,
        onValueChange = onQuery,
        label = { Text(stringResource(R.string.foods_search)) },
        leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
        trailingIcon = {
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQuery("") }) {
                    Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.foods_clear_search))
                }
            }
        },
        singleLine = true,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Search),
        modifier = modifier.fillMaxWidth(),
    )
}

/** The foods matching the search, or a line that says none do. */
@Composable
internal fun FoodList(
    foods: List<CustomFood>,
    query: String,
    onPick: ((CustomFood) -> Unit)?,
    modifier: Modifier = Modifier,
    photoOf: (CustomFood) -> File? = { null },
    trailing: @Composable RowScope.(CustomFood) -> Unit = {},
) {
    if (foods.isEmpty()) {
        Text(
            stringResource(if (query.isBlank()) R.string.foods_empty else R.string.foods_no_match),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = modifier.padding(Spacing.content),
        )
        return
    }
    LazyColumn(modifier) {
        items(foods, key = { it.id.value }) { food ->
            FoodRow(food, onClick = onPick?.let { { it(food) } }, photo = photoOf(food), trailing = { trailing(food) })
            HorizontalDivider(Modifier.padding(horizontal = Spacing.content))
        }
    }
}

/** Quick add: search My foods and pick one to fill the form. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FoodPickerDialog(
    query: String,
    foods: List<CustomFood>,
    onQuery: (String) -> Unit,
    onPick: (CustomFood) -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                TopAppBar(
                    title = { Text(stringResource(R.string.foods_title), modifier = Modifier.semantics { heading() }) },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.action_cancel))
                        }
                    },
                )
            },
        ) { padding ->
            Column(
                Modifier.padding(padding).fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(Spacing.small),
            ) {
                FoodSearchField(query, onQuery, Modifier.padding(horizontal = Spacing.content))
                FoodList(foods, query, onPick = onPick, modifier = Modifier.weight(1f).heightIn(min = Size.minTouchTarget))
            }
        }
    }
}
