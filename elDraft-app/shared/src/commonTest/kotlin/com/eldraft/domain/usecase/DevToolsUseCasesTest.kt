package com.eldraft.domain.usecase

import com.eldraft.core.config.ApiConfig
import com.eldraft.core.network.ApiException
import com.eldraft.core.network.AuthTokenProvider
import com.eldraft.core.network.eldraftJson
import com.eldraft.core.network.userMessage
import com.eldraft.data.models.AttendanceScanResult
import com.eldraft.data.models.DevCycleReport
import com.eldraft.data.models.DevQuestsResult
import com.eldraft.data.models.DevWeekReport
import com.eldraft.data.remote.DevToolsApi
import com.eldraft.data.repository.DevToolsRepositoryImpl
import com.eldraft.domain.repository.DevToolsRepository
import com.eldraft.domain.rules.ActiveGameRules
import com.eldraft.domain.rules.TESTING_RULES
import com.eldraft.domain.season.QuestKey
import com.eldraft.domain.usecase.devtools.AdvanceWeekUseCase
import com.eldraft.domain.usecase.devtools.RegisterArrivalWithoutQrUseCase
import com.eldraft.domain.usecase.devtools.RerollQuestsUseCase
import com.eldraft.domain.usecase.devtools.RunGamificationCycleUseCase
import com.eldraft.domain.usecase.devtools.TestingProfileOffException
import io.ktor.client.*
import io.ktor.client.engine.mock.*
import io.ktor.client.plugins.*
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.http.content.*
import io.ktor.serialization.kotlinx.json.*
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val CYCLE_JSON =
    """{"pointsSettled":1,"badgesEvaluated":1,"sportsmanshipSettled":0,"sportsmanshipBadgesEvaluated":0,"weeksClosed":0,"streakReminders":0,"failures":[]}"""

private const val WEEK_JSON =
    """{"weeks":1,"currentWeekStart":"2026-11-30","shiftedRows":10,"cycle":{"pointsSettled":0,"badgesEvaluated":0,"sportsmanshipSettled":0,"sportsmanshipBadgesEvaluated":0,"weeksClosed":1,"streakReminders":0,"failures":[]}}"""

private const val QUESTS_JSON =
    """{"playerId":"11111111-1111-1111-1111-111111111111","weekStart":"2026-11-30","quests":[{"slot":"easy","key":"early_1","goal":1,"progress":0,"points":5,"completedAt":null},{"slot":"medium","key":"fair_play_1","goal":1,"progress":0,"points":10,"completedAt":null},{"slot":"hard","key":"new_venue_2","goal":2,"progress":0,"points":15,"completedAt":null}]}"""

private const val SCAN_JSON =
    """{"validated":true,"convocatoryId":"33333333-3333-3333-3333-333333333333","playerId":"11111111-1111-1111-1111-111111111111"}"""

/** Fake que registra lo que le piden y responde lo configurado (o lanza [failure]). */
private class FakeDevToolsRepository(private val failure: Exception? = null) : DevToolsRepository {
    var weeks: Int? = null
    var questsCall: Pair<String?, List<String>?>? = null
    var arrivalCall: Pair<String, String?>? = null

    private fun check() { failure?.let { throw it } }

    override suspend fun runCycle(): DevCycleReport { check(); return DevCycleReport(pointsSettled = 1) }
    override suspend fun advanceWeeks(weeks: Int): DevWeekReport { check(); this.weeks = weeks; return DevWeekReport(weeks = weeks) }
    override suspend fun replaceQuests(playerId: String?, keys: List<String>?): DevQuestsResult {
        check(); questsCall = playerId to keys; return DevQuestsResult()
    }
    override suspend fun registerArrival(convocatoryId: String, playerId: String?): AttendanceScanResult {
        check(); arrivalCall = convocatoryId to playerId
        return AttendanceScanResult(validated = true, convocatoryId = convocatoryId, playerId = playerId ?: "yo")
    }
}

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

/** Lo que llegó al MockEngine. */
private class Captured {
    var path: String? = null
    var method: HttpMethod? = null
    var body: String? = null
    var auth: String? = null
}

