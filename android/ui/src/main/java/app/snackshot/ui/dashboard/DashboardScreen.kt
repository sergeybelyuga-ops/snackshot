package app.snackshot.ui.dashboard

import android.text.format.DateFormat
import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.DisplayMode
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size as GeometrySize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.snackshot.domain.dashboard.DashboardMetric
import app.snackshot.domain.dashboard.DashboardPeriod
import app.snackshot.domain.dashboard.DashboardRange
import app.snackshot.domain.dashboard.GoalStatus
import app.snackshot.domain.meal.MealId
import app.snackshot.domain.meal.MealType
import app.snackshot.domain.nutrition.NutritionTotals
import app.snackshot.ui.R
import app.snackshot.ui.home.formatInt
import app.snackshot.ui.home.mealTypeLabel
import app.snackshot.ui.meal.MealRow
import app.snackshot.ui.state.EmptyState
import app.snackshot.ui.state.ErrorState
import app.snackshot.ui.state.UiError
import app.snackshot.ui.state.UiState
import app.snackshot.ui.theme.GoogleSansFontFamily
import app.snackshot.ui.theme.Size
import app.snackshot.ui.theme.SnackshotTheme
import app.snackshot.ui.theme.Spacing
import app.snackshot.ui.theme.StatusColors
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle as JavaTextStyle
import kotlin.math.ceil
import kotlin.math.roundToInt

@Composable
fun DashboardRoute(
    viewModel: DashboardViewModel,
    onOpenMeal: (MealId) -> Unit,
    onOpenHistory: () -> Unit,
    onQuickAdd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    DashboardScreen(
        state = state,
        actions = DashboardActions(
            onRange = viewModel::setRange,
            onMetric = viewModel::setMetric,
            onPrevious = viewModel::previous,
            onNext = viewModel::next,
            onCurrent = viewModel::current,
            onPick = viewModel::pick,
            onOpenDay = viewModel::openDay,
            onOpenWeek = viewModel::openWeek,
            onOpenMonth = viewModel::openMonth,
            onRetry = viewModel::retry,
            onOpenMeal = onOpenMeal,
            onOpenHistory = onOpenHistory,
            onQuickAdd = onQuickAdd,
        ),
        modifier = modifier,
    )
}

class DashboardActions(
    val onRange: (DashboardRange) -> Unit = {},
    val onMetric: (DashboardMetric) -> Unit = {},
    val onPrevious: () -> Unit = {},
    val onNext: () -> Unit = {},
    val onCurrent: () -> Unit = {},
    val onPick: (LocalDate) -> Unit = {},
    val onOpenDay: (LocalDate) -> Unit = {},
    val onOpenWeek: (LocalDate) -> Unit = {},
    val onOpenMonth: (LocalDate) -> Unit = {},
    val onRetry: () -> Unit = {},
    val onOpenMeal: (MealId) -> Unit = {},
    val onOpenHistory: () -> Unit = {},
    val onQuickAdd: () -> Unit = {},
)

