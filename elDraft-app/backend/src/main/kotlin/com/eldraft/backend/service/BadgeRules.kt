package com.eldraft.backend.service

import java.time.Duration
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.UUID
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * En qué reparto se evalúa cada insignia o reto (capa 3b). Casi todo se decide
 * con los puntos base (inicio + 46 min); lo que depende de la Deportividad
 * recibida espera la foto del compañerismo (inicio + 24 h).
 */
enum class EvaluationStage {
    BASE,
    SPORTSMANSHIP,
}

/**
 * Catálogo de insignias (capa 3b), en el orden fijo en que se muestran. [key] es
 * lo que se guarda y viaja al cliente; [pushName], el nombre en el aviso.
 */
enum class BadgeKey(
    val key: String,
    val goal: Int,
    val pushName: String,
    val stage: EvaluationStage = EvaluationStage.BASE,
) {
    DEBUT("debut", 1, "Debut"),
    SALVAVIDAS("salvavidas", 1, "Salvavidas"),
    TROTAMUNDOS("trotamundos", 5, "Trotamundos"),
    RECOCHERO("recochero", 10, "Recochero"),
    PUNTUAL("puntual", 5, "Puntual"),
    MURO("muro", 10, "Muro"),
    ORGANIZADOR_DE_HIERRO("organizador_de_hierro", 10, "Organizador de hierro"),
    COMPANERO_DE_ORO("companero_de_oro", 10, "Compañero de oro", EvaluationStage.SPORTSMANSHIP),
    MADRUGADOR("madrugador", 3, "Madrugador");

    companion object {
        fun fromKey(key: String): BadgeKey? = entries.firstOrNull { it.key == key }
    }
}

/**
 * Un partido verificado de un jugador: uno que le dio puntos base (fila
 * `attendance`, `early_arrival` u `organized` en `trust_points`). Así hereda toda
 * la anti-trampa de la capa 3a: ≥ 4 asistencias, tope de 2 por día, no
 * cancelado, posterior a `points_since` y organizador solo si escaneó.
 *
 * [position] y [postulatedAt] son los de SU postulación aprobada (null para el
 * organizador). [sportsmanshipScore] es el promedio de Deportividad guardado a
 * las 24 h; null mientras no se reparte o si no alcanzó para puntos.
 */
data class VerifiedMatch(
    val convocatoryId: UUID,
    val scheduledAt: LocalDateTime,
    val firstScanAt: LocalDateTime,
    val isOrganizer: Boolean,
    val ambiente: String,
    val lat: Double,
    val lng: Double,
    val position: String? = null,
    val postulatedAt: LocalDateTime? = null,
    val sportsmanshipScore: Double? = null,
)

/**
 * Canchas por ubicación (capa 3b; reutilizable en la liga de la 3d). No hay
 * catálogo de canchas: una cancha es una ubicación a más de [SAME_VENUE_RADIUS_M]
 * de todas las ya contadas, recorridas en orden.
 */
object Venues {
    const val SAME_VENUE_RADIUS_M = 300.0
    private const val EARTH_RADIUS_M = 6_371_000.0

    /** Distancia en metros sobre la esfera (haversine). */
    fun distanceM(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLng / 2) * sin(dLng / 2)
        return 2 * EARTH_RADIUS_M * asin(min(1.0, sqrt(a)))
    }

    /**
     * Los elementos que abren cancha, en el orden recibido: cada uno cuenta si
     * está a más de [radiusM] de TODOS los ya contados.
     */
    fun <T> firstAtEachVenue(
        items: List<T>,
        radiusM: Double = SAME_VENUE_RADIUS_M,
        position: (T) -> Pair<Double, Double>,
    ): List<T> {
        val counted = mutableListOf<Pair<T, Pair<Double, Double>>>()
        for (item in items) {
            val (lat, lng) = position(item)
            if (counted.none { (_, p) -> distanceM(p.first, p.second, lat, lng) <= radiusM }) {
                counted += item to (lat to lng)
            }
        }
        return counted.map { it.first }
    }

    /** Partidos que estrenaron cancha para el jugador, en orden cronológico. */
    fun newVenues(history: List<VerifiedMatch>, radiusM: Double = SAME_VENUE_RADIUS_M): List<VerifiedMatch> =
        firstAtEachVenue(history.sortedWith(BadgeRules.CHRONOLOGICAL), radiusM) { it.lat to it.lng }
}

