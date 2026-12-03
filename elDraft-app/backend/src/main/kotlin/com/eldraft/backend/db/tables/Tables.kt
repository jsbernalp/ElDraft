package com.eldraft.backend.db.tables

import org.jetbrains.exposed.dao.id.UUIDTable
import org.jetbrains.exposed.sql.Table
import org.jetbrains.exposed.sql.javatime.date
import org.jetbrains.exposed.sql.javatime.datetime

object UsersTable : UUIDTable("users") {
    val firebaseUid = varchar("firebase_uid", 512).uniqueIndex()
    val name = varchar("name", 200)
    val email = varchar("email", 200).nullable()
    val phone = varchar("phone", 20).nullable()
    val avatarUrl = varchar("avatar_url", 500).nullable()
    val fcmToken = varchar("fcm_token", 512).nullable()
    // Última ubicación conocida del usuario (reportada por la app). Se usa para
    // notificar convocatorias cercanas. La columna geográfica PostGIS `location`
    // se gestiona aparte vía SQL crudo en configureDatabases().
    val lastLat = double("last_lat").nullable()
    val lastLng = double("last_lng").nullable()
    val lastLocationAt = datetime("last_location_at").nullable()
    val createdAt = datetime("created_at")
}

object PlayerProfilesTable : UUIDTable("player_profiles") {
    val userId = reference("user_id", UsersTable).uniqueIndex()
    val positionPrimary = varchar("position_primary", 50)
    val positionSecondary = varchar("position_secondary", 50).nullable()
    val dominantFoot = varchar("dominant_foot", 20)
    val height = integer("height").nullable()
    val build = varchar("build", 30).nullable()
    val speedRating = integer("speed_rating").default(0)
    val precisionRating = integer("precision_rating").default(0)
    val attendancePct = double("attendance_pct").default(100.0)
    // Atributos alimentados por la calificación post-partido de los compañeros.
    val skillScore = double("skill_score").default(5.0)
    val sportsmanshipScore = double("sportsmanship_score").default(5.0)
    val responsibilityScore = double("responsibility_score").default(5.0)
    val totalMatches = integer("total_matches").default(0)
    val cancelPenaltyCount = integer("cancel_penalty_count").default(0)
    // Racha semanal (capa 3a). Semanas seguidas con asistencia verificada, ya
    // cerradas: la semana en curso no suma hasta el cierre del lunes. Las fichas
    // que existían antes arrancan en 0/0/1 por los defaults.
    val currentStreak = integer("current_streak").default(0)
    val bestStreak = integer("best_streak").default(0)
    // Comodines: se empieza con 1, se gana 1 cada 4 semanas de racha, máximo 2.
    val streakFreezes = integer("streak_freezes").default(1)
}

// location se almacena como texto WKT y se convierte con PostGIS
// Ej: ST_GeomFromText('POINT(-75.5 6.2)', 4326)
object ConvocatoriesTable : UUIDTable("convocatories") {
    val organizerId = reference("organizer_id", UsersTable)
    val locationLat = double("location_lat")
    val locationLng = double("location_lng")
    val addressText = varchar("address_text", 500).nullable()
    val slotsNeeded = integer("slots_needed")
    val positionRequired = varchar("position_required", 50)
    // Desglose de cupos por posición, JSON serializado:
    // [{"position":"Arquero","slots":1},{"position":"Defensa","slots":2}]
    // `slots_needed` (suma) y `position_required` (resumen) se derivan de aquí.
    val positionSlots = text("position_slots").nullable()
    val fee = decimal("fee", 10, 2).default(0.toBigDecimal())
    val format = varchar("format", 30)
    val ambiente = varchar("ambiente", 20)
    val status = varchar("status", 20).default("active")
    // True cuando los asistentes alcanzan consenso de que el organizador no se
    // presentó al partido. Visible para futuros postulantes.
    val organizerNoShow = bool("organizer_no_show").default(false)
    // True cuando el organizador declara la asistencia al cierre. Es prueba de que
    // SÍ estuvo: a partir de ahí nadie puede reportar que no llegó (excluyente con
    // organizer_no_show; gana el primero en ocurrir).
    val organizerConfirmed = bool("organizer_confirmed").default(false)
    val scheduledAt = datetime("scheduled_at")
    val createdAt = datetime("created_at")
    val cancellationReason = varchar("cancellation_reason", 100).nullable()
    val cancelledAt = datetime("cancelled_at").nullable()
    // Convocatoria con prioridad para un equipo (todo nullable: las convocatorias
    // sin equipo no usan nada de esto). `team_id` es un uuid suelto, sin FK: borrar
    // el equipo no debe bloquearse por convocatorias que ya lo usaron.
    val teamId = uuid("team_id").nullable()
    // Cierre de la ventana exclusiva del equipo.
    val teamWindowEndsAt = datetime("team_window_ends_at").nullable()
    // Cuándo pasó de team_only a active.
    val openedAt = datetime("opened_at").nullable()
    // Cuándo se publicó (pin + aviso a cercanos). Null mientras no se publique.
    val publishedAt = datetime("published_at").nullable()
    // Liquidación de puntos de confianza (capa 3a). Null mientras no se haya
    // hecho; marcarla es lo que vuelve idempotente el reparto.
    val pointsSettledAt = datetime("points_settled_at").nullable()
    val sportsmanshipSettledAt = datetime("sportsmanship_settled_at").nullable()
    // Evaluación de insignias y retos (capa 3b), una por cada reparto de puntos.
    // Mismo patrón: null mientras no se haya hecho; marcarla la vuelve retomable.
    val badgesSettledAt = datetime("badges_settled_at").nullable()
    val sportsmanshipBadgesSettledAt = datetime("sportsmanship_badges_settled_at").nullable()
}

