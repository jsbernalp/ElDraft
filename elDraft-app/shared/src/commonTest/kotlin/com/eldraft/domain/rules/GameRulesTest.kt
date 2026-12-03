package com.eldraft.domain.rules

import com.eldraft.core.network.eldraftJson
import com.eldraft.data.models.GameRulesDto
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class GameRulesTest {

    @AfterTest
    fun tearDown() = ActiveGameRules.reset()

    private fun parse(json: String): GameRules =
        GameRules.of(eldraftJson.decodeFromString(GameRulesDto.serializer(), json))

    @Test
    fun produccion_reproduce_los_valores_de_siempre() {
        val p = GameRules.PRODUCTION
        assertEquals(RulesProfile.PRODUCTION, p.profile)
        assertFalse(p.isTesting)
        assertEquals(60, p.createMinLeadMinutes)
        assertEquals(60, p.scanOpensBeforeMinutes)
        assertEquals(45, p.scanClosesAfterMinutes)
        assertEquals(45, p.matchEndMinutes)
        assertEquals(15, p.noShowOpensAfterMinutes)
        assertEquals(2880, p.noShowClosesAfterMinutes)
        assertEquals(2880, p.declarationClosesAfterMinutes)
        assertEquals(1440, p.unrecordedVisibleForMinutes)
        assertEquals(listOf(30, 60, 120, 360), p.teamWindowOptionsMinutes)
        assertEquals(60, p.teamWindowMinLeadMinutes)
        assertEquals(4, p.minAttendees)
        assertTrue(p.isCoherent)
    }

    @Test
    fun el_json_de_produccion_del_backend_da_produccion() {
        assertEquals(GameRules.PRODUCTION, parse(PRODUCTION_RULES_JSON))
    }

    @Test
    fun json_vacio_da_produccion() {
        assertEquals(GameRules.PRODUCTION, parse("{}"))
    }

    @Test
    fun un_backend_viejo_con_campos_parciales_completa_con_produccion() {
        val rules = parse("""{"profile":"production","matchEndMinutes":45}""")
        assertEquals(GameRules.PRODUCTION, rules)
    }

    @Test
    fun el_json_de_pruebas_se_mapea_campo_a_campo() {
        val rules = parse(TESTING_RULES_JSON)
        assertEquals(TESTING_RULES, rules)
        assertTrue(rules.isTesting)
    }

    @Test
    fun los_plazos_nuevos_ausentes_caen_a_produccion() {
        val rules = parse("""{"profile":"testing","matchEndMinutes":5,"noShowOpensAfterMinutes":1}""")
        assertTrue(rules.isTesting)
        assertEquals(2880, rules.noShowClosesAfterMinutes)
        assertEquals(2880, rules.declarationClosesAfterMinutes)
        assertEquals(1440, rules.unrecordedVisibleForMinutes)
    }

    @Test
    fun declaracion_que_cierra_antes_del_fin_del_partido_es_incoherente() {
        val rules = parse("""{"profile":"testing","matchEndMinutes":45,"declarationClosesAfterMinutes":30}""")
        assertSame(GameRules.PRODUCTION, rules)
    }

    @Test
    fun un_plazo_nuevo_negativo_es_incoherente() {
        assertSame(GameRules.PRODUCTION, parse("""{"profile":"testing","unrecordedVisibleForMinutes":-1}"""))
        assertSame(GameRules.PRODUCTION, parse("""{"profile":"testing","noShowClosesAfterMinutes":-1}"""))
    }

    @Test
    fun claves_desconocidas_se_ignoran() {
        val rules = parse(TESTING_RULES_JSON.dropLast(1) + ""","settleGraceSeconds":30,"nuevo":{"x":1}}""")
        assertEquals(TESTING_RULES, rules)
    }

    @Test
    fun campos_en_null_toman_el_valor_de_produccion() {
        val rules = parse("""{"profile":"testing","matchEndMinutes":null,"teamWindowOptionsMinutes":null}""")
        assertTrue(rules.isTesting)
        assertEquals(45, rules.matchEndMinutes)
        assertEquals(listOf(30, 60, 120, 360), rules.teamWindowOptionsMinutes)
    }

    @Test
    fun un_perfil_desconocido_no_activa_el_perfil_de_pruebas() {
        val rules = parse("""{"profile":"staging","matchEndMinutes":30}""")
        assertFalse(rules.isTesting)
        assertEquals(30, rules.matchEndMinutes)
    }

    @Test
    fun las_opciones_de_ventana_se_ordenan_sin_repetidos() {
        val rules = parse("""{"teamWindowOptionsMinutes":[10,1,5,1,2]}""")
        assertEquals(listOf(1, 2, 5, 10), rules.teamWindowOptionsMinutes)
    }

    @Test
    fun un_dto_incoherente_da_produccion_entera() {
        val incoherent = listOf(
            """{"profile":"testing","matchEndMinutes":-5}""",
            """{"profile":"testing","scanClosesAfterMinutes":-1}""",
            """{"profile":"testing","createMinLeadMinutes":-1}""",
            """{"profile":"testing","teamWindowOptionsMinutes":[]}""",
            """{"profile":"testing","teamWindowOptionsMinutes":[0,5]}""",
            """{"profile":"testing","minAttendees":0}""",
            // El partido termina antes de que abra el reporte de no-show.
            """{"profile":"testing","matchEndMinutes":5,"noShowOpensAfterMinutes":10}""",
        )
        for (json in incoherent) {
            assertSame(GameRules.PRODUCTION, parse(json), json)
        }
    }

    @Test
    fun las_reglas_vigentes_arrancan_en_produccion() {
        assertEquals(GameRules.PRODUCTION, ActiveGameRules.current)
        assertFalse(ActiveGameRules.isTesting)
    }

    @Test
    fun reset_vuelve_a_produccion_y_lo_publica_en_el_flujo() {
        ActiveGameRules.update(TESTING_RULES)
        assertTrue(ActiveGameRules.isTesting)
        assertEquals(TESTING_RULES, ActiveGameRules.rules.value)
        ActiveGameRules.reset()
        assertEquals(GameRules.PRODUCTION, ActiveGameRules.rules.value)
    }
}