/** S-12 Dashboard and S-13 Weekly summary (prototypes `s12_*_dashboard.html`, doc 10 §4.10). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(state: UiState<DashboardContent>, actions: DashboardActions, modifier: Modifier = Modifier) {
    var picking by rememberSaveable { mutableStateOf(false) }
    val content = (state as? UiState.Success)?.data
    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
        topBar = { TopAppBar(title = { Text(stringResource(R.string.nav_dashboard), modifier = Modifier.semantics { heading() }) }) },
    ) { padding ->
        when (state) {
            UiState.Empty -> EmptyState(
                title = stringResource(R.string.dashboard_no_data),
                message = stringResource(R.string.dashboard_empty_text),
                actionLabel = stringResource(R.string.quick_add_title),
                onAction = actions.onQuickAdd,
                modifier = Modifier.padding(padding),
            )
            is UiState.Error -> ErrorState(
                error = UiError(stringResource(R.string.dashboard_error), stringResource(R.string.home_error_detail)),
                onRetry = actions.onRetry,
                modifier = Modifier.padding(padding),
            )
            else -> Column(
                Modifier
                    .padding(padding)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = Spacing.content),
                verticalArrangement = Arrangement.spacedBy(Spacing.content),
            ) {
                RangeSegments(content?.range ?: DashboardRange.DAY, enabled = content != null, onRange = actions.onRange)
                if (content == null) {
                    Box(
                        Modifier.fillMaxWidth().height(
                            320.dp,
                        ).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    )
                } else {
                    PeriodNav(content, actions, onPickDate = { picking = true })
                    if (!content.hasData) {
                        NoData(content, actions.onQuickAdd)
                    } else {
                        when (content.range) {
                            DashboardRange.DAY -> DayView(content, actions)
                            else -> RangeView(content, actions)
                        }
                        OutlinedButton(
                            onClick = actions.onOpenHistory,
                            modifier = Modifier.fillMaxWidth().heightIn(min = Size.minTouchTarget),
                        ) {
                            Icon(painterResource(R.drawable.ic_nav_history), contentDescription = null, modifier = Modifier.size(18.dp))
                            Text(stringResource(R.string.dashboard_see_history), modifier = Modifier.padding(start = Spacing.small))
                        }
                    }
                }
                Spacer(Modifier.height(Spacing.section))
            }
        }
    }
    if (picking && content != null) {
        val pick = { date: LocalDate ->
            picking = false
            actions.onPick(date)
        }
        when (content.range) {
            DashboardRange.DAY -> DayPicker(content.period.start, content.today, onPick = pick, onDismiss = { picking = false })
            DashboardRange.WEEK -> WeekPicker(content.period, content.today, onPick = pick, onDismiss = { picking = false })
            else -> PeriodListPicker(content, onPick = pick, onDismiss = { picking = false })
        }
    }
}

// ---------------------------------------------------------------- Range and period

private val RANGES = listOf(
    DashboardRange.DAY to (R.string.dashboard_range_d to R.string.dashboard_range_day),
    DashboardRange.WEEK to (R.string.dashboard_range_w to R.string.dashboard_range_week),
    DashboardRange.MONTH to (R.string.dashboard_range_m to R.string.dashboard_range_month),
    DashboardRange.THREE_MONTHS to (R.string.dashboard_range_3m to R.string.dashboard_range_three_months),
    DashboardRange.YEAR to (R.string.dashboard_range_y to R.string.dashboard_range_year),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RangeSegments(selected: DashboardRange, enabled: Boolean, onRange: (DashboardRange) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        RANGES.forEachIndexed { i, (range, labels) ->
            val spoken = stringResource(labels.second)
            SegmentedButton(
                selected = range == selected,
                onClick = { onRange(range) },
                enabled = enabled,
                shape = SegmentedButtonDefaults.itemShape(i, RANGES.size),
                icon = {},
                modifier = Modifier.semantics { contentDescription = spoken },
            ) { Text(stringResource(labels.first)) }
        }
    }
}

@Composable
private fun PeriodNav(content: DashboardContent, actions: DashboardActions, onPickDate: () -> Unit) {
    val p = content.period
    val pickable = p.range == DashboardRange.DAY || p.range == DashboardRange.WEEK || content.choices.isNotEmpty()
    val title = periodTitle(p, content.today)
    val sub = periodSub(p, content.today)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .then(if (pickable) Modifier.clickable(role = Role.Button, onClick = onPickDate) else Modifier)
                    .heightIn(min = Size.minTouchTarget),
            ) {
                Text(title, style = MaterialTheme.typography.headlineSmall.copy(fontFamily = GoogleSansFontFamily))
                if (pickable) {
                    Icon(
                        painterResource(R.drawable.ic_arrow_drop_down),
                        contentDescription = stringResource(
                            if (p.range == DashboardRange.DAY || p.range == DashboardRange.WEEK) {
                                R.string.dashboard_choose_date
                            } else {
                                R.string.dashboard_choose_period
                            },
                        ),
                    )
                }
            }
            if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        NavButton(R.drawable.ic_chevron_left, R.string.dashboard_previous, enabled = content.hasEarlier, onClick = actions.onPrevious)
        NavButton(R.drawable.ic_chevron_right, R.string.dashboard_next, enabled = !content.isCurrent, onClick = actions.onNext)
        NavButton(R.drawable.ic_nav_history, R.string.dashboard_current, enabled = !content.isCurrent, onClick = actions.onCurrent)
    }
}

@Composable
private fun NavButton(icon: Int, @StringRes label: Int, enabled: Boolean, onClick: () -> Unit) {
    FilledTonalIconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(Size.minTouchTarget)) {
        Icon(painterResource(icon), contentDescription = stringResource(label))
    }
}

@Composable
private fun NoData(content: DashboardContent, onQuickAdd: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = Spacing.section),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.medium),
    ) {
        Text(stringResource(R.string.dashboard_no_data), style = MaterialTheme.typography.headlineMedium)
        Text(
            stringResource(
                when (content.range) {
                    DashboardRange.DAY -> if (content.isCurrent) R.string.dashboard_no_data_today else R.string.dashboard_no_data_day
                    DashboardRange.WEEK -> if (content.isCurrent) R.string.dashboard_no_data_this_week else R.string.dashboard_no_data_week
                    else -> R.string.dashboard_no_data_period
                },
            ),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Button(onClick = onQuickAdd, modifier = Modifier.heightIn(min = Size.minTouchTarget)) {
            Icon(painterResource(R.drawable.ic_bolt), contentDescription = null, modifier = Modifier.size(18.dp))
            Text(stringResource(R.string.quick_add_title), modifier = Modifier.padding(start = Spacing.small))
        }
    }
}

// ---------------------------------------------------------------- D

@Composable
private fun DayView(content: DashboardContent, actions: DashboardActions) {
    val t = content.dayTotals
    val band = DashboardMetric.CALORIES.band(content.goals)
    val target = DashboardMetric.CALORIES.goal(content.goals)
    val status = band?.let { GoalStatus.of(t.energyKcal, it) }
    val (number, unit, text) = when {
        status == null || target == null -> Triple(t.energyKcal, R.string.dashboard_kcal_eaten, R.string.dashboard_day_no_goal)
        status == GoalStatus.BELOW -> Triple(
            target - t.energyKcal,
            R.string.dashboard_kcal_under,
            if (content.isCurrent) R.string.dashboard_day_below_today else R.string.dashboard_day_below,
        )
        status == GoalStatus.ABOVE -> Triple(t.energyKcal - target, R.string.dashboard_kcal_over, R.string.dashboard_day_above)
        else -> Triple(t.energyKcal, R.string.dashboard_kcal_eaten, R.string.dashboard_day_in)
    }
    Insight(formatInt(number.roundToInt()), stringResource(unit), stringResource(text), meta = null, status = status)
    if (band != null) CalorieTarget(t.energyKcal, band)
    Macros(t, content, average = false)
    DayMeals(content, actions.onOpenMeal)
}

/** "Your calorie target": Under | On target | Over, with the day's intake as a marker. */
@Composable
private fun CalorieTarget(kcal: Double, band: ClosedFloatingPointRange<Double>) {
    val lo = band.start
    val hi = band.endInclusive
    val span = hi - lo
    val pos = when {
        kcal < lo -> kcal / lo / 3
        kcal <= hi -> (1 + (kcal - lo) / span) / 3
        else -> (2 + ((kcal - hi) / span).coerceAtMost(1.0)) / 3
    }.toFloat().coerceIn(0.01f, 0.99f)
    val status = GoalStatus.of(kcal, band)
    val colors = SnackshotTheme.colors
    val track = colors.macroTrack
    // Only the segment the intake falls in is colored: under blue, on target green, over amber (Google Health).
    val segmentColors = listOf(colors.chartBelowRange, colors.chartInRange, colors.chartWarning)
    val current = when (status) {
        GoalStatus.BELOW -> 0
        GoalStatus.IN_RANGE -> 1
        GoalStatus.ABOVE -> 2
    }
    val markerFill = Color.White
    val markerEdge = Color(0xFF202124)
    val described = stringResource(
        R.string.dashboard_target_a11y,
        formatInt(lo.roundToInt()),
        formatInt(hi.roundToInt()),
        formatInt(kcal.roundToInt()),
        stringResource(statusText(status)),
    )
    Column(
        verticalArrangement = Arrangement.spacedBy(Spacing.small),
        modifier = Modifier.clearAndSetSemantics {
            contentDescription =
                described
        },
    ) {
        Text(stringResource(R.string.dashboard_target_title), style = MaterialTheme.typography.titleMedium)
        Row(Modifier.fillMaxWidth()) {
            Spacer(Modifier.weight(1f))
            Text(formatInt(lo.roundToInt()), style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
            Text(formatInt(hi.roundToInt()), style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
        }
        Canvas(Modifier.fillMaxWidth().height(32.dp)) {
            val gap = 4.dp.toPx()
            val w = (size.width - 2 * gap) / 3
            val bar = 26.dp.toPx()
            val top = (size.height - bar) / 2
            val r = CornerRadius(bar / 2)
            for (i in 0..2) {
                drawRoundRect(if (i == current) segmentColors[i] else track, Offset(i * (w + gap), top), GeometrySize(w, bar), r)
            }
            val center = Offset(pos * size.width, size.height / 2)
            val radius = 12.dp.toPx()
            drawCircle(markerFill, radius, center)
            drawCircle(markerEdge, radius, center, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3.dp.toPx()))
        }
        Row(Modifier.fillMaxWidth()) {
            listOf(
                GoalStatus.BELOW to R.string.dashboard_target_under,
                GoalStatus.IN_RANGE to R.string.dashboard_target_on,
                GoalStatus.ABOVE to R.string.dashboard_target_over,
            )
                .forEachIndexed { i, (s, label) ->
                    Text(
                        stringResource(label),
                        style = if (s == status) MaterialTheme.typography.labelLarge else MaterialTheme.typography.labelMedium,
                        color = if (s == status) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = when (i) {
                            0 -> TextAlign.Start
                            1 -> TextAlign.Center
                            else -> TextAlign.End
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
        }
    }
}

@Composable
private fun DayMeals(content: DashboardContent, onOpenMeal: (MealId) -> Unit) {
    var filter by rememberSaveable(content.period.start) { mutableStateOf<MealType?>(null) }
    var expanded by rememberSaveable(content.period.start) { mutableStateOf(setOf<MealType>()) }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.small)) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Spacing.small)) {
            FilterChip(selected = filter == null, onClick = {
                filter = null
            }, label = { Text(stringResource(R.string.history_filter_all)) })
            MealType.entries.forEach { type ->
                FilterChip(
                    selected = filter == type,
                    onClick = { filter = if (filter == type) null else type },
                    label = { Text(stringResource(mealTypeLabel(type))) },
                )
            }
        }
        val groups = MealType.entries.filter { filter == null || it == filter }
            .mapNotNull { type -> content.dayMeals.filter { it.mealType == type }.takeIf { it.isNotEmpty() }?.let { type to it } }
        if (groups.isEmpty()) {
            Text(
                stringResource(R.string.dashboard_day_filter_empty, filter?.let { stringResource(mealTypeLabel(it)) }.orEmpty()),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        groups.forEach { (type, meals) ->
            val open = type in expanded
            val name = stringResource(mealTypeLabel(type))
            val kcal = formatInt(meals.sumOf { it.energyKcal }.roundToInt())
            val items = pluralStringResource(R.plurals.dashboard_items, meals.size, meals.size)
            val groupLabel = stringResource(R.string.dashboard_group_a11y, name, items, kcal)
            Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                Column {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable(role = Role.Button) { expanded = if (open) expanded - type else expanded + type }
                            .heightIn(min = 72.dp)
                            .padding(horizontal = Spacing.content)
                            .clearAndSetSemantics { contentDescription = groupLabel },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(name, style = MaterialTheme.typography.titleLarge)
                            Text(items, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(bigValue(kcal, stringResource(R.string.unit_kcal), 24))
                        Icon(
                            painterResource(R.drawable.ic_expand_more),
                            contentDescription = null,
                            modifier = Modifier.padding(start = Spacing.small).rotate(if (open) 180f else 0f),
                        )
                    }
                    if (open) {
                        Column(
                            Modifier.padding(start = Spacing.small, end = Spacing.small, bottom = Spacing.small),
                            verticalArrangement = Arrangement.spacedBy(Spacing.small),
                        ) {
                            meals.forEach { meal -> MealRow(meal, highlighted = false, showGrams = true, onOpen = { onOpenMeal(meal.id) }) }
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- W, M, 3M, Y

@Composable
private fun RangeView(content: DashboardContent, actions: DashboardActions) {
    val metric = content.metric
    val avg = content.average
    val value = metric.of(avg.perDay)
    val band = metric.band(content.goals)
    val status = band?.let { GoalStatus.of(value, it) }
    val name = stringResource(metricName(metric))
    val text = when {
        status == null -> if (metric == DashboardMetric.CALORIES) {
            stringResource(R.string.dashboard_avg_no_goal_kcal)
        } else {
            stringResource(R.string.dashboard_avg_no_goal_macro, name.lowercase())
        }
        metric == DashboardMetric.CALORIES -> stringResource(
            when (status) {
                GoalStatus.BELOW -> R.string.dashboard_avg_kcal_below
                GoalStatus.IN_RANGE -> R.string.dashboard_avg_kcal_in
                GoalStatus.ABOVE -> R.string.dashboard_avg_kcal_above
            },
        )
        else -> stringResource(
            when (status) {
                GoalStatus.BELOW -> R.string.dashboard_avg_macro_below
                GoalStatus.IN_RANGE -> R.string.dashboard_avg_macro_in
                GoalStatus.ABOVE -> R.string.dashboard_avg_macro_above
            },
            name.lowercase(),
        )
    }
    val days = pluralStringResource(R.plurals.dashboard_logged_days, avg.loggedDays, avg.loggedDays)
    val meta = if (content.includesToday) {
        stringResource(
            R.string.dashboard_meta_today,
            days,
        )
    } else {
        stringResource(R.string.dashboard_meta, days)
    }
    Insight(formatInt(value.roundToInt()), stringResource(R.string.dashboard_per_day_avg, unit(metric)), text, meta, status)
    Chart(content)
    MetricChips(metric, actions.onMetric)
    Legend(content)
    when (content.range) {
        DashboardRange.WEEK -> DayRows(content, actions.onOpenDay)
        DashboardRange.MONTH -> SpanRows(content, R.string.dashboard_weeks, actions.onOpenWeek, weeks = true)
        else -> SpanRows(content, R.string.dashboard_months, actions.onOpenMonth, weeks = false)
    }
    Macros(avg.perDay, content, average = true)
}

@Composable
private fun Insight(number: String, unit: String, text: String, meta: String?, status: GoalStatus?) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.small), modifier = Modifier.semantics(mergeDescendants = true) {}) {
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(fontFamily = GoogleSansFontFamily, fontSize = 56.sp)) { append(number) }
                withStyle(SpanStyle(fontSize = 18.sp)) { append(" $unit") }
            },
        )
        if (status != null) StatusBadge(status)
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (meta != null) Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** One bar of the chart: a day (W, M) or a month's daily average (3M, Y); null value = no data. */
private data class Bar(val axis: String, val spoken: String, val value: Double?)

@Composable
private fun bars(content: DashboardContent): List<Bar> {
    val metric = content.metric
    val locale = LocalConfiguration.current.locales[0]
    return when (content.range) {
        DashboardRange.WEEK, DashboardRange.MONTH -> {
            val days = generateSequence(content.period.start) { it.plusDays(1) }.takeWhile { !it.isAfter(content.period.end) }.toList()
            days.map { d ->
                val axis = if (content.range == DashboardRange.WEEK) {
                    d.dayOfWeek.getDisplayName(JavaTextStyle.NARROW, locale)
                } else if (d.dayOfMonth in setOf(1, 8, 15, 22, 29)) {
                    d.dayOfMonth.toString()
                } else {
                    ""
                }
                Bar(axis, longDate(d), content.days[d]?.let { metric.of(it.totals) })
            }
        }
        else -> content.months.map { m ->
            Bar(
                m.start.month.getDisplayName(JavaTextStyle.SHORT, locale),
                m.start.month.getDisplayName(JavaTextStyle.FULL, locale),
                m.average.takeIf { it.loggedDays > 0 }?.let { metric.of(it.perDay) },
            )
        }
    }
}

@Composable
private fun Chart(content: DashboardContent) {
    val metric = content.metric
    val band = metric.band(content.goals)
    val slots = bars(content)
    val max = niceMax(maxOf(slots.maxOf { it.value ?: 0.0 }, band?.endInclusive?.times(1.1) ?: 0.0, 1.0))
    val ticks = (0..3).map { max * it / 3 }
    val color = barColor(metric)
    val bandFill = SnackshotTheme.colors.chartInRange.copy(alpha = 0.22f)
    val edge = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
    val grid = MaterialTheme.colorScheme.outlineVariant
    val labels = rememberTextMeasurer()
    val tickStyle = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val summary = chartSummary(content, slots, band)
    Column(Modifier.clearAndSetSemantics { contentDescription = summary }) {
        Canvas(Modifier.fillMaxWidth().height(244.dp)) {
            val axisW = 44.dp.toPx()
            val plotW = size.width - axisW
            // The x labels sit under the plot, centered on their bar and free to overflow a narrow slot.
            val h = size.height - 24.dp.toPx()
            fun y(v: Double) = (h - (v / max) * h).toFloat()
            if (band != null) {
                val top = y(band.endInclusive)
                val bottom = y(band.start)
                drawRect(bandFill, Offset(0f, top), GeometrySize(plotW, (bottom - top).coerceAtLeast(6f)))
                val dash = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))
                drawLine(edge, Offset(0f, top), Offset(plotW, top), 1.5.dp.toPx(), pathEffect = dash)
                drawLine(edge, Offset(0f, bottom), Offset(plotW, bottom), 1.5.dp.toPx(), pathEffect = dash)
            }
            ticks.forEach { t ->
                val ty = y(t)
                drawLine(grid, Offset(0f, ty), Offset(plotW, ty), 1.dp.toPx())
                val layout = labels.measure(formatInt(t.roundToInt()), tickStyle)
                drawText(layout, topLeft = Offset(plotW + 6.dp.toPx(), (ty - layout.size.height / 2f).coerceIn(0f, h - layout.size.height)))
            }
            val slotW = plotW / slots.size
            val barW = (slotW * 0.72f).coerceAtMost(34.dp.toPx())
            slots.forEachIndexed { i, s ->
                val v = s.value ?: return@forEachIndexed
                val top = y(v).coerceAtMost(h - 8.dp.toPx())
                drawRoundRect(color, Offset(i * slotW + (slotW - barW) / 2, top), GeometrySize(barW, h - top), CornerRadius(barW / 2))
            }
            slots.forEachIndexed { i, s ->
                if (s.axis.isEmpty()) return@forEachIndexed
                val layout = labels.measure(s.axis, tickStyle)
                val x = (i * slotW + slotW / 2 - layout.size.width / 2f).coerceIn(0f, plotW - layout.size.width)
                drawText(layout, topLeft = Offset(x, h + 6.dp.toPx()))
            }
        }
    }
}

@Composable
private fun chartSummary(content: DashboardContent, slots: List<Bar>, band: ClosedFloatingPointRange<Double>?): String {
    val metric = content.metric
    val name = stringResource(metricName(metric))
    val u = unitSpoken(metric)
    val range = band?.let {
        stringResource(R.string.dashboard_chart_range_a11y, formatInt(it.start.roundToInt()), formatInt(it.endInclusive.roundToInt()), u)
    } ?: stringResource(R.string.dashboard_no_goal_a11y)
    // Resolved up front: joinToString's lambda is not composable.
    val statusLabels = GoalStatus.entries.associateWith { stringResource(statusText(it)) }
    val values = slots.filter { it.value != null }.joinToString(". ") { s ->
        val v = s.value!!
        val st = band?.let { ", " + statusLabels.getValue(GoalStatus.of(v, it)) }.orEmpty()
        "${s.spoken}: ${formatInt(v.roundToInt())} $u$st"
    }
    return stringResource(R.string.dashboard_chart_a11y, name, periodSpoken(content.period, content.today), range, values)
}

@Composable
private fun MetricChips(selected: DashboardMetric, onMetric: (DashboardMetric) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Spacing.small)) {
        DashboardMetric.entries.forEach { m ->
            FilterChip(selected = m == selected, onClick = { onMetric(m) }, label = { Text(stringResource(chipName(m))) })
        }
    }
}

