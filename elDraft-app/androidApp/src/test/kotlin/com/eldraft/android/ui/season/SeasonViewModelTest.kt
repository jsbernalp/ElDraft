package com.eldraft.android.ui.season

import com.eldraft.android.MainDispatcherRule
import com.eldraft.core.network.ApiException
import com.eldraft.data.models.Badge
import com.eldraft.data.models.PlayerCard
import com.eldraft.data.models.Quest
import com.eldraft.data.models.Season
import com.eldraft.data.models.SeasonDiscipline
import com.eldraft.data.models.SeasonLeague
import com.eldraft.data.models.SeasonStreak
import com.eldraft.domain.repository.SeasonRepository
import com.eldraft.domain.season.BadgeCelebrations
import com.eldraft.domain.season.BadgeKey
import com.eldraft.domain.season.CardColor
import com.eldraft.domain.season.CardReason
import com.eldraft.domain.season.LeagueStatus
import com.eldraft.domain.season.QuestKey
import com.eldraft.domain.season.QuestTier
import com.eldraft.domain.season.StreakStatus
import com.eldraft.domain.usecase.season.GetBadgesUseCase
import com.eldraft.domain.usecase.season.GetSeasonUseCase
import com.eldraft.domain.usecase.season.MarkCardsSeenUseCase
import kotlinx.coroutines.test.TestScope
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
    var season: Season? = null,
    var failWith: Exception? = null,
    var markCardsSeenFailWith: Exception? = null,
) : SeasonRepository {
    val markCardsSeenCalls = mutableListOf<List<String>>()

    override suspend fun mySeason(): Season {
        failWith?.let { throw it }
        return season ?: error("sin temporada")
    }

    override suspend fun markCardsSeen(ids: List<String>) {
        markCardsSeenCalls += ids
        markCardsSeenFailWith?.let { throw it }
    }
}

class SeasonViewModelTest {

    private val main = MainDispatcherRule()

    @BeforeTest fun setUp() = main.start()
    @AfterTest fun tearDown() = main.stop()

    private fun TestScope.seasonVm(
        repo: FakeSeasonRepository,
        celebrations: BadgeCelebrations = celebrationsOver(FakeBadgeRepository()),
    ) = SeasonViewModel(GetSeasonUseCase(repo), celebrations, MarkCardsSeenUseCase(repo))

    private fun temporada(
        quests: List<Quest> = emptyList(),
        badgesEarned: Int = 0,
        badgesTotal: Int = 9,
        unseen: List<String> = emptyList(),
        discipline: SeasonDiscipline? = null,
        league: SeasonLeague? = null,
    ) = Season(
        totalPoints = 120,
        weekPoints = 30,
        pendingPoints = 0,
        today = "2026-11-27",
        weekStart = "2026-11-23",
        weekEnd = "2026-11-29",
        isoWeek = 48,
        streak = SeasonStreak(current = 3, best = 5, freezes = 1, maxFreezes = 2, weeksPerFreeze = 4, thisWeekPlayed = true),
        quests = quests,
        badgesEarned = badgesEarned,
        badgesTotal = badgesTotal,
        unseenBadges = unseen,
        discipline = discipline,
        league = league,
    )

    @Test
    fun mientras_carga_isLoading() = runTest {
        val vm = seasonVm(FakeSeasonRepository(season = temporada()))

        vm.load()

        assertTrue(vm.state.value.isLoading)
        assertNull(vm.state.value.season)
    }

    @Test
    fun load_publica_temporada_y_vista_de_racha() = runTest {
        val vm = seasonVm(FakeSeasonRepository(season = temporada()))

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
        val vm = seasonVm(repo)

        vm.load()
        advanceUntilIdle()

        val s = vm.state.value
        assertEquals("La temporada no está disponible", s.error)
        assertFalse(s.isLoading)
        assertNull(s.streak)
    }

    // -----------------------------------------------------------------------
    // Retos e insignias (capa 3b)
    // -----------------------------------------------------------------------

    @Test
    fun load_publica_retos_e_insignias_desde_shared() = runTest {
        val season = temporada(
            quests = listOf(
                Quest("hard", "fair_play_2", 2, 1, 15, null),
                Quest("easy", "early_1", 1, 1, 5, "2026-11-25T18:50:00"),
                Quest("medium", "play_2", 2, 1, 10, null),
            ),
            badgesEarned = 2,
        )
        val vm = seasonVm(FakeSeasonRepository(season = season))

        vm.load()
        advanceUntilIdle()

        val q = vm.state.value.quests
        // Fácil → medio → difícil, aunque el backend los mande en otro orden.
        assertEquals(listOf(QuestTier.EASY, QuestTier.MEDIUM, QuestTier.HARD), q?.quests?.map { it.tier })
        assertEquals(QuestKey.EARLY_1, q?.quests?.first()?.key)
        assertEquals(5, q?.earnedPoints)
        assertEquals(30, q?.totalPoints)
        assertEquals(3, q?.daysLeft)
        assertEquals(2, vm.state.value.badges?.earned)
        assertEquals(9, vm.state.value.badges?.total)
        assertTrue(vm.state.value.celebration.isEmpty())
    }

