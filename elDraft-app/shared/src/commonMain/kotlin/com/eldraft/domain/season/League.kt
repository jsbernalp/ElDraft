package com.eldraft.domain.season

import com.eldraft.data.models.LeagueCurrent
import com.eldraft.data.models.LeagueResult
import com.eldraft.data.models.LeagueStanding
import com.eldraft.data.models.Season
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.plus

/*
 * Liga semanal (capa 3d), compartida por Android e iOS.
 *
 * Las claves del backend se leen de forma tolerante: una división o un estado que
 * este cliente no conoce (un backend más nuevo) no tumba la pantalla, cae al valor
 * más inocuo (BRONZE / NOT_JOINED / VOID).
 */

/** División de la liga, de la más baja a la más alta. [key] es el valor del backend. */
enum class LeagueDivision(val key: String) {
    BRONZE("bronze"),
    SILVER("silver"),
    GOLD("gold"),
    PLATINUM("platinum"),
    DIAMOND("diamond");

    companion object {
        /** BRONZE si la clave no se conoce. */
        fun fromKey(key: String?): LeagueDivision = entries.firstOrNull { it.key == key } ?: BRONZE
    }
}

/** Estado del jugador frente a la liga. [key] es el valor del backend. */
enum class LeagueStatus(val key: String) {
    /** Está en un grupo y compite. */
    ACTIVE("active"),

    /** Aún no entra a la liga: sin puntos esta semana. */
    NOT_JOINED("not_joined"),

    /** Tiene puntos esta semana y entra a un grupo en el próximo ciclo (minutos). */
    PENDING("pending"),

    /** Su zona no tiene liga todavía. */
    OUTSIDE_AREA("outside_area");

    companion object {
        /** NOT_JOINED si la clave no se conoce. */
        fun fromKey(key: String?): LeagueStatus = entries.firstOrNull { it.key == key } ?: NOT_JOINED
    }
}

/** Qué pasó con el jugador al cierre de la semana. [key] es el valor del backend. */
enum class LeagueOutcome(val key: String) {
    PROMOTED("promoted"),
    DEMOTED("demoted"),
    STAYED("stayed"),

    /** Grupo anulado (con menos de `minMembers`): nadie sube ni baja. */
    VOID("void");

    companion object {
        /** Null si la clave no se conoce. */
        fun fromKey(key: String?): LeagueOutcome? = entries.firstOrNull { it.key == key }
    }
}

/** Zona de la tabla en la que cae una fila. */
enum class StandingZone {
    /** Los primeros `promoteCount`: suben de división. */
    PROMOTION,

    /** Se quedan. */
    SAFE,

    /** Los últimos `demoteCount`: bajan de división. */
    DEMOTION,

    /** El grupo no cuenta (incompleto o sin liga): ninguna zona aplica. */
    NONE,
}

/** Una fila de la clasificación, con la zona que le toca. */
data class LeagueRowView(
    val playerId: String,
    val name: String,
    val avatarUrl: String?,
    val points: Int,
    val rank: Int,
    val isMe: Boolean,
    val zone: StandingZone,
)

/**
 * Resultado de la última semana cerrada.
 *
 * - [celebrate]: subió o bajó y aún no lo ha visto; la UI abre el overlay (festivo
 *   si [outcome] es PROMOTED, sobrio si DEMOTED) y luego marca el resultado visto.
 *   No exige [isLastWeek]: un ascenso o descenso no visto se celebra aunque el
 *   jugador vuelva semanas después.
 * - [isLastWeek]: el resultado es de la semana inmediatamente anterior a la actual.
 *   Solo la nota "la semana pasada…" lo usa; con fechas ilegibles es false.
 */
data class LeagueResultView(
    val weekStart: String,
    val outcome: LeagueOutcome,
    val from: LeagueDivision,
    val to: LeagueDivision,
    val rank: Int?,
    val seen: Boolean,
    val zoneName: String? = null,
    val isLastWeek: Boolean = false,
) {
    val celebrate: Boolean
        get() = !seen && (outcome == LeagueOutcome.PROMOTED || outcome == LeagueOutcome.DEMOTED)

    companion object {
        /** [currentWeekStart]: lunes de la semana en curso (`LeagueCurrent.weekStart`). */
        fun of(result: LeagueResult, currentWeekStart: String = ""): LeagueResultView = LeagueResultView(
            weekStart = result.weekStart,
            outcome = LeagueOutcome.fromKey(result.outcome) ?: LeagueOutcome.VOID,
            from = LeagueDivision.fromKey(result.divisionBefore),
            to = LeagueDivision.fromKey(result.divisionAfter),
            rank = result.rank,
            seen = result.seen,
            zoneName = result.zoneName,
            isLastWeek = isPreviousWeek(result.weekStart, currentWeekStart),
        )

        /** [weekStart] es exactamente 7 días antes de [currentWeekStart]; false si alguna no se lee. */
        private fun isPreviousWeek(weekStart: String, currentWeekStart: String): Boolean {
            val week = runCatching { LocalDate.parse(weekStart) }.getOrNull() ?: return false
            val current = runCatching { LocalDate.parse(currentWeekStart) }.getOrNull() ?: return false
            return week.plus(7, DateTimeUnit.DAY) == current
        }
    }
}