/**
 * Las reglas de las insignias (capa 3b), puras: sin base de datos ni reloj.
 * Todas cuentan sobre partidos verificados ([VerifiedMatch]).
 */
object BadgeRules {
    /** Salvavidas: postulación aprobada creada a menos de esto del inicio. */
    val LAST_MINUTE: Duration = Duration.ofMinutes(60)

    /** Compañero de oro: Deportividad recibida en un partido, desde esto. */
    const val GOLD_SPORTSMANSHIP = 4.8

    /** Madrugador: partidos que empiezan antes de esta hora (Bogotá, la de `scheduled_at`). */
    val EARLY_BIRD_BEFORE: LocalTime = LocalTime.of(8, 0)

    /**
     * Las notas son enteras y el promedio se guarda como Double: 24/5 no es
     * exactamente 4,8 en binario. El margen evita que un 4,8 real quede fuera.
     */
    private const val SCORE_MARGIN = 1e-9

    // Espejo de DomainCatalogs (shared): son datos que viajan tal cual, pero se
    // comparan sin distinguir mayúsculas por si algún cliente los manda distinto.
    private const val GOALKEEPER = "Arquero"
    private const val RECOCHA = "Recocha"

    /** Orden cronológico estable: hora de inicio y, a igual hora, id (como en SQL). */
    val CHRONOLOGICAL: Comparator<VerifiedMatch> =
        compareBy<VerifiedMatch>({ it.scheduledAt }, { it.convocatoryId.toString() })

    /** Avance de [key] con [history] (sin tope: puede pasar de la meta). */
    fun progress(key: BadgeKey, history: List<VerifiedMatch>): Int = when (key) {
        BadgeKey.DEBUT -> history.size
        BadgeKey.SALVAVIDAS -> history.count { isLastMinute(it) }
        BadgeKey.TROTAMUNDOS -> Venues.newVenues(history).size
        BadgeKey.RECOCHERO -> history.count { isRecocha(it) }
        BadgeKey.PUNTUAL -> history.count { isEarly(it) }
        BadgeKey.MURO -> history.count { isGoalkeeper(it) }
        BadgeKey.ORGANIZADOR_DE_HIERRO -> history.count { it.isOrganizer }
        BadgeKey.COMPANERO_DE_ORO -> history.count { atLeast(it.sportsmanshipScore, GOLD_SPORTSMANSHIP) }
        BadgeKey.MADRUGADOR -> history.count { isEarlyBird(it) }
    }

    /** Las insignias cuya meta alcanza [history]. */
    fun earned(history: List<VerifiedMatch>): Set<BadgeKey> =
        BadgeKey.entries.filter { progress(it, history) >= it.goal }.toSet()

    /**
     * Las que [candidate] desbloquearía sobre [history]: alcanzadas con él y no
     * sin él. Si [candidate] ya estaba en [history], no se cuenta dos veces.
     */
    fun unlockedBy(history: List<VerifiedMatch>, candidate: VerifiedMatch): Set<BadgeKey> {
        val before = history.filter { it.convocatoryId != candidate.convocatoryId }
        return earned(before + candidate) - earned(before)
    }

    /**
     * Salvavidas: se postuló a menos de 60 min del inicio (o ya empezado) y lo
     * aprobaron. Incluye el "Voy" del equipo. El organizador no se postula.
     */
    fun isLastMinute(m: VerifiedMatch): Boolean {
        val postulatedAt = m.postulatedAt ?: return false
        return !m.isOrganizer && Duration.between(postulatedAt, m.scheduledAt) < LAST_MINUTE
    }

    /** Escaneó ANTES de la hora (misma regla que los +10): a la hora exacta no. */
    fun isEarly(m: VerifiedMatch): Boolean = m.firstScanAt.isBefore(m.scheduledAt)

    fun isRecocha(m: VerifiedMatch): Boolean = m.ambiente.trim().equals(RECOCHA, ignoreCase = true)

    /** Jugó de arquero según SU postulación. El organizador no cuenta. */
    fun isGoalkeeper(m: VerifiedMatch): Boolean =
        !m.isOrganizer && m.position?.trim()?.equals(GOALKEEPER, ignoreCase = true) == true

    fun isEarlyBird(m: VerifiedMatch): Boolean = m.scheduledAt.toLocalTime().isBefore(EARLY_BIRD_BEFORE)

    /** [score] ≥ [threshold] con margen; sin nota no cuenta. */
    fun atLeast(score: Double?, threshold: Double): Boolean =
        score != null && score + SCORE_MARGIN >= threshold
}
