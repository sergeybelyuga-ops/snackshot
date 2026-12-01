package app.snackshot.ui.access

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.snackshot.domain.access.AccessCheck
import app.snackshot.domain.access.AccessError
import app.snackshot.domain.access.AiAccessStatus
import app.snackshot.domain.access.PictureAllowance
import app.snackshot.ui.R
import app.snackshot.ui.theme.Size
import app.snackshot.ui.theme.SnackshotTheme
import app.snackshot.ui.theme.Spacing

/** What S-19 / S-20 shows (doc 10 §4.13). */
sealed interface AiSheet {
    /** Asking the broker; the actions stay enabled. */
    data object Checking : AiSheet

    /** The broker couldn't be asked: Try again, or Quick add. */
    data class Failed(val error: AccessError) : AiSheet

    /** S-19: the free pictures are used. Subscriptions are coming soon. */
    data class Paywall(val pictures: PictureAllowance) : AiSheet

    /** S-20: the pilot is full. */
    data object Waitlist : AiSheet
}

/** S-19 or S-20 for a broker answer that is one of them; null for everything else. */
fun AccessCheck.toSheet(): AiSheet? {
    val access = (this as? AccessCheck.NotAvailable)?.access ?: return null
    if (!access.aiEnabled) return null
    return when (access.status) {
        AiAccessStatus.TRIAL_ENDED -> AiSheet.Paywall(access.pictures)
        AiAccessStatus.WAITLISTED -> AiSheet.Waitlist
        else -> null
    }
}

/**
 * S-19 AI paywall and S-20 AI waitlist (`s19_paywall.html`). An honest explanation and Quick add,
 * which is always free. The MVP has no payment SDK and shows no price. Search food is not in the
 * MVP (decision 6), so Quick add is the main action.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiAccessSheet(sheet: AiSheet, onQuickAdd: () -> Unit, onRetry: () -> Unit, onClose: () -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onClose, sheetState = state) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = Spacing.section)
                .padding(bottom = Spacing.content),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Spacing.content),
        ) {
            when (sheet) {
                AiSheet.Checking -> Checking()
                is AiSheet.Failed -> Failure()
                is AiSheet.Paywall -> Explanation(
                    icon = R.drawable.ic_photo_camera,
                    title = stringResource(R.string.ai_paywall_title, sheet.pictures.limit),
                    body = stringResource(R.string.ai_paywall_body),
                    pill = stringResource(R.string.ai_paywall_used, sheet.pictures.used, sheet.pictures.limit),
                )
                AiSheet.Waitlist -> Explanation(
                    icon = R.drawable.ic_hourglass,
                    title = stringResource(R.string.ai_waitlist_title),
                    body = stringResource(R.string.ai_waitlist_body),
                    pill = stringResource(R.string.ai_waitlist_pill),
                )
            }
            Actions(failed = sheet is AiSheet.Failed, onQuickAdd = onQuickAdd, onRetry = onRetry, onClose = onClose)
        }
    }
}

@Composable
private fun Explanation(@DrawableRes icon: Int, title: String, body: String, pill: String) {
    Box(
        Modifier.size(64.dp).clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
    }
    // Announced when the sheet opens (doc 10 §4.13 edge cases).
    Text(
        title,
        style = MaterialTheme.typography.headlineSmall,
        textAlign = TextAlign.Center,
        modifier = Modifier.semantics {
            heading()
            liveRegion = LiveRegionMode.Polite
        },
    )
    Text(
        body,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
    Row(
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp))
            .padding(horizontal = Spacing.content, vertical = Spacing.small),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.small),
    ) {
        Icon(painterResource(R.drawable.ic_photo_library), contentDescription = null, modifier = Modifier.size(18.dp))
        Text(pill, style = MaterialTheme.typography.labelLarge)
    }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(Spacing.content),
        verticalArrangement = Arrangement.spacedBy(Spacing.medium),
    ) {
        Free(R.string.ai_free_quick_add)
        Free(R.string.ai_free_history)
        Free(R.string.ai_free_health_connect)
    }
}

@Composable
private fun Free(@StringRes text: Int) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.content)) {
        Icon(
            painterResource(R.drawable.ic_check_circle),
            contentDescription = null,
            tint = SnackshotTheme.colors.statusInRange.content,
        )
        Text(stringResource(text), style = MaterialTheme.typography.bodyLarge)
    }
}

/** Skeleton text while the broker is asked. */
@Composable
private fun Checking() {
    val label = stringResource(R.string.ai_checking)
    Column(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(Spacing.medium),
    ) {
        Text(label, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        listOf(0.8f, 1f, 1f, 0.6f).forEach { width ->
            Box(
                Modifier
                    .fillMaxWidth(width)
                    .height(16.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
            )
        }
    }
}

@Composable
private fun Failure() {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(scheme.errorContainer)
            .padding(Spacing.content)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Assertive },
        horizontalArrangement = Arrangement.spacedBy(Spacing.content),
    ) {
        Icon(painterResource(R.drawable.ic_error), contentDescription = null, tint = scheme.onErrorContainer)
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.grid)) {
            Text(stringResource(R.string.ai_check_failed), style = MaterialTheme.typography.titleSmall, color = scheme.onErrorContainer)
            Text(
                stringResource(R.string.ai_check_failed_text),
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onErrorContainer,
            )
        }
    }
}

@Composable
private fun Actions(failed: Boolean, onQuickAdd: () -> Unit, onRetry: () -> Unit, onClose: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = Spacing.small), verticalArrangement = Arrangement.spacedBy(Spacing.medium)) {
        val tall = Modifier.fillMaxWidth().heightIn(min = 56.dp)
        if (failed) {
            Button(onClick = onRetry, modifier = tall) {
                Icon(painterResource(R.drawable.ic_refresh), contentDescription = null, modifier = Modifier.size(18.dp))
                Text(stringResource(R.string.hc_try_again), modifier = Modifier.padding(start = Spacing.small))
            }
            OutlinedButton(onClick = onQuickAdd, modifier = tall) { QuickAddLabel() }
        } else {
            Button(onClick = onQuickAdd, modifier = tall) { QuickAddLabel() }
        }
        TextButton(onClick = onClose, modifier = Modifier.fillMaxWidth().heightIn(min = Size.minTouchTarget)) {
            Text(stringResource(R.string.ai_close))
        }
    }
}

@Composable
private fun QuickAddLabel() {
    Icon(painterResource(R.drawable.ic_edit_note), contentDescription = null, modifier = Modifier.size(18.dp))
    Text(stringResource(R.string.quick_add_title), modifier = Modifier.padding(start = Spacing.small))
}
