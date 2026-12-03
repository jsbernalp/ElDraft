package com.eldraft.domain.season

import com.eldraft.data.models.Badge
import com.eldraft.data.models.LoginResponse
import com.eldraft.data.models.User
import com.eldraft.domain.auth.IdentitySessionCleaner
import com.eldraft.domain.repository.AuthRepository
import com.eldraft.domain.repository.BadgeRepository
import com.eldraft.domain.usecase.auth.DeleteAccountUseCase
import com.eldraft.domain.usecase.auth.LogoutUseCase
import com.eldraft.domain.usecase.season.GetBadgesUseCase
import com.eldraft.domain.usecase.season.GetMatchCelebrationUseCase
import com.eldraft.domain.usecase.season.MarkBadgesSeenUseCase
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private class FakeCelebrationBadgeRepo(
    private val badges: List<Badge> = emptyList(),
    private val failBadges: Boolean = false,
    private val failSeen: Boolean = false,
) : BadgeRepository {
    var badgeCalls = 0
    val seen = mutableListOf<List<String>>()

    override suspend fun myBadges(): List<Badge> {
        badgeCalls++
        if (failBadges) throw IllegalStateException("sin red")
        return badges
    }

    override suspend fun markSeen(keys: List<String>) {
        seen += keys
        if (failSeen) throw IllegalStateException("sin red")
    }
}

private object NoopIdentity : IdentitySessionCleaner {
    override suspend fun clear() {}
}

private class FakeAuthRepo : AuthRepository {
    override suspend fun login(firebaseToken: String): LoginResponse = error("no usado")
    override suspend fun updatePhone(phone: String) = error("no usado")
    override suspend fun registerFcmToken(token: String) = error("no usado")
    override suspend fun updateLocation(lat: Double, lng: Double) = error("no usado")
    override suspend fun currentUserId(): String? = error("no usado")
    override suspend fun hasSession(): Boolean = error("no usado")
    override suspend fun logout() {}
    override suspend fun getMe(): User = error("no usado")
    override suspend fun updateAccount(name: String, avatarUrl: String?): User = error("no usado")
    override suspend fun deleteAccount() {}
}

private fun earned(key: String, at: String, seen: Boolean = false) =
    Badge(key = key, goal = 1, progress = 1, earned = true, earnedAt = at, seen = seen)

/**
 * El aviso de "visto" corre en el planificador del test: avanza con
 * `advanceUntilIdle()` (que no ejecuta `backgroundScope`, por eso va el propio
 * `TestScope`; `runTest` espera además a que termine).
 */
private fun TestScope.celebrationsOver(repo: FakeCelebrationBadgeRepo) =
    BadgeCelebrations(MarkBadgesSeenUseCase(repo), this)

@OptIn(ExperimentalCoroutinesApi::class)
class BadgeCelebrationsTest {

    @Test
    fun una_insignia_no_vista_se_celebra_una_sola_vez() = runTest {
        val celebrations = celebrationsOver(FakeCelebrationBadgeRepo())

        assertEquals(listOf(BadgeKey.DEBUT), celebrations.next(emptyList(), listOf(BadgeKey.DEBUT)))
        celebrations.dismiss(listOf(BadgeKey.DEBUT))

        // El backend todavía la trae como no vista (el aviso no ha llegado).
        assertTrue(celebrations.next(emptyList(), listOf(BadgeKey.DEBUT)).isEmpty())
    }

    @Test
    fun lo_celebrado_en_una_pantalla_no_se_repite_en_otra() = runTest {
        val celebrations = celebrationsOver(FakeCelebrationBadgeRepo())

        // Tu temporada celebra Debut y Salvavidas y se cierra.
        val season = celebrations.next(emptyList(), listOf(BadgeKey.DEBUT, BadgeKey.SALVAVIDAS))
        celebrations.dismiss(season)

        // Insignias carga después: solo queda la que no se celebró.
        assertEquals(
            listOf(BadgeKey.MURO),
            celebrations.next(emptyList(), listOf(BadgeKey.DEBUT, BadgeKey.SALVAVIDAS, BadgeKey.MURO)),
        )
    }

