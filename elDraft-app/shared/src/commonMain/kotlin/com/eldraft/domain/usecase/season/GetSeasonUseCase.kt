package com.eldraft.domain.usecase.season

import com.eldraft.data.models.Season
import com.eldraft.domain.repository.SeasonRepository

/** "Tu temporada": puntos, racha, franja de semanas y últimas líneas de puntos. */
class GetSeasonUseCase(
    private val repository: SeasonRepository,
) {
    @Throws(Exception::class)
    suspend operator fun invoke(): Season = repository.mySeason()
}
