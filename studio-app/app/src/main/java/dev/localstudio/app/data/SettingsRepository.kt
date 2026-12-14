package dev.localstudio.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.localstudio.core.settings.SettingDefinition
import dev.localstudio.core.settings.Settings
import dev.localstudio.core.settings.SettingsSnapshot
import dev.localstudio.core.settings.ValidationResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.settingsStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/**
 * Persists settings as strings keyed by SettingDefinition.key. Decoding and
 * validation live in :core, so a corrupt value reads back as the default.
 */
class SettingsRepository(context: Context) {
    private val store = context.applicationContext.settingsStore

    val snapshot: Flow<SettingsSnapshot> = store.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { prefs ->
            SettingsSnapshot(prefs.asMap().entries.associate { (k, v) -> k.name to v.toString() })
        }

    /** Rejects invalid values instead of storing them. Returns the validation result. */
    suspend fun <T : Any> set(def: SettingDefinition<T>, value: T): ValidationResult {
        val result = def.validate(value)
        if (result is ValidationResult.Valid) {
            store.edit { it[stringPreferencesKey(def.key)] = def.encode(value) }
        }
        return result
    }

    suspend fun reset(def: SettingDefinition<*>) {
        store.edit { it.remove(stringPreferencesKey(def.key)) }
    }

    suspend fun resetAll() {
        store.edit { prefs -> Settings.all.forEach { prefs.remove(stringPreferencesKey(it.key)) } }
    }
}