    @Test
    fun una_recarga_no_reemplaza_la_celebracion_abierta() = runTest {
        val celebrations = celebrationsOver(FakeCelebrationBadgeRepo())

        assertEquals(
            listOf(BadgeKey.SALVAVIDAS),
            celebrations.next(listOf(BadgeKey.SALVAVIDAS), listOf(BadgeKey.DEBUT)),
        )
    }

    @Test
    fun una_celebracion_abierta_ya_cerrada_en_otra_pantalla_no_se_repite() = runTest {
        val celebrations = celebrationsOver(FakeCelebrationBadgeRepo())
        // El Perfil cargó Debut mientras Insignias la celebraba; Insignias la cierra.
        celebrations.dismiss(listOf(BadgeKey.DEBUT))

        assertTrue(celebrations.next(listOf(BadgeKey.DEBUT), listOf(BadgeKey.DEBUT)).isEmpty())
        // Si el backend trae otra sin celebrar, sale esa en lugar de la ya cerrada.
        assertEquals(
            listOf(BadgeKey.MURO),
            celebrations.next(listOf(BadgeKey.DEBUT), listOf(BadgeKey.DEBUT, BadgeKey.MURO)),
        )
        // De una celebración abierta solo se quita lo ya celebrado.
        assertEquals(
            listOf(BadgeKey.SALVAVIDAS),
            celebrations.next(listOf(BadgeKey.DEBUT, BadgeKey.SALVAVIDAS), listOf(BadgeKey.MURO)),
        )
    }

    @Test
    fun pending_quita_lo_celebrado_y_celebrated_lo_publica() = runTest {
        val celebrations = celebrationsOver(FakeCelebrationBadgeRepo())
        assertTrue(celebrations.celebrated.value.isEmpty())

        celebrations.dismiss(listOf(BadgeKey.DEBUT, BadgeKey.MURO))

        assertEquals(setOf(BadgeKey.DEBUT, BadgeKey.MURO), celebrations.celebrated.value)
        assertEquals(
            listOf(BadgeKey.SALVAVIDAS),
            celebrations.pending(listOf(BadgeKey.DEBUT, BadgeKey.SALVAVIDAS, BadgeKey.MURO)),
        )

        celebrations.reset()
        assertTrue(celebrations.celebrated.value.isEmpty())
        assertEquals(listOf(BadgeKey.DEBUT), celebrations.pending(listOf(BadgeKey.DEBUT)))
    }

    @Test
    fun el_aviso_de_visto_se_manda_una_sola_vez() = runTest {
        val repo = FakeCelebrationBadgeRepo()
        val celebrations = celebrationsOver(repo)

        celebrations.dismiss(listOf(BadgeKey.DEBUT, BadgeKey.SALVAVIDAS, BadgeKey.DEBUT))
        celebrations.dismiss(listOf(BadgeKey.DEBUT))
        celebrations.dismiss(listOf(BadgeKey.SALVAVIDAS, BadgeKey.MURO))
        celebrations.dismiss(emptyList())
        advanceUntilIdle()

        assertEquals(listOf(listOf("debut", "salvavidas"), listOf("muro")), repo.seen)
    }

    @Test
    fun si_el_aviso_falla_no_rompe_ni_vuelve_a_celebrar() = runTest {
        val repo = FakeCelebrationBadgeRepo(failSeen = true)
        val celebrations = celebrationsOver(repo)

        celebrations.dismiss(listOf(BadgeKey.DEBUT))
        advanceUntilIdle()

        assertEquals(1, repo.seen.size)
        assertTrue(celebrations.next(emptyList(), listOf(BadgeKey.DEBUT)).isEmpty())
    }

