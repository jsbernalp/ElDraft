package com.eldraft.domain.usecase

import com.eldraft.core.network.eldraftJson
import com.eldraft.data.models.Season
import com.eldraft.data.models.SeasonStreak
import com.eldraft.domain.repository.SeasonRepository
import com.eldraft.domain.season.PointReason
import com.eldraft.domain.season.WeekMark
import com.eldraft.domain.usecase.season.GetSeasonUseCase
import com.eldraft.domain.usecase.season.MarkCardsSeenUseCase
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class FakeSeasonRepository(private val season: Season) : SeasonRepository {
    var calls = 0
    override suspend fun mySeason(): Season {
        calls++
        return season
    }

    val seen = mutableListOf<List<String>>()
    override suspend fun markCardsSeen(ids: List<String>) {
        seen += ids
    }
}

class SeasonUseCasesTest {

    @Test
    fun marcar_tarjetas_vistas_llama_al_repo_con_los_ids() = runTest {
        val repo = FakeSeasonRepository(Season())
        MarkCardsSeenUseCase(repo)(listOf("a", "b"))
        assertEquals(listOf(listOf("a", "b")), repo.seen)
    }

    @Test
    fun marcar_tarjetas_vistas_con_lista_vacia_no_llama_al_repo() = runTest {
        val repo = FakeSeasonRepository(Season())
        MarkCardsSeenUseCase(repo)(emptyList())
        assertTrue(repo.seen.isEmpty())
    }

    @Test
    fun delega_al_repo() = runTest {
        val repo = FakeSeasonRepository(Season(totalPoints = 70, streak = SeasonStreak(current = 1)))
        val season = GetSeasonUseCase(repo)()
        assertEquals(1, repo.calls)
        assertEquals(70, season.totalPoints)
        assertEquals(1, season.streak.current)
    }

    @Test
    fun temporada_completa_se_decodifica() {
        val json = """{"totalPoints":70,"weekPoints":70,"pendingPoints":30,"today":"2026-11-30",
            "weekStart":"2026-11-30","weekEnd":"2026-12-06","isoWeek":49,
            "streak":{"current":1,"best":1,"freezes":1,"maxFreezes":2,"weeksPerFreeze":4,"thisWeekPlayed":true},
            "weeks":[{"weekStart":"2026-10-12","isoWeek":42,"mark":"none"},
              {"weekStart":"2026-11-30","isoWeek":49,"mark":"current"}],
            "recentPoints":[{"convocatoryId":"c1","reason":"attendance","points":20,"matchDate":"2026-11-30",
              "awardedAt":"2026-11-30T17:51:14","format":"Fútbol 5"},
              {"convocatoryId":"c2","reason":"organized","points":15,"matchDate":"2026-11-29",
              "awardedAt":"2026-11-29T20:00:00","format":null}]}"""
        val season = eldraftJson.decodeFromString(Season.serializer(), json)
        assertEquals(30, season.pendingPoints)
        assertEquals("2026-12-06", season.weekEnd)
        assertTrue(season.streak.thisWeekPlayed)
        assertEquals(WeekMark.CURRENT, WeekMark.fromKey(season.weeks.last().mark))
        assertEquals(PointReason.ORGANIZED, PointReason.fromKey(season.recentPoints[1].reason))
        assertNull(season.recentPoints[1].format)
    }

    @Test
    fun temporada_sin_campos_opcionales_se_decodifica() {
        val season = eldraftJson.decodeFromString(Season.serializer(), "{}")
        assertEquals(0, season.totalPoints)
        assertEquals(0, season.streak.current)
        assertFalse(season.streak.thisWeekPlayed)
        assertTrue(season.weeks.isEmpty())
        assertTrue(season.recentPoints.isEmpty())
        assertNull(season.today)
    }

    @Test
    fun motivo_desconocido_cae_en_unknown() {
        val json = """{"recentPoints":[{"convocatoryId":"c1","reason":"mvp","points":5}],
            "weeks":[{"weekStart":"2026-11-30","mark":"lluvia"}]}"""
        val season = eldraftJson.decodeFromString(Season.serializer(), json)
        assertEquals(PointReason.UNKNOWN, PointReason.fromKey(season.recentPoints.single().reason))
        assertEquals(WeekMark.UNKNOWN, WeekMark.fromKey(season.weeks.single().mark))
    }
}
