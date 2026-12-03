package com.eldraft.data.models

import kotlinx.serialization.Serializable

@Serializable
data class User(
    val id: String,
    val name: String,
    val email: String? = null,
    val phone: String? = null,
    val avatarUrl: String? = null
)

@Serializable
data class PlayerProfile(
    val userId: String,
    val positionPrimary: String,
    val positionSecondary: String? = null,
    val dominantFoot: String,
    val height: Int? = null,
    val build: String? = null,
    val speedRating: Int = 0,
    val precisionRating: Int = 0,
    val attendancePct: Double = 100.0,
    val skillScore: Double = 5.0,
    val sportsmanshipScore: Double = 5.0,
    val responsibilityScore: Double = 5.0,
    val totalMatches: Int = 0,
    /**
     * Claves de las insignias ganadas (capa 3b), la más antigua primero. El
     * backend no la envía si está vacía. Lectura tolerante: `BadgeKey.parseAll`.
     */
    val badges: List<String> = emptyList(),
    /**
     * Colores de las tarjetas activas (capa 3c): "yellow"|"red", la más antigua
     * primero. Vacía por defecto. Lectura tolerante: `CardTally.of`.
     */
    val cards: List<String> = emptyList(),
)

@Serializable
data class LoginResponse(
    val token: String,
    val user: User,
    val needsOnboarding: Boolean
)

/** Cuerpo para actualizar nombre y avatar del usuario autenticado. */
@Serializable
data class UpdateAccountRequest(
    val name: String,
    val avatarUrl: String? = null,
)

/** Cuerpo para crear/actualizar la ficha técnica (El Cromo). */
@Serializable
data class UpdateProfileRequest(
    val positionPrimary: String,
    val positionSecondary: String? = null,
    val dominantFoot: String,
    val height: Int? = null,
    val build: String? = null
)

/** Un requerimiento de cupos para una posición concreta en una convocatoria. */
@Serializable
data class PositionSlot(
    val position: String,
    val slots: Int,
)

@Serializable
data class Convocatory(
    val id: String,
    val organizerId: String,
    val lat: Double,
    val lng: Double,
    val addressText: String? = null,
    val slotsNeeded: Int,
    val positionRequired: String,
    val positionSlots: List<PositionSlot> = emptyList(),
    val fee: Double = 0.0,
    val format: String,
    val ambiente: String,
    val status: String = "active",
    val scheduledAt: String,
    /** True si el consenso marcó al organizador como ausente del partido. */
    val organizerNoShow: Boolean = false,
    /** Postulaciones sin gestionar (pendientes) de esta convocatoria. */
    val pendingCount: Int = 0,
    /**
     * True si quien consulta ya registró su asistencia (escaneó el QR). Solo
     * llega con dato en `/convocatories/mine`.
     */
    val attended: Boolean = false,
    val cancellationReason: String? = null,
    val cancelledAt: String? = null,
    /** Equipo priorizado; null si la convocatoria nació pública. */
    val teamId: String? = null,
    val teamName: String? = null,
    /** Cierre de la ventana exclusiva del equipo (ISO local). */
    val teamWindowEndsAt: String? = null,
    /**
     * Cupos libres, solo en convocatorias con equipo. El pin del mapa debe usarlo
     * cuando viene: `slotsNeeded` es el total y engañaría.
     */
    val freeSlots: Int? = null,
    /** Cuántos del equipo respondieron / fueron invitados. Solo para el organizador. */
    val teamResponded: Int? = null,
    val teamInvited: Int? = null,
    /**
     * Respaldo de asistencia: "pending" | "recorded" | "unrecorded". Null con un
     * backend viejo (ver `AttendanceRecord.of`). Solo en `/convocatories/mine`.
     */
    val attendanceRecord: String? = null,
    /** True si quien consulta puede calificar este partido ahora. Solo en `/convocatories/mine`. */
    val canRate: Boolean = false,
)

/**
 * Cuerpo para crear una convocatoria (el backend asigna id, organizerId y status).
 * `positionSlots` es la fuente de verdad de los cupos; el backend deriva de ahí
 * `slotsNeeded` (suma) y `positionRequired` (resumen).
 */
