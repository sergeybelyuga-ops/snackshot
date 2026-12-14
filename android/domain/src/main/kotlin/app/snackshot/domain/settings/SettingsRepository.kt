package app.snackshot.domain.settings

import java.time.Duration
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.flow.Flow

enum class ThemePreference { SYSTEM, LIGHT, DARK }

/** How long processed meal photos are kept (S-16 Image retention policy, doc 02 §8.4). */
enum class ImageRetentionChoice(val keep: Duration) {
    DAYS_30(Duration.ofDays(30)),
    DAYS_365(Duration.ofDays(365)),

    /** Never deleted by the policy; only "Delete photos now" or deleting the meal removes one. */
    FOREVER(ChronoUnit.FOREVER.duration),

    /** The photo is deleted when the meal is saved; the meal keeps all its values. */
    NONE(Duration.ZERO),
    ;

    /** How long a photo is kept, or null when it is kept forever. */
    val keepOrNull: Duration? get() = keep.takeUnless { this == FOREVER }
}

/**
 * Local preferences from S-16 Settings.
 *
 * @property recognitionLanguage LogMeal language code (for example `eng`); null follows the device.
 * @property recognitionCountry ISO 3166-1 alpha-2 country (for example `RS`); null follows the device.
 */
data class AppSettings(
    val productMetricsEnabled: Boolean = true,
    val theme: ThemePreference = ThemePreference.SYSTEM,
    val recognitionLanguage: String? = null,
    val recognitionCountry: String? = null,
    val imageRetention: ImageRetentionChoice = ImageRetentionChoice.DAYS_365,
)

interface SettingsRepository {
    val settings: Flow<AppSettings>

    suspend fun setProductMetricsEnabled(enabled: Boolean)

    suspend fun setTheme(theme: ThemePreference)

    suspend fun setRecognitionLocale(language: String?, country: String?)

    suspend fun setImageRetention(choice: ImageRetentionChoice)
}

/**
 * "Delete all data" on this device (S-16, S-17): meals, photos, goals, settings, drafts, product
 * metrics and the stored AI access. Health Connect records stay in Health Connect.
 */
fun interface LocalDataEraser {
    suspend fun eraseAll()
}
