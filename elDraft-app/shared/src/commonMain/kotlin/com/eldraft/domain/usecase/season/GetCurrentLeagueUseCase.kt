package com.eldraft.domain.usecase.season

import com.eldraft.domain.repository.LeagueRepository
import com.eldraft.domain.season.LeagueView

/** La liga del usuario lista para pintar: zonas por fila, faltante y celebración (ver [LeagueView.of]). */
class GetCurrentLeagueUseCase(
    private val repository: LeagueRepository,
) {
    @Throws(Exception::class)
    suspend operator fun invoke(): LeagueView = LeagueView.of(repository.current())
}
