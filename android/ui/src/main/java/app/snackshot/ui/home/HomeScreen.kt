package app.snackshot.ui.home

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.pullToRefresh
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.snackshot.domain.access.PictureAllowance
import app.snackshot.domain.meal.MealEntry
import app.snackshot.domain.meal.MealId
import app.snackshot.domain.meal.MealSource
import app.snackshot.domain.meal.MealType
import app.snackshot.ui.R
import app.snackshot.ui.access.AiAccessSheet
import app.snackshot.ui.healthconnect.HealthConnectPromptSheet
import app.snackshot.ui.meal.DeletedMealSnackbar
import app.snackshot.ui.meal.MealRow
import app.snackshot.ui.meal.MealRowSkeleton
import app.snackshot.ui.state.ErrorState
import app.snackshot.ui.state.SnackshotSnackbarHost
import app.snackshot.ui.state.UiError
import app.snackshot.ui.state.UiState
import app.snackshot.ui.theme.Size
import app.snackshot.ui.theme.SnackshotTheme
import app.snackshot.ui.theme.Spacing
import java.text.NumberFormat

/** S-02 Home: today's totals, Recent meals and the meal-entry carousel (doc 10 §4.4, WBS 5.1). */
@Composable
fun HomeRoute(
    viewModel: HomeViewModel,
    savedMealId: MealId?,
    onSavedMealConsumed: () -> Unit,
    onManualAdd: () -> Unit,
    onTakePhoto: () -> Unit,
    onPicked: (Uri) -> Unit,
    onOpenDashboard: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenMeal: (MealId) -> Unit,
    modifier: Modifier = Modifier,
    editedMealId: MealId? = null,
    onConnectHealthConnect: () -> Unit = {},
    onPrivacyDetails: () -> Unit = {},
    onHealthConnect: () -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val capture by viewModel.capture.collectAsStateWithLifecycle()
    // S-04: the system Photo Picker; the app needs no storage permission (doc 10 §4.5).
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let(onPicked) }
    LaunchedEffect(capture) {
        when (capture) {
            MealSource.PHOTO -> onTakePhoto()
            MealSource.GALLERY -> picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            else -> return@LaunchedEffect
        }
        viewModel.captureOpened()
    }
    val message by viewModel.message.collectAsStateWithLifecycle()
    val checking by viewModel.checkingAccess.collectAsStateWithLifecycle()
    val highlighted by viewModel.highlighted.collectAsStateWithLifecycle()
    val deleted by viewModel.deleted.collectAsStateWithLifecycle()
    val prompt by viewModel.prompt.collectAsStateWithLifecycle()
    val syncChip by viewModel.syncChip.collectAsStateWithLifecycle()
    val refreshing by viewModel.refreshing.collectAsStateWithLifecycle()
    val lastSyncTime by viewModel.lastSyncTime.collectAsStateWithLifecycle()
    val trial by viewModel.trial.collectAsStateWithLifecycle()
    val aiSheet by viewModel.aiSheet.collectAsStateWithLifecycle()
    aiSheet?.let { sheet ->
        AiAccessSheet(
            sheet = sheet,
            onQuickAdd = {
                viewModel.closeAiSheet()
                onManualAdd()
            },
            onRetry = viewModel::retryAiAccess,
            onClose = viewModel::closeAiSheet,
        )
    }
    prompt?.let { p ->
        HealthConnectPromptSheet(
            prompt = p,
            onConnect = {
                viewModel.promptConnect()
                onConnectHealthConnect()
            },
            onKeepLocal = viewModel::promptKeepLocal,
            onLater = viewModel::promptLater,
            onDone = viewModel::promptLater,
            onPrivacyDetails = onPrivacyDetails,
        )
    }

    LaunchedEffect(savedMealId, editedMealId) {
        if (savedMealId != null) viewModel.onMealSaved(savedMealId)
        if (editedMealId != null) viewModel.onMealEdited(editedMealId)
        if (savedMealId != null || editedMealId != null) onSavedMealConsumed()
    }

    HomeScreen(
        state = state,
        highlighted = highlighted,
        message = message,
        checkingAccess = checking,
        onMessageShown = viewModel::messageShown,
        onRetry = viewModel::retry,
        onEntry = { action ->
            when (action) {
                EntryAction.TAKE_PHOTO -> viewModel.onAiAction(MealSource.PHOTO)
                EntryAction.GALLERY -> viewModel.onAiAction(MealSource.GALLERY)
                EntryAction.MANUAL_ADD -> onManualAdd()
            }
        },
        onManualAdd = onManualAdd,
        onOpenDashboard = onOpenDashboard,
        onOpenHistory = onOpenHistory,
        onOpenMeal = onOpenMeal,
        deleted = deleted,
        onUndoDelete = viewModel::undoDelete,
        onDeleteDismissed = viewModel::deleteDismissed,
        syncChip = syncChip,
        lastSyncTime = lastSyncTime,
        onSyncChip = onHealthConnect,
        refreshing = refreshing,
        onRefresh = viewModel::refresh,
        trial = trial,
        holdMessages = prompt != null || aiSheet != null,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    state: UiState<HomeContent>,
    highlighted: MealId?,
    message: HomeMessage?,
    checkingAccess: Boolean,
    onMessageShown: () -> Unit,
    onRetry: () -> Unit,
    onEntry: (EntryAction) -> Unit,
    onManualAdd: () -> Unit,
    onOpenDashboard: () -> Unit,
    onOpenHistory: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenMeal: (MealId) -> Unit = {},
    deleted: MealEntry? = null,
    onUndoDelete: (MealEntry) -> Unit = {},
    onDeleteDismissed: (MealEntry) -> Unit = {},
    syncChip: SyncChip = SyncChip.ON_DEVICE,
    lastSyncTime: String? = null,
    onSyncChip: () -> Unit = {},
    refreshing: Boolean = false,
    onRefresh: () -> Unit = {},
    trial: PictureAllowance? = null,
    holdMessages: Boolean = false,
) {
    val snackbar = remember { SnackbarHostState() }
    DeletedMealSnackbar(deleted, snackbar, onUndoDelete, onDeleteDismissed)
    val text = message?.let { messageText(it, trial) }
    val quickAdd = stringResource(R.string.quick_add_title)
    // A snackbar under a sheet would go unseen: messages wait until S-10, S-19 or S-20 is closed.
    LaunchedEffect(message, holdMessages) {
        if (message == null || text == null || holdMessages) return@LaunchedEffect
        val offerQuickAdd = message !is HomeMessage.MealSaved &&
            message !is HomeMessage.MealEdited &&
            message !is HomeMessage.FewPicturesLeft
        val result = snackbar.showSnackbar(
            message = text,
            actionLabel = if (offerQuickAdd) quickAdd else null,
            duration = if (offerQuickAdd) SnackbarDuration.Long else SnackbarDuration.Short,
        )
        onMessageShown()
        if (result == SnackbarResult.ActionPerformed) onManualAdd()
    }

    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.brand_mark)) },
                actions = { SyncStatus(syncChip, lastSyncTime, onSyncChip, Modifier.padding(end = Spacing.content)) },
            )
        },
        snackbarHost = { SnackshotSnackbarHost(snackbar) },
    ) { padding ->
        // Pull down to sync with Health Connect now (when connected). The whole screen follows the
        // finger down and the spinner shows in the space that opens above it.
        val pull = rememberPullToRefreshState()
        val reveal = with(LocalDensity.current) { PULL_REVEAL.toPx() }
        Box(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .pullToRefresh(isRefreshing = refreshing, state = pull, onRefresh = onRefresh, threshold = PULL_REVEAL),
        ) {
            // Material's own indicator (the round badge), riding down into the space above the screen.
            PullToRefreshDefaults.Indicator(
                state = pull,
                isRefreshing = refreshing,
                modifier = Modifier.align(Alignment.TopCenter),
            )
            Box(Modifier.fillMaxSize().graphicsLayer { translationY = pull.distanceFraction.coerceIn(0f, MAX_PULL) * reveal }) {
                when (state) {
                    is UiState.Error -> ErrorState(
                        error = UiError(stringResource(R.string.home_error), stringResource(R.string.home_error_detail)),
                        onRetry = onRetry,
                        fallbackLabel = quickAdd,
                        onFallback = onManualAdd,
                    )
                    else -> {
                        val content = (state as? UiState.Success)?.data
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = Spacing.content),
                            verticalArrangement = Arrangement.spacedBy(Spacing.section),
                        ) {
                            trial?.let { TrialChip(it) }
                            if (content == null) {
                                SummarySkeleton()
                            } else {
                                DailySummary(content.totals, content.goals, onClick = onOpenDashboard)
                            }
                            RecentMeals(content, highlighted, onOpenHistory, onOpenMeal)
                            // Keeps the last row clear of the entry dock.
                            Spacer(Modifier.height(DOCK_HEIGHT + Spacing.content))
                        }
                        EntryDock(
                            enabled = content != null,
                            busy = checkingAccess,
                            onAction = onEntry,
                            modifier = Modifier.align(Alignment.BottomEnd).padding(Spacing.content),
                        )
                    }
                }
            }
        }
    }
}

