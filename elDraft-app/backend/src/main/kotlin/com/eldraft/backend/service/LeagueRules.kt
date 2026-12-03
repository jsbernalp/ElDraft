package com.eldraft.backend.service

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDateTime
import java.util.UUID

/** División de la liga (capa 3d); [key] es lo que se guarda y viaja al cliente. */
enum class LeagueDivision(val key: String) {
    BRONZE("bronze"),
    SILVER("silver"),
    GOLD("gold"),
    PLATINUM("platinum"),
    DIAMOND("diamond"),
    ;

    /** La división de arriba; Diamante se queda en Diamante. */
    fun up(): LeagueDivision = entries.getOrElse(ordinal + 1) { this }

    /** La división de abajo; Bronce se queda en Bronce. */
    fun down(): LeagueDivision = entries.getOrElse(ordinal - 1) { this }

    companion object {
        fun fromKey(key: String): LeagueDivision? = entries.firstOrNull { it.key == key }
    }
}

/** Cómo cerró la semana de liga para un jugador; [key] es lo que se guarda. */
enum class LeagueOutcome(val key: String) {
    PROMOTED("promoted"),
    DEMOTED("demoted"),
    STAYED("stayed"),
    /** El grupo no llegó al mínimo de miembros: la semana no cuenta y nadie se mueve. */
    VOID("void"),
    ;

    companion object {
        fun fromKey(key: String): LeagueOutcome? = entries.firstOrNull { it.key == key }
    }
}

/**
 * Un partido con puntos base, visto por la liga: dónde y cuándo se jugó.
 * [addressText] es el `address_text` de la convocatoria; solo lo usa [LeagueRules.zoneName].
 */
data class PointMatch(
    val lat: Double,
    val lng: Double,
    val at: LocalDateTime,
    val addressText: String? = null,
)

/**
 * Un jugador de un grupo en la semana: [points] ganados en ella, [lastAwardedAt]
 * el `awarded_at` más tardío de esos puntos (null si no sumó) y [joinedAt]
 * cuándo entró a la liga.
 */
data class Standing(
    val playerId: UUID,
    val points: Int,
    val lastAwardedAt: LocalDateTime?,
    val joinedAt: LocalDateTime,
)

/** Cierre de un jugador: su puesto (1 = primero), qué pasó y en qué división queda. */
data class LeagueResult(
    val playerId: UUID,
    val position: Int,
    val outcome: LeagueOutcome,
    val divisionAfter: LeagueDivision,
)

/**
 * Las reglas de la liga del barrio (capa 3d), puras: sin base de datos ni reloj.
 *
 * La zona es una celda de una rejilla fija de [CELL_DEG]° anclada en 0,0, con
 * clave `"<i>:<j>"` (i = floor(lat / CELL_DEG), j = floor(lng / CELL_DEG)). Los
 * tamaños de grupo, cuántos suben y bajan y el área piloto salen de [GameRules].
 */
object LeagueRules {
    const val CELL_DEG = 0.045

    /** Semanas de partidos con puntos que cuentan para la zona del jugador y para el nombre de la zona. */
    const val ZONE_WINDOW_WEEKS = 8L

    /** Tope de caracteres del nombre de una zona. */
    const val ZONE_NAME_MAX = 40

    /** El paso de la rejilla en decimal exacto: así 0.09 cae en la celda 2 y no en la 1 por redondeo binario. */
    private val STEP = BigDecimal("0.045")

    /** Desde cuándo (incluido) cuenta un partido para la zona, si se cierra en [now]. */
    fun zoneWindowStart(now: LocalDateTime): LocalDateTime = now.minusWeeks(ZONE_WINDOW_WEEKS)

    /** Clave `"<i>:<j>"` de la celda que contiene el punto. Los bordes inferiores son de la celda. */
    fun cellOf(lat: Double, lng: Double): String = "${index(lat)}:${index(lng)}"

    /** El rectángulo de la celda [key]; null si la clave no tiene la forma `"<i>:<j>"`. */
    fun cellBounds(key: String): GeoBox? {
        val parts = key.split(":")
        if (parts.size != 2) return null
        val i = parts[0].toLongOrNull() ?: return null
        val j = parts[1].toLongOrNull() ?: return null
        return GeoBox(
            minLat = edge(i), maxLat = edge(i + 1),
            minLng = edge(j), maxLng = edge(j + 1),
        )
    }

    /** True si el punto cae en [area]; sin área (null) todo cuenta. */
    fun inArea(lat: Double, lng: Double, area: GeoBox?): Boolean = area?.contains(lat, lng) ?: true

