package com.eldraft.android.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import com.eldraft.domain.profile.CromoTier

private val Context.settingsDataStore by preferencesDataStore(name = "eldraft_settings")

/**
 * Preferencias del dispositivo, no de la cuenta. Viven en su propio DataStore
 * ("eldraft_settings") y NO en el de [SessionManager] a propósito: `clear()` de la
 * sesión vacía ese archivo entero al cerrar sesión, y el interruptor de sonidos
 * tiene que sobrevivir a eso (es del teléfono, no de quien inició sesión).
 *
 * También guarda el último nivel del Cromo visto, con una clave por usuario
 * (`last_seen_cromo_tier_<userId>`): si dos personas usan el mismo teléfono, una
 * no hereda la celebración de la otra.
 */
class SettingsStore(private val context: Context) : TierSeenStore {

    private object Keys {
        val SOUNDS_ENABLED = booleanPreferencesKey("sounds_enabled")
        fun lastSeenTier(userId: String) = stringPreferencesKey("last_seen_cromo_tier_$userId")
    }

    /** "Sonidos y vibración" de la app. Encendido por defecto. */
    val soundsEnabled: Flow<Boolean> = context.settingsDataStore.data
        .map { it[Keys.SOUNDS_ENABLED] ?: true }
        .distinctUntilChanged()

    suspend fun setSoundsEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.SOUNDS_ENABLED] = enabled }
    }

    override suspend fun lastSeenTier(userId: String): CromoTier? {
        val stored = context.settingsDataStore.data.first()[Keys.lastSeenTier(userId)] ?: return null
        // Un valor desconocido (versión futura que renombró un nivel) cuenta como "nunca visto".
        return CromoTier.entries.firstOrNull { it.name == stored }
    }

    override suspend fun setLastSeenTier(userId: String, tier: CromoTier) {
        context.settingsDataStore.edit { it[Keys.lastSeenTier(userId)] = tier.name }
    }
}
