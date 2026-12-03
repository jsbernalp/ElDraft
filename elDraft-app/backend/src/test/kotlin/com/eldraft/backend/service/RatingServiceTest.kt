package com.eldraft.backend.service

import com.eldraft.backend.repository.DeclarationFacts
import com.eldraft.backend.repository.RatingRepository
import com.eldraft.backend.repository.TeammateRecord
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RatingServiceTest {

    private val convocatoryId = UUID.randomUUID()
    private val rater = UUID.randomUUID()
    private val rated = UUID.randomUUID()

    /**
     * Repo falso configurable: [attendees] son los userIds que asistieron
     * (escanearon QR); [organizer] es el organizador (calificable aunque no haya
     * asistido); [facts] es la declaración del organizador (null = no existe);
     * [alreadyRated] marca pares ya calificados. canRate e isRateable son los
     * reales: combinan el escaneo con [DeclarationFacts.presentIds].
     */
    private class FakeRatingRepo(
        val attendees: Set<UUID>,
        val organizer: UUID? = null,
        var alreadyRated: Boolean = false,
        val facts: DeclarationFacts? = null,
    ) : RatingRepository() {
        var saved = false
        var recomputed = false
        override fun attended(convocatoryId: UUID, userId: UUID) = userId in attendees
        override fun isOrganizer(convocatoryId: UUID, userId: UUID) = userId == organizer
        override fun declarationFacts(convocatoryId: UUID) = facts
        override fun teammates(convocatoryId: UUID, requesterId: UUID): List<TeammateRecord> =
            (attendees + listOfNotNull(organizer)).filter { it != requesterId }.map {
                TeammateRecord(it, "Jugador", null, "Delantero", false)
            }
        override fun hasRated(convocatoryId: UUID, raterId: UUID, ratedPlayerId: UUID) = alreadyRated
        override fun saveRating(
            convocatoryId: UUID,
            raterId: UUID,
            ratedPlayerId: UUID,
            skill: Int,
            sportsmanship: Int,
            responsibility: Int,
        ) { saved = true }
        override fun recomputeScores(ratedPlayerId: UUID) { recomputed = true }
    }

    private fun service(repo: RatingRepository) = RatingService(repo)

    // --- teammatesToRate ---

    @Test
    fun asistente_ve_companeros() {
        val svc = service(FakeRatingRepo(attendees = setOf(rater, rated)))
        val list = svc.teammatesToRate(convocatoryId, rater)
        assertEquals(1, list.size)
        assertEquals(rated, list[0].userId)
    }

    @Test
    fun no_asistente_no_ve_companeros() {
        val svc = service(FakeRatingRepo(attendees = setOf(rated)))
        assertFailsWith<RatingForbidden> { svc.teammatesToRate(convocatoryId, rater) }
    }

    // --- submit ---

    @Test
    fun asistente_califica_a_asistente() {
        val repo = FakeRatingRepo(attendees = setOf(rater, rated))
        service(repo).submit(convocatoryId, rater, rated, skill = 4, sportsmanship = 5, responsibility = 3)
        assertTrue(repo.saved)
        assertTrue(repo.recomputed)
    }

    @Test
    fun score_fuera_de_rango_falla() {
        val repo = FakeRatingRepo(attendees = setOf(rater, rated))
        // Cualquiera de los 3 criterios fuera de 1..5 invalida la calificación.
        assertFailsWith<RatingInvalid> { service(repo).submit(convocatoryId, rater, rated, 0, 3, 3) }
        assertFailsWith<RatingInvalid> { service(repo).submit(convocatoryId, rater, rated, 3, 6, 3) }
        assertFailsWith<RatingInvalid> { service(repo).submit(convocatoryId, rater, rated, 3, 3, 0) }
    }

    @Test
    fun no_autocalificarse() {
        val repo = FakeRatingRepo(attendees = setOf(rater))
        assertFailsWith<RatingForbidden> { service(repo).submit(convocatoryId, rater, rater, 5, 5, 5) }
    }

    @Test
    fun rater_que_no_asistio_no_califica() {
        val repo = FakeRatingRepo(attendees = setOf(rated)) // rater no asistió
        assertFailsWith<RatingForbidden> { service(repo).submit(convocatoryId, rater, rated, 5, 5, 5) }
    }

    @Test
    fun no_calificar_a_quien_no_asistio() {
        val repo = FakeRatingRepo(attendees = setOf(rater)) // rated no asistió
        assertFailsWith<RatingForbidden> { service(repo).submit(convocatoryId, rater, rated, 5, 5, 5) }
    }

    @Test
    fun no_calificar_dos_veces() {
        val repo = FakeRatingRepo(attendees = setOf(rater, rated), alreadyRated = true)
        assertFailsWith<RatingConflict> { service(repo).submit(convocatoryId, rater, rated, 5, 5, 5) }
    }

    // --- Caso borde: organizador ausente (no escaneó) ---

    @Test
    fun organizador_ausente_es_calificable_por_asistente() {
        // El organizador no asistió (no está en attendees) pero sí es calificable.
        val organizer = UUID.randomUUID()
        val repo = FakeRatingRepo(attendees = setOf(rater), organizer = organizer)
        service(repo).submit(convocatoryId, rater, organizer, skill = 1, sportsmanship = 2, responsibility = 1)
        assertTrue(repo.saved)
        assertTrue(repo.recomputed)
    }

    @Test
    fun organizador_ausente_no_puede_calificar() {
        // El organizador no escaneó → no asistió → no puede calificar a nadie.
        val organizer = UUID.randomUUID()
        val repo = FakeRatingRepo(attendees = setOf(rated), organizer = organizer)
        assertFailsWith<RatingForbidden> {
            service(repo).submit(convocatoryId, organizer, rated, 5, 5, 5)
        }
    }

    @Test
    fun organizador_presente_califica_normal() {
        // Si el organizador escaneó (está en attendees), califica como cualquiera.
        val organizer = UUID.randomUUID()
        val repo = FakeRatingRepo(attendees = setOf(organizer, rated), organizer = organizer)
        service(repo).submit(convocatoryId, organizer, rated, 4, 4, 4)
        assertTrue(repo.saved)
    }

    // --- La declaración manda (sin escaneos) ---

    private val organizer = UUID.randomUUID()

    private fun declared(
        approved: Set<UUID> = setOf(rater, rated),
        absent: Set<UUID> = emptySet(),
        confirmed: Boolean = true,
        organizerNoShow: Boolean = false,
    ) = DeclarationFacts(
        organizerId = organizer,
        organizerConfirmed = confirmed,
        organizerNoShow = organizerNoShow,
        approvedIds = approved,
        markedAbsentIds = absent,
    )

    @Test
    fun aprobado_presente_en_la_declaracion_sin_escanear_ve_companeros_y_califica() {
        val repo = FakeRatingRepo(attendees = emptySet(), organizer = organizer, facts = declared())
        assertTrue(service(repo).teammatesToRate(convocatoryId, rater).isNotEmpty())
        service(repo).submit(convocatoryId, rater, rated, 4, 4, 4)
        assertTrue(repo.saved)
    }

    @Test
    fun organizador_que_declaro_sin_escanear_califica_a_un_presente_declarado() {
        val repo = FakeRatingRepo(attendees = emptySet(), organizer = organizer, facts = declared())
        service(repo).submit(convocatoryId, organizer, rated, 5, 5, 5)
        assertTrue(repo.saved)
    }

    @Test
    fun aprobado_marcado_ausente_no_puede_calificar() {
        val repo = FakeRatingRepo(attendees = emptySet(), organizer = organizer, facts = declared(absent = setOf(rater)))
        assertFailsWith<RatingForbidden> { service(repo).teammatesToRate(convocatoryId, rater) }
        assertFailsWith<RatingForbidden> { service(repo).submit(convocatoryId, rater, organizer, 3, 3, 3) }
    }

    @Test
    fun aprobado_marcado_ausente_no_es_calificable() {
        val repo = FakeRatingRepo(attendees = setOf(rater), organizer = organizer, facts = declared(absent = setOf(rated)))
        assertFailsWith<RatingForbidden> { service(repo).submit(convocatoryId, rater, rated, 3, 3, 3) }
    }

    @Test
    fun sin_declaracion_el_aprobado_que_no_escaneo_no_califica() {
        val repo = FakeRatingRepo(attendees = emptySet(), organizer = organizer, facts = declared(confirmed = false))
        assertFailsWith<RatingForbidden> { service(repo).submit(convocatoryId, rater, organizer, 3, 3, 3) }
    }

    @Test
    fun si_el_consenso_marco_ausente_al_organizador_su_declaracion_no_habilita_a_nadie() {
        val facts = declared(organizerNoShow = true)
        val repo = FakeRatingRepo(attendees = emptySet(), organizer = organizer, facts = facts)
        assertTrue(facts.presentIds.isEmpty())
        assertFailsWith<RatingForbidden> { service(repo).submit(convocatoryId, rater, organizer, 3, 3, 3) }
        assertFailsWith<RatingForbidden> { service(repo).submit(convocatoryId, organizer, rated, 3, 3, 3) }
    }

    @Test
    fun los_presentes_declarados_son_el_organizador_y_los_aprobados_no_marcados() {
        val outsider = UUID.randomUUID()
        val present = declared(absent = setOf(rated)).presentIds
        assertEquals(setOf(organizer, rater), present)
        assertFalse(outsider in present)
    }
}