@Serializable
data class CreateConvocatoryRequest(
    val lat: Double,
    val lng: Double,
    val addressText: String? = null,
    val positionSlots: List<PositionSlot>,
    val fee: Double = 0.0,
    val format: String,
    val ambiente: String,
    val scheduledAt: String,
    /** Confirma cancelar las postulaciones propias que choquen de horario al crear. */
    val cancelConflicts: Boolean = false,
    /** Equipo al que se avisa primero; si va, hace falta [teamWindowMinutes]. */
    val teamId: String? = null,
    /** Ventana exclusiva en minutos: 30, 60, 120 o 360 (ver `TeamWindow`). */
    val teamWindowMinutes: Int? = null,
)

/** "Voy" (con posición) o "No puedo" de un miembro del equipo. */
@Serializable
data class TeamPriorityResponseRequest(
    val accept: Boolean,
    val position: String? = null,
)

/** Una convocatoria de mis equipos que espera mi "Voy" / "No puedo". */
@Serializable
data class TeamPriorityInvite(
    val convocatory: Convocatory,
    val teamName: String,
    val windowEndsAt: String,
    /** Posiciones con cupo libre; `slots` = cupos libres de esa posición. */
    val freePositions: List<PositionSlot> = emptyList(),
)

@Serializable
data class CancelConvocatoryRequest(val reason: String)

/** Un partido propio que se cancelaría al crear una convocatoria que se cruza. */
@Serializable
data class ScheduleConflictItem(
    val format: String,
    val scheduledAt: String
)

@Serializable
data class Postulation(
    val id: String,
    val convocatoryId: String,
    val playerId: String,
    // Posición a la que aspira el jugador en este partido (la elige al postularse).
    val position: String? = null,
    val status: String = "pending",
    val createdAt: String? = null,
    val player: PostulantSummary? = null
)

/**
 * Respuesta de `PUT /postulations/{id}/approve`: los campos de [Postulation] en
 * plano más el efecto de la aprobación sobre los cupos. Un backend viejo no manda
 * [slotsLeft] ni [filledMatch]; por eso tienen default y se leen como "no se llenó".
 */
@Serializable
data class ApprovalResponse(
    val id: String,
    val convocatoryId: String,
    val playerId: String,
    val position: String? = null,
    val status: String = "pending",
    val createdAt: String? = null,
    val player: PostulantSummary? = null,
    /** Cupos libres que quedan tras la aprobación (null si el backend no lo informa). */
    val slotsLeft: Int? = null,
    /** True si esta aprobación fue la que dejó el partido completo. */
    val filledMatch: Boolean = false,
) {
    fun toOutcome(): ApprovalOutcome = ApprovalOutcome(
        postulation = Postulation(
            id = id,
            convocatoryId = convocatoryId,
            playerId = playerId,
            position = position,
            status = status,
            createdAt = createdAt,
            player = player,
        ),
        slotsLeft = slotsLeft,
        filledMatch = filledMatch,
    )
}

/**
 * Resultado de aprobar a un postulante: la postulación actualizada y si con ella
 * se llenó el partido. [filledMatch] lo decide el backend (la aprobación cambió el
 * estado y los cupos libres contando solo aprobados quedaron en 0).
 */
data class ApprovalOutcome(
    val postulation: Postulation,
    val slotsLeft: Int? = null,
    val filledMatch: Boolean = false,
)

/** Mi postulación con la convocatoria embebida (vista "mis partidos" del jugador). */
@Serializable
data class MyPostulation(
    val id: String,
    val status: String,
    val convocatory: Convocatory,
    /** True si el jugador ya registró su asistencia a este partido. */
    val attended: Boolean = false,
    /** Respaldo de asistencia: "pending" | "recorded" | "unrecorded"; null con backend viejo. */
    val attendanceRecord: String? = null,
    /** True si el jugador puede calificar este partido ahora (a nivel superior, no en `convocatory`). */
    val canRate: Boolean = false,
)

/** Resumen del postulante para que el organizador decida (nombre + ficha clave). */
@Serializable
data class PostulantSummary(
    val userId: String,
    val name: String,
    val avatarUrl: String? = null,
    val positionPrimary: String? = null,
    val dominantFoot: String? = null,
    val skillScore: Double? = null,
    val sportsmanshipScore: Double? = null,
    val responsibilityScore: Double? = null,
    val attendancePct: Double? = null,
    val totalMatches: Int? = null,
    /** Colores de sus tarjetas activas (capa 3c), la más antigua primero. Ver `CardTally.of`. */
    val cards: List<String> = emptyList(),
)

