package app.snackshot.ui.healthconnect

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.snackshot.domain.sync.HealthPermission
import app.snackshot.domain.sync.SyncOutcome
import app.snackshot.healthconnect.HealthConnectClientGateway
import app.snackshot.ui.R
import app.snackshot.ui.settings.Footnote
import app.snackshot.ui.settings.ListGroup
import app.snackshot.ui.settings.ListRow
import app.snackshot.ui.settings.RowIcon
import app.snackshot.ui.settings.SectionLabel
import app.snackshot.ui.settings.SettingsPage
import app.snackshot.ui.theme.Size
import app.snackshot.ui.theme.SnackshotTheme
import app.snackshot.ui.theme.Spacing
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * Google Health Connect (S-11 `s11_health_connect_authorization.html`, doc 10 §4.9): the result
 * after the permission dialog, and the management page from Settings. [requestOnOpen] (S-10
 * Connect) opens the system dialog as soon as Health Connect is known to be available.
 */
@Composable
fun HealthConnectRoute(
    viewModel: HealthConnectViewModel,
    requestOnOpen: Boolean,
    onBack: () -> Unit,
    onPrivacyDetails: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val open = { intent: Intent ->
        try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            // Nothing to open on this device; the screen already says what Health Connect needs.
            false
        } catch (_: SecurityException) {
            false
        }
    }
    // Health Connect's home, which offers Connect for Snackshot; else its data and access screen.
    val manage = {
        viewModel.openedHealthConnect()
        val own = HealthConnectClientGateway.appPermissionsIntent(context)
        if (own == null || !open(own)) open(HealthConnectClientGateway.manageIntent(context))
    }
    var launchedAt by remember { mutableLongStateOf(0L) }
    val permissions = rememberLauncherForActivityResult(HealthConnectClientGateway.permissionContract()) { granted ->
        viewModel.onPermissionResult(granted)
        // After two declines Android answers at once without showing the dialog, so Connect and
        // Try again would do nothing: open Health Connect's permission screen instead.
        val noDialog = SystemClock.elapsedRealtime() - launchedAt < NO_DIALOG_MS
        if (noDialog && HealthPermission.WRITE_NUTRITION !in HealthConnectClientGateway.fromStrings(granted)) manage()
    }
    val request = {
        launchedAt = SystemClock.elapsedRealtime()
        permissions.launch(HealthConnectClientGateway.PERMISSIONS)
    }
    var requested by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.view) {
        if (requestOnOpen && !requested && state.view == HealthConnectView.NOT_CONNECTED) {
            requested = true
            request()
        }
    }
    // Back from Health Connect's own settings: permissions may have changed there.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refresh() }
    HealthConnectScreen(
        state = state,
        actions = HealthConnectActions(
            onConnect = request,
            onSyncNow = viewModel::syncNow,
            onManage = { manage() },
            onInstall = { open(HealthConnectClientGateway.installIntent()) },
            onDisconnect = viewModel::disconnect,
            onBack = onBack,
            onPrivacyDetails = onPrivacyDetails,
        ),
        modifier = modifier,
    )
}

class HealthConnectActions(
    val onConnect: () -> Unit = {},
    val onSyncNow: () -> Unit = {},
    val onManage: () -> Unit = {},
    val onInstall: () -> Unit = {},
    val onDisconnect: () -> Unit = {},
    val onBack: () -> Unit = {},
    val onPrivacyDetails: () -> Unit = {},
)