object PostulationsTable : UUIDTable("postulations") {
    val convocatoryId = reference("convocatory_id", ConvocatoriesTable)
    val playerId = reference("player_id", UsersTable)
    // Posición a la que aspira el jugador en este partido (debe estar entre las
    // que pide la convocatoria). Nullable por compatibilidad con datos viejos.
    val position = varchar("position", 50).nullable()
    val status = varchar("status", 20).default("pending")
    val createdAt = datetime("created_at")
}

object AttendanceRecordsTable : UUIDTable("attendance_records") {
    val convocatoryId = reference("convocatory_id", ConvocatoriesTable)
    val playerId = reference("player_id", UsersTable)
    val qrCode = varchar("qr_code", 256).uniqueIndex()
    val qrExpiresAt = datetime("qr_expires_at")
    val scannedAt = datetime("scanned_at").nullable()
    val validated = bool("validated").default(false)
}

/**
 * Reportes de "el organizador no se presentó". Cada asistente validado puede
 * emitir un voto único por convocatoria (índice único reporter+convocatory).
 * Cuando los reportes superan la mayoría de asistentes, se marca el no-show.
 */
object OrganizerNoShowReportsTable : UUIDTable("organizer_no_show_reports") {
    val convocatoryId = reference("convocatory_id", ConvocatoriesTable)
    val reporterId = reference("reporter_id", UsersTable)
    val createdAt = datetime("created_at")

    init {
        uniqueIndex(convocatoryId, reporterId)
    }
}

/**
 * Marcas de "este convocado no llegó", declaradas por el organizador al cierre.
 * La existencia de una fila = ausencia confirmada; lo no marcado cuenta como
 * presente (modelo explícito que reemplaza al implícito del escaneo). Índice
 * único jugador+convocatoria: una marca por jugador. La lista es re-declarable
 * (se reemplaza al guardar), así que la penalización se recalcula limpia.
 */
object PlayerNoShowMarksTable : UUIDTable("player_no_show_marks") {
    val convocatoryId = reference("convocatory_id", ConvocatoriesTable)
    val playerId = reference("player_id", UsersTable)
    val createdAt = datetime("created_at")

    init {
        uniqueIndex(convocatoryId, playerId)
    }
}

/**
 * Equipo: una lista del dueño con nombre y miembros. El dueño NO es fila de
 * [TeamMembersTable]; se identifica por `owner_id`.
 */
object TeamsTable : UUIDTable("teams") {
    val ownerId = reference("owner_id", UsersTable)
    val name = varchar("name", 40)
    val createdAt = datetime("created_at")
}

/**
 * Miembros de un equipo: `invited` hasta que aceptan, luego `active`. Rechazar,
 * salirse o ser quitado BORRA la fila (así se puede volver a invitar). Índice
 * único equipo+jugador: una fila por jugador y equipo.
 */
object TeamMembersTable : UUIDTable("team_members") {
    val teamId = reference("team_id", TeamsTable)
    val playerId = reference("player_id", UsersTable)
    val status = varchar("status", 10).default("invited")
    val invitedAt = datetime("invited_at")
    val joinedAt = datetime("joined_at").nullable()

    init {
        uniqueIndex(teamId, playerId)
    }
}

/**
 * Foto de los miembros `active` de un equipo al crear una convocatoria con
 * prioridad. `response`: pending | accepted | declined | expired. Quien se una al
 * equipo después no entra en esa convocatoria. Índice único convocatoria+jugador.
 */
