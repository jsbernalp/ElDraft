package com.eldraft.domain.season

import com.eldraft.data.models.MatchPoints

/** Una línea de puntos del partido ya interpretada. */
data class MatchPointLineView(val reason: PointReason, val points: Int)

/**
 * Los puntos del partido tal como se muestran en el resumen, compartidos por
 * Android e iOS.
 *
 * - [isProjection]: con [MatchPointsStatus.PENDING] las líneas son lo que está
 *   "en juego" (aún no se liquida); con AWARDED son lo otorgado.
 * - [total]: suma de [lines] (0 en not_enough_players / daily_cap / cancelled).
 * - [missingAttendees]: asistencias validadas que faltan para llegar a
 *   [minAttendees] ("Van N de M"); 0 si ya se alcanzó.
 * - [needsMorePlayers]: true solo si sigue pendiente y aún faltan asistentes.
 *
 * Un estado o motivo desconocido no rompe: cae en UNKNOWN y sus puntos se suman.
 */
data class MatchPointsView(
    val status: MatchPointsStatus,
    val lines: List<MatchPointLineView>,
    val total: Int,
    val validatedCount: Int,
    val minAttendees: Int,
) {
    val isProjection: Boolean get() = status == MatchPointsStatus.PENDING
    val missingAttendees: Int get() = (minAttendees - validatedCount).coerceAtLeast(0)
    val needsMorePlayers: Boolean get() = isProjection && missingAttendees > 0

    companion object {
        /** Null si el resumen no trae puntos (partido anterior al lanzamiento o sin asistencia). */
        fun of(points: MatchPoints?): MatchPointsView? {
            if (points == null) return null
            val lines = points.lines.map { MatchPointLineView(PointReason.fromKey(it.reason), it.points) }
            return MatchPointsView(
                status = MatchPointsStatus.fromKey(points.status),
                lines = lines,
                total = lines.sumOf { it.points },
                validatedCount = points.validatedCount,
                minAttendees = points.minAttendees,
            )
        }
    }
}