@Composable
private fun Legend(content: DashboardContent) {
    val metric = content.metric
    val band = metric.band(content.goals)
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.grid), modifier = Modifier.clearAndSetSemantics { }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.small)) {
            Box(Modifier.size(width = 8.dp, height = 14.dp).clip(RoundedCornerShape(4.dp)).background(barColor(metric)))
            Text(
                stringResource(
                    when {
                        content.range in setOf(DashboardRange.THREE_MONTHS, DashboardRange.YEAR) -> R.string.dashboard_legend_month
                        metric == DashboardMetric.CALORIES -> R.string.dashboard_legend_intake
                        else -> R.string.dashboard_legend_daily
                    },
                    stringResource(metricName(metric)).lowercase(),
                ),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (band != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.small)) {
                Box(Modifier.size(width = 14.dp, height = 10.dp).background(SnackshotTheme.colors.chartInRange.copy(alpha = 0.35f)))
                Text(
                    stringResource(
                        R.string.dashboard_legend_range,
                        formatInt(band.start.roundToInt()),
                        formatInt(band.endInclusive.roundToInt()),
                        unit(metric),
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** S-13: the week's logged days, newest first; each opens `D`. */
@Composable
private fun DayRows(content: DashboardContent, onOpenDay: (LocalDate) -> Unit) {
    val metric = content.metric
    val band = metric.band(content.goals)
    val goal = metric.goal(content.goals)
    val days = content.days.values.sortedByDescending { it.date }
    SectionTitle(periodTitle(content.period, content.today))
    RowGroup(days.size) { i ->
        val d = days[i]
        val v = metric.of(d.totals)
        val status = band?.let { GoalStatus.of(v, it) }
        val parts = buildList {
            if (d.date == content.today) add(stringResource(R.string.review_today))
            if (metric != DashboardMetric.CALORIES) {
                if (goal != null) {
                    add(stringResource(R.string.dashboard_pct_goal, (v / goal * 100).roundToInt()))
                } else if (d.totals.energyKcal > 0) {
                    val kcalPerGram = if (metric == DashboardMetric.FAT) 9 else 4
                    add(stringResource(R.string.dashboard_pct_calories, (v * kcalPerGram / d.totals.energyKcal * 100).roundToInt()))
                }
            }
        }
        ValueRow(
            title = longDate(d.date),
            sub = parts.joinToString(" · ").ifEmpty { null },
            value = formatInt(v.roundToInt()),
            unit = unit(metric),
            status = status,
            onClick = { onOpenDay(d.date) },
            action = stringResource(R.string.dashboard_open_day),
        )
    }
}

/** M weeks or 3M / Y months with their daily averages, newest first. */
@Composable
private fun SpanRows(content: DashboardContent, @StringRes title: Int, onOpen: (LocalDate) -> Unit, weeks: Boolean) {
    val metric = content.metric
    val band = metric.band(content.goals)
    val locale = LocalConfiguration.current.locales[0]
    SectionTitle(stringResource(title))
    val rows = content.rows.filter { it.average.loggedDays > 0 || weeks }
    RowGroup(rows.size) { i ->
        val span = rows[i]
        val v = metric.of(span.average.perDay)
        val logged = pluralStringResource(R.plurals.dashboard_days_logged, span.average.loggedDays, span.average.loggedDays)
        val rowTitle = if (weeks) spanLabel(span.start, span.end) else span.start.month.getDisplayName(JavaTextStyle.FULL, locale)
        val extra = if (!weeks && span.isPartialMonth()) spanLabel(span.start, span.end) else null
        ValueRow(
            title = rowTitle,
            sub = listOfNotNull(extra, logged).joinToString(" · "),
            value = if (span.average.loggedDays > 0) formatInt(v.roundToInt()) else stringResource(R.string.value_unknown),
            unit = unit(metric),
            status = band?.takeIf { span.average.loggedDays > 0 }?.let { GoalStatus.of(v, it) },
            onClick = { onOpen(span.start) },
            action = stringResource(if (weeks) R.string.dashboard_open_week else R.string.dashboard_open_month),
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = Spacing.small).semantics { heading() })
}

@Composable
private fun RowGroup(count: Int, row: @Composable (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        for (i in 0 until count) {
            val shape = when {
                count == 1 -> RoundedCornerShape(12.dp)
                i == 0 -> RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp, bottomStart = 4.dp, bottomEnd = 4.dp)
                i == count - 1 -> RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp, bottomStart = 12.dp, bottomEnd = 12.dp)
                else -> RoundedCornerShape(4.dp)
            }
            Surface(shape = shape, color = MaterialTheme.colorScheme.surfaceContainer) { row(i) }
        }
    }
}

@Composable
private fun ValueRow(title: String, sub: String?, value: String, unit: String, status: GoalStatus?, onClick: () -> Unit, action: String) {
    val described = listOfNotNull(title, sub, "$value $unit", status?.let { stringResource(statusText(it)) }, action)
        .joinToString(", ")
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 72.dp)
            .padding(horizontal = Spacing.content, vertical = Spacing.medium)
            .clearAndSetSemantics { contentDescription = described },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(bigValue(value, unit, 26))
            if (status != null) StatusBadge(status)
        }
        Icon(
            painterResource(R.drawable.ic_chevron_right),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = Spacing.small),
        )
    }
}

