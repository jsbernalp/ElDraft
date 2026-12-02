package com.eldraft.backend.di

import com.eldraft.backend.service.AttendanceDeclarationService
import com.eldraft.backend.service.CardHooks
import com.eldraft.backend.service.CardService
import com.eldraft.backend.service.ConvocatoryService
import com.eldraft.backend.service.NoShowService
import com.eldraft.backend.service.PostulationService
import com.eldraft.backend.service.SeasonService
import io.ktor.server.config.MapApplicationConfig
import org.koin.dsl.koinApplication
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertSame

/**
 * Las tarjetas (capa 3c) entran por [CardHooks] en cuatro services con default
 * no-op: si falta un registro, el backend compila y arranca, pero nunca emite
 * una tarjeta. Esto fija que el hook resuelve al [CardService] singleton y que
 * los cuatro services se construyen con él. Construir no toca la base de datos.
 */
class CardWiringTest {

    private val config = MapApplicationConfig(
        "jwt.secret" to "test-secret",
        "jwt.issuer" to "eldraft",
        "jwt.audience" to "eldraft-users",
        "jwt.realm" to "test",
        "firebase.authMode" to "mock",
    )

    @Test
    fun el_hook_de_tarjetas_es_el_card_service_y_los_cuatro_services_resuelven() {
        val koin = koinApplication { modules(backendModule(config)) }.koin

        val hooks = koin.get<CardHooks>()
        assertIs<CardService>(hooks)
        assertSame(koin.get<CardService>(), hooks)

        koin.get<ConvocatoryService>()
        koin.get<PostulationService>()
        koin.get<AttendanceDeclarationService>()
        koin.get<NoShowService>()
        // GET /me/season lee las tarjetas (discipline) a través del mismo singleton.
        koin.get<SeasonService>()
    }
}
