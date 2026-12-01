package com.eldraft.android.ui.season

import com.eldraft.android.MainDispatcherRule
import com.eldraft.core.network.ApiException
import com.eldraft.data.models.Season
import com.eldraft.data.models.SeasonStreak
import com.eldraft.domain.repository.SeasonRepository
import com.eldraft.domain.season.StreakStatus
import com.eldraft.domain.usecase.season.GetSeasonUseCase
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class FakeSeasonRepository(
    private val season: Season? = null,
    private val failWith: Exception? = null,
) : SeasonRepository {
    override suspend fun mySeason(): Season {
        failWith?.let { throw it }
        return season ?: error("sin temporada")
    }
}

class SeasonViewModelTest {

    private val main = MainDispatcherRule()

    @BeforeTest fun setUp() = main.start()
    @AfterTest fun tearDown() = main.stop()

    private fun temporada() = Season(
        totalPoints = 120,
        weekPoints = 30,
        pendingPoints = 0,
        today = "2026-11-27",
        weekStart = "2026-11-23",
        weekEnd = "2026-11-29",
        isoWeek = 48,
        streak = SeasonStreak(current = 3, best = 5, freezes = 1, maxFreezes = 2, weeksPerFreeze = 4, thisWeekPlayed = true),
    )

    @Test
    fun mientras_carga_isLoading() = runTest {
        val vm = SeasonViewModel(GetSeasonUseCase(FakeSeasonRepository(season = temporada())))

        vm.load()

        assertTrue(vm.state.value.isLoading)
        assertNull(vm.state.value.season)
    }

    @Test
    fun load_publica_temporada_y_vista_de_racha() = runTest {
        val vm = SeasonViewModel(GetSeasonUseCase(FakeSeasonRepository(season = temporada())))

        vm.load()
        advanceUntilIdle()

        val s = vm.state.value
        assertFalse(s.isLoading)
        assertNull(s.error)
        assertEquals(120, s.season?.totalPoints)
        // Ya jugó esta semana: la racha visible suma la semana en curso.
        assertEquals(4, s.streak?.streak)
        assertEquals(StreakStatus.SECURED, s.streak?.status)
        // Viernes 27 → domingo 29: quedan 3 días contando hoy.
        assertEquals(3, s.streak?.daysLeft)
    }

    @Test
    fun error_muestra_el_mensaje_del_servidor() = runTest {
        val repo = FakeSeasonRepository(
            failWith = ApiException(status = 500, body = """{"code":"INTERNAL","message":"La temporada no está disponible"}"""),
        )
        val vm = SeasonViewModel(GetSeasonUseCase(repo))

        vm.load()
        advanceUntilIdle()

        val s = vm.state.value
        assertEquals("La temporada no está disponible", s.error)
        assertFalse(s.isLoading)
        assertNull(s.streak)
    }
}