// ---------------------------------------------------------------- Macros goal

@Composable
private fun Macros(totals: NutritionTotals, content: DashboardContent, average: Boolean) {
    val goals = content.goals
    val anyGoal = goals.carbsGrams != null || goals.fatGrams != null || goals.proteinGrams != null
    val colors = SnackshotTheme.colors
    val grams = totals.carbsGrams + totals.fatGrams + totals.proteinGrams
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.medium), modifier = Modifier.padding(top = Spacing.small)) {
        SectionTitle(stringResource(if (anyGoal) R.string.dashboard_macros_goal else R.string.dashboard_macros))
        Text(
            stringResource(if (average) R.string.dashboard_macros_text_avg else R.string.dashboard_macros_text),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val macros = listOf(
            Triple(DashboardMetric.CARBS, R.string.macro_carbs, colors.macroCarbs),
            Triple(DashboardMetric.FAT, R.string.macro_fat, colors.macroFat),
            Triple(DashboardMetric.PROTEIN, R.string.macro_protein, colors.macroProtein),
        )
        // Every track has the same length: the biggest goal + 50 % (carbs 200, fat 50, protein 100 g: 0–300 g),
        // so each goal's range sits where it really is relative to the others.
        val scale = macros.mapNotNull { it.first.goal(goals) }.maxOrNull()?.times(MACRO_TRACK_OF_GOAL)
        macros.forEach { (metric, label, color) ->
            MacroGoal(stringResource(label), metric.of(totals), metric.goal(goals), metric.band(goals), grams, color, average, scale)
        }
    }
}

