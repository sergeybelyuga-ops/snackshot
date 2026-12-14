package app.snackshot.ui.meal

import androidx.annotation.DrawableRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.snackshot.domain.meal.MealEntry
import app.snackshot.domain.meal.MealId
import app.snackshot.domain.meal.MealSource
import app.snackshot.domain.meal.MealType
import app.snackshot.domain.nutrition.NutritionValues
import app.snackshot.ui.R
import app.snackshot.ui.home.formatInt
import app.snackshot.ui.home.mealTypeLabel
import app.snackshot.ui.theme.GoogleSansFontFamily
import app.snackshot.ui.theme.SnackshotTheme
import app.snackshot.ui.theme.Spacing
import java.io.File
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.roundToInt

/** One saved meal as Home (S-02) and History (S-14) list it. */
data class MealListItem(
    val id: MealId,
    val name: String,
    val source: MealSource,
    val mealType: MealType,
    val time: LocalTime,
    val grams: Double?,
    val energyKcal: Double,
    val values: NutritionValues,
    /** The processed photo while it is kept (retention, doc 02 §4.3); null shows the source icon. */
    val photo: File? = null,
)

fun MealEntry.toListItem(zone: ZoneId, photo: File? = null) = MealListItem(
    id = id,
    name = name,
    source = source,
    mealType = mealType,
    time = eatenAt.atZone(zone).toLocalTime(),
    grams = grams,
    energyKcal = energyKcal,
    values = values,
    photo = photo,
)

/** What the row's overflow menu (and a long press) offers: S-14 Edit meal and Delete. */
class MealRowMenu(val onEdit: () -> Unit, val onDelete: () -> Unit)

