package com.eldraft.android.ui.season

import com.eldraft.android.MainDispatcherRule
import com.eldraft.core.network.ApiException
import com.eldraft.data.models.Badge
import com.eldraft.domain.season.BadgeKey
import com.eldraft.domain.usecase.season.GetBadgesUseCase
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

class BadgesViewModelTest {

    private val main = MainDispatcherRule()

    @BeforeTest fun setUp() = main.start()
    @AfterTest fun tearDown() = main.stop()

    private fun TestScope.vm(repo: FakeBadgeRepository) = BadgesViewModel(GetBadgesUseCase(repo), celebrationsOver(repo))

    /** Las 9 del backend: 2 ganadas (Debut vista, Salvavidas sin ver) y el resto con avance. */
    private fun catalogo() = listOf(
        Badge("debut", 1, 1, earned = true, earnedAt = "2026-11-20T19:00:00", seen = true),
        Badge("salvavidas", 1, 1, earned = true, earnedAt = "2026-12-01T10:51:58", seen = false),
        Badge("trotamundos", 5, 2),
        Badge("recochero", 10, 0),
        Badge("puntual", 5, 4),
        Badge("muro", 10, 0),
        Badge("organizador_de_hierro", 10, 1),
        Badge("companero_de_oro", 10, 0),
        Badge("madrugador", 3, 0),
    )

    @Test
    fun mientras_carga_isLoading_sin_rejilla() = runTest {
        val vm = vm(FakeBadgeRepository(badges = catalogo()))

        vm.load()

        assertTrue(vm.state.value.isLoading)
        assertNull(vm.state.value.badges)
    }

    @Test
    fun load_publica_la_rejilla_ordenada_y_celebra_las_nuevas() = runTest {
        val vm = vm(FakeBadgeRepository(badges = catalogo()))

        vm.load()
        advanceUntilIdle()

        val s = vm.state.value
        assertFalse(s.isLoading)
        assertNull(s.error)
        // Ganadas primero (antigua → nueva), luego bloqueadas por avance: Puntual 4/5 delante.
        val keys = s.badges?.map { it.key }
        assertEquals(listOf(BadgeKey.DEBUT, BadgeKey.SALVAVIDAS, BadgeKey.PUNTUAL), keys?.take(3))
        assertEquals(9, keys?.size)
        assertEquals(listOf(BadgeKey.SALVAVIDAS), s.celebration)
    }

    @Test
    fun error_conserva_lo_ultimo_cargado_y_muestra_el_mensaje_del_servidor() = runTest {
        val repo = FakeBadgeRepository(badges = catalogo())
        val vm = vm(repo)
        vm.load()
        advanceUntilIdle()

        repo.failWith = ApiException(status = 500, body = """{"code":"INTERNAL","message":"Las insignias están descansando"}""")
        vm.load()
        advanceUntilIdle()

        val s = vm.state.value
        assertEquals("Las insignias están descansando", s.error)
        assertFalse(s.isLoading)
        assertEquals(9, s.badges?.size)
    }

    @Test
    fun error_en_la_primera_carga_deja_la_rejilla_vacia() = runTest {
        val vm = vm(FakeBadgeRepository(failWith = ApiException(status = 500, body = "")))

        vm.load()
        advanceUntilIdle()

        assertNull(vm.state.value.badges)
        assertTrue(vm.state.value.error?.isNotBlank() == true)
    }

    @Test
    fun cerrar_la_celebracion_marca_vistas_una_sola_vez_y_solo_las_nuevas() = runTest {
        val repo = FakeBadgeRepository(badges = catalogo())
        val vm = vm(repo)
        vm.load()
        advanceUntilIdle()

        vm.dismissCelebration()
        vm.dismissCelebration()
        advanceUntilIdle()

        // Debut ya estaba vista: solo se avisa Salvavidas, y una sola vez.
        assertEquals(listOf(listOf("salvavidas")), repo.markSeenCalls)
        val s = vm.state.value
        assertTrue(s.celebration.isEmpty())
        assertTrue(s.badges.orEmpty().none { it.isNew })
    }

    @Test
    fun sin_nuevas_no_hay_celebracion_ni_aviso() = runTest {
        val repo = FakeBadgeRepository(badges = catalogo().map { it.copy(seen = true) })
        val vm = vm(repo)

        vm.load()
        advanceUntilIdle()
        vm.dismissCelebration()
        advanceUntilIdle()

        assertTrue(vm.state.value.celebration.isEmpty())
        assertTrue(repo.markSeenCalls.isEmpty())
    }
}