    /**
     * La zona de un jugador: la celda más repetida entre [matches] (sus partidos
     * con puntos de la ventana, ya filtrados por quien llama). Empate: la celda
     * del partido más reciente. null si no hay partidos.
     */
    fun homeZone(matches: List<PointMatch>): String? =
        matches.groupBy { cellOf(it.lat, it.lng) }
            .maxWithOrNull(
                compareBy<Map.Entry<String, List<PointMatch>>>(
                    { it.value.size },
                    { e -> e.value.maxOf { it.at } },
                ).thenByDescending { it.key }, // dos celdas con un partido a la misma hora: el resultado no depende del orden
            )?.key

    /**
     * Nombre de una zona a partir de [cellMatches]: los partidos con puntos de la
     * celda (de todos los jugadores, uno por convocatoria). Se agrupan por
     * cancha con [Venues] y gana la cancha con más partidos (empate: la que se
     * estrenó antes). El nombre es el primer tramo de su `address_text` antes de
     * la coma, recortado a [ZONE_NAME_MAX]; se toma la primera dirección no
     * vacía de esa cancha en orden cronológico. null si no hay.
     */
    fun zoneName(cellMatches: List<PointMatch>): String? {
        val chronological = cellMatches.sortedBy { it.at }
        val venues = Venues.firstAtEachVenue(chronological) { it.lat to it.lng }
        if (venues.isEmpty()) return null
        // Cada partido va a la primera cancha (en orden de estreno) a 300 m o menos.
        val byVenue = chronological.groupBy { m ->
            venues.indexOfFirst { v -> Venues.distanceM(v.lat, v.lng, m.lat, m.lng) <= Venues.SAME_VENUE_RADIUS_M }
        }
        val top = venues.indices.maxWithOrNull(compareBy<Int> { byVenue[it]?.size ?: 0 }.thenByDescending { it }) ?: return null
        val address = byVenue[top].orEmpty().firstNotNullOfOrNull { it.addressText?.takeIf(String::isNotBlank) }
            ?: return null
        return address.substringBefore(',').trim().take(ZONE_NAME_MAX).trimEnd().ifEmpty { null }
    }

    /**
     * Orden del grupo, sin puestos compartidos: más puntos → llegó antes a su
     * total (menor [Standing.lastAwardedAt]; sin puntos va al final) → entró
     * antes a la liga → id del jugador.
     */
    val RANKING: Comparator<Standing> =
        compareByDescending<Standing> { it.points }
            .thenBy(nullsLast()) { it.lastAwardedAt }
            .thenBy { it.joinedAt }
            .thenBy { it.playerId.toString() }

    fun rank(standings: List<Standing>): List<Standing> = standings.sortedWith(RANKING)

    /**
     * Cierre de la semana de un grupo de [division]. [ranked] tiene que venir de
     * [rank]. Con menos de [GameRules.leagueMinMembers] todos quedan `void` en su
     * división. Si no, suben los [GameRules.leaguePromote] primeros (ninguno en
     * Diamante) y bajan los [GameRules.leagueDemote] últimos (ninguno en Bronce);
     * si un grupo fuera tan corto que ambos se pisaran, gana subir.
     */
    fun close(ranked: List<Standing>, division: LeagueDivision, rules: GameRules): List<LeagueResult> {
        val n = ranked.size
        if (n < rules.leagueMinMembers) {
            return ranked.mapIndexed { i, s -> LeagueResult(s.playerId, i + 1, LeagueOutcome.VOID, division) }
        }
        val promote = if (division.up() == division) 0 else rules.leaguePromote
        val demote = if (division.down() == division) 0 else rules.leagueDemote
        return ranked.mapIndexed { i, s ->
            val outcome = when {
                i < promote -> LeagueOutcome.PROMOTED
                i >= n - demote -> LeagueOutcome.DEMOTED
                else -> LeagueOutcome.STAYED
            }
            val after = when (outcome) {
                LeagueOutcome.PROMOTED -> division.up()
                LeagueOutcome.DEMOTED -> division.down()
                else -> division
            }
            LeagueResult(s.playerId, i + 1, outcome, after)
        }
    }

    private fun index(deg: Double): Long =
        BigDecimal(deg.toString()).divide(STEP, 0, RoundingMode.FLOOR).longValueExact()

    private fun edge(index: Long): Double = STEP.multiply(BigDecimal.valueOf(index)).toDouble()
}
