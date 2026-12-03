package com.eldraft.backend.service

import com.eldraft.backend.repository.AttendanceDeclarationRepository
import com.eldraft.backend.repository.NoShowContext
import com.eldraft.backend.repository.NoShowRepository
import com.eldraft.backend.repository.PlayerAttendanceRow
import com.eldraft.backend.repository.RatingRepository
import com.eldraft.backend.repository.TeammateRecord
import java.time.LocalDateTime
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Reglas de qué partido terminado sigue apareciendo en las listas, con repos
 * falsos (sin base de datos).
 */
class MatchLifecycleTest {

    private val convocatoryId = UUID.randomUUID()
    private val organizerId = UUID.randomUUID()
    private val playerId = UUID.randomUUID()
    private val start: LocalDateTime = LocalDateTime.of(2026, 8, 16, 20, 0)

    /** [attendees] escanearon; [raters] pueden calificar (por defecto, los que escanearon). */
    private class FakeRatings(
        private val attendees: Set<UUID> = emptySet(),
        private val mates: List<TeammateRecord> = emptyList(),
        private val raters: Set<UUID> = attendees,
    ) : RatingRepository() {
        override fun attended(convocatoryId: UUID, userId: UUID) = userId in attendees
        override fun hasAnyScan(convocatoryId: UUID) = attendees.isNotEmpty()
        override fun canRate(convocatoryId: UUID, userId: UUID) = userId in raters
        override fun teammates(convocatoryId: UUID, requesterId: UUID) = mates
    }

    private class FakeDeclarations(
        private val approved: List<PlayerAttendanceRow> = emptyList(),
    ) : AttendanceDeclarationRepository() {
        override fun approvedPlayers(convocatoryId: UUID) = approved
    }

    private class FakeNoShow(
        private val ctx: NoShowContext?,
        private val reporters: Set<UUID> = emptySet(),
    ) : NoShowRepository() {
        override fun context(convocatoryId: UUID) = ctx
        override fun hasReported(convocatoryId: UUID, userId: UUID) = userId in reporters
    }

    private fun context(
        confirmed: Boolean = false,
        noShow: Boolean = false,
    ) = NoShowContext(
        organizerId = organizerId,
        scheduledAt = start,
        organizerNoShow = noShow,
        organizerConfirmed = confirmed,
    )

    private fun approvedPlayer() = PlayerAttendanceRow(
        playerId = playerId,
        name = "Jugador",
        avatarUrl = null,
        positionPrimary = null,
        scanned = false,
        markedNoShow = false,
    )

    private fun mate(rated: Boolean) = TeammateRecord(
        userId = UUID.randomUUID(),
        name = "Compañero",
        avatarUrl = null,
        positionPrimary = null,
        alreadyRated = rated,
    )

    private fun lifecycle(
        ratings: RatingRepository = FakeRatings(),
        declarations: AttendanceDeclarationRepository = FakeDeclarations(),
        noShow: NoShowRepository = FakeNoShow(context()),
    ) = MatchLifecycle(ratings, declarations, noShow)

    @Test
    fun el_partido_termina_45_minutos_despues_del_inicio() {
        val l = lifecycle()
        assertFalse(l.isOver(start, start.plusMinutes(44)))
        assertTrue(l.isOver(start, start.plusMinutes(45)))
    }

    @Test
    fun sin_jugadores_aprobados_el_organizador_no_tiene_nada_pendiente() {
        // El partido que nadie llegó a jugar: no hay asistencia que declarar ni
        // a quién calificar, así que desaparece en cuanto termina.
        val l = lifecycle(declarations = FakeDeclarations(emptyList()))
        assertFalse(l.organizerHasPending(convocatoryId, organizerId, start.plusHours(1)))
    }

    @Test
    fun con_aprobados_y_sin_declarar_el_organizador_tiene_pendiente() {
        val l = lifecycle(
            declarations = FakeDeclarations(listOf(approvedPlayer())),
            noShow = FakeNoShow(context(confirmed = false)),
        )
        assertTrue(l.organizerHasPending(convocatoryId, organizerId, start.plusHours(1)))
    }