@Composable
fun HealthConnectScreen(state: HealthConnectUiState, actions: HealthConnectActions, modifier: Modifier = Modifier) {
    var confirmDisconnect by rememberSaveable { mutableStateOf(false) }
    val view = state.view
    SettingsPage(title = stringResource(R.string.hc_title), onBack = actions.onBack, modifier = modifier) {
        Result(state)
        when (view) {
            HealthConnectView.CHECKING -> Unit
            HealthConnectView.UNAVAILABLE, HealthConnectView.UPDATE_REQUIRED -> Requirements()
            HealthConnectView.NOT_CONNECTED -> Benefits()
            else -> {
                Permissions(state.granted)
                if (view == HealthConnectView.CONNECTED || view == HealthConnectView.PARTIAL) SyncCard(state)
            }
        }
        Footnote(
            R.drawable.ic_smartphone,
            stringResource(
                if (view == HealthConnectView.CONNECTED ||
                    view == HealthConnectView.PARTIAL
                ) {
                    R.string.hc_local_note_connected
                } else {
                    R.string.hc_local_note
                },
            ),
        )
        Actions(state, actions, onDisconnect = { confirmDisconnect = true })
    }
    if (confirmDisconnect) {
        AlertDialog(
            onDismissRequest = { confirmDisconnect = false },
            icon = { Icon(painterResource(R.drawable.ic_cloud_off), contentDescription = null) },
            title = { Text(stringResource(R.string.hc_disconnect_title)) },
            text = { Text(stringResource(R.string.hc_disconnect_text)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDisconnect = false
                    actions.onDisconnect()
                }) { Text(stringResource(R.string.hc_disconnect), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDisconnect = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

@Composable
private fun Result(state: HealthConnectUiState) {
    val (icon, title, text) = when (state.view) {
        HealthConnectView.CHECKING -> Triple(R.drawable.ic_sync, R.string.hc_checking_title, R.string.hc_checking_text)
        HealthConnectView.UNAVAILABLE -> Triple(R.drawable.ic_block, R.string.hc_unavailable_title, R.string.hc_unavailable_text)
        HealthConnectView.UPDATE_REQUIRED -> Triple(R.drawable.ic_block, R.string.hc_update_title, R.string.hc_update_text)
        HealthConnectView.NOT_CONNECTED -> Triple(R.drawable.ic_sync, R.string.hc_not_connected_title, R.string.hc_not_connected_text)
        HealthConnectView.DECLINED -> Triple(R.drawable.ic_smartphone, R.string.hc_declined_title, R.string.hc_declined_text)
        HealthConnectView.CONNECTED -> Triple(R.drawable.ic_check, R.string.hc_connected_title, R.string.hc_connected_text)
        HealthConnectView.PARTIAL -> Triple(R.drawable.ic_info, R.string.hc_partial_title, R.string.hc_partial_text)
        HealthConnectView.REVOKED -> Triple(R.drawable.ic_error, R.string.hc_revoked_title, R.string.hc_revoked_text)
    }
    val positive = state.view == HealthConnectView.CONNECTED
    val caution = state.view == HealthConnectView.PARTIAL || state.view == HealthConnectView.REVOKED
    val tone = when {
        positive -> SnackshotTheme.colors.statusInRange
        caution -> SnackshotTheme.colors.statusBelow
        else -> null
    }
    Column(
        Modifier.fillMaxWidth().padding(top = Spacing.small).semantics { liveRegion = LiveRegionMode.Polite },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.medium),
    ) {
        Box(
            Modifier.size(64.dp).clip(CircleShape).background(tone?.container ?: MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(icon), contentDescription = null, tint = tone?.content ?: MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(stringResource(title), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
        Text(
            stringResource(text),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        if (state.view == HealthConnectView.CHECKING || state.syncing) LinearProgressIndicator(Modifier.fillMaxWidth())
    }
}

@Composable
private fun Benefits() {
    SectionLabel(stringResource(R.string.hc_benefits_title))
    ListGroup(3) { i, shape ->
        val (icon, title, support) = listOf(
            Triple(R.drawable.ic_nav_history, R.string.hc_benefit_copy, R.string.hc_benefit_copy_support),
            Triple(R.drawable.ic_sync, R.string.hc_benefit_share, R.string.hc_benefit_share_support),
            Triple(R.drawable.ic_lock, R.string.hc_benefit_local, R.string.hc_benefit_local_support),
        )[i]
        ListRow(stringResource(title), shape, support = stringResource(support), leading = { RowIcon(icon) })
    }
}

@Composable
private fun Requirements() {
    SectionLabel(stringResource(R.string.hc_needs_title))
    ListGroup(3) { i, shape ->
        val (icon, title, support) = listOf(
            Triple(R.drawable.ic_smartphone, R.string.hc_needs_android, R.string.hc_needs_android_support),
            Triple(R.drawable.ic_refresh, R.string.hc_needs_app, R.string.hc_needs_app_support),
            Triple(R.drawable.ic_account_circle, R.string.hc_needs_profile, R.string.hc_needs_profile_support),
        )[i]
        ListRow(stringResource(title), shape, support = stringResource(support), leading = { RowIcon(icon) })
    }
}

@Composable
private fun Permissions(granted: Set<HealthPermission>) {
    SectionLabel(stringResource(R.string.hc_permissions))
    ListGroup(2) { i, shape ->
        val (permission, title, support) = listOf(
            Triple(HealthPermission.WRITE_NUTRITION, R.string.hc_permission_write, R.string.hc_permission_write_support),
            Triple(HealthPermission.READ_NUTRITION, R.string.hc_permission_read, R.string.hc_permission_read_support),
        )[i]
        val allowed = permission in granted
        ListRow(
            stringResource(title),
            shape,
            support = stringResource(support),
            leading = { RowIcon(if (permission == HealthPermission.WRITE_NUTRITION) R.drawable.ic_sync else R.drawable.ic_nav_history) },
            trailing = { Status(allowed) },
        )
    }
}

@Composable
private fun Status(allowed: Boolean) {
    val c = if (allowed) SnackshotTheme.colors.statusInRange else SnackshotTheme.colors.statusBelow
    Row(
        Modifier.clip(RoundedCornerShape(8.dp)).background(c.container).padding(horizontal = Spacing.small, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.grid),
    ) {
        Icon(
            painterResource(if (allowed) R.drawable.ic_check_circle_filled else R.drawable.ic_block),
            contentDescription = null,
            tint = c.content,
            modifier = Modifier.size(16.dp),
        )
        Text(
            stringResource(if (allowed) R.string.hc_allowed else R.string.hc_not_allowed),
            style = MaterialTheme.typography.labelMedium,
            color = c.content,
        )
    }
}

@Composable
private fun SyncCard(state: HealthConnectUiState) {
    SectionLabel(stringResource(R.string.hc_sync))
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(Spacing.content), verticalArrangement = Arrangement.spacedBy(Spacing.small)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(if (state.syncing) R.string.hc_syncing else R.string.hc_last_sync),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                if (!state.syncing) {
                    Text(
                        state.lastSyncAt?.let { syncTime(it) } ?: stringResource(R.string.hc_never),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (state.syncing) LinearProgressIndicator(Modifier.fillMaxWidth())
            when (val last = state.last) {
                is SyncOutcome.Done -> {
                    if (last.uploaded + last.deletedRemotely + last.imported + last.removedLocally == 0) {
                        SyncLine(R.drawable.ic_check_circle, stringResource(R.string.hc_up_to_date))
                    }
                    if (last.uploaded >
                        0
                    ) {
                        SyncLine(R.drawable.ic_sync, pluralStringResource(R.plurals.hc_written, last.uploaded, last.uploaded))
                    }
                    if (last.deletedRemotely > 0) {
                        SyncLine(
                            R.drawable.ic_delete,
                            pluralStringResource(R.plurals.hc_deleted, last.deletedRemotely, last.deletedRemotely),
                        )
                    }
                    if (last.imported >
                        0
                    ) {
                        SyncLine(R.drawable.ic_nav_history, pluralStringResource(R.plurals.hc_restored, last.imported, last.imported))
                    }
                    if (last.removedLocally > 0) {
                        SyncLine(R.drawable.ic_delete, pluralStringResource(R.plurals.hc_removed, last.removedLocally, last.removedLocally))
                    }
                }
                is SyncOutcome.Failed -> SyncLine(R.drawable.ic_error, stringResource(R.string.hc_sync_failed))
                else -> Unit
            }
        }
    }
}

@Composable
private fun SyncLine(@DrawableRes icon: Int, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.small)) {
        Icon(
            painterResource(icon),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp),
        )
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun Actions(state: HealthConnectUiState, actions: HealthConnectActions, onDisconnect: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.small), modifier = Modifier.padding(top = Spacing.small)) {
        when (state.view) {
            HealthConnectView.CHECKING -> Unit
            HealthConnectView.UNAVAILABLE -> Primary(R.string.hc_continue, actions.onBack)
            HealthConnectView.UPDATE_REQUIRED -> {
                Primary(R.string.hc_get_app, actions.onInstall)
                Secondary(R.string.hc_continue_local, actions.onBack)
            }
            HealthConnectView.NOT_CONNECTED -> {
                Primary(R.string.hc_connect, actions.onConnect)
                // Disconnected, but the permissions are still allowed: they are removed in Health Connect.
                if (state.granted.isNotEmpty()) TextAction(R.string.hc_remove_access, actions.onManage)
                TextAction(R.string.welcome_privacy_details, actions.onPrivacyDetails)
            }
            HealthConnectView.DECLINED -> {
                Primary(R.string.hc_try_again, actions.onConnect)
                Secondary(R.string.hc_continue_local, actions.onBack)
                TextAction(R.string.hc_open_settings, actions.onManage)
            }
            HealthConnectView.CONNECTED, HealthConnectView.PARTIAL -> {
                FilledTonalButton(
                    onClick = actions.onSyncNow,
                    enabled = !state.syncing,
                    modifier = Modifier.fillMaxWidth().heightIn(min = Size.minTouchTarget),
                ) {
                    Icon(painterResource(R.drawable.ic_sync), contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(stringResource(R.string.hc_sync_now), modifier = Modifier.padding(start = Spacing.small))
                }
                if (state.view == HealthConnectView.PARTIAL) Secondary(R.string.hc_allow_reading, actions.onConnect)
                TextAction(R.string.hc_manage, actions.onManage)
                TextAction(R.string.hc_disconnect_action, onDisconnect, danger = true)
            }
            HealthConnectView.REVOKED -> {
                Primary(R.string.hc_open_settings, actions.onManage)
                Secondary(R.string.hc_try_again, actions.onConnect)
                TextAction(R.string.hc_disconnect_action, onDisconnect, danger = true)
            }
        }
    }
}

@Composable
private fun Primary(@StringRes label: Int, onClick: () -> Unit) {
    Button(onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(stringResource(label)) }
}

@Composable
private fun Secondary(@StringRes label: Int, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = Size.minTouchTarget)) {
        Text(stringResource(label))
    }
}

@Composable
private fun TextAction(@StringRes label: Int, onClick: () -> Unit, danger: Boolean = false) {
    TextButton(onClick = onClick, modifier = Modifier.heightIn(min = Size.minTouchTarget)) {
        Text(stringResource(label), color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
    }
}

/** "Today, 11:17", "Yesterday, 19:05" or "Nov 28, 19:05". */
@Composable
internal fun syncTime(at: Instant): String {
    val zone = ZoneId.systemDefault()
    val local = at.atZone(zone)
    val time = local.toLocalTime().format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
    val today = LocalDate.now(zone)
    return when (local.toLocalDate()) {
        today -> stringResource(R.string.hc_today_at, time)
        today.minusDays(1) -> stringResource(R.string.hc_yesterday_at, time)
        else -> "${local.toLocalDate().format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))}, $time"
    }
}

/** A permission result faster than this came without the dialog: a person can't read and decline it so quickly. */
private const val NO_DIALOG_MS = 800L