    @Test
    fun sin_retos_no_hay_tarjeta() = runTest {
        val vm = seasonVm(FakeSeasonRepository(season = temporada()))

        vm.load()
        advanceUntilIdle()

        assertNull(vm.state.value.quests)
    }

    @Test
    fun sin_datos_de_insignias_no_hay_fila_ni_celebracion() = runTest {
        // Backend anterior a las insignias: no manda el total (llega 0) aunque
        // hubiera claves sin ver; ni fila "Insignias N/9" ni celebración.
        val badges = FakeBadgeRepository()
        val repo = FakeSeasonRepository(season = temporada(badgesTotal = 0, unseen = listOf("debut")))
        val vm = seasonVm(repo, celebrationsOver(badges))

        vm.load()
        advanceUntilIdle()

        assertNull(vm.state.value.badges)
        assertTrue(vm.state.value.celebration.isEmpty())
        assertNull(vm.state.value.error)
        vm.dismissCelebration()
        advanceUntilIdle()
        assertTrue(badges.markSeenCalls.isEmpty())
    }

    @Test
    fun insignias_sin_ver_se_celebran_y_al_cerrar_se_marcan_una_sola_vez() = runTest {
        val badges = FakeBadgeRepository()
        val repo = FakeSeasonRepository(season = temporada(badgesEarned = 2, unseen = listOf("debut", "salvavidas", "nueva_del_futuro")))
        val vm = seasonVm(repo, celebrationsOver(badges))

        vm.load()
        advanceUntilIdle()
        // Las desconocidas no se celebran (no hay nombre ni ícono que mostrar).
        assertEquals(listOf(BadgeKey.DEBUT, BadgeKey.SALVAVIDAS), vm.state.value.celebration)

        vm.dismissCelebration()
        vm.dismissCelebration()
        advanceUntilIdle()

        assertTrue(vm.state.value.celebration.isEmpty())
        assertEquals(listOf(listOf("debut", "salvavidas")), badges.markSeenCalls)
    }

    @Test
    fun una_insignia_celebrada_no_vuelve_aunque_la_recarga_llegue_antes_del_visto() = runTest {
        val badges = FakeBadgeRepository()
        val celebrations = celebrationsOver(badges)
        // El backend todavía la reporta sin ver (el aviso no ha llegado o falló).
        val repo = FakeSeasonRepository(season = temporada(badgesEarned = 1, unseen = listOf("debut")))
        val perfil = seasonVm(repo, celebrations)

        perfil.load()
        advanceUntilIdle()
        perfil.dismissCelebration()
        perfil.load()
        advanceUntilIdle()
        assertTrue(perfil.state.value.celebration.isEmpty())

        // Otra pantalla (Tu temporada) con la misma cola: tampoco la repite.
        val temporada = seasonVm(repo, celebrations)
        temporada.load()
        advanceUntilIdle()
        assertTrue(temporada.state.value.celebration.isEmpty())
        assertEquals(1, badges.markSeenCalls.size)
    }

    @Test
    fun lo_que_celebra_y_cierra_otra_pantalla_deja_de_estar_pendiente_aqui() = runTest {
        val badges = FakeBadgeRepository()
        val celebrations = celebrationsOver(badges)
        val repo = FakeSeasonRepository(season = temporada(badgesEarned = 1, unseen = listOf("debut")))
        // Las dos cargaron Debut antes de que ninguna la cerrara.
        val perfil = seasonVm(repo, celebrations)
        val temporada = seasonVm(repo, celebrations)
        perfil.load()
        temporada.load()
        advanceUntilIdle()
        assertEquals(listOf(BadgeKey.DEBUT), perfil.state.value.celebration)
        assertEquals(listOf(BadgeKey.DEBUT), temporada.state.value.celebration)

        temporada.dismissCelebration()
        advanceUntilIdle()

        // Al volver al Perfil la celebración ya no está, ni tras recargar.
        assertTrue(perfil.state.value.celebration.isEmpty())
        perfil.load()
        advanceUntilIdle()
        assertTrue(perfil.state.value.celebration.isEmpty())
        assertEquals(listOf(listOf("debut")), badges.markSeenCalls)
    }

