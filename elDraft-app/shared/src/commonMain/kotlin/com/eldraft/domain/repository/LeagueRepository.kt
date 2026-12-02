package com.eldraft.domain.repository

import com.eldraft.data.models.LeagueCurrent

/** Liga del usuario autenticado (capa 3d). */
interface LeagueRepository {

    /** Estado, clasificación y último resultado de la liga de quien llama. */
    @Throws(Exception::class)
    suspend fun current(): LeagueCurrent

    /** Marca como visto el resultado de la semana [weekStart] (yyyy-MM-dd). */
    @Throws(Exception::class)
    suspend fun markResultSeen(weekStart: String)
}