    @Test
    fun organizador_que_declaro_sin_escanear_y_ya_califico_a_todos_sigue_visible_hasta_el_cierre_de_la_declaracion() {
        // Declarar cuenta como su asistencia (la declaración manda): sin escaneos
        // puede calificar. Aunque calificó a todos, puede corregir la declaración
        // hasta que cierra el plazo (a + 48 h), y entonces la tarjeta se va.
        val l = lifecycle(
            ratings = FakeRatings(raters = setOf(organizerId), mates = listOf(mate(rated = true))),
            declarations = FakeDeclarations(listOf(approvedPlayer())),
            noShow = FakeNoShow(context(confirmed = true)),
        )
        assertTrue(l.organizerHasPending(convocatoryId, organizerId, start.plusHours(1)))
        assertFalse(l.organizerHasPending(convocatoryId, organizerId, start.plusHours(48)))
    }

    @Test
    fun organizador_que_declaro_a_todos_ausentes_conserva_la_tarjeta_para_corregir() {
        // Declaró y nadie quedó presente (ni él puede calificar): no hay nada que
        // calificar, pero la declaración se puede corregir hasta a + 48 h.
        val l = lifecycle(
            ratings = FakeRatings(),
            declarations = FakeDeclarations(listOf(approvedPlayer())),
            noShow = FakeNoShow(context(confirmed = true)),
        )
        assertTrue(l.organizerHasPending(convocatoryId, organizerId, start.plusHours(1)))
        assertTrue(l.organizerHasPending(convocatoryId, organizerId, start.plusHours(48).minusMinutes(1)))
        assertFalse(l.organizerHasPending(convocatoryId, organizerId, start.plusHours(48)))
    }

    @Test
    fun organizador_con_calificaciones_pendientes_sigue_visible() {
        val l = lifecycle(
            ratings = FakeRatings(attendees = setOf(organizerId), mates = listOf(mate(rated = false))),
            declarations = FakeDeclarations(listOf(approvedPlayer())),
            noShow = FakeNoShow(context(confirmed = true)),
        )
        assertTrue(l.organizerHasPending(convocatoryId, organizerId, start.plusHours(1)))
    }

    @Test
    fun organizador_que_ya_califico_a_todos_sigue_visible_hasta_el_cierre_de_la_declaracion() {
        val l = lifecycle(
            ratings = FakeRatings(attendees = setOf(organizerId), mates = listOf(mate(rated = true))),
            declarations = FakeDeclarations(listOf(approvedPlayer())),
            noShow = FakeNoShow(context(confirmed = true)),
        )
        assertTrue(l.organizerHasPending(convocatoryId, organizerId, start.plusHours(1)))
        assertFalse(l.organizerHasPending(convocatoryId, organizerId, start.plusHours(48)))
    }

    @Test
    fun el_jugador_conserva_el_partido_mientras_pueda_reportar_el_no_show() {
        // Si el organizador no llegó nadie escaneó el QR, así que el jugador no
        // puede calificar: sin esta condición la tarjeta se iría justo cuando
        // más falta hace.
        val l = lifecycle(noShow = FakeNoShow(context(confirmed = false)))
        assertTrue(l.playerHasPending(convocatoryId, playerId, start.plusHours(2)))
    }

    @Test
    fun cerrada_la_ventana_y_sin_registro_el_jugador_conserva_la_tarjeta_24_horas_mas() {
        // Sin escaneos ni declaración a + 48 h: el partido queda "sin registro" y
        // la tarjeta se ve hasta a + 72 h para explicar por qué no se califica.
        val l = lifecycle(noShow = FakeNoShow(context(confirmed = false)))
        assertTrue(l.playerHasPending(convocatoryId, playerId, start.plusHours(49)))
        assertTrue(l.playerHasPending(convocatoryId, playerId, start.plusHours(72).minusMinutes(1)))
        assertFalse(l.playerHasPending(convocatoryId, playerId, start.plusHours(72)))
    }

    @Test
    fun cerrada_la_ventana_con_escaneos_ajenos_el_jugador_que_no_escaneo_no_tiene_nada() {
        // Hubo registro (otro escaneó) pero este jugador no puede calificar y ya
        // no puede reportar: no hay tarjeta de "sin registro" que mostrar.
        val l = lifecycle(
            ratings = FakeRatings(attendees = setOf(organizerId)),
            noShow = FakeNoShow(context(confirmed = false)),
        )
        assertFalse(l.playerHasPending(convocatoryId, playerId, start.plusHours(49)))
    }