private fun repoAgainst(captured: Captured, status: HttpStatusCode = HttpStatusCode.OK, response: String): DevToolsRepository =
    DevToolsRepositoryImpl(
        DevToolsApi(
            mockClient { request ->
                captured.path = request.url.encodedPath
                captured.method = request.method
                captured.auth = request.headers[HttpHeaders.Authorization]
                captured.body = (request.body as? TextContent)?.text
                respond(response, status, jsonHeaders)
            },
            config,
            AuthTokenProvider { "jwt-dev" },
        ),
    )

class DevToolsUseCasesTest {

    @AfterTest
    fun tearDown() = ActiveGameRules.reset()

    // --- Validaciones del caso de uso ---

    @Test
    fun pasar_semanas_fuera_de_1_a_8_falla_sin_llamar_al_backend() = runTest {
        val repo = FakeDevToolsRepository()
        for (weeks in listOf(0, 9, -1)) {
            assertFailsWith<IllegalArgumentException> { AdvanceWeekUseCase(repo)(weeks) }
        }
        assertNull(repo.weeks)
    }

    @Test
    fun pasar_semanas_por_defecto_pasa_una() = runTest {
        val repo = FakeDevToolsRepository()
        assertEquals(1, AdvanceWeekUseCase(repo)().weeks)
        assertEquals(8, AdvanceWeekUseCase(repo)(8).weeks)
    }

    @Test
    fun cambiar_retos_sin_claves_pide_un_sorteo_para_quien_llama() = runTest {
        val repo = FakeDevToolsRepository()
        RerollQuestsUseCase(repo)()
        assertEquals(null to null, repo.questsCall)
    }

    @Test
    fun cambiar_retos_con_un_juego_valido_lo_envia_limpio() = runTest {
        val repo = FakeDevToolsRepository()
        RerollQuestsUseCase(repo)(" p1 ", listOf(" new_venue_2", "early_1", "fair_play_1"))
        assertEquals("p1" to listOf("new_venue_2", "early_1", "fair_play_1"), repo.questsCall)
    }

    @Test
    fun cambiar_retos_con_un_juego_invalido_falla_sin_llamar_al_backend() = runTest {
        val repo = FakeDevToolsRepository()
        val invalid = listOf(
            listOf("play_1", "early_1", "play_3"), // dos fáciles
            listOf("play_1", "play_2", "early_2"), // misma familia
            listOf("play_1", "fair_play_1"), // faltan
            listOf("volar_1", "fair_play_1", "new_venue_2"), // desconocido
        )
        for (keys in invalid) {
            assertFailsWith<IllegalArgumentException>(keys.toString()) { RerollQuestsUseCase(repo)(keys = keys) }
        }
        assertNull(repo.questsCall)
    }

    @Test
    fun llegada_sin_qr_exige_el_partido() = runTest {
        val repo = FakeDevToolsRepository()
        assertFailsWith<IllegalArgumentException> { RegisterArrivalWithoutQrUseCase(repo)("  ") }
        assertNull(repo.arrivalCall)
        RegisterArrivalWithoutQrUseCase(repo)("c1", " ")
        assertEquals("c1" to null, repo.arrivalCall)
    }

    // --- 404: perfil apagado vs. error real ---

    @Test
    fun un_404_sin_codigo_es_perfil_apagado_y_vuelve_a_produccion() = runTest {
        ActiveGameRules.update(TESTING_RULES)
        val repo = FakeDevToolsRepository(ApiException(404, ""))
        val e = assertFailsWith<TestingProfileOffException> { RunGamificationCycleUseCase(repo)() }
        assertFalse(ActiveGameRules.isTesting)
        assertTrue(e.userMessage("respaldo").contains("perfil de pruebas"))
    }

    @Test
    fun un_404_con_codigo_es_un_error_real_y_no_toca_las_reglas() = runTest {
        ActiveGameRules.update(TESTING_RULES)
        val repo = FakeDevToolsRepository(ApiException(404, """{"code":"NOT_FOUND","message":"Convocatoria no encontrada"}"""))
        val e = assertFailsWith<ApiException> { RegisterArrivalWithoutQrUseCase(repo)("c1") }
        assertEquals("Convocatoria no encontrada", e.userMessage)
        assertTrue(ActiveGameRules.isTesting)
    }