/** How far the screen moves down to start a sync, and how much further it may be pulled. */
private val PULL_REVEAL = 80.dp // Material's indicator travels this far, so it sits in the gap
private const val MAX_PULL = 1.4f

@Composable
private fun messageText(message: HomeMessage, trial: PictureAllowance?): String = when (message) {
    is HomeMessage.MealSaved -> stringResource(R.string.home_meal_saved)
    is HomeMessage.MealEdited -> stringResource(R.string.meal_changes_saved)
    HomeMessage.FewPicturesLeft -> (trial?.left ?: PictureAllowance.LOW_AT).let { pluralStringResource(R.plurals.home_ai_few_left, it, it) }
    HomeMessage.AiPaused -> stringResource(R.string.home_ai_paused)
    HomeMessage.AiUnavailable -> stringResource(R.string.home_ai_unavailable)
    HomeMessage.Offline -> stringResource(R.string.home_ai_offline)
    HomeMessage.Busy -> stringResource(R.string.home_ai_busy)
    HomeMessage.ServiceError -> stringResource(R.string.home_ai_error)
}

/** Where the meals are kept: on this device only, or also in Health Connect (syncing, synced, or not). */
@Composable
private fun SyncStatus(chip: SyncChip, lastSyncTime: String?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val (icon, label) = when (chip) {
        SyncChip.ON_DEVICE -> R.drawable.ic_smartphone to stringResource(R.string.home_sync_local)
        SyncChip.SYNCING -> R.drawable.ic_sync to stringResource(R.string.home_sync_syncing)
        SyncChip.SYNCED -> R.drawable.ic_check_circle to stringResource(R.string.home_sync_synced)
        SyncChip.NOT_SYNCED -> R.drawable.ic_cloud_off to stringResource(R.string.home_sync_not_synced)
        SyncChip.JUST_SYNCED -> R.drawable.ic_check_circle to stringResource(R.string.home_sync_synced_at, lastSyncTime.orEmpty())
    }
    val open = stringResource(R.string.home_sync_open)
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClickLabel = open, role = Role.Button, onClick = onClick)
            .heightIn(min = 32.dp)
            .padding(horizontal = Spacing.small, vertical = Spacing.grid),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.grid),
    ) {
        Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(18.dp))
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}

