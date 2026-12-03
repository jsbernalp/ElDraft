package com.eldraft.backend.service

import com.eldraft.backend.repository.AttendanceDeclarationRepository
import com.eldraft.backend.repository.DeclarationContext
import com.eldraft.backend.repository.PlayerAttendanceRow
import java.time.Clock
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AttendanceDeclarationServiceTest {

    private val convocatoryId = UUID.randomUUID()
    private val organizerId = UUID.randomUUID()
    private val scheduledAt = LocalDateTime.of(2026, 6, 10, 19, 0, 0)

    /**
     * Repo falso en memoria. [players] son los aprobados con su estado de escaneo.
     * Las marcas de no-show se guardan en [marks]; registra qué jugadores fueron
     * recomputados para verificar que la penalización (reversible) se aplica.
     */
    private class FakeRepo(
        val organizer: UUID,
        val scheduledAt: LocalDateTime,
        var players: List<PlayerAttendanceRow>,
        val organizerNoShow: Boolean = false,
    ) : AttendanceDeclarationRepository() {
        var marks: Set<UUID> = players.filter { it.markedNoShow }.map { it.playerId }.toSet()
        val recomputedAttendance = mutableSetOf<UUID>()
        val recomputedResponsibility = mutableSetOf<UUID>()
        var confirmed = false

        override fun context(convocatoryId: UUID) =
            DeclarationContext(
                organizerId = organizer,
                scheduledAt = scheduledAt,
                organizerNoShow = organizerNoShow,
            )

        override fun approvedPlayers(convocatoryId: UUID): List<PlayerAttendanceRow> =
            players.map { it.copy(markedNoShow = it.playerId in marks) }

        override fun replaceMarks(convocatoryId: UUID, absentPlayerIds: Set<UUID>): Set<UUID> {
            val affected = marks + absentPlayerIds
            marks = absentPlayerIds
            return affected
        }

        override fun recomputeAttendance(playerId: UUID) { recomputedAttendance.add(playerId) }
        override fun recomputeResponsibility(playerId: UUID) { recomputedResponsibility.add(playerId) }
        override fun markOrganizerConfirmed(convocatoryId: UUID) { confirmed = true }
    }

    private fun clockAt(at: LocalDateTime): Clock =
        Clock.fixed(at.toInstant(ZoneOffset.UTC), ZoneId.of("UTC"))

    private fun row(scanned: Boolean = false, markedNoShow: Boolean = false) = PlayerAttendanceRow(
        playerId = UUID.randomUUID(),
        name = "Jugador",
        avatarUrl = null,
        positionPrimary = null,
        scanned = scanned,
        markedNoShow = markedNoShow,
    )

    // Tras el cierre del partido (cierre a +45min).
    private val afterClose = scheduledAt.plusMinutes(50)

    // --- Permisos ---

    @Test
    fun solo_el_organizador_declara() {
        val p = row()
        val repo = FakeRepo(organizerId, scheduledAt, listOf(p))
        val svc = AttendanceDeclarationService(repo, clockAt(afterClose))
        val intruso = UUID.randomUUID()
        assertFailsWith<DeclarationForbidden> { svc.declare(convocatoryId, intruso, setOf(p.playerId)) }
    }

    @Test
    fun convocatoria_inexistente_falla() {
        val repo = object : AttendanceDeclarationRepository() {
            override fun context(convocatoryId: UUID): DeclarationContext? = null
        }
        val svc = AttendanceDeclarationService(repo, clockAt(afterClose))
        assertFailsWith<DeclarationNotFound> { svc.declare(convocatoryId, organizerId, emptySet()) }
    }

    @Test
    fun organizador_marcado_no_show_no_puede_declarar() {
        // El consenso lo marcó a él como ausente: no estuvo, no da fe de nadie.
        val p = row()
        val repo = FakeRepo(organizerId, scheduledAt, listOf(p), organizerNoShow = true)
        val svc = AttendanceDeclarationService(repo, clockAt(afterClose))
        assertFailsWith<DeclarationForbidden> {
            svc.declare(convocatoryId, organizerId, setOf(p.playerId))
        }
    }

    @Test
    fun organizador_marcado_no_show_no_ve_la_lista() {
        val repo = FakeRepo(organizerId, scheduledAt, listOf(row()), organizerNoShow = true)
        val svc = AttendanceDeclarationService(repo, clockAt(afterClose))
        assertFailsWith<DeclarationForbidden> {
            svc.attendanceList(convocatoryId, organizerId)
        }
    }

    // --- Ventana ---

    @Test
    fun declarar_antes_del_cierre_falla() {
        val p = row()
        val repo = FakeRepo(organizerId, scheduledAt, listOf(p))
        // 5 min tras el inicio: el partido aún no cierra (cierre a +45min).
        val svc = AttendanceDeclarationService(repo, clockAt(scheduledAt.plusMinutes(5)))
        assertFailsWith<DeclarationWindowClosed> { svc.declare(convocatoryId, organizerId, setOf(p.playerId)) }
    }

    // --- Plazo de declaración (inicio + 48 h) ---

    @Test
    fun declarar_justo_antes_del_plazo_se_acepta() {
        val p = row()
        val repo = FakeRepo(organizerId, scheduledAt, listOf(p))
        val svc = AttendanceDeclarationService(repo, clockAt(scheduledAt.plusHours(48).minusMinutes(1)))
        svc.declare(convocatoryId, organizerId, setOf(p.playerId))
        assertTrue(repo.confirmed)
    }

    @Test
    fun declarar_pasado_el_plazo_falla_sin_tocar_nada() {
        val p = row()
        val repo = FakeRepo(organizerId, scheduledAt, listOf(p))
        val svc = AttendanceDeclarationService(repo, clockAt(scheduledAt.plusHours(48).plusMinutes(1)))
        val e = assertFailsWith<DeclarationWindowClosed> { svc.declare(convocatoryId, organizerId, setOf(p.playerId)) }
        assertEquals("El plazo para declarar la asistencia ya cerró", e.message)
        assertTrue(repo.marks.isEmpty())
        assertFalse(repo.confirmed)
    }

    @Test
    fun re_declarar_pasado_el_plazo_tampoco_se_puede_pero_la_lista_se_sigue_leyendo() {
        val previo = row(markedNoShow = true)
        val repo = FakeRepo(organizerId, scheduledAt, listOf(previo))
        val svc = AttendanceDeclarationService(repo, clockAt(scheduledAt.plusHours(48)))
        assertFailsWith<DeclarationWindowClosed> { svc.declare(convocatoryId, organizerId, emptySet()) }
        assertTrue(repo.recomputedAttendance.isEmpty())
        assertEquals(1, svc.attendanceList(convocatoryId, organizerId).size)
    }

    // --- Validación de la lista ---

    @Test
    fun no_se_puede_marcar_a_quien_escaneo() {
        val presente = row(scanned = true)
        val repo = FakeRepo(organizerId, scheduledAt, listOf(presente))
        val svc = AttendanceDeclarationService(repo, clockAt(afterClose))
        assertFailsWith<DeclarationForbidden> {
            svc.declare(convocatoryId, organizerId, setOf(presente.playerId))
        }
    }

    @Test
    fun no_se_puede_marcar_a_un_no_aprobado() {
        val p = row()
        val repo = FakeRepo(organizerId, scheduledAt, listOf(p))
        val svc = AttendanceDeclarationService(repo, clockAt(afterClose))
        val ajeno = UUID.randomUUID()
        assertFailsWith<DeclarationForbidden> { svc.declare(convocatoryId, organizerId, setOf(ajeno)) }
    }

    // --- Declaración válida ---

    @Test
    fun declarar_marca_y_recalcula_a_los_afectados() {
        val ausente = row()
        val presente = row()
        val repo = FakeRepo(organizerId, scheduledAt, listOf(ausente, presente))
        val svc = AttendanceDeclarationService(repo, clockAt(afterClose))

        val result = svc.declare(convocatoryId, organizerId, setOf(ausente.playerId))

        assertEquals(setOf(ausente.playerId), repo.marks)
        assertTrue(ausente.playerId in repo.recomputedAttendance)
        assertTrue(ausente.playerId in repo.recomputedResponsibility)
        assertTrue(result.first { it.playerId == ausente.playerId }.markedNoShow)
        assertFalse(result.first { it.playerId == presente.playerId }.markedNoShow)
        // Declarar confirma la presencia del organizador (bloquea reportes en su contra).
        assertTrue(repo.confirmed)
    }

    @Test
    fun lista_vacia_marca_a_todos_presentes() {
        val a = row(markedNoShow = true)
        val repo = FakeRepo(organizerId, scheduledAt, listOf(a))
        val svc = AttendanceDeclarationService(repo, clockAt(afterClose))

        val result = svc.declare(convocatoryId, organizerId, emptySet())

        assertTrue(repo.marks.isEmpty())
        assertFalse(result.first().markedNoShow)
        // Aun con lista vacía, declarar confirma la presencia del organizador.
        assertTrue(repo.confirmed)
    }

    // --- Reversibilidad ---

    @Test
    fun quitar_a_alguien_de_la_lista_lo_recalcula() {
        // Parte con un ausente ya marcado; al re-declarar con lista vacía, ese
        // jugador debe recalcularse (para revertir su penalización).
        val previo = row(markedNoShow = true)
        val repo = FakeRepo(organizerId, scheduledAt, listOf(previo))
        val svc = AttendanceDeclarationService(repo, clockAt(afterClose))

        svc.declare(convocatoryId, organizerId, emptySet())

        assertTrue(repo.marks.isEmpty())
        assertTrue(previo.playerId in repo.recomputedAttendance)
        assertTrue(previo.playerId in repo.recomputedResponsibility)
    }

    // --- attendanceList ---

    @Test
    fun lista_solo_la_ve_el_organizador() {
        val repo = FakeRepo(organizerId, scheduledAt, listOf(row()))
        val svc = AttendanceDeclarationService(repo, clockAt(afterClose))
        assertFailsWith<DeclarationForbidden> {
            svc.attendanceList(convocatoryId, UUID.randomUUID())
        }
        // El organizador sí.
        assertEquals(1, svc.attendanceList(convocatoryId, organizerId).size)
    }

    // --- perfil de pruebas (GameRules.TESTING) ---

    @Test
    fun con_el_perfil_de_pruebas_se_declara_a_mas_5_y_no_antes() {
        val p = row()
        val early = AttendanceDeclarationService(
            FakeRepo(organizerId, scheduledAt, listOf(p)),
            clockAt(scheduledAt.plusMinutes(4).plusSeconds(59)),
            GameRules.TESTING,
        )
        assertFailsWith<DeclarationWindowClosed> { early.declare(convocatoryId, organizerId, setOf(p.playerId)) }

        val repo = FakeRepo(organizerId, scheduledAt, listOf(p))
        val onTime = AttendanceDeclarationService(repo, clockAt(scheduledAt.plusMinutes(5)), GameRules.TESTING)
        onTime.declare(convocatoryId, organizerId, setOf(p.playerId))
        assertTrue(repo.confirmed)
    }

    @Test
    fun con_el_perfil_de_pruebas_el_plazo_de_declarar_cierra_a_mas_30() {
        val p = row()
        val late = AttendanceDeclarationService(
            FakeRepo(organizerId, scheduledAt, listOf(p)),
            clockAt(scheduledAt.plusMinutes(30)),
            GameRules.TESTING,
        )
        assertFailsWith<DeclarationWindowClosed> { late.declare(convocatoryId, organizerId, setOf(p.playerId)) }
    }
    // --- Tarjetas (capa 3c): rojas por ausencia ---

    @Test
    fun declarar_avisa_a_las_tarjetas_el_conjunto_exacto_de_ausentes_con_la_hora_del_partido() {
        val ausente = row()
        val otroAusente = row()
        val presente = row(scanned = true)
        val llego = row()
        val repo = FakeRepo(organizerId, scheduledAt, listOf(ausente, otroAusente, presente, llego))
        val cards = RecordingCardHooks()
        val svc = AttendanceDeclarationService(repo, clockAt(afterClose), cards = cards)

        svc.declare(convocatoryId, organizerId, setOf(ausente.playerId, otroAusente.playerId))

        assertEquals(
            listOf(RecordingCardHooks.AbsencesCall(convocatoryId, scheduledAt, setOf(ausente.playerId, otroAusente.playerId))),
            cards.absences,
        )
    }

    @Test
    fun redeclarar_sin_ausentes_avisa_el_conjunto_vacio_para_revocar() {
        val p = row()
        val repo = FakeRepo(organizerId, scheduledAt, listOf(p))
        val cards = RecordingCardHooks()
        val svc = AttendanceDeclarationService(repo, clockAt(afterClose), cards = cards)

        svc.declare(convocatoryId, organizerId, setOf(p.playerId))
        svc.declare(convocatoryId, organizerId, emptySet())

        assertEquals(listOf(setOf(p.playerId), emptySet()), cards.absences.map { it.absentIds })
        assertTrue(cards.absences.all { it.scheduledAt == scheduledAt && it.convocatoryId == convocatoryId })
    }

    @Test
    fun declaracion_rechazada_no_avisa_a_las_tarjetas() {
        val presente = row(scanned = true)
        val p = row()
        val repo = FakeRepo(organizerId, scheduledAt, listOf(presente, p))
        val cards = RecordingCardHooks()

        // Marca a quien escaneó: se rechaza.
        assertFailsWith<DeclarationForbidden> {
            AttendanceDeclarationService(repo, clockAt(afterClose), cards = cards)
                .declare(convocatoryId, organizerId, setOf(presente.playerId))
        }
        // Antes del cierre: ventana cerrada.
        assertFailsWith<DeclarationWindowClosed> {
            AttendanceDeclarationService(repo, clockAt(scheduledAt.plusMinutes(5)), cards = cards)
                .declare(convocatoryId, organizerId, setOf(p.playerId))
        }
        assertEquals(emptyList(), cards.absences)
    }
}
