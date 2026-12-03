package com.eldraft.backend.service

import com.eldraft.backend.routes.toDto
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * El ancla anti-regresión del perfil de pruebas: [GameRules.PRODUCTION] tiene
 * que reproducir, fila por fila, los valores que producción usaba antes de que
 * las constantes se mudaran aquí. Si uno de estos asserts falla, cambió
 * producción.
 */
class GameRulesTest {

    private val p = GameRules.PRODUCTION
    private val t = GameRules.TESTING

    @Test
    fun produccion_conserva_cada_valor_de_siempre() {
        assertEquals(RulesProfile.PRODUCTION, p.profile)
        assertEquals("production", p.profile.key)
        assertFalse(p.isTesting)
        // 1. Anticipación mínima para crear (> 60 min; solo la app la valida).
        assertEquals(Duration.ofMinutes(60), p.createMinLead)
        // 2-3. Ventana del QR: de 60 min antes a 45 min después.
        assertEquals(Duration.ofMinutes(60), p.scanOpensBefore)
        assertEquals(Duration.ofMinutes(45), p.scanClosesAfter)
        // 4. Fin del partido.
        assertEquals(Duration.ofMinutes(45), p.matchEnd)
        // 5. Gracia de liquidación: 1 min, se liquida a +46.
        assertEquals(Duration.ofMinutes(1), p.settleGrace)
        assertEquals(Duration.ofMinutes(46), p.pointsSettleAfter)
        // 6-7. Reporte de no-show: abre a +15 min, cierra a +48 h.
        assertEquals(Duration.ofMinutes(15), p.noShowOpensAfter)
        assertEquals(Duration.ofHours(48), p.noShowClosesAfter)
        // Declarar asistencia: cierra a + 48 h; la tarjeta "sin registro" sigue 24 h más.
        assertEquals(Duration.ofHours(48), p.declarationClosesAfter)
        assertEquals(Duration.ofHours(24), p.unrecordedVisibleFor)
        // 8. Compañerismo a las 24 h.
        assertEquals(Duration.ofHours(24), p.sportsmanshipAfter)
        // 9. Choque de horario: 60 min.
        assertEquals(Duration.ofMinutes(60), p.matchDuration)
        // 10-11. Penalizaciones: cancelar con ≤ 20 min, retirarse con < 60 min.
        assertEquals(20L, p.cancelPenaltyMinutes)
        assertEquals(60L, p.withdrawPenaltyMinutes)
        // 12-13. Ventana de equipo.
        assertEquals(listOf(30, 60, 120, 360), p.teamWindowOptionsMinutes)
        assertEquals(Duration.ofMinutes(60), p.teamWindowMinLead)
        // 14. Salvavidas: < 60 min.
        assertEquals(Duration.ofMinutes(60), p.lastMinutePostulation)
        // 15-17. Puntos: mínimo 4 asistentes, tope 2 por día, 2 calificaciones.
        assertEquals(4, p.minAttendees)
        assertEquals(2, p.maxMatchesPerDay)
        assertEquals(2, p.minRatings)
        // 18-20. Avisos: silencio 21:00-07:59, tope 1 por día, racha en peligro viernes 18-21.
        assertEquals(QuietHours(fromHour = 21, untilHour = 8), p.quietHours)
        assertTrue(p.pushDailyCap)
        assertEquals(StreakReminderWindow(DayOfWeek.FRIDAY, fromHour = 18, untilHour = 21), p.streakReminder)
        // 21. Ritmo del ciclo: el de la configuración.
        assertEquals(null, p.schedulerTickSeconds)
        // 22. Madrugador: antes de las 08:00.
        assertEquals(LocalTime.of(8, 0), p.earlyBirdBefore)
        // 23. Metas de insignias.
        assertEquals(null, p.badgeGoalCap)
        assertEquals(listOf(1, 1, 5, 10, 5, 10, 10, 10, 3), BadgeKey.entries.map { p.badgeGoal(it) })
        // 24-25. Tarjetas: la amarilla se limpia con 2 partidos, la roja con 4.
        assertEquals(2, p.yellowCardClearMatches)
        assertEquals(4, p.redCardClearMatches)
        // 26-30. Liga: grupos de 20, mínimo 6, suben 3, bajan 2, área piloto Tunja.
        assertEquals(20, p.leagueGroupMax)
        assertEquals(6, p.leagueMinMembers)
        assertEquals(3, p.leaguePromote)
        assertEquals(2, p.leagueDemote)
        assertEquals(GeoBox(minLat = 5.48, maxLat = 5.61, minLng = -73.41, maxLng = -73.31), p.leagueArea)
    }