    @Test
    fun el_perfil_no_repite_lo_que_insignias_celebro_mientras_el_cargaba() = runTest {
        val badges = FakeBadgeRepository(
            badges = listOf(Badge("debut", 1, 1, earned = true, earnedAt = "2026-12-01T10:00:00", seen = false)),
        )
        val celebrations = celebrationsOver(badges)
        val perfil = seasonVm(FakeSeasonRepository(season = temporada(badgesEarned = 1, unseen = listOf("debut"))), celebrations)
        val insignias = BadgesViewModel(GetBadgesUseCase(badges), celebrations)

        // El Perfil lanza su carga y, antes de que responda, se abre Insignias.
        perfil.load()
        insignias.load()
        advanceUntilIdle()
        assertEquals(listOf(BadgeKey.DEBUT), insignias.state.value.celebration)

        insignias.dismissCelebration()
        advanceUntilIdle()

        assertTrue(perfil.state.value.celebration.isEmpty())
        assertEquals(1, badges.markSeenCalls.size)
    }

    @Test
    fun recargar_con_la_celebracion_abierta_no_la_reemplaza() = runTest {
        val repo = FakeSeasonRepository(season = temporada(badgesEarned = 1, unseen = listOf("debut")))
        val vm = seasonVm(repo)

        vm.load()
        advanceUntilIdle()
        repo.season = temporada(badgesEarned = 2, unseen = listOf("debut", "muro"))
        vm.load()
        advanceUntilIdle()

        assertEquals(listOf(BadgeKey.DEBUT), vm.state.value.celebration)
    }

    @Test
    fun si_falla_el_visto_no_hay_error_en_pantalla() = runTest {
        val badges = FakeBadgeRepository(markSeenFailWith = ApiException(status = 500, body = ""))
        val vm = seasonVm(FakeSeasonRepository(season = temporada(badgesEarned = 1, unseen = listOf("debut"))), celebrationsOver(badges))

        vm.load()
        advanceUntilIdle()
        vm.dismissCelebration()
        advanceUntilIdle()

        assertNull(vm.state.value.error)
        assertTrue(vm.state.value.celebration.isEmpty())
        assertEquals(1, badges.markSeenCalls.size)
    }

    // -----------------------------------------------------------------------
    // Disciplina: tarjetas (capa 3c)
    // -----------------------------------------------------------------------

    @Test
    fun load_publica_la_disciplina_desde_shared() = runTest {
        val discipline = SeasonDiscipline(
            cards = listOf(
                PlayerCard(id = "k1", color = "yellow", reason = "late_withdraw", format = "Fútbol 5",
                    matchScheduledAt = "2026-12-12T19:00:00", progress = 1, goal = 3, seen = true),
                PlayerCard(id = "k2", color = "red", reason = "no_show", progress = 0, goal = 5, seen = false),
            ),
        )
        val vm = seasonVm(FakeSeasonRepository(season = temporada(discipline = discipline)))

        vm.load()
        advanceUntilIdle()

        val d = vm.state.value.discipline
        assertEquals(listOf("k1", "k2"), d?.cards?.map { it.id })
        assertEquals(CardColor.YELLOW, d?.cards?.first()?.color)
        assertEquals(CardReason.LATE_WITHDRAW, d?.cards?.first()?.reason)
        assertEquals("2026-12-12", d?.cards?.first()?.matchDate)
        assertEquals(2, d?.cards?.first()?.remaining)
        assertFalse(d!!.isEmpty)
    }

    @Test
    fun sin_tarjetas_la_disciplina_queda_vacia_pero_visible() = runTest {
        val vm = seasonVm(FakeSeasonRepository(season = temporada(discipline = SeasonDiscipline())))

        vm.load()
        advanceUntilIdle()

        assertTrue(vm.state.value.discipline?.isEmpty == true)
    }

    @Test
    fun backend_viejo_sin_disciplina_no_hay_seccion() = runTest {
        val vm = seasonVm(FakeSeasonRepository(season = temporada(discipline = null)))

        vm.load()
        advanceUntilIdle()

        assertNull(vm.state.value.discipline)
        assertNull(vm.state.value.error)
        assertTrue(vm.state.value.season != null)
    }

    @Test
    fun backend_viejo_sin_liga_no_hay_tarjeta() = runTest {
        val vm = seasonVm(FakeSeasonRepository(season = temporada(league = null)))

        vm.load()
        advanceUntilIdle()

        assertNull(vm.state.value.league)
        assertNull(vm.state.value.error)
        assertTrue(vm.state.value.season != null)
    }

    @Test
    fun con_liga_publica_el_resumen_desde_shared() = runTest {
        val liga = SeasonLeague(division = "gold", status = "active", rank = 2, members = 18)
        val vm = seasonVm(FakeSeasonRepository(season = temporada(league = liga)))

        vm.load()
        advanceUntilIdle()

        val summary = vm.state.value.league
        assertTrue(summary != null)
        assertEquals(LeagueStatus.ACTIVE, summary.status)
        assertEquals(2, summary.rank)
        assertEquals(18, summary.members)
    }