@Composable
private fun MacroGoal(
    name: String,
    value: Double,
    goal: Double?,
    band: ClosedFloatingPointRange<Double>?,
    totalGrams: Double,
    color: Color,
    average: Boolean,
    scale: Double?,
) {
    val g = value.roundToInt()
    val track = SnackshotTheme.colors.macroTrack
    val edge = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
    if (goal == null || band == null || scale == null) {
        val share = if (totalGrams > 0) (value / totalGrams * 100).roundToInt() else 0
        val described =
            stringResource(if (average) R.string.dashboard_macro_share_avg_a11y else R.string.dashboard_macro_share_a11y, name, g, share)
        Column(
            verticalArrangement = Arrangement.spacedBy(Spacing.small),
            modifier = Modifier.clearAndSetSemantics {
                contentDescription =
                    described
            },
        ) {
            Text(stringResource(R.string.dashboard_macro_share, name, share, g), style = MaterialTheme.typography.bodyLarge)
            Canvas(Modifier.fillMaxWidth().height(14.dp)) {
                val r = CornerRadius(size.height / 2)
                drawRoundRect(track, cornerRadius = r)
                if (share > 0) drawRoundRect(color, size = GeometrySize(size.width * share / 100f, size.height), cornerRadius = r)
            }
        }
        return
    }
    val pct = (value / goal * 100).roundToInt()
    val status = GoalStatus.of(value, band)
    val goalText = formatInt(goal.roundToInt())
    val described = stringResource(
        if (average) R.string.dashboard_macro_goal_avg_a11y else R.string.dashboard_macro_goal_a11y,
        name,
        g,
        goalText,
        pct,
        stringResource(statusText(status)),
    )
    Column(
        verticalArrangement = Arrangement.spacedBy(Spacing.small),
        modifier = Modifier.clearAndSetSemantics {
            contentDescription =
                described
        },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.dashboard_macro_goal, name, pct, g, goalText),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f),
            )
            StatusBadge(status)
        }
        Canvas(Modifier.fillMaxWidth().height(20.dp)) {
            val bar = 14.dp.toPx()
            val top = (size.height - bar) / 2
            val r = CornerRadius(bar / 2)
            drawRoundRect(track, Offset(0f, top), GeometrySize(size.width, bar), r)
            val fill = (value / scale).coerceIn(0.0, 1.0).toFloat() * size.width
            if (fill > 0f) drawRoundRect(color, Offset(0f, top), GeometrySize(fill, bar), r)
            val lo = (band.start / scale).toFloat() * size.width
            val hi = (band.endInclusive / scale).toFloat() * size.width
            drawRoundRect(color.copy(alpha = 0.3f), Offset(lo, 0f), GeometrySize(hi - lo, size.height), CornerRadius(size.height / 2))
            drawRoundRect(
                edge,
                Offset(lo, 0f),
                GeometrySize(hi - lo, size.height),
                CornerRadius(size.height / 2),
                style = androidx.compose.ui.graphics.drawscope.Stroke(
                    width = 1.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.dp.toPx())),
                ),
            )
        }
    }
}

