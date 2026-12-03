package com.eldraft.backend.plugins

import com.eldraft.backend.db.tables.*
import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import io.ktor.server.application.*
import com.eldraft.backend.repository.TrustPointsRepository
import org.jetbrains.exposed.sql.Database
import org.jetbrains.exposed.sql.SchemaUtils
import org.jetbrains.exposed.sql.Table
import org.jetbrains.exposed.sql.Transaction
import org.jetbrains.exposed.sql.insertIgnore
import org.jetbrains.exposed.sql.transactions.transaction
import java.time.LocalDateTime

/**
 * Todas las tablas del esquema, en orden de dependencias (FK). Una tabla nueva
 * va aquí; si tiene columnas de fecha, ShiftTablesTest obliga además a decidir si
 * "pasar semana" (perfil de pruebas) la mueve o no ([com.eldraft.backend.repository.WeekShift]).
 */
val ALL_TABLES: List<Table> = listOf(
    UsersTable,
    PlayerProfilesTable,
    ConvocatoriesTable,
    PostulationsTable,
    AttendanceRecordsTable,
    RatingsTable,
    OrganizerNoShowReportsTable,
    PlayerNoShowMarksTable,
    TeamsTable,
    TeamMembersTable,
    TeamPriorityInvitesTable,
    TrustPointsTable,
    StreakWeeksTable,
    WeeklyClosuresTable,
    GamificationPushesTable,
    GamificationMetaTable,
    PlayerBadgesTable,
    PlayerCardsTable,
    WeeklyQuestsTable,
    LeaguesTable,
    LeagueMembersTable,
)

