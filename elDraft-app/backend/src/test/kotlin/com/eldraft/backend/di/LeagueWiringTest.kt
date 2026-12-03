package com.eldraft.backend.di

import com.eldraft.backend.repository.LeagueRepository
import com.eldraft.backend.service.GamificationCycle
import com.eldraft.backend.service.LeagueService
import io.ktor.server.config.MapApplicationConfig
import org.koin.dsl.koinApplication
import kotlin.test.Test
import kotlin.test.assertSame

/**
 * La liga (capa 3d) corre como un paso del ciclo de gamificación: si falta el
 * registro del repositorio o del servicio, Koin no puede construir el ciclo y
 * el Scheduler no arranca. Esto fija que los tres resuelven. Construir no toca
 * la base de datos.
 */
class LeagueWiringTest {

    private val config = MapApplicationConfig(
        "jwt.secret" to "test-secret",
        "jwt.issuer" to "eldraft",
        "jwt.audience" to "eldraft-users",
        "jwt.realm" to "test",
        "firebase.authMode" to "mock",
    )

    @Test
    fun el_repositorio_el_servicio_de_liga_y_el_ciclo_resuelven() {
        val koin = koinApplication { modules(backendModule(config)) }.koin

        koin.get<LeagueRepository>()
        val leagues = koin.get<LeagueService>()
        assertSame(leagues, koin.get<LeagueService>())
        koin.get<GamificationCycle>()
    }
}
