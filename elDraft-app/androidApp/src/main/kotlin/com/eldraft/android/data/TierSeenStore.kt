package com.eldraft.android.data

import com.eldraft.domain.profile.CromoTier

/**
 * Último nivel del Cromo que vio cada usuario en este teléfono, para celebrar la
 * subida una sola vez. Interfaz para que el ViewModel se pruebe sin DataStore;
 * la implementación es [SettingsStore].
 */
interface TierSeenStore {
    /** Null si este usuario nunca vio su Cromo aquí (la primera vez no se celebra). */
    suspend fun lastSeenTier(userId: String): CromoTier?

    suspend fun setLastSeenTier(userId: String, tier: CromoTier)
}
