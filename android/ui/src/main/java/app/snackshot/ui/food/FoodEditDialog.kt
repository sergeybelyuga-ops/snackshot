package app.snackshot.ui.food

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import app.snackshot.domain.meal.PhotoSource
import app.snackshot.ui.R
import app.snackshot.ui.meal.MealPhoto
import app.snackshot.ui.quickadd.FieldError
import app.snackshot.ui.theme.Spacing
import java.io.File
import kotlinx.coroutines.launch

/** What the edit dialog asks of its view model. */
class FoodEditActions(
    val onField: (FoodField, String) -> Unit = { _, _ -> },
    val onPhoto: (PhotoSource) -> Unit = {},
    val onRemovePhoto: () -> Unit = {},
    val newCaptureFile: suspend () -> File? = { null },
    val onCaptureCancelled: (File) -> Unit = {},
    val onSave: () -> Unit = {},
    val onClose: () -> Unit = {},
)

/**
 * Settings → My foods → a food: its photo (take one with the camera app, or choose one from the
 * gallery), name, serving size and values per serving.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FoodEditDialog(form: FoodEditForm, photo: File?, actions: FoodEditActions) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var capture by remember { mutableStateOf<File?>(null) }
    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        val file = capture ?: return@rememberLauncherForActivityResult
        capture = null
        if (taken) actions.onPhoto(PhotoSource.Capture(file)) else actions.onCaptureCancelled(file)
    }
    val launchCamera: () -> Unit = {
        scope.launch {
            val file = actions.newCaptureFile() ?: return@launch
            capture = file
            val uri: Uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
            try {
                takePicture.launch(uri)
            } catch (_: ActivityNotFoundException) {
                capture = null
                actions.onCaptureCancelled(file)
            }
        }
    }
    // The app declares CAMERA for its own camera, so the camera app may only be asked once it is granted.
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) launchCamera()
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let { actions.onPhoto(PhotoSource.Picked(it.toString())) }
    }

    Dialog(onDismissRequest = actions.onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                TopAppBar(
                    title = { Text(stringResource(R.string.foods_edit_title), modifier = Modifier.semantics { heading() }) },
                    navigationIcon = {
                        IconButton(onClick = actions.onClose) {
                            Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.action_cancel))
                        }
                    },
                    actions = {
                        TextButton(onClick = actions.onSave, enabled = !form.saving && !form.photoBusy) {
                            Text(stringResource(R.string.foods_edit_save))
                        }
                    },
                )
            },
        ) { padding ->
            Column(
                Modifier
                    .padding(padding)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = Spacing.content, vertical = Spacing.small),
                verticalArrangement = Arrangement.spacedBy(Spacing.medium),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.content)) {
                    Box(Modifier.size(PHOTO), contentAlignment = Alignment.Center) {
                        if (form.photoRef != null) {
                            MealPhoto(photo, stringResource(R.string.foods_photo), RoundedCornerShape(16.dp), Modifier.fillMaxSize())
                        } else {
                            MealPhoto(null, null, RoundedCornerShape(16.dp), Modifier.fillMaxSize())
                        }
                        if (form.photoBusy) CircularProgressIndicator(Modifier.size(32.dp))
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(Spacing.small)) {
                        OutlinedButton(onClick = {
                            val granted =
                                ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                            if (granted) launchCamera() else permission.launch(Manifest.permission.CAMERA)
                        }, enabled = !form.photoBusy) {
                            Icon(painterResource(R.drawable.ic_photo_camera), contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(Spacing.small))
                            Text(stringResource(R.string.foods_photo_take))
                        }
                        OutlinedButton(onClick = {
                            gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        }, enabled = !form.photoBusy) {
                            Icon(painterResource(R.drawable.ic_photo_library), contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(Spacing.small))
                            Text(stringResource(R.string.foods_photo_choose))
                        }
                        if (form.photoRef != null) {
                            TextButton(onClick = actions.onRemovePhoto, enabled = !form.photoBusy) {
                                Text(stringResource(R.string.foods_photo_remove))
                            }
                        }
                    }
                }
                if (form.problem == FoodEditProblem.PHOTO_FAILED) Problem(R.string.foods_photo_failed)

                OutlinedTextField(
                    value = form.name,
                    onValueChange = { actions.onField(FoodField.NAME, it) },
                    label = { Text(stringResource(R.string.quick_add_name)) },
                    singleLine = true,
                    isError = form.nameMissing || FoodField.NAME in form.errors || form.problem == FoodEditProblem.NAME_TAKEN,
                    supportingText = when {
                        form.nameMissing -> ({ Text(stringResource(R.string.foods_error_name)) })
                        form.problem == FoodEditProblem.NAME_TAKEN -> ({ Text(stringResource(R.string.foods_error_name_taken)) })
                        FoodField.NAME in form.errors -> ({ Text(stringResource(R.string.quick_add_error_name_long)) })
                        else -> null
                    },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
                    modifier = Modifier.fillMaxWidth(),
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(Spacing.small),
                    verticalArrangement = Arrangement.spacedBy(Spacing.small),
                ) {
                    Amount(form, FoodField.SERVING, form.serving, R.string.quick_add_serving, R.string.unit_g, actions)
                    Amount(form, FoodField.ENERGY, form.energy, R.string.quick_add_calories, R.string.unit_kcal, actions)
                    Amount(form, FoodField.PROTEIN, form.protein, R.string.macro_protein, R.string.unit_g, actions)
                    Amount(form, FoodField.CARBS, form.carbs, R.string.macro_carbs, R.string.unit_g, actions)
                    Amount(form, FoodField.FAT, form.fat, R.string.macro_fat, R.string.unit_g, actions)
                }
                Text(
                    stringResource(R.string.foods_edit_per_serving),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (form.problem == FoodEditProblem.NO_VALUES) Problem(R.string.quick_add_nothing_entered)
            }
        }
    }
}

@Composable
private fun Amount(form: FoodEditForm, field: FoodField, value: String, label: Int, unit: Int, actions: FoodEditActions) {
    val error = form.errors[field]
    OutlinedTextField(
        value = value,
        onValueChange = { actions.onField(field, it) },
        label = { Text(stringResource(label)) },
        suffix = { Text(stringResource(unit)) },
        singleLine = true,
        isError = error != null,
        supportingText = error?.let { e -> { Text(amountError(field, e)) } },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
        modifier = Modifier.width(AMOUNT_WIDTH),
    )
}

@Composable
private fun amountError(field: FoodField, error: FieldError): String = when (error) {
    FieldError.NOT_A_NUMBER -> stringResource(R.string.quick_add_error_number)
    FieldError.NEGATIVE -> stringResource(R.string.quick_add_error_negative)
    FieldError.TOO_HIGH -> stringResource(
        if (field ==
            FoodField.ENERGY
        ) {
            R.string.quick_add_error_energy_high
        } else {
            R.string.quick_add_error_grams_high
        },
    )
    FieldError.TOO_LONG -> stringResource(R.string.quick_add_error_name_long)
    FieldError.PORTION_RANGE -> stringResource(R.string.quick_add_error_portion)
}

@Composable
private fun Problem(text: Int) {
    Text(stringResource(text), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
}

private val PHOTO = 120.dp
private val AMOUNT_WIDTH = 160.dp
