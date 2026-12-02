package com.eldraft.backend.repository

import com.eldraft.backend.db.tables.ConvocatoriesTable
import com.eldraft.backend.db.tables.GamificationMetaTable
import com.eldraft.backend.db.tables.PlayerCardsTable
import com.eldraft.backend.db.tables.TrustPointsTable
import com.eldraft.backend.db.tables.WeeklyClosuresTable
import com.eldraft.backend.plugins.ALL_TABLES
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * "Pasar semana" (perfil de pruebas) mueve las columnas de fecha de una lista
 * fija de tablas. Una tabla nueva con fechas (la liga de la 3c, por ejemplo)
 * obliga a decidir si se mueve o no: si no, este test falla. El SQL de dos fases
 * se verifica a mano contra la BD local (no hay base de datos en los tests).
 */
class ShiftTablesTest {

    @Test
    fun toda_tabla_con_fechas_esta_clasificada() {
        val withDates = ALL_TABLES.filter { WeekShift.dateColumns(it).isNotEmpty() }
        val classified = (WeekShift.SHIFTED + WeekShift.NOT_SHIFTED).toSet()
        val missing = withDates.filter { it !in classified }.map { it.tableName }
        assertTrue(missing.isEmpty(), "Decide si 'pasar semana' mueve estas tablas: $missing")
    }

    @Test
    fun ninguna_tabla_esta_en_las_dos_listas_y_todas_existen() {
        assertTrue((WeekShift.SHIFTED intersect WeekShift.NOT_SHIFTED.toSet()).isEmpty())
        assertTrue(ALL_TABLES.containsAll(WeekShift.SHIFTED))
        assertTrue(ALL_TABLES.containsAll(WeekShift.NOT_SHIFTED))
        // Todas las que se mueven tienen algo que mover.
        WeekShift.SHIFTED.forEach { assertTrue(WeekShift.dateColumns(it).isNotEmpty(), it.tableName) }
    }

    @Test
    fun se_mueven_todas_las_fechas_de_los_partidos_incluidos_los_marcadores() {
        val names = WeekShift.dateColumns(ConvocatoriesTable).map { it.name }.toSet()
        assertEquals(
            setOf(
                "scheduled_at", "created_at", "cancelled_at", "team_window_ends_at", "opened_at", "published_at",
                "points_settled_at", "sportsmanship_settled_at", "badges_settled_at", "sportsmanship_badges_settled_at",
            ),
            names,
        )
        assertEquals(setOf("match_date", "week_start", "awarded_at"), WeekShift.dateColumns(TrustPointsTable).map { it.name }.toSet())
        assertEquals(setOf("week_start", "started_at", "closed_at"), WeekShift.dateColumns(WeeklyClosuresTable).map { it.name }.toSet())
    }

    @Test
    fun las_tarjetas_se_mueven_con_todas_sus_fechas() {
        // counts_from se mueve con los partidos: si no, "pasar semana" limpiaría
        // o dejaría sin limpiar tarjetas que no tocaba.
        assertTrue(PlayerCardsTable in WeekShift.SHIFTED)
        assertEquals(
            setOf("issued_at", "counts_from", "revoked_at", "seen_at"),
            WeekShift.dateColumns(PlayerCardsTable).map { it.name }.toSet(),
        )
    }

    @Test
    fun gamification_meta_no_tiene_fechas_tipadas_y_se_mueve_aparte() {
        // points_since es texto ISO: lo mueve shiftWeeks a mano, no por metadatos.
        assertTrue(WeekShift.dateColumns(GamificationMetaTable).isEmpty())
        assertTrue(GamificationMetaTable in ALL_TABLES)
    }

    @Test
    fun las_dos_fases_dejan_los_dias_exactos() {
        // −(7N + aparcamiento) y luego + aparcamiento = −7N.
        val n = 3
        assertEquals(-7 * n, -(7 * n + WeekShift.PARKING_DAYS) + WeekShift.PARKING_DAYS)
        assertTrue(WeekShift.PARKING_DAYS > 7 * DevToolsRepository.MAX_WEEKS * 100)
    }
}
