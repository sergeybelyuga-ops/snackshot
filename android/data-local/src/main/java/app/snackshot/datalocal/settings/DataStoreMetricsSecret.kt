package app.snackshot.datalocal.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import app.snackshot.domain.metrics.MetricsSecret
import java.security.SecureRandom
import javax.inject.Inject

/** 32 random bytes, created on first use and never sent; excluded from backup like all settings. */
class DataStoreMetricsSecret @Inject constructor(@SettingsStore private val settings: DataStore<Preferences>) : MetricsSecret {
    override suspend fun get(): String {
        var secret = ""
        settings.edit { prefs ->
            secret = prefs[KEY] ?: ByteArray(BYTES).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
            prefs[KEY] = secret
        }
        return secret
    }

    private companion object {
        val KEY = stringPreferencesKey("metrics_secret")
        const val BYTES = 32
    }
}