/**
 * "57 of 90 free pictures left" while the trial runs (doc 10 §4.4). With 10 or fewer it turns to the
 * warning colour and says so in words too, never by colour alone.
 */
@Composable
private fun TrialChip(pictures: PictureAllowance) {
    val low = pictures.isLow
    val warning = SnackshotTheme.colors.statusBelow
    val container = if (low) warning.container else MaterialTheme.colorScheme.surfaceContainerHigh
    val content = if (low) warning.content else MaterialTheme.colorScheme.onSurfaceVariant
    val text = if (low) {
        stringResource(R.string.home_trial_low, pictures.left, pictures.limit)
    } else {
        stringResource(R.string.camera_trial, pictures.left, pictures.limit)
    }
    Row(
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(container)
            .heightIn(min = 32.dp)
            .padding(horizontal = Spacing.medium, vertical = Spacing.grid),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.small),
    ) {
        Icon(
            painterResource(if (low) R.drawable.ic_info else R.drawable.ic_photo_library),
            contentDescription = null,
            tint = content,
            modifier = Modifier.size(18.dp),
        )
        Text(text, style = MaterialTheme.typography.labelLarge, color = content)
    }
}

// ---------------------------------------------------------------- Recent meals

@Composable
private fun RecentMeals(content: HomeContent?, highlighted: MealId?, onOpenHistory: () -> Unit, onOpenMeal: (MealId) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.small)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.home_recent_meals),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            TextButton(onClick = onOpenHistory, modifier = Modifier.heightIn(min = Size.minTouchTarget)) {
                Text(stringResource(R.string.home_see_all))
                Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null)
            }
        }
        when {
            content == null -> repeat(2) { MealRowSkeleton() }
            content.isEmpty -> EmptyMeals()
            else -> {
                if (content.today.isNotEmpty()) {
                    DayLabel(stringResource(R.string.home_today))
                    content.today.forEach { MealRow(it, it.id == highlighted, onOpen = { onOpenMeal(it.id) }) }
                }
                if (content.yesterday.isNotEmpty()) {
                    DayLabel(stringResource(R.string.home_yesterday))
                    content.yesterday.forEach { MealRow(it, it.id == highlighted, onOpen = { onOpenMeal(it.id) }) }
                }
            }
        }
    }
}

@Composable
private fun DayLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = Spacing.small).semantics { heading() },
    )
}

@Composable
private fun EmptyMeals() {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium),
    ) {
        Column(Modifier.padding(Spacing.content), verticalArrangement = Arrangement.spacedBy(Spacing.grid)) {
            Text(stringResource(R.string.home_empty_title), style = MaterialTheme.typography.titleSmall)
            Text(
                stringResource(R.string.home_empty_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// ---------------------------------------------------------------- Shared helpers

@StringRes
fun mealTypeLabel(type: MealType): Int = when (type) {
    MealType.BREAKFAST -> R.string.meal_type_breakfast
    MealType.LUNCH -> R.string.meal_type_lunch
    MealType.DINNER -> R.string.meal_type_dinner
    MealType.SNACK -> R.string.meal_type_snack
}

internal fun formatInt(value: Int): String = NumberFormat.getIntegerInstance().format(value)
