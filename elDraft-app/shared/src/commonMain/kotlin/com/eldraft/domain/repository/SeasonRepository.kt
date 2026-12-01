package com.eldraft.domain.repository

import com.eldraft.data.models.Season

/** Puntos de confianza y racha semanal ("Tu temporada"). */
interface SeasonRepository {

    /** Temporada del usuario autenticado. */
    @Throws(Exception::class)
    suspend fun mySeason(): Season
}