@Serializable
data class AttendanceQr(
    val qrCode: String,
    val expiresInSeconds: Long
)

/** Resultado de escanear el QR de asistencia. */
@Serializable
data class AttendanceScanResult(
    val validated: Boolean,
    val convocatoryId: String,
    val playerId: String
)

/**
 * Estado del reporte "el organizador no se presentó" para una convocatoria.
 * Alimenta el botón del asistente: si puede reportar, si ya reportó, si la
 * ventana está abierta y el avance del consenso (votos / asistentes).
 */
@Serializable
data class NoShowStatus(
    val canReport: Boolean = false,
    val alreadyReported: Boolean = false,
    val windowOpen: Boolean = false,
    val reports: Int = 0,
    val attendees: Int = 0,
    val consensusReached: Boolean = false,
    /** True si el organizador marcó a este convocado como ausente del partido. */
    val markedNoShow: Boolean = false
)

/**
 * Una fila de la lista de asistencia que declara el organizador. [scanned] = el
 * jugador registró asistencia por QR (presencia firme, no marcable como ausente);
 * [markedNoShow] = el organizador ya lo declaró ausente.
 */
@Serializable
data class PlayerAttendanceRow(
    val playerId: String,
    val name: String,
    val avatarUrl: String? = null,
    val positionPrimary: String? = null,
    val scanned: Boolean = false,
    val markedNoShow: Boolean = false
)

/**
 * Resumen del partido para quien escaneó el QR (`GET /attendance/{id}/summary`).
 * [scannedAt] y [scheduledAt] son hora local sin zona ("2026-06-10T18:52:00").
 * [minutesBeforeStart]: > 0 llegó antes, 0 a la hora, < 0 tarde (ver
 * [com.eldraft.domain.match.arrivalOf]). [totalMatches] y [attendancePct] ya
 * cuentan este partido. El backend no envía los null, así que todo opcional tiene default.
 */
@Serializable
data class MatchSummary(
    val convocatoryId: String,
    val validated: Boolean = false,
    val scannedAt: String,
    val scheduledAt: String,
    val minutesBeforeStart: Int? = null,
    val format: String,
    val addressText: String? = null,
    val totalMatches: Int? = null,
    val attendancePct: Double? = null,
    /** Puntos de confianza del partido. Null si es anterior al lanzamiento o sin asistencia validada. */
    val points: MatchPoints? = null,
    /** Racha de quien pide el resumen. Null si no tiene ficha de jugador. */
    val streak: SeasonStreak? = null,
    /**
     * Insignias del partido (capa 3b): en juego (pending) o ganadas (awarded).
     * Null si el partido es anterior al lanzamiento, se canceló, no escaneó o
     * falló el bloque. Ver `MatchBadgesView`.
     */
    val badges: MatchBadges? = null,
)

// ---------------------------------------------------------------------------
// Temporada (capa 3a): puntos de confianza y racha semanal.
// Fechas "yyyy-MM-dd"; awardedAt es hora local sin zona ("2026-11-30T17:51:14").
// Los textos de estado/motivo/marca viajan crudos: su lectura tolerante vive en
// domain/season (PointReason, MatchPointsStatus, WeekMark).
// ---------------------------------------------------------------------------

/**
 * Racha del jugador. [current] son las semanas seguidas YA CERRADAS: la semana
 * en curso no suma hasta el cierre del lunes (ver `StreakView`).
 */
@Serializable
data class SeasonStreak(
    val current: Int = 0,
    val best: Int = 0,
    val freezes: Int = 0,
    val maxFreezes: Int = 2,
    val weeksPerFreeze: Int = 4,
    val thisWeekPlayed: Boolean = false,
)

/** Una semana de la franja de "Tu temporada". [mark]: current|played|frozen|missed|none. */
@Serializable
data class SeasonWeek(
    val weekStart: String,
    val isoWeek: Int = 0,
    val mark: String = "",
)

