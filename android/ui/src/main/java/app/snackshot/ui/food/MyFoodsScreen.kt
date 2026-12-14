package app.snackshot.ui.food

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.snackshot.domain.food.CustomFood
import app.snackshot.domain.food.CustomFoodRepository
import app.snackshot.ui.R
import app.snackshot.ui.theme.Spacing
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Settings → My foods (F-13): search the saved foods and delete them, with Undo. */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class MyFoodsViewModel @Inject constructor(private val foods: CustomFoodRepository) : ViewModel() {
    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    /** Null until the first search result arrives. */
    val results: StateFlow<List<CustomFood>?> = _query.flatMapLatest { foods.search(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    private val _deleted = MutableStateFlow<CustomFood?>(null)

    /** The food just deleted: the snackbar offers Undo. */
    val deleted: StateFlow<CustomFood?> = _deleted.asStateFlow()

    fun onQuery(value: String) {
        _query.value = value
    }

    fun delete(food: CustomFood) {
        viewModelScope.launch {
            foods.delete(food.id)
            _deleted.value = food
        }
    }

    fun undoDelete(food: CustomFood) {
        viewModelScope.launch { foods.restore(food) }
        _deleted.value = null
    }

    fun deletedShown() {
        _deleted.value = null
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 5_000L
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MyFoodsScreenRoute(viewModel: MyFoodsViewModel, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val query by viewModel.query.collectAsStateWithLifecycle()
    val results by viewModel.results.collectAsStateWithLifecycle()
    val deleted by viewModel.deleted.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf<CustomFood?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val deletedText = deleted?.let { stringResource(R.string.foods_deleted, it.name) }
    val undo = stringResource(R.string.action_undo)
    LaunchedEffect(deleted) {
        val food = deleted ?: return@LaunchedEffect
        val result = snackbar.showSnackbar(deletedText.orEmpty(), actionLabel = undo, withDismissAction = true)
        if (result == SnackbarResult.ActionPerformed) viewModel.undoDelete(food) else viewModel.deletedShown()
    }
    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.foods_title), modifier = Modifier.semantics { heading() }) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().imePadding(), verticalArrangement = Arrangement.spacedBy(Spacing.small)) {
            Text(
                stringResource(R.string.foods_intro),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = Spacing.content),
            )
            FoodSearchField(query, viewModel::onQuery, Modifier.padding(horizontal = Spacing.content))
            results?.let { foods ->
                FoodList(foods, query, onPick = null, modifier = Modifier.weight(1f)) { food ->
                    IconButton(onClick = { confirm = food }) {
                        Icon(
                            painterResource(R.drawable.ic_delete),
                            contentDescription = stringResource(R.string.foods_delete, food.name),
                        )
                    }
                }
            }
        }
    }
    confirm?.let { food ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(stringResource(R.string.foods_delete_title)) },
            text = { Text(stringResource(R.string.foods_delete_text, food.name)) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.delete(food)
                    confirm = null
                }) { Text(stringResource(R.string.foods_delete_action), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}