    // --- Contra el cliente HTTP (MockEngine): rutas, cuerpos y decodificación del contrato ---

    @Test
    fun correr_el_ciclo_decodifica_el_reporte() = runTest {
        val captured = Captured()
        val report = RunGamificationCycleUseCase(repoAgainst(captured, response = CYCLE_JSON))()
        assertEquals("/api/v1/dev/gamification/run", captured.path)
        assertEquals(HttpMethod.Post, captured.method)
        assertEquals("Bearer jwt-dev", captured.auth)
        assertEquals(1, report.pointsSettled)
        assertEquals(1, report.badgesEvaluated)
        assertFalse(report.hasFailures)
    }

    @Test
    fun un_paso_fallido_llega_en_failures() {
        val json = """{"pointsSettled":0,"badgesEvaluated":2,"failures":[{"step":"points","message":"boom"}]}"""
        val report = eldraftJson.decodeFromString(DevCycleReport.serializer(), json)
        assertTrue(report.hasFailures)
        assertEquals("points", report.failures.single().step)
        assertEquals(0, report.weeksClosed)
    }

    @Test
    fun pasar_semana_envia_las_semanas_y_decodifica_la_respuesta() = runTest {
        val captured = Captured()
        val report = AdvanceWeekUseCase(repoAgainst(captured, response = WEEK_JSON))(1)
        assertEquals("/api/v1/dev/week/advance", captured.path)
        assertEquals("""{"weeks":1}""", captured.body)
        assertEquals("2026-11-30", report.currentWeekStart)
        assertEquals(10, report.shiftedRows)
        assertEquals(1, report.cycle.weeksClosed)
    }

    @Test
    fun sortear_retos_envia_un_cuerpo_vacio_y_decodifica_los_tres() = runTest {
        val captured = Captured()
        val result = RerollQuestsUseCase(repoAgainst(captured, response = QUESTS_JSON))()
        assertEquals("/api/v1/dev/quests", captured.path)
        assertEquals("{}", captured.body)
        assertEquals(listOf(QuestKey.EARLY_1, QuestKey.FAIR_PLAY_1, QuestKey.NEW_VENUE_2), result.quests.map { QuestKey.fromKey(it.key) })
        assertEquals("2026-11-30", result.weekStart)
    }

    @Test
    fun llegada_sin_qr_envia_el_partido_y_el_jugador() = runTest {
        val captured = Captured()
        val result = RegisterArrivalWithoutQrUseCase(repoAgainst(captured, response = SCAN_JSON))("c1", "p1")
        assertEquals("/api/v1/dev/attendance/scan", captured.path)
        assertEquals("""{"convocatoryId":"c1","playerId":"p1"}""", captured.body)
        assertTrue(result.validated)
    }

    @Test
    fun el_backend_sin_perfil_responde_404_vacio_y_se_traduce() = runTest {
        ActiveGameRules.update(TESTING_RULES)
        val repo = repoAgainst(Captured(), HttpStatusCode.NotFound, response = "")
        assertFailsWith<TestingProfileOffException> { AdvanceWeekUseCase(repo)() }
        assertFalse(ActiveGameRules.isTesting)
    }

    @Test
    fun la_ventana_cerrada_llega_con_el_mensaje_del_backend() = runTest {
        val body = """{"code":"WINDOW_CLOSED","message":"El QR solo se puede leer desde 2 minutos antes hasta 5 minutos después del inicio del partido"}"""
        val repo = repoAgainst(Captured(), HttpStatusCode.UnprocessableEntity, response = body)
        val e = assertFailsWith<ApiException> { RegisterArrivalWithoutQrUseCase(repo)("c1") }
        assertEquals("WINDOW_CLOSED", e.code)
        assertTrue(e.userMessage.startsWith("El QR solo se puede leer desde 2 minutos"))
    }
}
