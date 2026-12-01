package com.eldraft.backend.service

import java.time.LocalDateTime
import java.util.UUID

/** Motivo de unos puntos de confianza; [key] es lo que se guarda y viaja al cliente. */
enum class PointReason(val key: String) {
    ATTENDANCE("attendance"),
    EARLY_ARRIVAL("early_arrival"),
    ORGANIZED("organized"),
    SPORTSMANSHIP("sportsmanship"),

    /** Retos de la semana (capa 3b), uno por nivel. No cuentan para el tope diario. */
    QUEST_EASY("quest_easy"),
    QUEST_MEDIUM("quest_medium"),
    QUEST_HARD("quest_hard");

    companion object {
        /** Los que abren un partido con puntos (y cuentan para el tope diario). */
        val BASE: Set<PointReason> = setOf(ATTENDANCE, EARLY_ARRIVAL, ORGANIZED)

        fun fromKey(key: String): PointReason? = entries.firstOrNull { it.key == key }

        /** El motivo de los puntos de un reto de ese nivel. */
        fun forQuest(tier: QuestTier): PointReason = when (tier) {
            QuestTier.EASY -> QUEST_EASY
            QuestTier.MEDIUM -> QUEST_MEDIUM
            QuestTier.HARD -> QUEST_HARD
        }
    }
}

/** Cómo quedó un partido en puntos para quien lo mira; [key] viaja al cliente. */
enum class MatchPointsStatus(val key: String) {
    /** Aún no cierra la ventana del QR: los puntos están "en juego". */
    PENDING("pending"),
    AWARDED("awarded"),
    /** Menos de [TrustPointsRules.MIN_ATTENDEES] asistencias validadas. */
    NOT_ENOUGH_PLAYERS("not_enough_players"),
    /** El jugador ya tenía [TrustPointsRules.MAX_MATCHES_PER_DAY] partidos con puntos ese día. */
    DAILY_CAP("daily_cap"),
    CANCELLED("cancelled"),
}

/** Lo que la regla necesita saber del partido. */
data class MatchFacts(
    val organizerId: UUID,
    val status: String,
    val scheduledAt: LocalDateTime,
)

/** Un asistente validado y la hora de su primer escaneo. */
data class Attendee(val playerId: UUID, val scannedAt: LocalDateTime)

/** Unos puntos para un jugador por un motivo. */
data class PointAward(val playerId: UUID, val reason: PointReason, val points: Int)

/**
 * Reparto de un partido: [outcome] es AWARDED, NOT_ENOUGH_PLAYERS o CANCELLED;
 * [capped] son los asistentes que no ganan nada por el tope diario.
 */
data class MatchAwards(
    val outcome: MatchPointsStatus,
    val awards: List<PointAward>,
    val validatedCount: Int,
    val capped: Set<UUID>,
)

/**
 * Las reglas de los puntos de confianza (capa 3a), puras: sin base de datos ni
 * reloj. Solo suma lo que verifica el QR o califican los compañeros; postularse
 * no da puntos.
 */
object TrustPointsRules {
    const val ATTENDANCE_POINTS = 20
    const val EARLY_ARRIVAL_POINTS = 10
    const val ORGANIZED_POINTS = 15
    const val SPORTSMANSHIP_HIGH_POINTS = 10
    const val SPORTSMANSHIP_MID_POINTS = 5

    const val SPORTSMANSHIP_HIGH_FROM = 4.5
    const val SPORTSMANSHIP_MID_FROM = 4.0

    /** Asistencias validadas (jugadores distintos, organizador incluido) para que un partido dé puntos. */
    const val MIN_ATTENDEES = 4

    /** Partidos con puntos por jugador y día (fecha local de `scheduled_at`). */
    const val MAX_MATCHES_PER_DAY = 2

    /** Calificaciones recibidas en el partido para sumar compañerismo. */
    const val MIN_RATINGS = 2

    /**
     * Las líneas base de un asistente. El organizador gana las de organizar
     * (+15) y no las de asistencia ni las de llegar antes. Llegar antes es
     * escanear ANTES de la hora de inicio: a la hora exacta ya no suma.
     */
    fun baseLines(isOrganizer: Boolean, scannedAt: LocalDateTime, scheduledAt: LocalDateTime): List<Pair<PointReason, Int>> =
        if (isOrganizer) {
            listOf(PointReason.ORGANIZED to ORGANIZED_POINTS)
        } else {
            buildList {
                add(PointReason.ATTENDANCE to ATTENDANCE_POINTS)
                if (scannedAt.isBefore(scheduledAt)) add(PointReason.EARLY_ARRIVAL to EARLY_ARRIVAL_POINTS)
            }
        }

    /**
     * Reparte los puntos base de un partido al cerrar la ventana del QR.
     *
     * [attendees] puede traer a un jugador más de una vez: cuenta una sola, con
     * su primer escaneo. [matchesWithPointsThatDay] dice, por jugador, cuántos
     * partidos de ese mismo día ya le dieron puntos (sin contar este).
     *
     * El organizador solo gana si escaneó (está entre los asistentes), y su
     * partido organizado cuenta para su tope como cualquier otro.
     */
    fun matchAwards(
        match: MatchFacts,
        attendees: List<Attendee>,
        matchesWithPointsThatDay: Map<UUID, Int>,
    ): MatchAwards {
        val distinct = attendees
            .groupBy { it.playerId }
            .map { (playerId, scans) -> Attendee(playerId, scans.minOf { it.scannedAt }) }
            .sortedWith(compareBy({ it.scannedAt }, { it.playerId }))
        val count = distinct.size

        if (match.status == CANCELLED_STATUS) {
            return MatchAwards(MatchPointsStatus.CANCELLED, emptyList(), count, emptySet())
        }
        if (count < MIN_ATTENDEES) {
            return MatchAwards(MatchPointsStatus.NOT_ENOUGH_PLAYERS, emptyList(), count, emptySet())
        }

        val capped = mutableSetOf<UUID>()
        val awards = distinct.flatMap { a ->
            if ((matchesWithPointsThatDay[a.playerId] ?: 0) >= MAX_MATCHES_PER_DAY) {
                capped += a.playerId
                return@flatMap emptyList()
            }
            baseLines(a.playerId == match.organizerId, a.scannedAt, match.scheduledAt)
                .map { (reason, points) -> PointAward(a.playerId, reason, points) }
        }
        return MatchAwards(MatchPointsStatus.AWARDED, awards, count, capped)
    }

    /**
     * Compañerismo: promedio de Deportividad recibido en el partido. ≥ 4,5 da
     * +10, ≥ 4 da +5; con menos de [MIN_RATINGS] calificaciones no suma.
     */
    fun sportsmanshipPoints(average: Double, count: Int): Int = when {
        count < MIN_RATINGS -> 0
        average >= SPORTSMANSHIP_HIGH_FROM -> SPORTSMANSHIP_HIGH_POINTS
        average >= SPORTSMANSHIP_MID_FROM -> SPORTSMANSHIP_MID_POINTS
        else -> 0
    }

    private const val CANCELLED_STATUS = "cancelled"
}
