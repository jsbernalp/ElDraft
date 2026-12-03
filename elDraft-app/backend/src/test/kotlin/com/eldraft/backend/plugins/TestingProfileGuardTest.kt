package com.eldraft.backend.plugins

import com.eldraft.backend.service.GameRules
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Las salvaguardas del perfil de pruebas: "pasar semana" mueve datos en bloque,
 * así que el perfil solo puede arrancar en un backend de desarrollo, fuera de
 * Railway y contra una base de datos local. Cualquier otra cosa aborta.
 */
class TestingProfileGuardTest {

    private val local = "localhost"

    @Test
    fun local_en_desarrollo_y_sin_railway_no_tiene_problemas() {
        assertEquals(emptyList(), testingProfileProblems(emptyMap(), development = true, dbHost = "localhost"))
        assertEquals(emptyList(), testingProfileProblems(emptyMap(), development = true, dbHost = "127.0.0.1"))
        assertEquals(emptyList(), testingProfileProblems(emptyMap(), development = true, dbHost = "::1"))
        assertEquals(emptyList(), testingProfileProblems(emptyMap(), development = true, dbHost = "[::1]"))
        assertEquals(emptyList(), testingProfileProblems(emptyMap(), development = true, dbHost = "LOCALHOST"))
    }

    @Test
    fun una_variable_railway_es_un_problema_y_no_muestra_su_valor() {
        val problems = testingProfileProblems(
            mapOf("RAILWAY_ENVIRONMENT" to "production-secreto", "PATH" to "/usr/bin"),
            development = true,
            dbHost = local,
        )
        assertEquals(1, problems.size)
        assertTrue("RAILWAY_ENVIRONMENT" in problems.single())
        assertTrue("production-secreto" !in problems.single())
    }

    @Test
    fun sin_ktor_development_es_un_problema() {
        val problems = testingProfileProblems(emptyMap(), development = false, dbHost = local)
        assertEquals(1, problems.size)
        assertTrue("ktor.development" in problems.single())
    }

    @Test
    fun una_base_de_datos_remota_o_ilegible_es_un_problema() {
        val remote = testingProfileProblems(emptyMap(), development = true, dbHost = "containers-us-west-1.railway.app")
        assertEquals(1, remote.size)
        assertTrue("containers-us-west-1.railway.app" in remote.single())
        assertEquals(1, testingProfileProblems(emptyMap(), development = true, dbHost = "10.0.0.5").size)
        assertEquals(1, testingProfileProblems(emptyMap(), development = true, dbHost = null).size)
    }

    @Test
    fun un_tunel_a_otra_base_en_localhost_es_un_problema() {
        val otherName = testingProfileProblems(emptyMap(), development = true, dbHost = local, dbName = "railway")
        assertEquals(1, otherName.size)
        assertTrue("railway" in otherName.single())
        assertEquals(1, testingProfileProblems(emptyMap(), development = true, dbHost = local, dbName = null).size)
        val injected = testingProfileProblems(
            mapOf("DATABASE_URL" to "postgresql://u:secreto@localhost:5432/eldraft"),
            development = true,
            dbHost = local,
        )
        assertEquals(1, injected.size)
        assertTrue("DATABASE_URL" in injected.single())
        assertTrue("secreto" !in injected.single())
        assertFailsWith<IllegalStateException> {
            chooseGameRules(true, emptyMap(), development = true, dbHost = { local }, dbName = { "railway" })
        }
    }

    @Test
    fun el_nombre_de_la_base_sale_de_la_url() {
        assertEquals("eldraft", jdbcDatabase("jdbc:postgresql://localhost:5432/eldraft"))
        assertEquals("eldraft", jdbcDatabase("jdbc:postgresql://localhost/eldraft?sslmode=disable"))
        assertEquals("railway", jdbcDatabase(normalizeDatabaseUrl("postgresql://u:p@localhost:4321/railway", "x", "y").jdbcUrl))
        assertNull(jdbcDatabase("jdbc:postgresql://localhost:5432"))
        assertNull(jdbcDatabase("jdbc:postgresql://localhost:5432/"))
        assertNull(jdbcDatabase("jdbc:mysql://localhost/eldraft"))
    }

    @Test
    fun los_tres_problemas_se_reportan_juntos() {
        val problems = testingProfileProblems(mapOf("RAILWAY_PROJECT_ID" to "x"), development = false, dbHost = "db.example.com")
        assertEquals(3, problems.size)
    }

    @Test
    fun con_el_perfil_apagado_no_evalua_nada_y_es_produccion() {
        val rules = chooseGameRules(
            enabled = false,
            env = mapOf("RAILWAY_ENVIRONMENT" to "production"),
            development = false,
            dbHost = { error("no debe leer la base de datos con el perfil apagado") },
        )
        assertSame(GameRules.PRODUCTION, rules)
    }

    @Test
    fun con_el_perfil_activo_y_todo_local_es_testing() {
        assertSame(GameRules.TESTING, chooseGameRules(true, emptyMap(), development = true, dbHost = { "localhost" }))
    }

    @Test
    fun con_el_perfil_activo_y_algun_problema_se_niega_a_arrancar() {
        val railway = assertFailsWith<IllegalStateException> {
            chooseGameRules(true, mapOf("RAILWAY_ENVIRONMENT" to "x"), development = true, dbHost = { "localhost" })
        }
        assertTrue("RAILWAY_ENVIRONMENT" in railway.message.orEmpty())
        assertFailsWith<IllegalStateException> {
            chooseGameRules(true, emptyMap(), development = false, dbHost = { "localhost" })
        }
        val remote = assertFailsWith<IllegalStateException> {
            chooseGameRules(true, emptyMap(), development = true, dbHost = { "prod.db.internal" })
        }
        assertTrue("prod.db.internal" in remote.message.orEmpty())
    }

    @Test
    fun el_host_sale_de_la_url_efectiva_de_la_base() {
        assertEquals("localhost", jdbcHost("jdbc:postgresql://localhost:5432/eldraft"))
        assertEquals("127.0.0.1", jdbcHost("jdbc:postgresql://127.0.0.1/eldraft?sslmode=disable"))
        assertEquals("::1", jdbcHost("jdbc:postgresql://[::1]:5432/eldraft"))
        // La forma de Railway, ya normalizada: las credenciales embebidas no confunden al host.
        val railway = normalizeDatabaseUrl("postgresql://u:p@monorail.proxy.rlwy.net:4321/railway", "x", "y")
        assertEquals("monorail.proxy.rlwy.net", jdbcHost(railway.jdbcUrl))
        // Ilegibles: sin host o con varios.
        assertNull(jdbcHost("jdbc:postgresql:eldraft"))
        assertNull(jdbcHost("jdbc:postgresql://h1:5432,h2:5432/eldraft"))
        assertNull(jdbcHost("jdbc:mysql://localhost/eldraft"))
    }

    @Test
    fun el_aviso_de_arranque_dice_que_no_se_use_con_datos_reales() {
        val banner = testingProfileBanner(GameRules.TESTING)
        assertTrue("PERFIL DE PRUEBAS ACTIVO" in banner)
        assertTrue("NO USAR CON DATOS REALES" in banner)
        assertTrue(banner.lines().filter { it.isNotEmpty() }.all { it.startsWith("#") })
    }
}