    @Test
    fun pruebas_usa_los_valores_cortos_del_plan() {
        assertEquals(RulesProfile.TESTING, t.profile)
        assertEquals("testing", t.profile.key)
        assertTrue(t.isTesting)
        assertEquals(Duration.ofMinutes(2), t.createMinLead)
        assertEquals(Duration.ofMinutes(2), t.scanOpensBefore)
        assertEquals(Duration.ofMinutes(5), t.scanClosesAfter)
        assertEquals(Duration.ofMinutes(5), t.matchEnd)
        assertEquals(Duration.ofSeconds(30), t.settleGrace)
        assertEquals(Duration.ofSeconds(330), t.pointsSettleAfter)
        assertEquals(Duration.ofMinutes(1), t.noShowOpensAfter)
        assertEquals(Duration.ofMinutes(30), t.noShowClosesAfter)
        assertEquals(Duration.ofMinutes(30), t.declarationClosesAfter)
        assertEquals(Duration.ofMinutes(10), t.unrecordedVisibleFor)
        assertEquals(Duration.ofMinutes(15), t.sportsmanshipAfter)
        assertEquals(Duration.ofMinutes(5), t.matchDuration)
        assertEquals(1L, t.cancelPenaltyMinutes)
        assertEquals(2L, t.withdrawPenaltyMinutes)
        assertEquals(listOf(1, 2, 5, 10), t.teamWindowOptionsMinutes)
        assertEquals(Duration.ofMinutes(2), t.teamWindowMinLead)
        assertEquals(Duration.ofMinutes(2), t.lastMinutePostulation)
        assertEquals(1, t.minAttendees)
        assertEquals(null, t.maxMatchesPerDay)
        assertEquals(1, t.minRatings)
        assertEquals(null, t.quietHours)
        assertFalse(t.pushDailyCap)
        assertEquals(null, t.streakReminder)
        assertEquals(10L, t.schedulerTickSeconds)
        assertEquals(null, t.earlyBirdBefore)
        assertEquals(listOf(1, 1, 2, 2, 2, 2, 2, 2, 2), BadgeKey.entries.map { t.badgeGoal(it) })
        assertEquals(1, t.yellowCardClearMatches)
        assertEquals(2, t.redCardClearMatches)
        assertEquals(5, t.leagueGroupMax)
        assertEquals(2, t.leagueMinMembers)
        assertEquals(1, t.leaguePromote)
        assertEquals(1, t.leagueDemote)
        assertEquals(null, t.leagueArea)
    }

