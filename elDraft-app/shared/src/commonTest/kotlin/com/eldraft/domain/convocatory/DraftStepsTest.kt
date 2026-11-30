package com.eldraft.domain.convocatory

import kotlinx.datetime.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DraftStepsTest {
    private val now = LocalDateTime(2026, 5, 10, 18, 0)
    private val valid = DraftInput(
        slotCount = 10,
        hasPositions = true,
        hasLocation = true,
        scheduledAt = LocalDateTime(2026, 5, 10, 20, 0),
        now = now,
        ambiente = "Recocha",
    )

    @Test
    fun con_datos_validos_todos_los_pasos_avanzan_y_se_puede_publicar() {
        for (s in DraftStep.entries) assertTrue(canAdvance(s, valid), s.name)
        assertTrue(canPublish(valid))
    }

    @Test
    fun cupos_vacios_bloquean_la_cancha() {
        assertFalse(canAdvance(DraftStep.LINEUP, valid.copy(hasPositions = false)))
    }

    @Test
    fun limites_de_cupos_0_1_30_y_31() {
        assertFalse(canAdvance(DraftStep.LINEUP, valid.copy(slotCount = 0)))
        assertTrue(canAdvance(DraftStep.LINEUP, valid.copy(slotCount = 1)))
        assertTrue(canAdvance(DraftStep.LINEUP, valid.copy(slotCount = 30)))
        assertFalse(canAdvance(DraftStep.LINEUP, valid.copy(slotCount = 31)))
    }

    @Test
    fun sin_ubicacion_bloquea_el_paso_de_ubicacion() {
        assertFalse(canAdvance(DraftStep.LOCATION, valid.copy(hasLocation = false)))
    }

    @Test
    fun fecha_justo_en_el_minimo_bloquea_y_un_minuto_despues_avanza() {
        val min = LocalDateTime(2026, 5, 10, 19, 0)
        assertFalse(canAdvance(DraftStep.DETAILS, valid.copy(scheduledAt = min)))
        assertFalse(canAdvance(DraftStep.DETAILS, valid.copy(scheduledAt = LocalDateTime(2026, 5, 10, 18, 30))))
        assertTrue(canAdvance(DraftStep.DETAILS, valid.copy(scheduledAt = LocalDateTime(2026, 5, 10, 19, 1))))
    }

    @Test
    fun ambiente_en_blanco_bloquea_extras() {
        assertFalse(canAdvance(DraftStep.DETAILS, valid.copy(ambiente = "")))
        assertFalse(canAdvance(DraftStep.DETAILS, valid.copy(ambiente = "   ")))
    }

    @Test
    fun equipo_activado_sin_equipo_o_sin_ventana_bloquea_extras() {
        val on = valid.copy(teamEnabled = true)
        assertFalse(canAdvance(DraftStep.DETAILS, on))
        assertFalse(canAdvance(DraftStep.DETAILS, on.copy(selectedTeamId = "t1")))
        assertFalse(canAdvance(DraftStep.DETAILS, on.copy(teamWindow = 30)))
        assertTrue(canAdvance(DraftStep.DETAILS, on.copy(selectedTeamId = "t1", teamWindow = 30)))
    }

    @Test
    fun equipo_desactivado_no_exige_equipo() {
        assertTrue(canAdvance(DraftStep.DETAILS, valid.copy(teamEnabled = false, selectedTeamId = null, teamWindow = null)))
    }

    @Test
    fun equipo_activado_sin_equipos_en_la_lista_no_cuenta() {
        val r = resolveTeamSelection(teamEnabled = true, availableTeamIds = emptyList(), selectedTeamId = "t1")
        assertFalse(r.active)
        assertNull(r.teamId)
    }

    @Test
    fun equipo_guardado_que_ya_no_esta_en_la_lista_se_trata_como_no_elegido() {
        val r = resolveTeamSelection(true, listOf("t2"), "t1")
        assertTrue(r.active)
        assertNull(r.teamId)
    }

    @Test
    fun equipo_valido_y_activado_se_conserva() {
        assertEquals(TeamSelection(true, "t1"), resolveTeamSelection(true, listOf("t1", "t2"), "t1"))
    }

    @Test
    fun equipo_desactivado_no_esta_activo_aunque_haya_equipos() {
        assertFalse(resolveTeamSelection(false, listOf("t1"), "t1").active)
    }

    @Test
    fun cancha_no_tiene_anterior_y_review_no_tiene_siguiente() {
        assertNull(DraftStep.LINEUP.previous())
        assertNull(DraftStep.REVIEW.next())
        assertEquals(DraftStep.LOCATION, DraftStep.LINEUP.next())
        assertEquals(DraftStep.DETAILS, DraftStep.REVIEW.previous())
    }

    @Test
    fun numero_y_total_para_el_indicador() {
        assertEquals(4, DraftStep.total)
        assertEquals(1, DraftStep.LINEUP.number)
        assertEquals(4, DraftStep.REVIEW.number)
    }

    @Test
    fun no_se_puede_publicar_si_falla_cualquier_paso() {
        assertFalse(canPublish(valid.copy(slotCount = 0)))
        assertFalse(canPublish(valid.copy(hasLocation = false)))
        assertFalse(canPublish(valid.copy(scheduledAt = now)))
        assertFalse(canPublish(valid.copy(ambiente = "")))
        assertFalse(canPublish(valid.copy(teamEnabled = true)))
        assertFalse(isComplete(DraftStep.REVIEW, valid.copy(hasLocation = false)))
    }

    @Test
    fun ambiente_ready_solo_con_texto() {
        assertTrue(valid.ambienteReady)
        assertFalse(valid.copy(ambiente = " ").ambienteReady)
    }

    @Test
    fun details_bloquea_con_fecha_invalida_sin_ambiente_o_equipo_incompleto() {
        assertFalse(canAdvance(DraftStep.DETAILS, valid.copy(scheduledAt = now)))
        assertFalse(canAdvance(DraftStep.DETAILS, valid.copy(ambiente = "")))
        assertFalse(canAdvance(DraftStep.DETAILS, valid.copy(teamEnabled = true, selectedTeamId = "t1")))
    }
}
