package com.eldraft.domain.usecase.season

import com.eldraft.domain.repository.LeagueRepository

/** Marca como visto el resultado de la semana [weekStart] (yyyy-MM-dd) al cerrar el overlay. */
class MarkLeagueResultSeenUseCase(
    private val repository: LeagueRepository,
) {
    @Throws(Exception::class)
    suspend operator fun invoke(weekStart: String) {
        require(weekStart.isNotBlank()) { "weekStart vacío" }
        repository.markResultSeen(weekStart)
    }
}