/** The macro tracks' end as a multiple of the biggest macro goal. */
private const val MACRO_TRACK_OF_GOAL = 1.5

@Composable
private fun StatusBadge(status: GoalStatus) {
    val c = statusColors(status)
    Text(
        stringResource(statusText(status)),
        style = MaterialTheme.typography.labelMedium,
        color = c.content,
        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(c.container).padding(horizontal = Spacing.small, vertical = 2.dp),
    )
}

// ---------------------------------------------------------------- Helpers

@Composable
private fun statusColors(status: GoalStatus): StatusColors = when (status) {
    GoalStatus.BELOW -> SnackshotTheme.colors.statusBelow
    GoalStatus.IN_RANGE -> SnackshotTheme.colors.statusInRange
    GoalStatus.ABOVE -> SnackshotTheme.colors.statusAbove
}

@StringRes
private fun statusText(status: GoalStatus): Int = when (status) {
    GoalStatus.BELOW -> R.string.dashboard_status_below
    GoalStatus.IN_RANGE -> R.string.dashboard_status_in
    GoalStatus.ABOVE -> R.string.dashboard_status_above
}

@StringRes
private fun metricName(metric: DashboardMetric): Int = when (metric) {
    DashboardMetric.CALORIES -> R.string.dashboard_metric_calories
    DashboardMetric.CARBS -> R.string.macro_carbs
    DashboardMetric.FAT -> R.string.macro_fat
    DashboardMetric.PROTEIN -> R.string.macro_protein
}