    @Test
    fun los_dos_perfiles_conservan_el_orden_de_los_plazos() {
        for (r in listOf(p, t)) {
            val name = r.profile.key
            // Durante el partido: no-show abre < fin = QR cierra < liquidación < compañerismo < no-show cierra.
            assertTrue(r.noShowOpensAfter < r.matchEnd, name)
            assertEquals(r.matchEnd, r.scanClosesAfter, name)
            assertTrue(r.scanClosesAfter < r.pointsSettleAfter, name)
            assertTrue(r.pointsSettleAfter < r.sportsmanshipAfter, name)
            assertTrue(r.sportsmanshipAfter < r.noShowClosesAfter, name)
            // Declarar: abre al fin del partido y cierra con el no-show; el margen
            // de la tarjeta "sin registro" es positivo.
            assertTrue(r.matchEnd < r.declarationClosesAfter, name)
            assertEquals(r.noShowClosesAfter, r.declarationClosesAfter, name)
            assertTrue(r.unrecordedVisibleFor > Duration.ZERO, name)
            // Antes del inicio: penalización por cancelar < anticipación mínima =
            // QR abre = Salvavidas = penalización por retirarse = cierre de la ventana de equipo.
            assertTrue(Duration.ofMinutes(r.cancelPenaltyMinutes) < r.createMinLead, name)
            assertEquals(r.createMinLead, r.scanOpensBefore, name)
            assertEquals(r.createMinLead, r.lastMinutePostulation, name)
            assertEquals(r.createMinLead, Duration.ofMinutes(r.withdrawPenaltyMinutes), name)
            assertEquals(r.createMinLead, r.teamWindowMinLead, name)
            // El choque de horario dura al menos lo que el partido.
            assertTrue(r.matchDuration >= r.matchEnd, name)
            // Entre el fin y el compañerismo quedan al menos 10 min para calificar.
            assertTrue(r.sportsmanshipAfter.minus(r.matchEnd) >= Duration.ofMinutes(10), name)
            // Metas: nunca más altas que las de producción, y Debut/Salvavidas en 1.
            BadgeKey.entries.forEach { assertTrue(r.badgeGoal(it) in 1..p.badgeGoal(it), "$name ${it.key}") }
            assertEquals(1, r.badgeGoal(BadgeKey.DEBUT), name)
            assertEquals(1, r.badgeGoal(BadgeKey.SALVAVIDAS), name)
            // Tarjetas: nunca más que en producción, y la roja cuesta más que la amarilla.
            assertTrue(r.yellowCardClearMatches in 1..p.yellowCardClearMatches, name)
            assertTrue(r.redCardClearMatches in 1..p.redCardClearMatches, name)
            assertTrue(r.yellowCardClearMatches < r.redCardClearMatches, name)
            // Liga: el mínimo cabe en el grupo, y en un grupo mínimo subir y bajar no se pisan.
            assertTrue(r.leagueMinMembers <= r.leagueGroupMax, name)
            assertTrue(r.leaguePromote + r.leagueDemote <= r.leagueMinMembers, name)
            assertTrue(r.leaguePromote >= 1 && r.leagueDemote >= 1, name)
        }
    }

    @Test
    fun al_minimo_de_anticipacion_el_qr_aun_no_abre() {
        for (r in listOf(p, t)) {
            val start = LocalDateTime.of(2026, 12, 2, 19, 0)
            // Crear exige MÁS de createMinLead: el primer instante válido es un segundo después.
            val createdAt = start.minus(r.createMinLead).minusSeconds(1)
            assertTrue(createdAt.isBefore(start.minus(r.scanOpensBefore)), r.profile.key)
        }
    }

    @Test
    fun con_pruebas_un_partido_de_equipo_a_mas_5_cabe_con_ventana_de_1_y_de_2() {
        val now = LocalDateTime.of(2026, 12, 2, 19, 0)
        val scheduled = now.plusMinutes(5)
        for (window in listOf(1, 2)) {
            assertTrue(window in t.teamWindowOptionsMinutes)
            val endsAt = now.plusMinutes(window.toLong())
            assertFalse(endsAt.isAfter(scheduled.minus(t.teamWindowMinLead)), "ventana de $window")
        }
    }

    @Test
    fun derivados_isOver_overlaps_y_plazos() {
        val start = LocalDateTime.of(2026, 12, 2, 19, 0)
        assertFalse(p.isOver(start, start.plusMinutes(44).plusSeconds(59)))
        assertTrue(p.isOver(start, start.plusMinutes(45)))
        assertFalse(t.isOver(start, start.plusMinutes(4).plusSeconds(59)))
        assertTrue(t.isOver(start, start.plusMinutes(5)))

        assertTrue(p.overlaps(start, start.plusMinutes(59)))
        assertFalse(p.overlaps(start, start.plusMinutes(60)))
        assertTrue(t.overlaps(start, start.minusMinutes(4)))
        assertFalse(t.overlaps(start, start.plusMinutes(5)))

        assertEquals(start.plusMinutes(5).plusSeconds(30), t.settleDueAt(start))
        assertEquals(start.plusMinutes(15), t.sportsmanshipDueAt(start))
    }