    // -----------------------------------------------------------------------
    // Aviso de tarjeta nueva (la mascota brava del Perfil)
    // -----------------------------------------------------------------------

    private fun tarjetas(vararg cards: PlayerCard) = temporada(discipline = SeasonDiscipline(cards = cards.toList()))

    private fun amarilla(id: String, seen: Boolean = false) =
        PlayerCard(id = id, color = "yellow", reason = "late_withdraw", progress = 0, goal = 3, seen = seen)

    private fun roja(id: String, seen: Boolean = false) =
        PlayerCard(id = id, color = "red", reason = "no_show", progress = 0, goal = 5, seen = seen)

    @Test
    fun tarjetas_sin_ver_publican_un_solo_aviso_con_todas() = runTest {
        val vm = seasonVm(FakeSeasonRepository(season = tarjetas(amarilla("k1"), roja("k2"), amarilla("k3", seen = true))))

        vm.load()
        advanceUntilIdle()

        val notice = vm.state.value.cardNotice
        // Gana la roja; el aviso cubre las dos sin ver, no la que ya se vio.
        assertEquals(CardColor.RED, notice?.color)
        assertEquals(CardReason.NO_SHOW, notice?.reason)
        assertEquals(listOf("k1", "k2"), notice?.ids)
    }

    @Test
    fun tarjetas_ya_vistas_no_avisan() = runTest {
        val vm = seasonVm(FakeSeasonRepository(season = tarjetas(amarilla("k1", seen = true), roja("k2", seen = true))))

        vm.load()
        advanceUntilIdle()

        assertNull(vm.state.value.cardNotice)
        assertEquals(2, vm.state.value.discipline?.cards?.size)
    }

    @Test
    fun cerrar_el_aviso_marca_vistas_todas_una_sola_vez() = runTest {
        val repo = FakeSeasonRepository(season = tarjetas(amarilla("k1"), roja("k2")))
        val vm = seasonVm(repo)

        vm.load()
        advanceUntilIdle()
        vm.dismissCardNotice()
        vm.dismissCardNotice()
        advanceUntilIdle()

        assertNull(vm.state.value.cardNotice)
        assertEquals(listOf(listOf("k1", "k2")), repo.markCardsSeenCalls)
    }

    @Test
    fun recargar_antes_de_que_el_backend_registre_el_visto_no_repite_el_aviso() = runTest {
        // El backend sigue reportándolas sin ver (el visto aún no llega).
        val repo = FakeSeasonRepository(season = tarjetas(amarilla("k1")))
        val vm = seasonVm(repo)

        vm.load()
        advanceUntilIdle()
        vm.dismissCardNotice()
        vm.load()
        advanceUntilIdle()

        assertNull(vm.state.value.cardNotice)
        assertEquals(1, repo.markCardsSeenCalls.size)
    }

    @Test
    fun una_tarjeta_nueva_despues_de_cerrar_si_avisa() = runTest {
        val repo = FakeSeasonRepository(season = tarjetas(amarilla("k1")))
        val vm = seasonVm(repo)

        vm.load()
        advanceUntilIdle()
        vm.dismissCardNotice()
        advanceUntilIdle()
        repo.season = tarjetas(amarilla("k1"), roja("k2"))
        vm.load()
        advanceUntilIdle()

        assertEquals(CardColor.RED, vm.state.value.cardNotice?.color)
    }

    @Test
    fun si_falla_el_visto_de_tarjetas_no_hay_error_en_pantalla() = runTest {
        val repo = FakeSeasonRepository(
            season = tarjetas(amarilla("k1")),
            markCardsSeenFailWith = ApiException(status = 500, body = """{"code":"INTERNAL","message":"No se pudo"}"""),
        )
        val vm = seasonVm(repo)

        vm.load()
        advanceUntilIdle()
        vm.dismissCardNotice()
        advanceUntilIdle()

        assertNull(vm.state.value.error)
        assertNull(vm.state.value.cardNotice)
        assertEquals(1, repo.markCardsSeenCalls.size)
        // Tampoco reaparece al recargar en la misma sesión.
        vm.load()
        advanceUntilIdle()
        assertNull(vm.state.value.cardNotice)
    }

    @Test
    fun sin_tarjetas_sin_ver_cerrar_no_llama_al_backend() = runTest {
        val repo = FakeSeasonRepository(season = tarjetas(amarilla("k1", seen = true)))
        val vm = seasonVm(repo)

        vm.load()
        advanceUntilIdle()
        vm.dismissCardNotice()
        advanceUntilIdle()

        assertTrue(repo.markCardsSeenCalls.isEmpty())
    }
}