/** Una línea de puntos otorgados. [reason]: attendance|early_arrival|organized|sportsmanship. */
@Serializable
data class PointLine(
    val convocatoryId: String,
    val reason: String = "",
    val points: Int = 0,
    val matchDate: String? = null,
    val awardedAt: String? = null,
    val format: String? = null,
)

/** GET /api/v1/me/season. [weeks] trae 8 semanas, la actual al final. */
@Serializable
data class Season(
    val totalPoints: Int = 0,
    val weekPoints: Int = 0,
    /** "En juego": partidos escaneados que aún no se liquidan. */
    val pendingPoints: Int = 0,
    val today: String? = null,
    val weekStart: String? = null,
    val weekEnd: String? = null,
    val isoWeek: Int = 0,
    val streak: SeasonStreak = SeasonStreak(),
    val weeks: List<SeasonWeek> = emptyList(),
    /** Hasta 20, la más reciente primero. */
    val recentPoints: List<PointLine> = emptyList(),
    /** Los 3 retos de la semana en curso, fácil → medio → difícil (capa 3b). Ver `SeasonQuestsView`. */
    val quests: List<Quest> = emptyList(),
    /** Insignias ganadas de [badgesTotal] (capa 3b). */
    val badgesEarned: Int = 0,
    /**
     * Total del catálogo. 0 (el default) = servidor anterior a la capa 3b: no hay
     * insignias y `SeasonBadgesView.of` devuelve null.
     */
    val badgesTotal: Int = 0,
    /** Claves ganadas que la app aún no celebró, la más antigua primero. Ver `SeasonBadgesView`. */
    val unseenBadges: List<String> = emptyList(),
    /**
     * Tarjetas activas (capa 3c). Null si el backend falló al consultarlas o es
     * anterior a la capa 3c: `DisciplineView.of` devuelve null y no se pinta nada.
     */
    val discipline: SeasonDiscipline? = null,
    /**
     * Liga de la temporada (capa 3d). Null si el backend es anterior a la capa 3d
     * o no hay liga: la UI no pinta la tarjeta de liga.
     */
    val league: SeasonLeague? = null,
)

/** Línea de puntos de un partido (proyectada si el estado es pending). */
@Serializable
data class MatchPointLine(
    val reason: String = "",
    val points: Int = 0,
)

/**
 * Puntos de un partido en el resumen. [status]: pending|awarded|not_enough_players|
 * daily_cap|cancelled. Con pending, [lines] es la proyección; si no, lo otorgado.
 */
@Serializable
data class MatchPoints(
    val status: String = "",
    val lines: List<MatchPointLine> = emptyList(),
    val validatedCount: Int = 0,
    /** Asistencias validadas que exige el backend; el default solo cubre un servidor viejo. */
    val minAttendees: Int = FALLBACK_MIN_ATTENDEES,
) {
    companion object {
        const val FALLBACK_MIN_ATTENDEES = 4
    }
}

// ---------------------------------------------------------------------------
// Insignias y retos (capa 3b). Fechas: hora local sin zona con segundos
// ("2026-12-01T10:51:58"). Las claves viajan crudas: su lectura tolerante vive en
// domain/season (BadgeKey, QuestKey, QuestTier, MatchBadgesStatus).
// ---------------------------------------------------------------------------

/**
 * Una insignia con su avance. [key]: debut|salvavidas|trotamundos|recochero|
 * puntual|muro|organizador_de_hierro|companero_de_oro|madrugador. [progress]
 * viene acotado a [goal] (es la meta si ya se ganó). [earnedAt] y
 * [convocatoryId] (el partido con que se ganó) son null mientras no se gane.
 * [seen]: la app ya la celebró.
 */
@Serializable
data class Badge(
    val key: String = "",
    val goal: Int = 0,
    val progress: Int = 0,
    val earned: Boolean = false,
    val earnedAt: String? = null,
    val convocatoryId: String? = null,
    val seen: Boolean = false,
)

/** GET /api/v1/me/badges: las 9, en el orden del catálogo. Ver `BadgeView.of`. */
@Serializable
data class BadgeList(
    val badges: List<Badge> = emptyList(),
)

/** POST /api/v1/me/badges/seen. Claves desconocidas se ignoran; vacía → 400. */
@Serializable
data class MarkBadgesSeenRequest(
    val keys: List<String>,
)

