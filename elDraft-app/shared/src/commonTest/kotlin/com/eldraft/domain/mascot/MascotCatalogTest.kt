package com.eldraft.domain.mascot

import com.eldraft.domain.season.StreakStatus

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MascotCatalogTest {
    private val pushTypes = listOf(
        "new_convocatory", "new_postulation", "team_priority",
        "postulation_approved", "team_invite",
        "postulation_rejected", "postulation_cancelled", "postulation_withdrawn", "convocatory_cancelled",
        "convocatory_reminder", "team_window_opened", "streak_at_risk",
        "team_member_joined", "match_filled", "badge_earned",
        "league_promoted", "league_demoted",
    )

    @Test
    fun hay_once_gestos_con_claves_unicas() {
        assertEquals(11, MascotGesture.entries.size)
        assertEquals(11, MascotGesture.entries.map { it.key }.toSet().size)
    }

    @Test
    fun todo_rango_cae_en_los_30_cuadros_y_el_cuadro_fijo_dentro_del_bucle() {
        for (g in MascotGesture.entries) {
            assertTrue(g.loopStart in 1..g.loopEnd, g.key)
            assertTrue(g.loopEnd in 0 until MascotSheet.FRAME_COUNT, g.key)
            assertTrue(g.stillFrame in g.loopStart..g.loopEnd, g.key)
            g.visitFrame?.let { assertTrue(it in 1 until g.loopStart, "${g.key}: la visita va antes del bucle") }
        }
    }

    @Test
    fun solo_parpadeo_guino_y_esperando_tienen_visita() {
        assertEquals(
            setOf(MascotGesture.PARPADEO, MascotGesture.GUINO, MascotGesture.ESPERANDO),
            MascotGesture.entries.filter { it.hasVisit }.toSet(),
        )
    }

    @Test
    fun la_hoja_de_6x5_ubica_cada_cuadro() {
        assertEquals(MascotSheet.FRAME_COUNT, MascotSheet.SHEET_COLUMNS * MascotSheet.SHEET_ROWS)
        assertEquals(0, MascotSheet.offsetX(0)); assertEquals(0, MascotSheet.offsetY(0))
        assertEquals(1500, MascotSheet.offsetX(5)); assertEquals(0, MascotSheet.offsetY(5))
        assertEquals(0, MascotSheet.offsetX(6)); assertEquals(300, MascotSheet.offsetY(6))
        assertEquals(1500, MascotSheet.offsetX(29)); assertEquals(1200, MascotSheet.offsetY(29))
    }

    @Test
    fun cada_push_conocida_resuelve_a_un_momento() {
        for (type in pushTypes) assertNotNull(momentForPush(type), type)
        assertEquals(pushTypes.toSet(), MascotMoment.entries.mapNotNull { it.pushType }.toSet())
    }

    @Test
    fun push_desconocida_o_sin_tipo_no_tiene_momento() {
        assertNull(momentForPush(null))
        assertNull(momentForPush("otra_cosa"))
        assertNull(momentForPush(""))
    }

    @Test
    fun gestos_por_momento_segun_el_plan() {
        val expected = mapOf(
            "new_convocatory" to MascotGesture.SORPRENDIDO,
            "new_postulation" to MascotGesture.SORPRENDIDO,
            "team_priority" to MascotGesture.SORPRENDIDO,
            "postulation_approved" to MascotGesture.GUINO,
            "team_invite" to MascotGesture.GUINO,
            "postulation_rejected" to MascotGesture.TRISTE,
            "postulation_cancelled" to MascotGesture.TRISTE,
            "postulation_withdrawn" to MascotGesture.TRISTE,
            "convocatory_cancelled" to MascotGesture.TRISTE,
            "convocatory_reminder" to MascotGesture.PREOCUPADO,
            "team_window_opened" to MascotGesture.TRANQUILO,
            "streak_at_risk" to MascotGesture.PICARO,
            "team_member_joined" to MascotGesture.GUINO,
            "match_filled" to MascotGesture.CELEBRANDO,
            "badge_earned" to MascotGesture.CELEBRANDO,
            "league_promoted" to MascotGesture.CELEBRANDO,
            "league_demoted" to MascotGesture.PICARO,
        )
        for ((type, gesture) in expected) assertEquals(gesture, momentForPush(type)?.gesture, type)
        assertEquals(MascotGesture.PARPADEO, MascotMoment.IDLE.gesture)
        assertEquals(MascotGesture.TRANQUILO, momentForReview(hasInvalidZones = false).gesture)
        assertEquals(MascotGesture.PREOCUPADO, momentForReview(hasInvalidZones = true).gesture)
    }

    @Test
    fun los_momentos_de_celebracion_celebran_y_no_vienen_de_push() {
        assertEquals(MascotGesture.CELEBRANDO, MascotMoment.MATCH_FILLED.gesture)
        for (m in listOf(MascotMoment.MATCH_SUMMARY, MascotMoment.LEVEL_UP, MascotMoment.STREAK_SECURED)) {
            assertEquals(MascotGesture.CELEBRANDO, m.gesture, m.name)
            assertNull(m.pushType, m.name)
        }
    }

    @Test
    fun partido_completo_tambien_llega_por_push() {
        assertEquals(MascotMoment.MATCH_FILLED, momentForPush("match_filled"))
        assertEquals(MascotGesture.CELEBRANDO, momentForPush("match_filled")?.gesture)
    }

    @Test
    fun insignia_ganada_celebra_y_bloqueada_espera() {
        assertEquals(MascotGesture.CELEBRANDO, MascotMoment.BADGE_EARNED.gesture)
        assertEquals(MascotMoment.BADGE_EARNED, momentForPush("badge_earned"))
        assertEquals(MascotGesture.ESPERANDO, MascotMoment.BADGE_LOCKED.gesture)
        assertNull(MascotMoment.BADGE_LOCKED.pushType)
        assertEquals(MascotMoment.BADGE_EARNED, momentForBadge(earned = true))
        assertEquals(MascotMoment.BADGE_LOCKED, momentForBadge(earned = false))
    }

    @Test
    fun tarjeta_recibida_pone_cara_de_bravo_y_no_viene_de_push() {
        assertEquals(MascotGesture.BRAVO, MascotMoment.CARD_RECEIVED.gesture)
        assertNull(MascotMoment.CARD_RECEIVED.pushType)
    }

    @Test
    fun partido_sin_registro_se_preocupa_y_no_viene_de_push() {
        assertEquals(MascotGesture.PREOCUPADO, MascotMoment.MATCH_UNRECORDED.gesture)
        assertNull(MascotMoment.MATCH_UNRECORDED.pushType)
    }

    @Test
    fun los_momentos_de_liga_vienen_de_su_push() {
        assertEquals(MascotMoment.LEAGUE_PROMOTED, momentForPush("league_promoted"))
        assertEquals(MascotMoment.LEAGUE_DEMOTED, momentForPush("league_demoted"))
        assertEquals(MascotGesture.CELEBRANDO, MascotMoment.LEAGUE_PROMOTED.gesture)
        assertEquals(MascotGesture.PICARO, MascotMoment.LEAGUE_DEMOTED.gesture)
    }

    @Test
    fun la_clave_devuelve_su_gesto() {
        for (g in MascotGesture.entries) assertEquals(g, MascotGesture.fromKey(g.key))
        assertNull(MascotGesture.fromKey("nada"))
    }

    @Test
    fun racha_en_peligro_usa_picaro() {
        assertEquals(MascotGesture.PICARO, MascotMoment.STREAK_AT_RISK.gesture)
        assertEquals(MascotMoment.STREAK_AT_RISK, momentForPush("streak_at_risk"))
        assertEquals(MascotMoment.STREAK_AT_RISK, momentForStreak(StreakStatus.AT_RISK))
        assertEquals(MascotMoment.STREAK_AT_RISK, momentForStreak(StreakStatus.AT_RISK_COVERED))
        assertEquals(MascotMoment.STREAK_SECURED, momentForStreak(StreakStatus.SECURED))
        assertEquals(MascotMoment.IDLE, momentForStreak(StreakStatus.START))
    }
}