/**
 * La liga tal como se pinta.
 *
 * - [rows]: la clasificación por puesto, cada fila con su [StandingZone].
 * - [daysLeft]: días que quedan de la semana contando hoy (el domingo es 1).
 * - [missingMembers]: cuántos jugadores faltan para que el grupo cuente; 0 si no
 *   está ACTIVE o ya está completo.
 * - [counts]: false si el grupo está incompleto (o no hay grupo): al cierre nadie
 *   sube ni baja, y [rows] llevan zona NONE.
 */
data class LeagueView(
    val status: LeagueStatus,
    val division: LeagueDivision,
    val zoneName: String?,
    val daysLeft: Int,
    val rows: List<LeagueRowView>,
    val missingMembers: Int,
    val counts: Boolean,
    val result: LeagueResultView?,
) {
    /**
     * El resultado a celebrar tras cerrar las semanas de [dismissed] (los `weekStart`
     * ya descartados en esta sesión): el [result] si [LeagueResultView.celebrate] y su
     * semana no está cerrada; null si no. Semanas cerradas que ya no existen no afectan.
     */
    fun pendingCelebration(dismissed: Set<String>): LeagueResultView? =
        result?.takeIf { it.celebrate && it.weekStart !in dismissed }

    companion object {
        fun of(c: LeagueCurrent): LeagueView {
            val status = LeagueStatus.fromKey(c.status)
            val sorted = c.standings.sortedBy { it.rank }
            val complete = sorted.size >= c.minMembers
            val counts = status == LeagueStatus.ACTIVE && complete
            val promote = c.promoteCount.coerceAtLeast(0)
            val demote = c.demoteCount.coerceAtLeast(0)
            val rows = sorted.mapIndexed { index, s ->
                s.toRow(
                    when {
                        !counts -> StandingZone.NONE
                        index < promote -> StandingZone.PROMOTION
                        index >= sorted.size - demote -> StandingZone.DEMOTION
                        else -> StandingZone.SAFE
                    },
                )
            }
            return LeagueView(
                status = status,
                division = LeagueDivision.fromKey(c.division),
                zoneName = c.zoneName,
                daysLeft = daysLeft(c.today, c.weekEnd),
                rows = rows,
                missingMembers = if (status == LeagueStatus.ACTIVE) (c.minMembers - sorted.size).coerceAtLeast(0) else 0,
                counts = counts,
                result = c.lastResult?.let { LeagueResultView.of(it, c.weekStart) },
            )
        }

        /** Días de [today] a [weekEnd] ambos incluidos; 0 si falta una fecha o ya pasó. */
        private fun daysLeft(today: String, weekEnd: String): Int {
            val from = runCatching { LocalDate.parse(today) }.getOrNull() ?: return 0
            val to = runCatching { LocalDate.parse(weekEnd) }.getOrNull() ?: return 0
            return if (to < from) 0 else from.daysUntil(to) + 1
        }

        private fun LeagueStanding.toRow(zone: StandingZone) = LeagueRowView(
            playerId = playerId,
            name = name,
            avatarUrl = avatarUrl,
            points = points,
            rank = rank,
            isMe = isMe,
            zone = zone,
        )
    }
}

/**
 * La liga en "Tu temporada" (viene dentro de `Season`).
 *
 * - [unseenOutcome]: resultado de la última liga aún no visto, null si no hay;
 *   [hasUnseenResult] dice si la UI debe llevar al usuario a verlo.
 */
data class LeagueSummaryView(
    val division: LeagueDivision,
    val status: LeagueStatus,
    val rank: Int?,
    val members: Int,
    val zoneName: String?,
    val unseenOutcome: LeagueOutcome?,
) {
    val hasUnseenResult: Boolean get() = unseenOutcome != null

    companion object {
        /** Null si la temporada no trae liga. */
        fun of(season: Season): LeagueSummaryView? {
            val l = season.league ?: return null
            return LeagueSummaryView(
                division = LeagueDivision.fromKey(l.division),
                status = LeagueStatus.fromKey(l.status),
                rank = l.rank,
                members = l.members,
                zoneName = l.zoneName,
                unseenOutcome = LeagueOutcome.fromKey(l.unseenOutcome),
            )
        }
    }
}