object TeamPriorityInvitesTable : UUIDTable("team_priority_invites") {
    val convocatoryId = reference("convocatory_id", ConvocatoriesTable)
    val playerId = reference("player_id", UsersTable)
    val response = varchar("response", 10).default("pending")
    val respondedAt = datetime("responded_at").nullable()
    val postulationId = uuid("postulation_id").nullable()

    init {
        uniqueIndex(convocatoryId, playerId)
    }
}

object RatingsTable : UUIDTable("ratings") {
    val convocatoryId = reference("convocatory_id", ConvocatoriesTable)
    val raterId = reference("rater_id", UsersTable)
    val ratedPlayerId = reference("rated_player_id", UsersTable)
    // Una fila = las 3 notas (1-5) que un jugador da a otro en un partido.
    val skillScore = integer("skill_score")
    val sportsmanshipScore = integer("sportsmanship_score")
    val responsibilityScore = integer("responsibility_score")
    val createdAt = datetime("created_at")
}

/**
 * Puntos de confianza otorgados (capa 3a). Una fila = un motivo de un partido
 * para un jugador: `reason` es attendance | early_arrival | organized |
 * sportsmanship. El índice único jugador+partido+motivo es lo que impide
 * repartir dos veces lo mismo (la liquidación inserta con insertIgnore).
 *
 * `match_date` es la fecha local de `scheduled_at` (tope de 2 partidos por día);
 * `week_start` sale de `awarded_at` (puntos de la semana).
 *
 * Capa 3b: los retos completados también son filas (`quest_easy`,
 * `quest_medium`, `quest_hard`, con el partido que completó el reto), y las de
 * `sportsmanship` guardan en `score` el promedio recibido a las 24 h (la foto
 * con la que se evalúan Compañero de oro y el reto de Deportividad).
 */
object TrustPointsTable : UUIDTable("trust_points") {
    val playerId = reference("player_id", UsersTable)
    val convocatoryId = reference("convocatory_id", ConvocatoriesTable)
    val reason = varchar("reason", 20)
    val points = integer("points")
    val matchDate = date("match_date")
    val weekStart = date("week_start")
    val awardedAt = datetime("awarded_at")
    // Solo filas `sportsmanship` desde la capa 3b; las anteriores quedan en null.
    val score = double("score").nullable()

    init {
        uniqueIndex(playerId, convocatoryId, reason)
        index(false, playerId, matchDate)
        index(false, playerId, weekStart)
    }
}

/**
 * Resultado del cierre de una semana para un jugador: played | frozen | broken,
 * con la racha y los comodines que le quedaron. Índice único jugador+semana: el
 * cierre se puede reiniciar a mitad sin aplicar dos veces la misma semana.
 */
object StreakWeeksTable : UUIDTable("streak_weeks") {
    val playerId = reference("player_id", UsersTable)
    val weekStart = date("week_start")
    val outcome = varchar("outcome", 10)
    val streakAfter = integer("streak_after")
    val freezesAfter = integer("freezes_after")
    val closedAt = datetime("closed_at")

    init {
        uniqueIndex(playerId, weekStart)
    }
}

/** Cierres semanales: `closed_at` null = empezó y no terminó (se retoma). */
object WeeklyClosuresTable : UUIDTable("weekly_closures") {
    val weekStart = date("week_start").uniqueIndex()
    val startedAt = datetime("started_at")
    val closedAt = datetime("closed_at").nullable()
}

/**
 * Avisos de gamificación enviados. Índice único usuario+día: máximo uno por día,
 * y la fila se inserta ANTES de enviar (si FCM falla, no se reintenta).
 */
object GamificationPushesTable : UUIDTable("gamification_pushes") {
    val userId = reference("user_id", UsersTable)
    val sentOn = date("sent_on")
    val kind = varchar("kind", 30)
    val sentAt = datetime("sent_at")

    init {
        uniqueIndex(userId, sentOn)
    }
}

/**
 * Insignias ganadas (capa 3b). Índice único jugador+insignia: cada una se gana
 * una sola vez (la evaluación inserta con insertIgnore). `convocatory_id` es el
 * partido con el que se ganó, uuid suelto sin FK. `seen_at` null = la app
 * todavía no la celebró.
 */
object PlayerBadgesTable : UUIDTable("player_badges") {
    val playerId = reference("player_id", UsersTable)
    val badgeKey = varchar("badge_key", 30)
    val convocatoryId = uuid("convocatory_id").nullable()
    val earnedAt = datetime("earned_at")
    val seenAt = datetime("seen_at").nullable()