    @Test
    fun al_cerrar_sesion_la_siguiente_cuenta_celebra_lo_suyo() = runTest {
        val celebrations = celebrationsOver(FakeCelebrationBadgeRepo())
        celebrations.dismiss(listOf(BadgeKey.DEBUT)) // la celebra A

        LogoutUseCase(FakeAuthRepo(), NoopIdentity, celebrations)()

        // B también ganó Debut y no la ha visto.
        assertEquals(listOf(BadgeKey.DEBUT), celebrations.next(emptyList(), listOf(BadgeKey.DEBUT)))
    }

    @Test
    fun al_borrar_la_cuenta_la_siguiente_cuenta_celebra_lo_suyo() = runTest {
        val celebrations = celebrationsOver(FakeCelebrationBadgeRepo())
        celebrations.dismiss(listOf(BadgeKey.DEBUT))

        DeleteAccountUseCase(FakeAuthRepo(), NoopIdentity, celebrations)()

        assertEquals(listOf(BadgeKey.DEBUT), celebrations.next(emptyList(), listOf(BadgeKey.DEBUT)))
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class GetMatchCelebrationUseCaseTest {

    private fun TestScope.useCase(repo: FakeCelebrationBadgeRepo, celebrations: BadgeCelebrations = celebrationsOver(repo)) =
        GetMatchCelebrationUseCase(GetBadgesUseCase(repo), celebrations)

    @Test
    fun resumen_en_juego_no_celebra_ni_consulta_insignias() = runTest {
        val repo = FakeCelebrationBadgeRepo(listOf(earned("debut", "2026-12-01T10:00:00")))

        val result = useCase(repo)(MatchBadgesView(MatchBadgesStatus.PENDING, listOf(BadgeKey.DEBUT)))

        assertTrue(result.isEmpty())
        assertEquals(0, repo.badgeCalls)
    }

    @Test
    fun resumen_sin_insignias_no_celebra() = runTest {
        val repo = FakeCelebrationBadgeRepo()

        assertTrue(useCase(repo)(null).isEmpty())
        assertEquals(0, repo.badgeCalls)
    }

    @Test
    fun resumen_con_ganadas_celebra_solo_las_no_vistas_en_su_orden() = runTest {
        val repo = FakeCelebrationBadgeRepo(
            listOf(
                earned("debut", "2026-12-01T10:00:00", seen = true),
                earned("muro", "2026-12-01T10:00:00"),
                earned("salvavidas", "2026-11-30T10:00:00"),
            ),
        )
        val badges = MatchBadgesView(
            MatchBadgesStatus.AWARDED,
            listOf(BadgeKey.MURO, BadgeKey.DEBUT, BadgeKey.SALVAVIDAS),
        )

        assertEquals(listOf(BadgeKey.MURO, BadgeKey.SALVAVIDAS), useCase(repo)(badges))
    }

    @Test
    fun resumen_no_repite_lo_ya_celebrado_en_otra_pantalla() = runTest {
        val repo = FakeCelebrationBadgeRepo(listOf(earned("debut", "2026-12-01T10:00:00")))
        val celebrations = celebrationsOver(repo)
        celebrations.dismiss(listOf(BadgeKey.DEBUT)) // ya la celebró el Perfil
        advanceUntilIdle()

        val result = useCase(repo, celebrations)(MatchBadgesView(MatchBadgesStatus.AWARDED, listOf(BadgeKey.DEBUT)))

        assertTrue(result.isEmpty())
        assertEquals(0, repo.badgeCalls, "si ya se celebraron todas no consulta al backend")
    }

    @Test
    fun si_falla_la_consulta_de_insignias_el_resumen_no_celebra() = runTest {
        val repo = FakeCelebrationBadgeRepo(failBadges = true)

        val result = useCase(repo)(MatchBadgesView(MatchBadgesStatus.AWARDED, listOf(BadgeKey.DEBUT)))

        assertTrue(result.isEmpty())
        assertEquals(1, repo.badgeCalls)
    }
}
