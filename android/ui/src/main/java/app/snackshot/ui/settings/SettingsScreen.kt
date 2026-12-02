package app.snackshot.ui.settings

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.snackshot.domain.nutrition.NutritionGoals
import app.snackshot.ui.R
import app.snackshot.ui.access.AiStatus
import app.snackshot.ui.healthconnect.HealthConnectUiState
import app.snackshot.ui.healthconnect.HealthConnectView
import app.snackshot.ui.healthconnect.syncTime
import app.snackshot.ui.home.formatInt
import app.snackshot.ui.theme.Spacing

/**
 * S-16 Settings hub (prototype `s16_settings.html`, `view-settings`). Only the sections that work
 * today are shown; image retention and theme arrive with their increments (WBS 11.1).
 */
@Composable
fun SettingsScreen(
    goals: NutritionGoals?,
    environmentName: String,
    onPrivacyDetails: () -> Unit,
    onNutritionPreferences: () -> Unit,
    modifier: Modifier = Modifier,
    healthConnect: HealthConnectUiState? = null,
    onHealthConnect: () -> Unit = {},
    aiStatus: AiStatus? = null,
    onAiStatus: () -> Unit = {},
    metricsEnabled: Boolean? = null,
    onMetricsEnabled: (Boolean) -> Unit = {},
) {
    SettingsPage(
        title = stringResource(R.string.nav_settings),
        onBack = null,
        modifier = modifier,
        // A tab: the NavigationBar below handles the bottom inset.
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
    ) {
        ListGroup(count = 5) { i, shape ->
            when (i) {
                0 -> ListRow(
                    title = stringResource(R.string.ai_settings_title),
                    support = aiStatus?.let { aiSummary(it) },
                    shape = shape,
                    // Only the states S-19 and S-20 explain open a sheet.
                    onClick = if (aiStatus?.opensSheet == true) onAiStatus else null,
                    leading = { RowIcon(R.drawable.ic_photo_camera) },
                    trailing = { if (aiStatus?.opensSheet == true) Chevron() },
                )
                1 -> ListRow(
                    title = stringResource(R.string.hc_settings_title),
                    support = healthConnect?.let { healthConnectSummary(it) },
                    shape = shape,
                    onClick = onHealthConnect,
                    leading = { RowIcon(R.drawable.ic_sync) },
                    trailing = { Chevron() },
                )
                3 -> ListRow(
                    title = stringResource(R.string.settings_metrics_title),
                    support = stringResource(R.string.settings_metrics_support),
                    shape = shape,
                    onClick = metricsEnabled?.let { on -> { onMetricsEnabled(!on) } },
                    leading = { RowIcon(R.drawable.ic_nav_bar_chart) },
                    trailing = {
                        Switch(
                            checked = metricsEnabled == true,
                            onCheckedChange = null, // the whole row toggles, one touch target
                            enabled = metricsEnabled != null,
                        )
                    },
                )
                2 -> ListRow(
                    title = stringResource(R.string.goals_title),
                    support = goalsSummary(goals),
                    shape = shape,
                    onClick = onNutritionPreferences,
                    leading = { RowIcon(R.drawable.ic_nutrition) },
                    trailing = { Chevron() },
                )
                else -> ListRow(
                    title = stringResource(R.string.welcome_privacy_details),
                    support = stringResource(R.string.settings_privacy_support),
                    shape = shape,
                    onClick = onPrivacyDetails,
                    leading = { RowIcon(R.drawable.ic_shield) },
                    trailing = { Chevron() },
                )
            }
        }
        Footnote(R.drawable.ic_smartphone, stringResource(R.string.settings_storage_note))
        Text(
            stringResource(R.string.settings_build, environmentName),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = Spacing.grid),
        )
    }
}

/** "57 of 90 free pictures left · no registration needed", "On the waitlist", … (doc 10 §4.12). */
@Composable
private fun aiSummary(status: AiStatus): String = when (status) {
    AiStatus.NotStarted -> stringResource(R.string.ai_settings_not_started)
    is AiStatus.Trial -> stringResource(R.string.ai_settings_trial, status.pictures.left, status.pictures.limit)
    AiStatus.Active -> stringResource(R.string.ai_settings_active)
    AiStatus.TrialEnded -> stringResource(R.string.ai_settings_trial_ended)
    AiStatus.Waitlisted -> stringResource(R.string.ai_settings_waitlisted)
    AiStatus.Paused -> stringResource(R.string.ai_settings_paused)
}

/** "Connected · Last sync Today, 11:17", "Not connected", "Access turned off". */
@Composable
private fun healthConnectSummary(state: HealthConnectUiState): String = when (state.view) {
    HealthConnectView.CHECKING -> stringResource(R.string.hc_checking_title)
    HealthConnectView.UNAVAILABLE, HealthConnectView.UPDATE_REQUIRED -> stringResource(R.string.hc_settings_unavailable)
    HealthConnectView.NOT_CONNECTED, HealthConnectView.DECLINED -> stringResource(R.string.hc_settings_not_connected)
    HealthConnectView.REVOKED -> stringResource(R.string.hc_revoked_title)
    HealthConnectView.CONNECTED, HealthConnectView.PARTIAL -> when {
        state.syncing -> stringResource(R.string.hc_syncing)
        state.lastSyncAt != null -> stringResource(R.string.hc_settings_connected_synced, syncTime(state.lastSyncAt))
        else -> stringResource(R.string.hc_connected_title)
    }
}

/** "2,300 kcal · C 220 · F 70 · P 150 g", with only the goals that are set. */
@Composable
private fun goalsSummary(goals: NutritionGoals?): String? {
    if (goals == null) return null
    if (goals.isEmpty) return stringResource(R.string.goals_settings_support)
    val parts = buildList {
        goals.calories?.let { add(stringResource(R.string.goals_value_kcal, formatInt(it.targetKcal))) }
        val macros = listOfNotNull(
            goals.carbsGrams?.let { stringResource(R.string.settings_goal_carbs, it) },
            goals.fatGrams?.let { stringResource(R.string.settings_goal_fat, it) },
            goals.proteinGrams?.let { stringResource(R.string.settings_goal_protein, it) },
        )
        if (macros.isNotEmpty()) add(macros.joinToString(" · ") + " " + stringResource(R.string.unit_g))
    }
    return parts.joinToString(" · ")
}
