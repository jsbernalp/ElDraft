package com.eldraft.backend.plugins

import com.eldraft.backend.service.GameRules
import io.ktor.server.application.*
import java.net.URI

/**
 * Decide con qué reglas corre el backend: [GameRules.PRODUCTION] siempre, salvo
 * que `testing.profile` (variable `ELDRAFT_TEST_PROFILE`, o `-PtestProfile` en
 * `:backend:run`) esté activo. En ese caso, si [testingProfileProblems] encuentra
 * algo, el backend NO arranca (aunque `ktor.development` sea true): el perfil
 * de pruebas mueve datos en bloque ("pasar semana") y no debe tocar nunca datos
 * reales. Si todo está bien, deja un aviso grande en WARN con los valores.
 *
 * Sin el perfil no se evalúa ni se registra nada nuevo.
 */
fun Application.resolveGameRules(): GameRules {
    val config = environment.config
    val enabled = config.propertyOrNull("testing.profile")?.getString()?.trim()?.toBoolean() ?: false
    val rules = chooseGameRules(
        enabled = enabled,
        env = System.getenv(),
        development = developmentMode,
        dbHost = { effectiveJdbcUrl(config)?.let(::jdbcHost) },
        dbName = { effectiveJdbcUrl(config)?.let(::jdbcDatabase) },
    )
    if (rules.isTesting) log.warn(testingProfileBanner(rules))
    return rules
}

/** La URL JDBC efectiva de `database.*` (la misma que usa el pool), o null si no se puede armar. */
private fun effectiveJdbcUrl(config: io.ktor.server.config.ApplicationConfig): String? = runCatching {
    normalizeDatabaseUrl(
        rawUrl = config.property("database.url").getString(),
        fallbackUser = config.property("database.user").getString(),
        fallbackPassword = config.property("database.password").getString(),
    ).jdbcUrl
}.getOrNull()

/** Nombre de la base del docker-compose local: la única con la que corre el perfil. */
internal const val LOCAL_DB_NAME = "eldraft"

/**
 * La decisión, pura: [GameRules.PRODUCTION] si el perfil está apagado (sin
 * evaluar nada, ni siquiera [dbHost]); [GameRules.TESTING] si está activo y no
 * hay problemas; y si los hay, lanza [IllegalStateException] con todos.
 */
internal fun chooseGameRules(
    enabled: Boolean,
    env: Map<String, String>,
    development: Boolean,
    dbHost: () -> String?,
    dbName: () -> String? = { LOCAL_DB_NAME },
): GameRules {
    if (!enabled) return GameRules.PRODUCTION
    val problems = testingProfileProblems(env, development, dbHost(), dbName())
    if (problems.isNotEmpty()) {
        error(
            "El perfil de pruebas (ELDRAFT_TEST_PROFILE / -PtestProfile) NO puede arrancar aquí:\n" +
                problems.joinToString("\n") { "  - $it" } + "\n" +
                "Es solo para un backend local con su base de datos local. Quita ELDRAFT_TEST_PROFILE " +
                "(o el -PtestProfile) para arrancar con las reglas de producción.",
        )
    }
    return GameRules.TESTING
}

/**
 * Por qué el perfil de pruebas no puede correr aquí (vacío = puede). Tres
 * salvaguardas, baratas y ruidosas:
 *  1. `ktor.development` en false: Railway nunca lo activa y `:backend:run` sí.
 *  2. Alguna variable `RAILWAY_*`: Railway las inyecta siempre. Cubre a quien un
 *     día ponga `KTOR_DEVELOPMENT=true` allá para depurar.
 *  3. La base de datos no es local: un backend local apuntado a la base de
 *     producción correría "pasar semana" sobre datos reales. Es la que importa
 *     de verdad, y la que 1 y 2 no ven. Por eso no basta el host (un túnel la
 *     deja en localhost): también el nombre `eldraft` y que no haya DATABASE_URL.
 *
 * Nunca incluye valores de las variables (pueden ser secretos), solo nombres.
 */
