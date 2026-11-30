package com.eldraft.android.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore by preferencesDataStore(name = "eldraft_settings")

/**
 * Preferencias del dispositivo, no de la cuenta. Viven en su propio DataStore
 * ("eldraft_settings") y NO en el de [SessionManager] a propósito: `clear()` de la
 * sesión vacía ese archivo entero al cerrar sesión, y el interruptor de sonidos
 * tiene que sobrevivir a eso (es del teléfono, no de quien inició sesión).
 */
class SettingsStore(private val context: Context) {

    private object Keys {
        val SOUNDS_ENABLED = booleanPreferencesKey("sounds_enabled")
    }

    /** "Sonidos y vibración" de la app. Encendido por defecto. */
    val soundsEnabled: Flow<Boolean> = context.settingsDataStore.data
        .map { it[Keys.SOUNDS_ENABLED] ?: true }
        .distinctUntilChanged()

    suspend fun setSoundsEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.SOUNDS_ENABLED] = enabled }
    }
}