    @Test
    fun pruebas_no_tiene_horario_silencioso_y_avisa_la_racha_a_cualquier_hora() {
        val tuesday = LocalDateTime.of(2026, 12, 1, 0, 0)
        for (h in 0..23) {
            assertFalse(t.isQuietHour(tuesday.withHour(h)))
            assertTrue(t.isStreakReminderWindow(tuesday.withHour(h)))
        }
    }

    @Test
    fun los_mensajes_de_produccion_son_exactamente_los_de_siempre() {
        assertEquals(
            "El QR solo se puede leer desde una hora antes hasta 45 minutos después del inicio del partido",
            p.scanWindowMessage(),
        )
        assertEquals("La ventana debe ser de 30 min, 1 h, 2 h o 6 h", p.teamWindowOptionsMessage())
        assertEquals("La ventana debe cerrar al menos 1 h antes del partido", p.teamWindowLeadMessage())
    }

    @Test
    fun los_mensajes_de_pruebas_citan_sus_plazos() {
        assertEquals(
            "El QR solo se puede leer desde 2 minutos antes hasta 5 minutos después del inicio del partido",
            t.scanWindowMessage(),
        )
        assertEquals("La ventana debe ser de 1 min, 2 min, 5 min o 10 min", t.teamWindowOptionsMessage())
        assertEquals("La ventana debe cerrar al menos 2 min antes del partido", t.teamWindowLeadMessage())
    }

    @Test
    fun of_devuelve_el_perfil_pedido() {
        assertEquals(p, GameRules.of(RulesProfile.PRODUCTION))
        assertEquals(t, GameRules.of(RulesProfile.TESTING))
    }

    // --- Contrato de GET /api/v1/rules (lo consume shared) ---

    private val json = Json { encodeDefaults = false }

    @Test
    fun rules_de_produccion_viajan_con_los_valores_de_siempre() {
        assertEquals(
            """{"profile":"production","createMinLeadMinutes":60,"scanOpensBeforeMinutes":60,""" +
                """"scanClosesAfterMinutes":45,"matchEndMinutes":45,"noShowOpensAfterMinutes":15,""" +
                """"teamWindowOptionsMinutes":[30,60,120,360],"teamWindowMinLeadMinutes":60,"minAttendees":4,""" +
                """"noShowClosesAfterMinutes":2880,"declarationClosesAfterMinutes":2880,"unrecordedVisibleForMinutes":1440}""",
            json.encodeToString(p.toDto()),
        )
    }

    @Test
    fun rules_de_pruebas_viajan_con_los_valores_cortos() {
        assertEquals(
            """{"profile":"testing","createMinLeadMinutes":2,"scanOpensBeforeMinutes":2,""" +
                """"scanClosesAfterMinutes":5,"matchEndMinutes":5,"noShowOpensAfterMinutes":1,""" +
                """"teamWindowOptionsMinutes":[1,2,5,10],"teamWindowMinLeadMinutes":2,"minAttendees":1,""" +
                """"noShowClosesAfterMinutes":30,"declarationClosesAfterMinutes":30,"unrecordedVisibleForMinutes":10}""",
            json.encodeToString(t.toDto()),
        )
    }

    @Test
    fun el_aviso_de_arranque_incluye_el_plazo_de_declarar_y_el_margen_sin_registro() {
        assertTrue("Declarar asistencia: cierra a + 30 min; partido sin registro visible 10 min más" in t.describe())
        assertTrue("Declarar asistencia: cierra a + 48 h; partido sin registro visible 24 h más" in p.describe())
    }
}