internal fun testingProfileProblems(
    env: Map<String, String>,
    development: Boolean,
    dbHost: String?,
    dbName: String? = LOCAL_DB_NAME,
): List<String> =
    buildList {
        if (!development) {
            add("ktor.development es false: el perfil de pruebas solo corre en desarrollo local (:backend:run lo activa).")
        }
        val railway = env.keys.filter { it.startsWith("RAILWAY_") }.sorted()
        if (railway.isNotEmpty()) {
            add("Hay variables de Railway (${railway.take(3).joinToString()}${if (railway.size > 3) ", …" else ""}): esto parece un despliegue, no un backend local.")
        }
        if (dbHost == null) {
            add("No se pudo leer el host de database.url: el perfil de pruebas exige una base de datos local.")
        } else if (!isLocalHost(dbHost)) {
            add("La base de datos apunta a '$dbHost', no a localhost: \"pasar semana\" movería datos reales.")
        }
        // Un túnel (ssh -L, proxy) deja una base remota en localhost: el host no
        // basta. Se exige además la base del docker-compose y que nadie haya
        // inyectado DATABASE_URL (la forma en que se apunta a otra base).
        if (dbName != LOCAL_DB_NAME) {
            add("La base de datos se llama '${dbName ?: "?"}', no '$LOCAL_DB_NAME' (la del docker-compose local).")
        }
        if ("DATABASE_URL" in env) {
            add("DATABASE_URL está definida: el perfil de pruebas solo corre con la base local por defecto de application.conf.")
        }
    }

/** localhost, 127.0.0.1 o ::1 (con o sin corchetes), sin distinguir mayúsculas. */
internal fun isLocalHost(host: String): Boolean =
    host.trim().removePrefix("[").removeSuffix("]").lowercase() in setOf("localhost", "127.0.0.1", "::1")

/**
 * El host de una URL JDBC de Postgres (`jdbc:postgresql://host:puerto/bd`), o
 * null si no trae uno legible. Varios hosts (`h1,h2`) cuentan como ilegibles: el
 * perfil de pruebas no los necesita y así no se cuela uno remoto.
 */
internal fun jdbcHost(jdbcUrl: String): String? {
    val rest = jdbcUrl.removePrefix("jdbc:")
    if (!rest.startsWith("postgresql://")) return null
    val authority = rest.removePrefix("postgresql://").substringBefore('/').substringBefore('?')
    if (authority.isBlank() || ',' in authority) return null
    return runCatching { URI("postgresql://$authority").host }.getOrNull()
        ?.takeIf { it.isNotBlank() }
        ?.removePrefix("[")?.removeSuffix("]")
}

/** El nombre de la base en una URL JDBC de Postgres, o null si no trae uno. */
internal fun jdbcDatabase(jdbcUrl: String): String? {
    val rest = jdbcUrl.removePrefix("jdbc:")
    if (!rest.startsWith("postgresql://")) return null
    val path = rest.removePrefix("postgresql://").substringBefore('?')
    if ('/' !in path) return null
    return path.substringAfter('/').takeIf { it.isNotBlank() }
}

/** El recuadro del aviso de arranque, con los valores efectivos de [rules]. */
internal fun testingProfileBanner(rules: GameRules): String {
    val lines = listOf(
        "PERFIL DE PRUEBAS ACTIVO  -  NO USAR CON DATOS REALES",
        "",
    ) + rules.describe() + listOf(
        "",
        "Endpoints de pruebas: /api/v1/dev/* (404 sin el perfil).",
        "Para volver a produccion: reinicia sin -PtestProfile / ELDRAFT_TEST_PROFILE.",
    )
    val width = lines.maxOf { it.length } + 4
    val border = "#".repeat(width)
    return buildString {
        appendLine()
        appendLine(border)
        lines.forEach { appendLine("# " + it.padEnd(width - 4) + " #") }
        append(border)
    }
}
