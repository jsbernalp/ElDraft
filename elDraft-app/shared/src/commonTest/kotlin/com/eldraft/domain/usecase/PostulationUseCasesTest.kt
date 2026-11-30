package com.eldraft.domain.usecase

import com.eldraft.core.network.eldraftJson
import com.eldraft.data.models.ApprovalOutcome
import com.eldraft.data.models.ApprovalResponse
import com.eldraft.data.models.Postulation
import com.eldraft.domain.repository.PostulationRepository
import com.eldraft.domain.usecase.postulation.ApplyToConvocatoryUseCase
import com.eldraft.domain.usecase.postulation.ApproveApplicantUseCase
import com.eldraft.domain.usecase.postulation.GetApplicantsUseCase
import com.eldraft.domain.usecase.postulation.RejectApplicantUseCase
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class FakePostulationRepository(
    private val slotsLeft: Int? = 3,
    private val filledMatch: Boolean = false,
) : PostulationRepository {
    var appliedTo: String? = null
    var appliedPosition: String? = null
    var approvedId: String? = null
    var rejectedId: String? = null

    override suspend fun apply(convocatoryId: String, position: String): Postulation {
        appliedTo = convocatoryId
        appliedPosition = position
        return Postulation(id = "p1", convocatoryId = convocatoryId, playerId = "u1", position = position, status = "pending")
    }

    override suspend fun getMine(): List<com.eldraft.data.models.MyPostulation> = emptyList()

    override suspend fun getApplicants(convocatoryId: String): List<Postulation> =
        listOf(Postulation(id = "p1", convocatoryId = convocatoryId, playerId = "u1", status = "pending"))

    override suspend fun approve(postulationId: String): ApprovalOutcome {
        approvedId = postulationId
        return ApprovalOutcome(
            postulation = Postulation(id = postulationId, convocatoryId = "c1", playerId = "u1", status = "approved"),
            slotsLeft = slotsLeft,
            filledMatch = filledMatch,
        )
    }

    override suspend fun reject(postulationId: String): Postulation {
        rejectedId = postulationId
        return Postulation(id = postulationId, convocatoryId = "c1", playerId = "u1", status = "rejected")
    }

    // Añadido a PostulationRepository después de escribirse estos tests; ningún caso
    // de uso de este archivo lo ejercita.
    override suspend fun withdraw(postulationId: String) = error("no usado")
}

class PostulationUseCasesTest {

    @Test
    fun apply_delega_al_repo() = runTest {
        val repo = FakePostulationRepository()
        val result = ApplyToConvocatoryUseCase(repo)("c1", "Defensa")
        assertEquals("c1", repo.appliedTo)
        assertEquals("Defensa", repo.appliedPosition)
        assertEquals("pending", result.status)
    }

    @Test
    fun apply_con_id_vacio_falla_sin_llamar_repo() = runTest {
        val repo = FakePostulationRepository()
        assertFailsWith<IllegalArgumentException> { ApplyToConvocatoryUseCase(repo)("", "Defensa") }
        assertNull(repo.appliedTo)
    }

    @Test
    fun apply_sin_posicion_falla_sin_llamar_repo() = runTest {
        val repo = FakePostulationRepository()
        assertFailsWith<IllegalArgumentException> { ApplyToConvocatoryUseCase(repo)("c1", "") }
        assertNull(repo.appliedTo)
    }

    @Test
    fun get_applicants_devuelve_lista() = runTest {
        val list = GetApplicantsUseCase(FakePostulationRepository())("c1")
        assertEquals(1, list.size)
    }

    @Test
    fun approve_marca_aprobado() = runTest {
        val repo = FakePostulationRepository()
        val result = ApproveApplicantUseCase(repo)("p1")
        assertEquals("p1", repo.approvedId)
        assertEquals("approved", result.postulation.status)
    }

    @Test
    fun approve_propaga_cupos_y_partido_lleno() = runTest {
        val lleno = ApproveApplicantUseCase(FakePostulationRepository(slotsLeft = 0, filledMatch = true))("p1")
        assertEquals(0, lleno.slotsLeft)
        assertTrue(lleno.filledMatch)

        val noLleno = ApproveApplicantUseCase(FakePostulationRepository(slotsLeft = 2, filledMatch = false))("p1")
        assertEquals(2, noLleno.slotsLeft)
        assertFalse(noLleno.filledMatch)
    }

    @Test
    fun respuesta_de_aprobar_con_campos_nuevos_se_decodifica_completa() {
        val json = """{"id":"p1","convocatoryId":"c1","playerId":"u1","position":"Defensa",
            "status":"approved","createdAt":"2026-06-10T18:00:00","slotsLeft":0,"filledMatch":true}"""
        val outcome = eldraftJson.decodeFromString(ApprovalResponse.serializer(), json).toOutcome()
        assertEquals("p1", outcome.postulation.id)
        assertEquals("Defensa", outcome.postulation.position)
        assertEquals("approved", outcome.postulation.status)
        assertEquals(0, outcome.slotsLeft)
        assertTrue(outcome.filledMatch)
    }

    @Test
    fun respuesta_de_aprobar_de_un_backend_viejo_no_llena_el_partido() {
        val json = """{"id":"p1","convocatoryId":"c1","playerId":"u1","status":"approved"}"""
        val outcome = eldraftJson.decodeFromString(ApprovalResponse.serializer(), json).toOutcome()
        assertEquals("approved", outcome.postulation.status)
        assertNull(outcome.slotsLeft)
        assertFalse(outcome.filledMatch)
    }

    @Test
    fun reject_marca_rechazado() = runTest {
        val repo = FakePostulationRepository()
        val result = RejectApplicantUseCase(repo)("p1")
        assertEquals("p1", repo.rejectedId)
        assertEquals("rejected", result.status)
    }

    @Test
    fun approve_con_id_vacio_falla() = runTest {
        val repo = FakePostulationRepository()
        assertFailsWith<IllegalArgumentException> { ApproveApplicantUseCase(repo)("") }
        assertNull(repo.approvedId)
    }
}