/**
 * Un reto de la semana. [slot]: easy|medium|hard. [key]: play_1|early_1|play_2|
 * new_venue_1|fair_play_1|play_3|early_2|fair_play_2|new_venue_2. [progress]
 * acotado a [goal]. [completedAt] null mientras siga abierto.
 */
@Serializable
data class Quest(
    val slot: String = "",
    val key: String = "",
    val goal: Int = 0,
    val progress: Int = 0,
    val points: Int = 0,
    val completedAt: String? = null,
)

/**
 * Insignias de un partido en el resumen. [status]: pending (aún no se evalúan:
 * [keys] son las que están en juego si el partido llega a 4) | awarded ([keys]
 * son las ganadas con este partido; puede venir vacía).
 */
@Serializable
data class MatchBadges(
    val status: String = "",
    val keys: List<String> = emptyList(),
)

// ---------------------------------------------------------------------------
// Reglas de tiempo publicadas por el backend (perfil de pruebas). Todos los
// campos son opcionales: lo que falte lo completa `GameRules.of` con el valor de
// producción, así un backend viejo o parcial nunca rompe la app.
// ---------------------------------------------------------------------------

/**
 * GET /api/v1/rules (pública, sin auth). [profile]: production|testing. Todo en
 * minutos enteros. Ver `domain/rules/GameRules` para el significado de cada campo.
 */
@Serializable
data class GameRulesDto(
    val profile: String? = null,
    val createMinLeadMinutes: Int? = null,
    val scanOpensBeforeMinutes: Int? = null,
    val scanClosesAfterMinutes: Int? = null,
    val matchEndMinutes: Int? = null,
    val noShowOpensAfterMinutes: Int? = null,
    val noShowClosesAfterMinutes: Int? = null,
    val declarationClosesAfterMinutes: Int? = null,
    val unrecordedVisibleForMinutes: Int? = null,
    val teamWindowOptionsMinutes: List<Int>? = null,
    val teamWindowMinLeadMinutes: Int? = null,
    val minAttendees: Int? = null,
)

// ---------------------------------------------------------------------------
// Herramientas del perfil de pruebas: /api/v1/dev/… (solo existen con el perfil;
// sin él responden 404 sin cuerpo).
// ---------------------------------------------------------------------------

/** Un paso del ciclo que lanzó. [step]: points|badges|sportsmanship|sportsmanship_badges|weeks|streak_reminders. */
@Serializable
data class DevCycleFailure(
    val step: String = "",
    val message: String = "",
)

/**
 * Lo que hizo una vuelta del ciclo de gamificación. Cada contador es un número
 * de partidos (o de semanas / avisos); un paso que falló cuenta 0 y aparece en
 * [failures] (el HTTP sigue siendo 200).
 */
@Serializable
data class DevCycleReport(
    /** Partidos con puntos base liquidados. */
    val pointsSettled: Int = 0,
    /** Partidos con insignias y retos evaluados. */
    val badgesEvaluated: Int = 0,
    /** Partidos con compañerismo repartido. */
    val sportsmanshipSettled: Int = 0,
    /** Partidos con Compañero de oro / reto de Deportividad evaluados. */
    val sportsmanshipBadgesEvaluated: Int = 0,
    /** Semanas de racha cerradas. */
    val weeksClosed: Int = 0,
    /** Avisos de "racha en peligro" enviados. */
    val streakReminders: Int = 0,
    /** Ligas cerradas por el ciclo (capa 3d). */
    val leaguesClosed: Int = 0,
    /** Jugadores asignados a una liga (capa 3d). */
    val leagueMembersAssigned: Int = 0,
    /** Avisos push de resultado de liga enviados (capa 3d). */
    val leaguePushes: Int = 0,
    val failures: List<DevCycleFailure> = emptyList(),
) {
    /** True si algún paso lanzó. */
    val hasFailures: Boolean get() = failures.isNotEmpty()
}

/** POST /api/v1/dev/week/advance. [weeks] entre 1 y 8. */
@Serializable
data class DevWeekAdvanceRequest(
    val weeks: Int,
)

/**
 * Respuesta de "Pasar N semanas". [currentWeekStart]: lunes de la semana en curso
 * (`yyyy-MM-dd`; no cambia, se mueven los datos y no el reloj). [shiftedRows]:
 * filas movidas. [cycle]: la vuelta del ciclo que corre justo después (normalmente
 * con `weeksClosed = 1`).
 */