/**
 * A meal row: thumbnail, name, "Lunch · 11:02 · 350 g", macro dots, kcal (prototype `.meal-row`).
 * The row opens the meal; with a [menu], a ⋮ button and a long press offer Edit and Delete.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MealRow(
    meal: MealListItem,
    highlighted: Boolean,
    modifier: Modifier = Modifier,
    showGrams: Boolean = false,
    onOpen: (() -> Unit)? = null,
    menu: MealRowMenu? = null,
) {
    val name = meal.name.ifBlank { stringResource(R.string.quick_add_default_name) }
    val type = stringResource(mealTypeLabel(meal.mealType))
    val time = meal.time.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
    val kcal = meal.energyKcal.roundToInt()
    val carbs = meal.values.carbsGrams?.roundToInt()
    val fat = meal.values.fatGrams?.roundToInt()
    val protein = meal.values.proteinGrams?.roundToInt()
    val grams = meal.grams?.roundToInt()?.takeIf { showGrams }
    val macros = listOf(R.string.a11y_protein to protein, R.string.a11y_carbs to carbs, R.string.a11y_fat to fat).map { (label, grams) ->
        val macro = stringResource(label)
        if (grams == null) stringResource(R.string.a11y_macro_unknown, macro) else stringResource(R.string.a11y_macro_grams, macro, grams)
    }
    val description = stringResource(R.string.home_a11y_meal, name, type, time, kcal, macros.joinToString(", "))
    val openLabel = stringResource(R.string.meal_open)
    val editLabel = stringResource(R.string.meal_menu_edit)
    val deleteLabel = stringResource(R.string.meal_menu_delete)
    var menuOpen by remember { mutableStateOf(false) }
    val container = if (highlighted) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer
    val outline = if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 72.dp)
            .clip(MaterialTheme.shapes.medium)
            .background(container)
            .border(1.dp, outline, MaterialTheme.shapes.medium)
            .then(
                if (onOpen != null) {
                    Modifier.combinedClickable(
                        onClickLabel = openLabel,
                        onClick = onOpen,
                        onLongClick = menu?.let { { menuOpen = true } },
                    )
                } else {
                    Modifier
                },
            )
            .padding(start = Spacing.medium, end = if (menu != null) 0.dp else Spacing.medium, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.medium),
    ) {
        // The text part carries the row's description and actions; ⋮ stays its own button.
        Row(
            Modifier
                .weight(1f)
                .clearAndSetSemantics {
                    contentDescription = description
                    if (menu != null) {
                        customActions = listOf(
                            CustomAccessibilityAction(editLabel) {
                                menu.onEdit()
                                true
                            },
                            CustomAccessibilityAction(deleteLabel) {
                                menu.onDelete()
                                true
                            },
                        )
                    }
                },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.medium),
        ) {
            Thumbnail(meal)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    if (grams != null) {
                        stringResource(R.string.meal_meta_grams, type, time, formatInt(grams))
                    } else {
                        stringResource(R.string.home_meal_meta, type, time)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                MacroDots(carbs, fat, protein)
            }
            // Prototype `.meal-kcal`: an 18 sp display number with a small "kcal", centered vertically in the row.
            Text(
                buildAnnotatedString {
                    append(formatInt(kcal))
                    withStyle(
                        SpanStyle(
                            fontFamily = MaterialTheme.typography.bodySmall.fontFamily,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                    ) { append(" " + stringResource(R.string.unit_kcal)) }
                },
                style = MaterialTheme.typography.titleMedium.copy(fontFamily = GoogleSansFontFamily, fontSize = 18.sp, lineHeight = 24.sp),
                maxLines = 1,
            )
        }
        if (menu != null) {
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(
                        painterResource(R.drawable.ic_more_vert),
                        contentDescription = stringResource(R.string.meal_menu_more, name),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(editLabel) },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_edit), contentDescription = null) },
                        onClick = {
                            menuOpen = false
                            menu.onEdit()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(deleteLabel, color = MaterialTheme.colorScheme.error) },
                        leadingIcon = {
                            Icon(painterResource(R.drawable.ic_delete), contentDescription = null, tint = MaterialTheme.colorScheme.error)
                        },
                        onClick = {
                            menuOpen = false
                            menu.onDelete()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun Thumbnail(meal: MealListItem) {
    val shape = RoundedCornerShape(10.dp)
    if (meal.photo != null) {
        MealPhoto(meal.photo, contentDescription = null, shape = shape, modifier = Modifier.size(48.dp))
    } else {
        Box(
            Modifier.size(48.dp).clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(sourceIcon(meal.source)), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun MacroDots(carbs: Int?, fat: Int?, protein: Int?) {
    val colors = SnackshotTheme.colors
    val dash = stringResource(R.string.value_unknown)
    val unit = stringResource(R.string.unit_g)
    Text(
        buildAnnotatedString {
            // The dot's color names the macro (carbs, fat, protein); the row's description says it in words.
            listOf(carbs to colors.macroCarbs, fat to colors.macroFat, protein to colors.macroProtein).forEachIndexed { i, (grams, color) ->
                if (i > 0) append("   ")
                // Non-breaking spaces keep each "● 40 g" whole; with large fonts the line wraps
                // between macros instead of cutting values off (doc 10 §5.2).
                withStyle(SpanStyle(color = color)) { append("● ") }
                append(if (grams == null) dash else "$grams $unit")
            }
        },
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
fun MealRowSkeleton(modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .height(72.dp)
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
    )
}

@DrawableRes
fun sourceIcon(source: MealSource): Int = when (source) {
    MealSource.PHOTO -> R.drawable.ic_photo_camera
    MealSource.GALLERY -> R.drawable.ic_photo_library
    MealSource.QUICK_ADD -> R.drawable.ic_edit_note
}

/**
 * S-18: "“Oatmeal” deleted · Undo" for the meal [MealDeleter] still offers. Shown by History and
 * Home, so a delete from S-15 is undoable on the screen the user returns to.
 */
@Composable
fun DeletedMealSnackbar(deleted: MealEntry?, host: SnackbarHostState, onUndo: (MealEntry) -> Unit, onDismiss: (MealEntry) -> Unit) {
    val name = deleted?.name?.ifBlank { stringResource(R.string.quick_add_default_name) }
    val text = name?.let { stringResource(R.string.meal_deleted, it) }
    val undo = stringResource(R.string.action_undo)
    LaunchedEffect(deleted?.id) {
        if (deleted == null || text == null) return@LaunchedEffect
        val result = host.showSnackbar(message = text, actionLabel = undo, duration = SnackbarDuration.Long)
        if (result == SnackbarResult.ActionPerformed) onUndo(deleted) else onDismiss(deleted)
    }
}

/** S-17: "Delete this meal?" with the meal named, Cancel first (prototype `s14_history_feed.html`). */
@Composable
fun DeleteMealDialog(name: String, onConfirm: () -> Unit, onDismiss: () -> Unit, summary: String? = null) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(painterResource(R.drawable.ic_delete), contentDescription = null) },
        title = { Text(stringResource(R.string.meal_delete_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.small)) {
                Text(name.ifBlank { stringResource(R.string.quick_add_default_name) }, style = MaterialTheme.typography.titleSmall)
                if (summary != null) {
                    Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(stringResource(R.string.meal_delete_text))
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(stringResource(R.string.meal_menu_delete), color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