    @Test
    fun ya_reportado_el_no_show_no_cuenta_como_pendiente_si_el_registro_ya_esta_hecho() {
        // Con el registro PENDING la tarjeta se conserva (decisión 9, más abajo).
        val l = lifecycle(
            ratings = FakeRatings(attendees = setOf(organizerId)),
            noShow = FakeNoShow(context(), reporters = setOf(playerId)),
        )
        assertFalse(l.playerHasPending(convocatoryId, playerId, start.plusHours(2)))
    }

    @Test
    fun calificar_mantiene_el_partido_aunque_la_ventana_de_no_show_cierre() {
        val l = lifecycle(
            ratings = FakeRatings(attendees = setOf(playerId), mates = listOf(mate(rated = false))),
            noShow = FakeNoShow(context(confirmed = true)),
        )
        assertTrue(l.playerHasPending(convocatoryId, playerId, start.plusHours(49)))
    }

    // --- declarar cuenta como asistencia (diagnóstico de la entrega 1/5) ---
    //
    // Reproducido contra el backend local: partido terminado, nadie escaneó, el
    // organizador declara (POST declare-attendance -> 200) pero
    // GET /convocatories/{id}/teammates sigue en 403 "Solo quienes asistieron
    // pueden calificar" para él y para el jugador, y la tarjeta sale de
    // /convocatories/mine y /postulations/mine: pendingRatings() exige escaneo.

    @Test
    fun organizador_que_declaro_sin_escaneos_conserva_el_partido_para_calificar() {
        val l = lifecycle(
            ratings = FakeRatings(raters = setOf(organizerId), mates = listOf(mate(rated = false))),
            declarations = FakeDeclarations(listOf(approvedPlayer())),
            noShow = FakeNoShow(context(confirmed = true)),
        )
        assertTrue(l.organizerHasPending(convocatoryId, organizerId, start.plusHours(1)))
    }

    @Test
    fun jugador_presente_en_la_declaracion_sin_escaneos_conserva_el_partido_para_calificar() {
        val l = lifecycle(
            ratings = FakeRatings(raters = setOf(playerId), mates = listOf(mate(rated = false))),
            declarations = FakeDeclarations(listOf(approvedPlayer())),
            noShow = FakeNoShow(context(confirmed = true)),
        )
        assertTrue(l.playerHasPending(convocatoryId, playerId, start.plusHours(1)))
    }

    @Test
    fun jugador_marcado_ausente_sin_nada_que_reportar_no_conserva_el_partido() {
        // Declarado ausente: no puede calificar, y la declaración ya bloquea el
        // reporte de no-show.
        val l = lifecycle(
            ratings = FakeRatings(raters = setOf(organizerId), mates = listOf(mate(rated = false))),
            noShow = FakeNoShow(context(confirmed = true)),
        )
        assertFalse(l.playerHasPending(convocatoryId, playerId, start.plusHours(1)))
    }

    // --- decisión 9: quien reportó sin consenso conserva la tarjeta ---

    @Test
    fun jugador_que_reporto_sin_consenso_con_registro_pendiente_conserva_la_tarjeta() {
        val l = lifecycle(noShow = FakeNoShow(context(), reporters = setOf(playerId)))
        // Ya no puede reportar ni calificar, pero el registro sigue abierto.
        assertTrue(l.playerHasPending(convocatoryId, playerId, start.plusHours(2)))
        assertTrue(l.playerHasPending(convocatoryId, playerId, start.plusHours(48).minusMinutes(1)))
        assertFalse(l.canRate(convocatoryId, playerId))
    }

    @Test
    fun tras_la_declaracion_que_lo_deja_presente_conserva_la_tarjeta_y_puede_calificar() {
        val l = lifecycle(
            ratings = FakeRatings(raters = setOf(playerId), mates = listOf(mate(rated = false))),
            noShow = FakeNoShow(context(confirmed = true), reporters = setOf(playerId)),
        )
        assertTrue(l.canRate(convocatoryId, playerId))
        assertTrue(l.playerHasPending(convocatoryId, playerId, start.plusHours(2)))
        assertTrue(l.playerHasPending(convocatoryId, playerId, start.plusHours(60)))
    }

