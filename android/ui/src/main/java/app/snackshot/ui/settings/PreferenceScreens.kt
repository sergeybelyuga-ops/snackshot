package app.snackshot.ui.settings

import android.text.format.Formatter
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.snackshot.domain.access.LogMealLocale
import app.snackshot.domain.settings.ImageRetentionChoice
import app.snackshot.domain.settings.ThemePreference
import app.snackshot.ui.R
import app.snackshot.ui.theme.Size
import app.snackshot.ui.theme.Spacing
import java.util.Locale

/** One choice of a single-choice list: the whole row selects, announced as a radio button. */
@Composable
internal fun ChoiceRow(title: String, selected: Boolean, shape: Shape, onClick: () -> Unit, support: String? = null) {
    ListRow(
        title = title,
        support = support,
        shape = shape,
        modifier = Modifier.selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
        leading = { RadioButton(selected = selected, onClick = null) },
    )
}

// ---------------------------------------------------------------- Theme

@Composable
fun ThemeScreenRoute(viewModel: PreferencesViewModel, onBack: () -> Unit) {
    val settings by viewModel.state.collectAsStateWithLifecycle()
    val current = settings?.theme
    SettingsPage(title = stringResource(R.string.settings_theme_title), onBack = onBack) {
        val choices = ThemePreference.entries
        ListGroup(count = choices.size) { i, shape ->
            val choice = choices[i]
            ChoiceRow(
                title = stringResource(themeName(choice)),
                support = if (choice == ThemePreference.SYSTEM) stringResource(R.string.settings_theme_system_support) else null,
                selected = choice == current,
                shape = shape,
                onClick = { viewModel.setTheme(choice) },
            )
        }
    }
}

internal fun themeName(theme: ThemePreference) = when (theme) {
    ThemePreference.SYSTEM -> R.string.settings_theme_system
    ThemePreference.LIGHT -> R.string.settings_theme_light
    ThemePreference.DARK -> R.string.settings_theme_dark
}

// ---------------------------------------------------------------- App language

@Composable
fun AppLanguageScreenRoute(onBack: () -> Unit) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val current = remember(context) { AppLanguages.current(context) }
    SettingsPage(title = stringResource(R.string.settings_language_title), onBack = onBack) {
        IntroText(stringResource(R.string.settings_language_intro))
        val choices = AppLanguage.entries
        ListGroup(count = choices.size) { i, shape ->
            val choice = choices[i]
            ChoiceRow(
                title = stringResource(choice.label),
                support = if (choice == AppLanguage.SYSTEM) stringResource(R.string.settings_language_system_support) else null,
                selected = choice == current,
                shape = shape,
                onClick = { if (choice != current) activity?.let { AppLanguages.set(it, choice) } },
            )
        }
    }
}

// ---------------------------------------------------------------- Image retention