@Serializable
data class DevWeekReport(
    val weeks: Int = 0,
    val currentWeekStart: String = "",
    val shiftedRows: Int = 0,
    val cycle: DevCycleReport = DevCycleReport(),
)

/**
 * POST /api/v1/dev/quests. [playerId] null = quien llama. [keys] null = sortear un
 * juego válido distinto del actual; si viene, 3 claves (una por nivel, familias
 * distintas). Los null no viajan (el Json no codifica defaults).
 */
@Serializable
data class DevQuestsRequest(
    val playerId: String? = null,
    val keys: List<String>? = null,
)

/** Los 3 retos de la semana tras reemplazarlos, con la forma de `Season.quests` (easy, medium, hard). */
@Serializable
data class DevQuestsResult(
    val playerId: String = "",
    val weekStart: String = "",
    val quests: List<Quest> = emptyList(),
)

/** POST /api/v1/dev/attendance/scan: llegada sin QR. [playerId] null = quien llama. */
@Serializable
data class DevScanRequest(
    val convocatoryId: String,
    val playerId: String? = null,
)

/** Compañero de partido calificable (asistió a la convocatoria). */
@Serializable
data class Teammate(
    val userId: String,
    val name: String,
    val avatarUrl: String? = null,
    val positionPrimary: String? = null,
    val alreadyRated: Boolean = false
)

@Serializable
data class MapPin(
    val id: String,
    val lat: Double,
    val lng: Double,
    val slots: Int,
    val format: String,
    val ambiente: String
)

@Serializable
data class MapEvent(
    val event: String,
    val data: MapPin
)

// ---------------------------------------------------------------------------
// Equipos (Parte 1). Fechas: LocalDateTime en texto sin zona ("2026-06-10T12:00").
// ---------------------------------------------------------------------------

/**
 * Un equipo en una lista. En `GET /teams` (soy el dueño) llega [invitedCount];
 * en `GET /teams/memberships` (soy miembro activo) llega null.
 */
@Serializable
data class Team(
    val id: String = "",
    val name: String = "",
    val ownerId: String = "",
    val ownerName: String = "",
    val activeCount: Int = 0,
    val invitedCount: Int? = null,
    val createdAt: String = "",
)

/**
 * Estado de un miembro. El campo crudo viaja como texto (`TeamMember.status`)
 * para que un valor nuevo del backend no reviente la deserialización; aquí se
 * interpreta con [UNKNOWN] como respaldo.
 */
enum class TeamMemberStatus {
    INVITED, ACTIVE, UNKNOWN;

    companion object {
        fun fromRaw(raw: String?): TeamMemberStatus = when (raw?.lowercase()) {
            "invited" -> INVITED
            "active" -> ACTIVE
            else -> UNKNOWN
        }
    }
}

/** Miembro de un equipo (nunca trae el correo). `status`: "invited" | "active". */
@Serializable
data class TeamMember(
    val playerId: String = "",
    val name: String = "",
    val avatarUrl: String? = null,
    val positionPrimary: String? = null,
    val status: String = "invited",
    val invitedAt: String = "",
    val joinedAt: String? = null,
) {
    /** [status] interpretado; [TeamMemberStatus.UNKNOWN] si el backend manda algo nuevo. */
    val memberStatus: TeamMemberStatus get() = TeamMemberStatus.fromRaw(status)
    val isActive: Boolean get() = memberStatus == TeamMemberStatus.ACTIVE
    val isInvited: Boolean get() = memberStatus == TeamMemberStatus.INVITED
}

@Serializable
data class TeamDetail(
    val id: String = "",
    val name: String = "",
    val ownerId: String = "",
    val ownerName: String = "",
    val isOwner: Boolean = false,
    val members: List<TeamMember> = emptyList(),
    val createdAt: String = "",
)

/** Jugador con el que ya jugué, sugerido para agregar a un equipo. */
@Serializable
data class TeamSuggestion(
    val playerId: String = "",
    val name: String = "",
    val avatarUrl: String? = null,
    val positionPrimary: String? = null,
    val matchesTogether: Int = 0,
    val lastPlayedAt: String = "",
)