fun Application.configureDatabases() {
    // La URL puede llegar en formato JDBC (dev, application.conf) o como URI de
    // Postgres con credenciales embebidas (lo que inyectan Railway y compañía).
    val credentials = normalizeDatabaseUrl(
        rawUrl = environment.config.property("database.url").getString(),
        fallbackUser = environment.config.property("database.user").getString(),
        fallbackPassword = environment.config.property("database.password").getString(),
    )

    // Zona de la sesión de Postgres: el NOW() de las consultas crudas (p. ej. el
    // filtro de convocatorias vigentes) tiene que estar en el mismo reloj que las
    // horas locales que guarda `scheduled_at`. El driver ya manda la zona de la
    // JVM en el handshake, pero dejarlo explícito hace que el fix no dependa de
    // ese detalle del driver. El valor se valida como ZoneId al arrancar.
    val timeZone = environment.config.propertyOrNull("app.timezone")
        ?.getString()?.takeIf { it.isNotBlank() } ?: com.eldraft.backend.DEFAULT_TIMEZONE

    val config = HikariConfig().apply {
        jdbcUrl = credentials.jdbcUrl
        username = credentials.user
        password = credentials.password
        maximumPoolSize = environment.config.property("database.maxPoolSize").getString().toInt()
        driverClassName = "org.postgresql.Driver"
        connectionInitSql = "SET TIME ZONE '${java.time.ZoneId.of(timeZone)}'"
        validate()
    }

    val dataSource = HikariDataSource(config)
    Database.connect(dataSource)

    // Reset destructivo de desarrollo. Existe por dos motivos históricos:
    //  1) Las columnas de `ratings` (skill/responsibility) son NOT NULL sin
    //     default; Exposed no puede agregarlas si la tabla tiene filas.
    //  2) Cupos por posición: arrancar de cero para que toda convocatoria tenga
    //     `position_slots`. Por decisión explícita no se conservaron las viejas.
    //
    // Corría en CADA arranque, lo que en producción significa que cualquier
    // redeploy o restart borra las convocatorias, postulaciones y asistencias en
    // curso. Ahora es opt-in explícito y por defecto está APAGADO: una base de
    // producción nueva se crea completa desde cero (createMissingTablesAndColumns
    // aplica todas las columnas), así que no necesita este reset nunca.
    //
    // Para usarlo en desarrollo: DATABASE_RESET_ON_START=true
    val resetOnStart = environment.config
        .propertyOrNull("database.resetOnStart")?.getString()?.toBoolean() ?: false

    if (resetOnStart) {
        log.warn(
            "database.resetOnStart=true -> BORRANDO ratings, asistencias, postulaciones, " +
                "convocatorias y gamificación. Esto es solo para desarrollo; nunca lo actives en producción."
        )
        // Borramos en orden de dependencias (FK).
        transaction {
            exec("DELETE FROM ratings;")
            // Tabla nueva: puede no existir en el primer arranque (el reset corre
            // antes de crear el esquema). Bloque plpgsql que no falla si falta.
            exec(
                """
                DO ${'$'}${'$'} BEGIN
                    IF to_regclass('public.organizer_no_show_reports') IS NOT NULL THEN
                        DELETE FROM organizer_no_show_reports;
                    END IF;
                END ${'$'}${'$'};
                """.trimIndent()
            )
            exec(
                """
                DO ${'$'}${'$'} BEGIN
                    IF to_regclass('public.player_no_show_marks') IS NOT NULL THEN
                        DELETE FROM player_no_show_marks;
                    END IF;
                END ${'$'}${'$'};
                """.trimIndent()
            )
            // Gamificación (capa 3a). trust_points referencia convocatories, así
            // que va antes; las demás se vacían para que la temporada arranque
            // de cero (gamification_meta incluida: points_since se reescribe abajo).
            deleteAllIfExists("trust_points")
            deleteAllIfExists("streak_weeks")
            deleteAllIfExists("weekly_closures")
            deleteAllIfExists("gamification_pushes")
            deleteAllIfExists("gamification_meta")
            // Insignias y retos (capa 3b): sin FK a convocatories, pero se
            // vacían con el resto para que la temporada arranque de cero.
            deleteAllIfExists("player_badges")
            deleteAllIfExists("weekly_quests")
            // Tarjetas (capa 3c): tampoco tienen FK a convocatories.
            deleteAllIfExists("player_cards")
            // Liga del barrio (capa 3d): los miembros referencian el grupo, así
            // que van primero.
            deleteAllIfExists("league_members")
            deleteAllIfExists("leagues")
            // Invitaciones de prioridad de equipo: FK a convocatories sin cascada,
            // así que también van antes.
            deleteAllIfExists("team_priority_invites")
            exec("DELETE FROM attendance_records;")
            exec("DELETE FROM postulations;")
            exec("DELETE FROM convocatories;")
        }
    }

    transaction {
        // Habilitar extensión PostGIS
        exec("CREATE EXTENSION IF NOT EXISTS postgis;")
        // Crear tablas
        SchemaUtils.createMissingTablesAndColumns(*ALL_TABLES.toTypedArray())

        // Lanzamiento de la temporada (capa 3a): se escribe UNA vez y nunca se
        // pisa. Nada anterior da puntos ni racha (sin retroactividad).
        GamificationMetaTable.insertIgnore {
            it[GamificationMetaTable.key] = TrustPointsRepository.POINTS_SINCE_KEY
            it[GamificationMetaTable.value] = TrustPointsRepository.formatSince(LocalDateTime.now())
        }

        // Columna geoespacial PostGIS (Exposed no la modela nativamente).
        // Se gestiona vía SQL crudo: GEOGRAPHY(POINT,4326) + índice GIST.
        exec(
            """
            ALTER TABLE convocatories
            ADD COLUMN IF NOT EXISTS location geography(Point, 4326);
            """.trimIndent()
        )
        // Backfill de filas existentes que tengan lat/lng pero no location.
        exec(
            """
            UPDATE convocatories
            SET location = ST_SetSRID(ST_MakePoint(location_lng, location_lat), 4326)::geography
            WHERE location IS NULL;
            """.trimIndent()
        )
        // Índice geoespacial crítico para ST_DWithin.
        exec(
            """
            CREATE INDEX IF NOT EXISTS convocatories_location_idx
            ON convocatories USING GIST(location);
            """.trimIndent()
        )

        // Última ubicación conocida del usuario como geografía PostGIS, para
        // poder notificar convocatorias dentro de cierto radio. Mismo patrón
        // que `convocatories.location`: columna cruda + índice GIST.
        exec(
            """
            ALTER TABLE users
            ADD COLUMN IF NOT EXISTS location geography(Point, 4326);
            """.trimIndent()
        )
        exec(
            """
            UPDATE users
            SET location = ST_SetSRID(ST_MakePoint(last_lng, last_lat), 4326)::geography
            WHERE location IS NULL AND last_lat IS NOT NULL AND last_lng IS NOT NULL;
            """.trimIndent()
        )
        exec(
            """
            CREATE INDEX IF NOT EXISTS users_location_idx
            ON users USING GIST(location);
            """.trimIndent()
        )

        // total_matches = partidos distintos con asistencia validada por QR (antes
        // contaba aprobaciones). Backfill idempotente: recalcula todas las fichas
        // en cada arranque con la misma regla que
        // AttendanceRepository.recomputeAttendancePct, y solo escribe las filas
        // cuyo valor cambia. attendance_records se agrega en una sola pasada
        // (GROUP BY) y las fichas sin registros quedan en 0 por el LEFT JOIN.
        exec(
            """
            UPDATE player_profiles p
            SET total_matches = s.played
            FROM (
                SELECT pp.user_id, COALESCE(a.played, 0)::int AS played
                FROM player_profiles pp
                LEFT JOIN (
                    SELECT player_id, COUNT(DISTINCT convocatory_id) AS played
                    FROM attendance_records
                    WHERE validated = true
                    GROUP BY player_id
                ) a ON a.player_id = pp.user_id
            ) s
            WHERE p.user_id = s.user_id AND p.total_matches IS DISTINCT FROM s.played;
            """.trimIndent()
        )
        // recomputeAttendancePct filtra attendance_records por jugador en cada
        // escaneo; sin índice es un recorrido completo de la tabla.
        exec(
            """
            CREATE INDEX IF NOT EXISTS attendance_records_player_idx
            ON attendance_records (player_id);
            """.trimIndent()
        )

        // Los atributos derivados de la calificación solo se reinician junto con
        // el borrado de `ratings`: sin esa tabla vacía, este UPDATE destruiría las
        // reputaciones acumuladas de todos los jugadores en cada arranque.
        if (resetOnStart) {
            exec(
                """
                UPDATE player_profiles
                SET skill_score = 5.0,
                    sportsmanship_score = 5.0,
                    responsibility_score = 5.0;
                """.trimIndent()
            )
            // Con streak_weeks vacía, la racha de las fichas vuelve al arranque.
            exec(
                """
                UPDATE player_profiles
                SET current_streak = 0,
                    best_streak = 0,
                    streak_freezes = 1;
                """.trimIndent()
            )
        }
    }

    log.info("Database connected and schema synchronized (PostGIS location + GIST index)")
}

/**
 * DELETE de una tabla que puede no existir todavía (el reset corre antes de crear
 * el esquema). [table] es siempre un nombre fijo del código, nunca dato externo.
 */
private fun Transaction.deleteAllIfExists(table: String) {
    exec(
        """
        DO ${'$'}${'$'} BEGIN
            IF to_regclass('public.$table') IS NOT NULL THEN
                DELETE FROM $table;
            END IF;
        END ${'$'}${'$'};
        """.trimIndent()
    )
}