@Composable
fun RetentionScreenRoute(viewModel: PreferencesViewModel, onBack: () -> Unit) {
    val settings by viewModel.state.collectAsStateWithLifecycle()
    val current = settings?.imageRetention
    val usage by viewModel.photoUsage.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf<ImageRetentionChoice?>(null) }
    var confirmDeleteNow by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { viewModel.refreshPhotoUsage() }
    SettingsPage(title = stringResource(R.string.settings_retention_title), onBack = onBack) {
        IntroText(stringResource(R.string.settings_retention_intro))
        val choices = listOf(
            ImageRetentionChoice.DAYS_30,
            ImageRetentionChoice.DAYS_365,
            ImageRetentionChoice.FOREVER,
            ImageRetentionChoice.NONE,
        )
        ListGroup(count = choices.size) { i, shape ->
            val choice = choices[i]
            ChoiceRow(
                title = stringResource(retentionName(choice)),
                support = stringResource(retentionSupport(choice)),
                selected = choice == current,
                shape = shape,
                // A shorter policy deletes photos at once, so it asks first (S-17).
                onClick = {
                    if (current != null && choice.keep < current.keep) confirm = choice else viewModel.setRetention(choice)
                },
            )
        }
        Footnote(R.drawable.ic_info, stringResource(R.string.settings_retention_note))
        SectionLabel(stringResource(R.string.settings_photos_storage))
        ListGroup(count = 1) { _, shape ->
            ListRow(
                title = usage?.let { photoCount(it.photos) } ?: stringResource(R.string.settings_photos_measuring),
                support = usage?.let {
                    stringResource(R.string.settings_photos_size, Formatter.formatShortFileSize(LocalContext.current, it.bytes))
                },
                shape = shape,
                leading = { RowIcon(R.drawable.ic_photo_library) },
            )
        }
        OutlinedButton(
            onClick = { confirmDeleteNow = true },
            enabled = (usage?.photos ?: 0) > 0,
            modifier = Modifier.fillMaxWidth().heightIn(min = Size.minTouchTarget),
        ) { Text(stringResource(R.string.settings_photos_delete_now)) }
    }
    if (confirmDeleteNow) {
        AlertDialog(
            onDismissRequest = { confirmDeleteNow = false },
            title = { Text(stringResource(R.string.settings_photos_delete_now_title)) },
            text = { Text(stringResource(R.string.settings_photos_delete_now_text)) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deletePhotosNow()
                    confirmDeleteNow = false
                }) { Text(stringResource(R.string.settings_retention_confirm_action), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDeleteNow = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
    confirm?.let { choice ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(stringResource(R.string.settings_retention_confirm_title)) },
            text = {
                Text(
                    stringResource(
                        when (choice) {
                            ImageRetentionChoice.NONE -> R.string.settings_retention_confirm_none
                            ImageRetentionChoice.DAYS_365 -> R.string.settings_retention_confirm_365
                            else -> R.string.settings_retention_confirm_30
                        },
                    ),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.setRetention(choice)
                    confirm = null
                }) { Text(stringResource(R.string.settings_retention_confirm_action)) }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

internal fun retentionName(choice: ImageRetentionChoice) = when (choice) {
    ImageRetentionChoice.DAYS_30 -> R.string.settings_retention_30
    ImageRetentionChoice.DAYS_365 -> R.string.settings_retention_365
    ImageRetentionChoice.FOREVER -> R.string.settings_retention_forever
    ImageRetentionChoice.NONE -> R.string.settings_retention_none
}

private fun retentionSupport(choice: ImageRetentionChoice) = when (choice) {
    ImageRetentionChoice.DAYS_30 -> R.string.settings_retention_30_support
    ImageRetentionChoice.DAYS_365 -> R.string.settings_retention_365_support
    ImageRetentionChoice.FOREVER -> R.string.settings_retention_forever_support
    ImageRetentionChoice.NONE -> R.string.settings_retention_none_support
}

@Composable
private fun photoCount(photos: Int) = pluralStringResource(R.plurals.settings_photos_count, photos, photos)

// ---------------------------------------------------------------- Recognition language and country

/** Display name of a LogMeal language code in the user's language, for example "Spanish". */
internal fun languageName(code: String): String = LogMealLocale.isoLanguage(code)?.let {
    Locale.forLanguageTag(it).getDisplayLanguage(Locale.getDefault()).replaceFirstChar { c -> c.titlecase() }
}
    ?: code

internal fun countryName(code: String): String = Locale.Builder().setRegion(code).build().getDisplayCountry(Locale.getDefault()).ifBlank {
    code
}

@Composable
fun RecognitionLocaleScreenRoute(viewModel: PreferencesViewModel, onBack: () -> Unit) {
    val settings by viewModel.state.collectAsStateWithLifecycle()
    val effective by viewModel.effectiveLocale.collectAsStateWithLifecycle()
    val sync by viewModel.localeSync.collectAsStateWithLifecycle()
    val s = settings ?: return
    var pickCountry by rememberSaveable { mutableStateOf(false) }

    SettingsPage(title = stringResource(R.string.settings_locale_title), onBack = onBack) {
        IntroText(stringResource(R.string.settings_locale_intro))
        when (sync) {
            LocaleSync.SAVING -> Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.medium),
            ) {
                CircularProgressIndicator(Modifier.padding(2.dp).heightIn(max = 20.dp), strokeWidth = 2.dp)
                Text(stringResource(R.string.settings_locale_saving), style = MaterialTheme.typography.bodyMedium)
            }
            LocaleSync.FAILED -> Column {
                Text(
                    stringResource(R.string.settings_locale_failed),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
                TextButton(onClick = viewModel::retryLocale, modifier = Modifier.heightIn(min = Size.minTouchTarget)) {
                    Text(stringResource(R.string.hc_try_again))
                }
            }
            LocaleSync.IDLE -> Unit
        }

        SectionLabel(stringResource(R.string.settings_locale_country))
        ListGroup(count = 1) { _, shape ->
            ListRow(
                title = s.recognitionCountry?.let { countryName(it) } ?: stringResource(R.string.settings_locale_follow_phone),
                support = if (s.recognitionCountry ==
                    null
                ) {
                    effective?.let { stringResource(R.string.settings_locale_now, countryName(it.country)) }
                } else {
                    null
                },
                shape = shape,
                onClick = { pickCountry = true },
                trailing = { Chevron() },
            )
        }

        SectionLabel(stringResource(R.string.settings_locale_language))
        val languages = listOf<String?>(null) + LogMealLocale.supportedLanguages.sortedBy { languageName(it) }
        ListGroup(count = languages.size) { i, shape ->
            val code = languages[i]
            ChoiceRow(
                title = code?.let { languageName(it) } ?: stringResource(R.string.settings_locale_follow_phone),
                support = if (code ==
                    null
                ) {
                    effective?.let { stringResource(R.string.settings_locale_now, languageName(it.language)) }
                } else {
                    null
                },
                selected = s.recognitionLanguage == code,
                shape = shape,
                onClick = { viewModel.setLocale(code, s.recognitionCountry) },
            )
        }
    }
    if (pickCountry) {
        CountryDialog(
            selected = s.recognitionCountry,
            onPick = { country ->
                pickCountry = false
                viewModel.setLocale(s.recognitionLanguage, country)
            },
            onDismiss = { pickCountry = false },
        )
    }
}

@Composable
private fun CountryDialog(selected: String?, onPick: (String?) -> Unit, onDismiss: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val all = remember { Locale.getISOCountries().map { it to countryName(it) }.sortedBy { it.second } }
    val shown = all.filter { (code, name) ->
        query.isBlank() ||
            name.contains(query.trim(), ignoreCase = true) ||
            code.equals(query.trim(), ignoreCase = true)
    }
    val follow = stringResource(R.string.settings_locale_follow_phone)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_locale_country)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.small)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text(stringResource(R.string.settings_locale_search)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    if (query.isBlank()) item { CountryRow(follow, selected == null) { onPick(null) } }
                    items(shown, key = { it.first }) { (code, name) -> CountryRow(name, selected == code) { onPick(code) } }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun CountryRow(name: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Size.minTouchTarget)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.medium),
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(name, style = MaterialTheme.typography.bodyLarge)
    }
}

// ---------------------------------------------------------------- Delete all data (S-17)

@Composable
fun DeleteAllDialog(state: DeleteState, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val deleting = state == DeleteState.DELETING
    AlertDialog(
        onDismissRequest = { if (!deleting) onDismiss() },
        title = { Text(stringResource(R.string.settings_delete_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.medium)) {
                Text(stringResource(R.string.settings_delete_text))
                if (state == DeleteState.FAILED) {
                    Text(stringResource(R.string.settings_delete_failed), color = MaterialTheme.colorScheme.error)
                }
                if (deleting) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.medium)) {
                        CircularProgressIndicator(Modifier.heightIn(max = 20.dp), strokeWidth = 2.dp)
                        Text(stringResource(R.string.settings_delete_working))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = !deleting) {
                Text(
                    stringResource(if (state == DeleteState.FAILED) R.string.hc_try_again else R.string.settings_delete_action),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !deleting) { Text(stringResource(R.string.action_cancel)) } },
    )
}
