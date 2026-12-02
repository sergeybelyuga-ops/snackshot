package app.snackshot.ui.healthconnect

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.snackshot.ui.R
import app.snackshot.ui.theme.Size
import app.snackshot.ui.theme.SnackshotTheme
import app.snackshot.ui.theme.Spacing

/** S-10 after the first save: the explanation, or "Kept on this device" after the user chose it. */
enum class PromptStep { ASK, KEPT_LOCAL }

/** The saved meal the sheet confirms first: "Greek yogurt · 210 kcal · 11:16". */
data class HealthConnectPrompt(val step: PromptStep, val savedMeal: String)

/**
 * S-10 Save / Google Health Connect prompt (`s10_health_connect_prompt.html`, doc 10 §4.9). The
 * meal is already saved; the sheet only offers the optional connection. Close and outside taps
 * mean Later: it is offered again at the next save. Goals stay on the phone (F-19), so unlike the
 * prototype the copy says nothing about reading goals.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HealthConnectPromptSheet(
    prompt: HealthConnectPrompt,
    onConnect: () -> Unit,
    onKeepLocal: () -> Unit,
    onLater: () -> Unit,
    onDone: () -> Unit,
    onPrivacyDetails: () -> Unit,
) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = if (prompt.step == PromptStep.ASK) onLater else onDone, sheetState = sheet) {
        Column(
            // Scrolls with large fonts, so Connect and Keep on device are always reachable (doc 10 §5.2).
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = Spacing.content)
                .padding(bottom = Spacing.content),
            verticalArrangement = Arrangement.spacedBy(Spacing.content),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SavedCard(prompt.savedMeal, Modifier.weight(1f))
                if (prompt.step == PromptStep.ASK) {
                    IconButton(onClick = onLater) {
                        Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.hc_prompt_later))
                    }
                }
            }
            when (prompt.step) {
                PromptStep.ASK -> {
                    Title(R.string.hc_prompt_title)
                    Point(R.drawable.ic_smartphone, R.string.hc_prompt_local_title, R.string.hc_prompt_local_text)
                    Point(R.drawable.ic_sync, R.string.hc_prompt_optional_title, R.string.hc_prompt_optional_text)
                    Point(R.drawable.ic_tune, R.string.hc_prompt_choice_title, R.string.hc_prompt_choice_text)
                    TextButton(onClick = onPrivacyDetails, modifier = Modifier.heightIn(min = Size.minTouchTarget)) {
                        Icon(painterResource(R.drawable.ic_shield), contentDescription = null, modifier = Modifier.size(18.dp))
                        Text(stringResource(R.string.welcome_privacy_details), modifier = Modifier.padding(start = Spacing.small))
                    }
                    Button(onClick = onConnect, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                        Text(stringResource(R.string.hc_connect))
                    }
                    TextButton(onClick = onKeepLocal, modifier = Modifier.fillMaxWidth().heightIn(min = Size.minTouchTarget)) {
                        Text(stringResource(R.string.hc_prompt_keep_local))
                    }
                }
                PromptStep.KEPT_LOCAL -> {
                    Title(R.string.hc_prompt_kept_title)
                    Text(
                        stringResource(R.string.hc_prompt_kept_text),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(onClick = onDone, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                        Text(stringResource(R.string.action_done))
                    }
                }
            }
        }
    }
}

@Composable
private fun SavedCard(meal: String, modifier: Modifier = Modifier) {
    val ok = SnackshotTheme.colors.statusInRange
    Row(
        modifier.clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(Spacing.medium),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.medium),
    ) {
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(18.dp)).background(ok.container), contentAlignment = Alignment.Center) {
            Icon(
                painterResource(R.drawable.ic_check_circle_filled),
                contentDescription = null,
                tint = ok.content,
                modifier = Modifier.size(22.dp),
            )
        }
        Column {
            Text(stringResource(R.string.home_meal_saved), style = MaterialTheme.typography.titleSmall)
            Text(meal, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Title(@StringRes text: Int) {
    Text(stringResource(text), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
}

@Composable
private fun Point(@DrawableRes icon: Int, @StringRes title: Int, @StringRes text: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.content)) {
        Icon(
            painterResource(icon),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 2.dp),
        )
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(text), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
