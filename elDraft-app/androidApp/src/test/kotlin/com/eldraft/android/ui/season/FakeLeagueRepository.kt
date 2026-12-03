package com.eldraft.android.ui.season

import com.eldraft.data.models.LeagueCurrent
import com.eldraft.data.models.LeagueResult
import com.eldraft.domain.repository.LeagueRepository

/**
 * Repositorio de liga en memoria. Devuelve [current] (o falla con [failWith]) y
 * registra cada llamada a [markResultSeen] para comprobar que se avisa una sola vez.
 */
class FakeLeagueRepository(
    var current: LeagueCurrent = LeagueCurrent(status = "active", division = "bronze"),
    var failWith: Exception? = null,
    var markSeenFailWith: Exception? = null,
) : LeagueRepository {
    var loads = 0
    val markSeenCalls = mutableListOf<String>()

    override suspend fun current(): LeagueCurrent {
        loads++
        failWith?.let { throw it }
        return current
    }

    override suspend fun markResultSeen(weekStart: String) {
        markSeenCalls += weekStart
        markSeenFailWith?.let { throw it }
    }
}

/** Liga activa con un último resultado de [outcome] (promoted|demoted|stayed|void). */
fun leagueWithResult(
    outcome: String,
    seen: Boolean = false,
    weekStart: String = "2026-11-23",
) = LeagueCurrent(
    status = "active",
    division = "silver",
    lastResult = LeagueResult(
        weekStart = weekStart,
        outcome = outcome,
        divisionBefore = "bronze",
        divisionAfter = "silver",
        rank = 1,
        seen = seen,
    ),
)