    @Test
    fun tras_vencer_el_plazo_el_jugador_que_reporto_pasa_a_sin_registro_con_su_visibilidad() {
        val l = lifecycle(noShow = FakeNoShow(context(), reporters = setOf(playerId)))
        assertEquals(AttendanceRecord.UNRECORDED, l.attendanceRecord(convocatoryId, start.plusHours(48)))
        assertTrue(l.playerHasPending(convocatoryId, playerId, start.plusHours(48)))
        assertTrue(l.playerHasPending(convocatoryId, playerId, start.plusHours(72).minusMinutes(1)))
        assertFalse(l.playerHasPending(convocatoryId, playerId, start.plusHours(72)))
    }

    @Test
    fun consenso_que_marca_ausente_al_organizador_deja_la_tarjeta_sin_registro_de_inmediato() {
        val l = lifecycle(noShow = FakeNoShow(context(noShow = true), reporters = setOf(playerId)))
        assertEquals(AttendanceRecord.UNRECORDED, l.attendanceRecord(convocatoryId, start.plusHours(2)))
        assertTrue(l.playerHasPending(convocatoryId, playerId, start.plusHours(2)))
    }

    @Test
    fun con_el_registro_hecho_el_jugador_que_no_puede_calificar_no_conserva_la_tarjeta() {
        // Escaneó otro: RECORDED. A las 49 h este jugador no ve nada.
        val l = lifecycle(
            ratings = FakeRatings(attendees = setOf(organizerId)),
            noShow = FakeNoShow(context(), reporters = setOf(playerId)),
        )
        assertFalse(l.playerHasPending(convocatoryId, playerId, start.plusHours(2)))
        assertFalse(l.playerHasPending(convocatoryId, playerId, start.plusHours(49)))
    }

    // --- registro de asistencia y plazo de declaración ---

    @Test
    fun sin_escaneos_ni_declaracion_dentro_del_plazo_el_registro_esta_pendiente() {
        val l = lifecycle(noShow = FakeNoShow(context()))
        assertEquals(AttendanceRecord.PENDING, l.attendanceRecord(convocatoryId, start.plusHours(48).minusMinutes(1)))
    }

    @Test
    fun un_escaneo_o_una_declaracion_dejan_el_registro_hecho() {
        val scanned = lifecycle(ratings = FakeRatings(attendees = setOf(playerId)), noShow = FakeNoShow(context()))
        assertEquals(AttendanceRecord.RECORDED, scanned.attendanceRecord(convocatoryId, start.plusHours(60)))
        val declared = lifecycle(noShow = FakeNoShow(context(confirmed = true)))
        assertEquals(AttendanceRecord.RECORDED, declared.attendanceRecord(convocatoryId, start.plusHours(60)))
    }

    @Test
    fun vencido_el_plazo_sin_escaneos_ni_declaracion_queda_sin_registro() {
        val l = lifecycle(noShow = FakeNoShow(context()))
        assertEquals(AttendanceRecord.UNRECORDED, l.attendanceRecord(convocatoryId, start.plusHours(48)))
    }

    @Test
    fun consenso_que_marco_ausente_al_organizador_sin_escaneos_deja_sin_registro_de_inmediato() {
        val l = lifecycle(noShow = FakeNoShow(context(noShow = true)))
        assertEquals(AttendanceRecord.UNRECORDED, l.attendanceRecord(convocatoryId, start.plusMinutes(20)))
        // Con algún escaneo sí hubo registro aunque el organizador no llegara.
        val scanned = lifecycle(ratings = FakeRatings(attendees = setOf(playerId)), noShow = FakeNoShow(context(noShow = true)))
        assertEquals(AttendanceRecord.RECORDED, scanned.attendanceRecord(convocatoryId, start.plusMinutes(20)))
    }

    @Test
    fun el_organizador_deja_de_deber_la_declaracion_al_cerrar_el_plazo() {
        // Hubo escaneo de un jugador (registro hecho) y el organizador no escaneó:
        // mientras pueda declarar la tarjeta sigue; a + 48 h ya no le pide nada.
        val l = lifecycle(
            ratings = FakeRatings(attendees = setOf(playerId)),
            declarations = FakeDeclarations(listOf(approvedPlayer())),
            noShow = FakeNoShow(context(confirmed = false)),
        )
        assertTrue(l.organizerHasPending(convocatoryId, organizerId, start.plusHours(48).minusMinutes(1)))
        assertFalse(l.organizerHasPending(convocatoryId, organizerId, start.plusHours(48)))
    }