/** Invitación pendiente que recibí para unirme a un equipo ajeno. */
@Serializable
data class TeamInvitation(
    val teamId: String = "",
    val teamName: String = "",
    val ownerId: String = "",
    val ownerName: String = "",
    val ownerAvatarUrl: String? = null,
    val invitedAt: String = "",
)

@Serializable
data class CreateTeamRequest(val name: String)

@Serializable
data class RenameTeamRequest(val name: String)

/** Exactamente uno de los dos: [playerId] (desde sugerencias) o [email]. */
@Serializable
data class AddTeamMemberRequest(val playerId: String? = null, val email: String? = null)

@Serializable
data class TeamInvitationResponseRequest(val accept: Boolean)

enum class PostulationStatus { PENDING, APPROVED, REJECTED }
enum class ConvocatoryStatus { ACTIVE, FULL, CANCELLED, COMPLETED }
enum class Ambiente { RECOCHA, COMPETITIVO }
enum class Format { FUTBOL_5, FUTBOL_7, FUTBOL_8, FUTBOL_9, FUTBOL_11 }
enum class DominantFoot { DERECHO, ZURDO, AMBIDIESTRO }

// ---------------------------------------------------------------------------
// Tarjetas (capa 3c). Fechas: hora local sin zona con segundos. Las claves viajan
// crudas: su lectura tolerante vive en domain/season (CardColor, CardReason).
// ---------------------------------------------------------------------------

/**
 * Una tarjeta activa. [color]: yellow|red. [reason]: late_cancel|late_withdraw|
 * no_show|organizer_no_show. [progress]/[goal]: partidos jugados para limpiarla.
 * [format] y [matchScheduledAt] son null si el partido ya no se encuentra.
 * [seen]: la app ya avisó de ella.
 */
@Serializable
data class PlayerCard(
    val id: String = "",
    val color: String = "",
    val reason: String = "",
    val convocatoryId: String? = null,
    val format: String? = null,
    val matchScheduledAt: String? = null,
    val issuedAt: String? = null,
    val progress: Int = 0,
    val goal: Int = 0,
    val seen: Boolean = false,
)

/** Bloque `discipline` de GET /api/v1/me/season: solo activas, la más antigua primero. */
@Serializable
data class SeasonDiscipline(
    val cards: List<PlayerCard> = emptyList(),
)

/** Liga (capa 3d) dentro de `GET /api/v1/me/season`. Puede venir null. */
@Serializable
data class SeasonLeague(
    val division: String = "",
    val status: String = "",
    val rank: Int? = null,
    val members: Int = 0,
    val zoneName: String? = null,
    /** promoted|demoted, o null: solo un ascenso o descenso aún no visto (stayed/void no se avisan). */
    val unseenOutcome: String? = null,
)

/** GET /api/v1/leagues/current (capa 3d). Todo viaja; fechas yyyy-MM-dd. */
@Serializable
data class LeagueCurrent(
    /** active|not_joined|pending|outside_area */
    val status: String = "",
    /** bronze|silver|gold|platinum|diamond */
    val division: String = "",
    val today: String = "",
    val weekStart: String = "",
    val weekEnd: String = "",
    val zoneName: String? = null,
    val minMembers: Int = 0,
    val promoteCount: Int = 0,
    val demoteCount: Int = 0,
    val standings: List<LeagueStanding> = emptyList(),
    val lastResult: LeagueResult? = null,
)

/** Fila de la clasificación de la liga. */
@Serializable
data class LeagueStanding(
    val playerId: String = "",
    val name: String = "",
    val avatarUrl: String? = null,
    val points: Int = 0,
    val rank: Int = 0,
    val isMe: Boolean = false,
)

/** Resultado de la última semana de liga. outcome: promoted|demoted|stayed|void. */
@Serializable
data class LeagueResult(
    val weekStart: String = "",
    val outcome: String = "",
    val divisionBefore: String = "",
    val divisionAfter: String = "",
    val rank: Int? = null,
    val zoneName: String? = null,
    val seen: Boolean = false,
)

/** POST /api/v1/leagues/result/seen → 204. */
@Serializable
data class MarkLeagueResultSeenRequest(
    val weekStart: String = "",
)

/** POST /api/v1/me/cards/seen → 204. */
@Serializable
data class MarkCardsSeenRequest(
    val ids: List<String>,
)
