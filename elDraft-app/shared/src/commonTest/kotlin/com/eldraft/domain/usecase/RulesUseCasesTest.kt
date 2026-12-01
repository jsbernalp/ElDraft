package com.eldraft.domain.usecase

import com.eldraft.core.config.ApiConfig
import com.eldraft.core.network.ApiException
import com.eldraft.core.network.AuthTokenProvider
import com.eldraft.core.network.eldraftJson
import com.eldraft.data.models.GameRulesDto
import com.eldraft.data.remote.RulesApi
import com.eldraft.data.repository.RulesRepositoryImpl
import com.eldraft.domain.repository.RulesRepository
import com.eldraft.domain.rules.ActiveGameRules
import com.eldraft.domain.rules.GameRules
import com.eldraft.domain.rules.PRODUCTION_RULES_JSON
import com.eldraft.domain.rules.TESTING_RULES
import com.eldraft.domain.rules.TESTING_RULES_JSON
import com.eldraft.domain.usecase.rules.ObserveGameRulesUseCase
import com.eldraft.domain.usecase.rules.SyncGameRulesUseCase
import io.ktor.client.*
import io.ktor.client.engine.mock.*
import io.ktor.client.plugins.*
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** Repositorio que responde, en orden, cada resultado de [responses]. */
private class FakeRulesRepository(responses: List<Result<GameRulesDto>>) : RulesRepository {
    private val queue = ArrayDeque(responses)
    var calls = 0
    override suspend fun fetchRules(): GameRulesDto {
        calls++
        return queue.removeFirst().getOrThrow()
    }
}

private fun dto(json: String): GameRulesDto = eldraftJson.decodeFromString(GameRulesDto.serializer(), json)

/** Cliente con MockEngine y la MISMA config que la app (json + ApiException). */
private fun mockClient(handler: MockRequestHandler): HttpClient =
    HttpClient(MockEngine(handler)) {
        install(ContentNegotiation) { json(eldraftJson) }
        expectSuccess = true
        HttpResponseValidator {
            handleResponseExceptionWithRequest { exception, _ ->
                val clientEx = exception as? ResponseException ?: return@handleResponseExceptionWithRequest
                val body = runCatching { clientEx.response.bodyAsText() }.getOrDefault("")
                throw ApiException(clientEx.response.status.value, body, exception)
            }
        }
    }

private val config = ApiConfig(baseUrl = "https://test.local", wsBaseUrl = "wss://test.local")
private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")

class RulesUseCasesTest {

    @AfterTest
    fun tearDown() = ActiveGameRules.reset()

    @Test
    fun sync_ok_cambia_las_reglas_vigentes() = runTest {
        val repo = FakeRulesRepository(listOf(Result.success(dto(TESTING_RULES_JSON))))
        val rules = SyncGameRulesUseCase(repo)()
        assertEquals(TESTING_RULES, rules)
        assertEquals(TESTING_RULES, ActiveGameRules.current)
        assertTrue(ActiveGameRules.isTesting)
    }

    @Test
    fun error_de_red_conserva_lo_anterior_y_no_lanza() = runTest {
        val repo = FakeRulesRepository(
            listOf(
                Result.success(dto(TESTING_RULES_JSON)),
                Result.failure(IllegalStateException("sin red")),
            ),
        )
        val sync = SyncGameRulesUseCase(repo)
        sync()
        val afterFailure = sync()
        assertEquals(TESTING_RULES, afterFailure)
        assertEquals(TESTING_RULES, ActiveGameRules.current)
    }

    @Test
    fun un_404_con_el_estado_inicial_sigue_en_produccion() = runTest {
        val repo = FakeRulesRepository(listOf(Result.failure(ApiException(404, ""))))
        assertSame(GameRules.PRODUCTION, SyncGameRulesUseCase(repo)())
        assertSame(GameRules.PRODUCTION, ActiveGameRules.current)
    }

    @Test
    fun una_segunda_sync_con_produccion_vuelve_a_produccion() = runTest {
        val repo = FakeRulesRepository(
            listOf(
                Result.success(dto(TESTING_RULES_JSON)),
                Result.success(dto(PRODUCTION_RULES_JSON)),
            ),
        )
        val sync = SyncGameRulesUseCase(repo)
        sync()
        assertTrue(ActiveGameRules.isTesting)
        sync()
        assertEquals(GameRules.PRODUCTION, ActiveGameRules.current)
        assertFalse(ActiveGameRules.isTesting)
    }

    @Test
    fun la_cancelacion_si_se_propaga() = runTest {
        val repo = FakeRulesRepository(listOf(Result.failure(CancellationException("cancelado"))))
        assertFailsWith<CancellationException> { SyncGameRulesUseCase(repo)() }
    }

    @Test
    fun observe_publica_lo_que_deja_la_sync() = runTest {
        val flow = ObserveGameRulesUseCase()()
        assertEquals(GameRules.PRODUCTION, flow.value)
        SyncGameRulesUseCase(FakeRulesRepository(listOf(Result.success(dto(TESTING_RULES_JSON)))))()
        assertEquals(TESTING_RULES, flow.value)
    }

    // --- Contra el cliente HTTP real (MockEngine): lo que de verdad responde un backend. ---

    private fun syncAgainst(handler: MockRequestHandler): SyncGameRulesUseCase =
        SyncGameRulesUseCase(RulesRepositoryImpl(RulesApi(mockClient(handler), config, AuthTokenProvider { "jwt" })))

    @Test
    fun pide_las_reglas_sin_token_y_aplica_el_perfil_de_pruebas() = runTest {
        var path: String? = null
        var authHeader: String? = "sin pedir"
        val sync = syncAgainst { request ->
            path = request.url.encodedPath
            authHeader = request.headers[HttpHeaders.Authorization]
            respond(TESTING_RULES_JSON, HttpStatusCode.OK, jsonHeaders)
        }
        assertEquals(TESTING_RULES, sync())
        assertEquals("/api/v1/rules", path)
        assertNull(authHeader)
    }

    @Test
    fun json_ilegible_conserva_lo_anterior() = runTest {
        ActiveGameRules.update(TESTING_RULES)
        val sync = syncAgainst { respond("<html>no es json</html>", HttpStatusCode.OK, jsonHeaders) }
        assertEquals(TESTING_RULES, sync())
        assertEquals(TESTING_RULES, ActiveGameRules.current)
    }

    @Test
    fun backend_viejo_con_404_sin_cuerpo_deja_produccion() = runTest {
        val sync = syncAgainst { respond("", HttpStatusCode.NotFound) }
        assertSame(GameRules.PRODUCTION, sync())
    }

    @Test
    fun un_error_500_conserva_lo_anterior() = runTest {
        ActiveGameRules.update(TESTING_RULES)
        val sync = syncAgainst {
            respond("""{"code":"INTERNAL_ERROR","message":"x"}""", HttpStatusCode.InternalServerError, jsonHeaders)
        }
        assertEquals(TESTING_RULES, sync())
    }
}