    @Test
    fun organizador_sin_registro_conserva_la_tarjeta_hasta_24_horas_despues_del_plazo() {
        val l = lifecycle(
            declarations = FakeDeclarations(listOf(approvedPlayer())),
            noShow = FakeNoShow(context(confirmed = false)),
        )
        assertTrue(l.organizerHasPending(convocatoryId, organizerId, start.plusHours(71)))
        assertFalse(l.organizerHasPending(convocatoryId, organizerId, start.plusHours(72)))
    }

    @Test
    fun organizador_marcado_ausente_con_registro_y_nada_por_calificar_no_conserva_la_tarjeta() {
        // Un jugador escaneó (registro RECORDED, así que no cuenta el margen de
        // "sin registro") y el consenso marcó ausente al organizador: no puede
        // declarar ni calificar, aunque aún esté dentro del plazo de declaración.
        val l = lifecycle(
            ratings = FakeRatings(attendees = setOf(playerId)),
            declarations = FakeDeclarations(listOf(approvedPlayer())),
            noShow = FakeNoShow(context(noShow = true)),
        )
        assertFalse(l.organizerHasPending(convocatoryId, organizerId, start.plusHours(1)))
    }

    @Test
    fun organizador_marcado_ausente_sin_escaneos_ve_la_tarjeta_sin_registro_hasta_el_margen() {
        val l = lifecycle(
            declarations = FakeDeclarations(listOf(approvedPlayer())),
            noShow = FakeNoShow(context(noShow = true)),
        )
        assertTrue(l.organizerHasPending(convocatoryId, organizerId, start.plusHours(1)))
        assertFalse(l.organizerHasPending(convocatoryId, organizerId, start.plusHours(72)))
    }

    @Test
    fun can_rate_delega_en_el_repositorio_y_has_attended_sigue_siendo_solo_qr() {
        val l = lifecycle(ratings = FakeRatings(raters = setOf(playerId)))
        assertTrue(l.canRate(convocatoryId, playerId))
        assertFalse(l.hasAttended(convocatoryId, playerId))
    }

    // --- perfil de pruebas (GameRules.TESTING) ---

    @Test
    fun con_el_perfil_de_pruebas_el_partido_termina_a_mas_5_y_sin_registro_se_ve_hasta_mas_40() {
        val l = MatchLifecycle(FakeRatings(), FakeDeclarations(), FakeNoShow(context(confirmed = false)), GameRules.TESTING)
        assertFalse(l.isOver(start, start.plusMinutes(4).plusSeconds(59)))
        assertTrue(l.isOver(start, start.plusMinutes(5)))
        assertTrue(l.playerHasPending(convocatoryId, playerId, start.plusMinutes(29)))
        // Sin registro a + 30: la tarjeta sigue 10 min más.
        assertEquals(AttendanceRecord.UNRECORDED, l.attendanceRecord(convocatoryId, start.plusMinutes(30)))
        assertTrue(l.playerHasPending(convocatoryId, playerId, start.plusMinutes(39)))
        assertFalse(l.playerHasPending(convocatoryId, playerId, start.plusMinutes(40)))
    }
}

/**
 * MatchLifecycle que nunca reporta pendientes. Para los tests de otros servicios
 * que no ejercitan las listas: sus repos reales abrirían transacciones contra
 * una base de datos que no existe en un test unitario.
 */
internal fun inertMatchLifecycle() = MatchLifecycle(
    ratings = object : RatingRepository() {
        override fun attended(convocatoryId: UUID, userId: UUID) = false
        override fun canRate(convocatoryId: UUID, userId: UUID) = false
        override fun hasAnyScan(convocatoryId: UUID) = false
    },
    declarations = inertDeclarations(),
    noShow = inertNoShow(),
)

internal fun inertDeclarations() = object : AttendanceDeclarationRepository() {
    override fun approvedPlayers(convocatoryId: UUID) = emptyList<PlayerAttendanceRow>()
}

internal fun inertNoShow() = object : NoShowRepository() {
    override fun context(convocatoryId: UUID): NoShowContext? = null
}
