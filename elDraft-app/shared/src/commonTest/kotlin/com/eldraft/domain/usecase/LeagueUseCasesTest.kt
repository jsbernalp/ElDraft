package com.eldraft.domain.usecase

import com.eldraft.data.models.LeagueCurrent
import com.eldraft.data.models.LeagueStanding
import com.eldraft.domain.repository.LeagueRepository
import com.eldraft.domain.season.LeagueDivision
import com.eldraft.domain.season.StandingZone
import com.eldraft.domain.usecase.season.GetCurrentLeagueUseCase
import com.eldraft.domain.usecase.season.MarkLeagueResultSeenUseCase
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

private class FakeLeagueRepository(private val current: LeagueCurrent = LeagueCurrent()) : LeagueRepository {
    var calls = 0
    val seen = mutableListOf<String>()

    override suspend fun current(): LeagueCurrent {
        calls++
        return current
    }

    override suspend fun markResultSeen(weekStart: String) {
        seen += weekStart
    }
}

class LeagueUseCasesTest {

    @Test
    fun get_current_league_mapea_a_la_vista_con_zonas() = runTest {
        val repo = FakeLeagueRepository(
            LeagueCurrent(
                status = "active",
                division = "gold",
                today = "2026-12-13",
                weekEnd = "2026-12-13",
                minMembers = 3,
                promoteCount = 1,
                demoteCount = 1,
                standings = (1..3).map { LeagueStanding("p$it", "J$it", rank = it, points = 10 - it) },
            ),
        )
        val v = GetCurrentLeagueUseCase(repo)()
        assertEquals(1, repo.calls)
        assertEquals(LeagueDivision.GOLD, v.division)
        assertEquals(1, v.daysLeft)
        assertEquals(listOf(StandingZone.PROMOTION, StandingZone.SAFE, StandingZone.DEMOTION), v.rows.map { it.zone })
    }

    @Test
    fun mark_result_seen_con_week_start_vacio_falla_sin_llamar_repo() = runTest {
        val repo = FakeLeagueRepository()
        assertFailsWith<IllegalArgumentException> { MarkLeagueResultSeenUseCase(repo)("") }
        assertFailsWith<IllegalArgumentException> { MarkLeagueResultSeenUseCase(repo)("  ") }
        assertTrue(repo.seen.isEmpty())
    }

    @Test
    fun mark_result_seen_envia_la_semana() = runTest {
        val repo = FakeLeagueRepository()
        MarkLeagueResultSeenUseCase(repo)("2026-11-30")
        assertEquals(listOf("2026-11-30"), repo.seen)
    }
}
