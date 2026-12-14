package app.snackshot.ui.settings

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import androidx.annotation.StringRes
import app.snackshot.ui.R
import java.util.Locale

/** The languages of Snackshot's screens (S-16 App language). [tag] null follows the phone. */
enum class AppLanguage(val tag: String?, @StringRes val label: Int) {
    SYSTEM(null, R.string.settings_language_system),
    ENGLISH("en", R.string.language_english),
    RUSSIAN("ru", R.string.language_russian),
    SERBIAN_LATIN("sr-Latn", R.string.language_serbian_latin),
    ;

    companion object {
        /** The listed language for [locale], or null when Snackshot has none for it. */
        fun of(locale: Locale?): AppLanguage? = when {
            locale == null -> null
            locale.language == "ru" -> RUSSIAN
            locale.language == "sr" && locale.script == "Latn" -> SERBIAN_LATIN
            locale.language == "en" -> ENGLISH
            else -> null
        }
    }
}

/**
 * The per-app language. Android 13 and later keep it themselves ([LocaleManager], also shown in
 * the phone's Settings › Apps › App languages, from `locales_config.xml`) and recreate the screens.
 * Earlier versions keep it here and [wrap] applies it to the activity.
 */
object AppLanguages {
    private const val PREFS = "app_language"
    private const val KEY_TAG = "tag"

    fun current(context: Context): AppLanguage {
        val locale = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.getSystemService(LocaleManager::class.java)?.applicationLocales?.takeIf { !it.isEmpty }?.get(0)
        } else {
            storedTag(context)?.let(Locale::forLanguageTag)
        }
        return if (locale == null) AppLanguage.SYSTEM else AppLanguage.of(locale) ?: AppLanguage.SYSTEM
    }

    fun set(activity: Activity, language: AppLanguage) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            activity.getSystemService(LocaleManager::class.java)?.applicationLocales =
                language.tag?.let { LocaleList.forLanguageTags(it) } ?: LocaleList.getEmptyLocaleList()
        } else {
            activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_TAG, language.tag).apply()
            activity.recreate()
        }
    }

    /** Android 12 and earlier: [base] in the chosen language; unchanged when it follows the phone. */
    fun wrap(base: Context): Context {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return base
        val locale = storedTag(base)?.let(Locale::forLanguageTag) ?: return base
        Locale.setDefault(locale)
        val config = Configuration(base.resources.configuration).apply { setLocales(LocaleList(locale)) }
        return base.createConfigurationContext(config)
    }

    private fun storedTag(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_TAG, null)?.takeIf { it.isNotBlank() }
}