@StringRes
private fun chipName(metric: DashboardMetric): Int = if (metric ==
    DashboardMetric.CALORIES
) {
    R.string.dashboard_metric_intake
} else {
    metricName(metric)
}

@Composable
private fun unit(metric: DashboardMetric): String = stringResource(
    if (metric ==
        DashboardMetric.CALORIES
    ) {
        R.string.unit_kcal
    } else {
        R.string.unit_g
    },
)

@Composable
private fun unitSpoken(metric: DashboardMetric): String =
    stringResource(if (metric == DashboardMetric.CALORIES) R.string.dashboard_unit_kcal_spoken else R.string.dashboard_unit_g_spoken)

/** Light mode uses a deeper cyan, because the chart cyan is below 3:1 on light surfaces (prototype `--week-intake`). */
@Composable
private fun barColor(metric: DashboardMetric): Color {
    val colors = SnackshotTheme.colors
    return when (metric) {
        DashboardMetric.CALORIES -> if (MaterialTheme.colorScheme.surface.luminance() > 0.5f) Color(0xFF0B84B5) else colors.chartIntake
        DashboardMetric.CARBS -> colors.macroCarbs
        DashboardMetric.FAT -> colors.macroFat
        DashboardMetric.PROTEIN -> colors.macroProtein
    }
}

private fun niceMax(v: Double): Double {
    val step = when {
        v > 1000 -> 1000.0
        v > 200 -> 100.0
        v > 50 -> 50.0
        else -> 10.0
    }
    return ceil(v / step) * step
}

@Composable
private fun bigValue(value: String, unit: String, sizeSp: Int) = buildAnnotatedString {
    withStyle(SpanStyle(fontFamily = GoogleSansFontFamily, fontSize = sizeSp.sp)) { append(value) }
    withStyle(SpanStyle(fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)) { append(" $unit") }
}

@Composable
private fun pattern(skeleton: String): DateTimeFormatter {
    val locale = LocalConfiguration.current.locales[0]
    return remember(locale, skeleton) { DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale) }
}

/** "Thu, Sep 24". */
@Composable
private fun longDate(date: LocalDate): String = date.format(pattern("EEEMMMd"))

/** "Sep 21 – 27", "Aug 25 – Sep 1". */
@Composable
private fun spanLabel(start: LocalDate, end: LocalDate): String {
    val md = pattern("MMMd")
    return when {
        start == end -> start.format(md)
        start.month == end.month && start.year == end.year -> "${start.format(md)} – ${end.dayOfMonth}"
        else -> "${start.format(md)} – ${end.format(md)}"
    }
}