    init {
        uniqueIndex(playerId, badgeKey)
    }
}

/**
 * Tarjetas (capa 3c). `reason`: late_cancel | late_withdraw (amarillas),
 * no_show | organizer_no_show (rojas). Índice único jugador+partido+motivo: el
 * mismo origen da una sola tarjeta (se emite con insertIgnore). `convocatory_id`
 * es uuid suelto sin FK. `counts_from`: desde cuándo cuentan los partidos que la
 * limpian (la limpieza no se guarda, se calcula al leer). `revoked_at` no null =
 * anulada (se quitó la marca o hubo consenso de que el organizador no llegó);
 * si se vuelve a marcar se restaura la misma fila. `seen_at` null = la app
 * todavía no la mostró.
 */
object PlayerCardsTable : UUIDTable("player_cards") {
    val playerId = reference("player_id", UsersTable)
    val reason = varchar("reason", 20)
    val convocatoryId = uuid("convocatory_id")
    val issuedAt = datetime("issued_at")
    val countsFrom = datetime("counts_from")
    val revokedAt = datetime("revoked_at").nullable()
    val seenAt = datetime("seen_at").nullable()

    init {
        uniqueIndex(playerId, convocatoryId, reason)
    }
}

/**
 * Retos de la semana (capa 3b): uno por nivel (`slot` easy | medium | hard).
 * Se guardan la primera vez que un partido evalúa retos esa semana; mientras
 * tanto GET /me/season muestra la asignación calculada. Índice único
 * jugador+semana+nivel. `completed_convocatory_id`: uuid suelto sin FK.
 */
object WeeklyQuestsTable : UUIDTable("weekly_quests") {
    val playerId = reference("player_id", UsersTable)
    val weekStart = date("week_start")
    val slot = varchar("slot", 10)
    val questKey = varchar("quest_key", 30)
    val goal = integer("goal")
    val points = integer("points")
    val assignedAt = datetime("assigned_at")
    val completedAt = datetime("completed_at").nullable()
    val completedConvocatoryId = uuid("completed_convocatory_id").nullable()

    init {
        uniqueIndex(playerId, weekStart, slot)
    }
}

/**
 * Valores fijos de la gamificación, escritos una sola vez. `points_since` es el
 * momento del lanzamiento: nada anterior da puntos ni racha (sin retroactividad).
 */
object GamificationMetaTable : Table("gamification_meta") {
    val key = varchar("key", 40)
    val value = varchar("value", 64)

    override val primaryKey = PrimaryKey(key)
}

/**
 * Grupos de la liga del barrio (capa 3d): uno por semana + zona + división +
 * número de grupo (índice único; un grupo lleno abre el siguiente número).
 * `zone_key` es la celda `"<i>:<j>"` de LeagueRules; `zone_name` el nombre
 * derivado de las direcciones (null si no hay ninguna). `closed_at` null =
 * abierta o con el cierre a medias (se retoma).
 */
object LeaguesTable : UUIDTable("leagues") {
    val weekStart = date("week_start")
    val zoneKey = varchar("zone_key", 24)
    val zoneName = varchar("zone_name", 80).nullable()
    val division = varchar("division", 10)
    val groupNumber = integer("group_number")
    val createdAt = datetime("created_at")
    val closedAt = datetime("closed_at").nullable()

    init {
        uniqueIndex(weekStart, zoneKey, division, groupNumber)
        index(false, weekStart)
    }
}

/**
 * Jugadores de cada grupo de la liga. Índice único jugador+semana: un jugador
 * está en un solo grupo por semana (se asigna con insertIgnore). Los campos
 * `final_*`, `outcome` (promoted | demoted | stayed | void) y `division_after`
 * se escriben al cerrar el grupo. `notified_at` null = falta el aviso de
 * ascenso/descenso; `seen_at` null = la app todavía no mostró el resultado.
 */
object LeagueMembersTable : UUIDTable("league_members") {
    val leagueId = reference("league_id", LeaguesTable)
    val playerId = reference("player_id", UsersTable)
    val weekStart = date("week_start")
    val joinedAt = datetime("joined_at")
    val finalRank = integer("final_rank").nullable()
    val finalPoints = integer("final_points").nullable()
    val outcome = varchar("outcome", 10).nullable()
    val divisionAfter = varchar("division_after", 10).nullable()
    val notifiedAt = datetime("notified_at").nullable()
    val seenAt = datetime("seen_at").nullable()

    init {
        uniqueIndex(playerId, weekStart)
        index(false, leagueId)
    }
}
