package app.snackshot.ui.food

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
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
import app.snackshot.domain.food.FoodNameTaken
import app.snackshot.domain.food.FoodPhotoStore
import app.snackshot.domain.meal.MealImageStore
import app.snackshot.domain.meal.PhotoPreprocessor
import app.snackshot.domain.meal.PhotoSource
import app.snackshot.domain.meal.PreprocessResult
import app.snackshot.ui.R
import app.snackshot.ui.theme.Spacing
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Settings → My foods (F-13): search the saved foods, edit one (name, serving, values, photo) and
 * delete them, with Undo.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class MyFoodsViewModel @Inject constructor(
    private val foods: CustomFoodRepository,
    private val photos: FoodPhotoStore,
    private val images: MealImageStore,
    private val preprocessor: PhotoPreprocessor,
) : ViewModel() {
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

    private val _editing = MutableStateFlow<FoodEditForm?>(null)

    /** The food open in the edit dialog, or null. */
    val editing: StateFlow<FoodEditForm?> = _editing.asStateFlow()

    /** The file behind a food photo, for display. */
    fun photoFile(ref: String?): File? = ref?.let(photos::fileFor)

    fun edit(food: CustomFood) {
        _editing.value = FoodEditForm.of(food)
    }

    fun onField(field: FoodField, value: String) = _editing.update { f ->
        f?.let {
            when (field) {
                FoodField.NAME -> it.copy(name = value)
                FoodField.SERVING -> it.copy(serving = value)
                FoodField.ENERGY -> it.copy(energy = value)
                FoodField.PROTEIN -> it.copy(protein = value)
                FoodField.CARBS -> it.copy(carbs = value)
                FoodField.FAT -> it.copy(fat = value)
            }.copy(problem = null)
        }
    }

    /** A new file for the camera app to write the photo to (cache, deleted once processed). */
    suspend fun newCaptureFile(): File = images.newCaptureFile()

    /** The camera app gave up without a photo. */
    fun captureCancelled(file: File) {
        viewModelScope.launch { images.deleteCapture(file) }
    }

    /**
     * A photo taken or picked for the food: processed like a meal photo (orientation, size, no
     * metadata) and stored with the food photos. It replaces the shown one; the food keeps its
     * old photo until Save.
     */
    fun setPhoto(source: PhotoSource) {
        if (_editing.value == null) return
        _editing.update { it?.copy(photoBusy = true, problem = null) }
        viewModelScope.launch {
            val ref = try {
                when (val result = preprocessor.process(source)) {
                    is PreprocessResult.Processed -> photos.save(result.jpeg).also { images.delete(result.imageRef) }
                    is PreprocessResult.Invalid -> null
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            _editing.update { f ->
                when {
                    f == null -> null
                    ref == null -> f.copy(photoBusy = false, problem = FoodEditProblem.PHOTO_FAILED)
                    else -> {
                        discardUnsaved(f)
                        f.copy(photoRef = ref, photoBusy = false)
                    }
                }
            }
        }
    }

    fun removePhoto() = _editing.update { f ->
        f?.let {
            discardUnsaved(it)
            it.copy(photoRef = null)
        }
    }

    fun closeEdit() {
        _editing.value?.let(::discardUnsaved)
        _editing.value = null
    }

    fun saveEdit() {
        val form = _editing.value?.copy(attempted = true) ?: return
        _editing.value = form
        if (form.saving || form.photoBusy) return
        if (!form.valid) {
            if (form.values.isEmpty && form.errors.isEmpty() && form.name.isNotBlank()) {
                _editing.value = form.copy(problem = FoodEditProblem.NO_VALUES)
            }
            return
        }
        _editing.value = form.copy(saving = true)
        viewModelScope.launch {
            try {
                foods.update(form.id, form.name, form.servingGrams, form.values, form.photoRef)
                val old = form.originalPhotoRef
                if (old != null && old != form.photoRef) photos.delete(old)
                _editing.value = null
            } catch (_: FoodNameTaken) {
                _editing.update { it?.copy(saving = false, problem = FoodEditProblem.NAME_TAKEN) }
            }
        }
    }

    /** A photo taken in the dialog and replaced or dropped before Save is deleted at once. */
    private fun discardUnsaved(f: FoodEditForm) {
        val shown = f.photoRef
        if (shown != null && shown != f.originalPhotoRef) viewModelScope.launch { photos.delete(shown) }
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
    val editing by viewModel.editing.collectAsStateWithLifecycle()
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
        Column(Modifier.padding(padding).fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Spacing.small)) {
            Text(
                stringResource(R.string.foods_intro),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = Spacing.content),
            )
            FoodSearchField(query, viewModel::onQuery, Modifier.padding(horizontal = Spacing.content))
            results?.let { foods ->
                FoodList(foods, query, onPick = viewModel::edit, photoOf = {
                    viewModel.photoFile(it.photoRef)
                }, modifier = Modifier.weight(1f)) { food ->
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
    editing?.let { form ->
        FoodEditDialog(
            form = form,
            photo = viewModel.photoFile(form.photoRef),
            actions = FoodEditActions(
                onField = viewModel::onField,
                onPhoto = viewModel::setPhoto,
                onRemovePhoto = viewModel::removePhoto,
                newCaptureFile = viewModel::newCaptureFile,
                onCaptureCancelled = viewModel::captureCancelled,
                onSave = viewModel::saveEdit,
                onClose = viewModel::closeEdit,
            ),
        )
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