@Composable
private fun periodTitle(p: DashboardPeriod, today: LocalDate): String {
    val locale = LocalConfiguration.current.locales[0]
    val current = p.isCurrent(today)
    return when (p.range) {
        DashboardRange.DAY -> when (p.start) {
            today -> stringResource(R.string.review_today)
            today.minusDays(1) -> stringResource(R.string.review_yesterday)
            else -> longDate(p.start)
        }
        DashboardRange.WEEK -> spanLabel(p.start, p.end)
        DashboardRange.MONTH -> p.start.month.getDisplayName(JavaTextStyle.FULL_STANDALONE, locale) +
            if (p.start.year != today.year) " ${p.start.year}" else ""
        DashboardRange.THREE_MONTHS -> quarterLabel(p) + if (p.start.year != today.year) " ${p.start.year}" else ""
        DashboardRange.YEAR -> if (current) stringResource(R.string.dashboard_this_year) else p.start.year.toString()
    }
}

/** "Jul – Sep": the three months of a 3M period. */
@Composable
private fun quarterLabel(p: DashboardPeriod): String {
    val locale = LocalConfiguration.current.locales[0]
    return "${p.start.month.getDisplayName(JavaTextStyle.SHORT_STANDALONE, locale)} – " +
        p.end.month.getDisplayName(JavaTextStyle.SHORT_STANDALONE, locale)
}

/** A period in the `M`, `3M` and `Y` picker: "September 2026", "Jul – Sep 2026", "2026". */
@Composable
private fun choiceLabel(p: DashboardPeriod): String {
    val locale = LocalConfiguration.current.locales[0]
    return when (p.range) {
        DashboardRange.MONTH -> "${p.start.month.getDisplayName(JavaTextStyle.FULL_STANDALONE, locale)} ${p.start.year}"
        DashboardRange.THREE_MONTHS -> "${quarterLabel(p)} ${p.start.year}"
        else -> p.start.year.toString()
    }
}

/** M / 3M / Y: "Sep 1 – 24, 2026", clipped to today. */
@Composable
private fun periodSub(p: DashboardPeriod, today: LocalDate): String? {
    if (p.range == DashboardRange.DAY || p.range == DashboardRange.WEEK) return null
    val end = minOf(p.end, today)
    return if (p.start.year == end.year) {
        "${spanLabel(p.start, end)}, ${end.year}"
    } else {
        "${spanLabel(p.start, p.start)}, ${p.start.year} – ${spanLabel(end, end)}, ${end.year}"
    }
}

@Composable
private fun periodSpoken(p: DashboardPeriod, today: LocalDate): String = when (p.range) {
    DashboardRange.DAY, DashboardRange.WEEK -> periodTitle(p, today)
    else -> "${periodTitle(p, today)}, ${periodSub(p, today)}"
}

/**
 * `W`: a calendar where the selected Monday – Sunday week is one rounded band. Tapping any day
 * selects its whole week.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WeekPicker(week: DashboardPeriod, today: LocalDate, onPick: (LocalDate) -> Unit, onDismiss: () -> Unit) {
    fun millis(date: LocalDate) = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    fun date(millis: Long) = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
    val lastSelectable = millis(DashboardPeriod.of(DashboardRange.WEEK, today).end)
    val picker = rememberDateRangePickerState(
        initialSelectedStartDateMillis = millis(week.start),
        initialSelectedEndDateMillis = millis(week.end),
        initialDisplayMode = DisplayMode.Picker,
        selectableDates = object : SelectableDates {
            // The current week can be picked as a whole, so its days after today are selectable too.
            override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis <= lastSelectable

            override fun isSelectableYear(year: Int) = year <= today.year
        },
    )
    // A tap starts a new range at that day; widen it to the day's Monday – Sunday week at once.
    val start = picker.selectedStartDateMillis
    val end = picker.selectedEndDateMillis
    LaunchedEffect(start, end) {
        if (start == null) return@LaunchedEffect
        val w = DashboardPeriod.of(DashboardRange.WEEK, date(start))
        if (start != millis(w.start) || end != millis(w.end)) picker.setSelection(millis(w.start), millis(w.end))
    }
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = { start?.let { onPick(date(it)) } ?: onDismiss() }) { Text(stringResource(R.string.action_ok)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    ) {
        DateRangePicker(
            state = picker,
            showModeToggle = false,
            title = {
                Text(
                    stringResource(R.string.dashboard_choose_week),
                    modifier = Modifier.padding(start = 24.dp, end = 12.dp, top = 16.dp),
                )
            },
            modifier = Modifier.weight(1f),
        )
    }
}

/** `M`, `3M` and `Y`: the months, quarters or years that have meals, newest first. */
@Composable
private fun PeriodListPicker(content: DashboardContent, onPick: (LocalDate) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.dashboard_choose_period)) },
        text = {
            LazyColumn {
                items(content.choices, key = { it.start.toString() }) { p ->
                    val selected = p == content.period
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = Size.minTouchTarget)
                            .clip(RoundedCornerShape(24.dp))
                            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                            .selectable(selected = selected, role = Role.RadioButton, onClick = { onPick(p.start) })
                            .padding(horizontal = Spacing.content),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            choiceLabel(p),
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DayPicker(initial: LocalDate, today: LocalDate, onPick: (LocalDate) -> Unit, onDismiss: () -> Unit) {
    val todayMillis = today.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    val picker = rememberDatePickerState(
        initialSelectedDateMillis = minOf(initial, today).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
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
