package com.eldraft.domain.profile

/**
 * Nivel del Cromo según los partidos jugados (asistencias validadas por QR) y el
 * porcentaje de asistencia:
 *
 * - [NOVATO]  menos de 20 partidos
 * - [TITULAR] 20 partidos o más
 * - [CRACK]   40 partidos o más (también 75+ con asistencia < 95 %)
 * - [IDOLO]   75 partidos o más **y** asistencia ≥ 95 % (el Cromo holográfico)
 *
 * [minMatches] es el umbral de partidos de cada nivel; Ídolo además exige
 * [IDOLO_MIN_ATTENDANCE_PCT]. El orden de declaración es el orden de los niveles.
 */
enum class CromoTier(val minMatches: Int) {
    NOVATO(0),
    TITULAR(20),
    CRACK(40),
    IDOLO(75);

    /** Nivel siguiente, o null si ya es el máximo. */
    val next: CromoTier? get() = entries.getOrNull(ordinal + 1)

    companion object {
        /** Asistencia mínima (0–100) para ser Ídolo. */
        const val IDOLO_MIN_ATTENDANCE_PCT: Double = 95.0

        /** Nivel actual del jugador. */
        fun of(totalMatches: Int, attendancePct: Double): CromoTier = when {
            totalMatches >= IDOLO.minMatches && attendancePct >= IDOLO_MIN_ATTENDANCE_PCT -> IDOLO
            totalMatches >= CRACK.minMatches -> CRACK
            totalMatches >= TITULAR.minMatches -> TITULAR
            else -> NOVATO
        }

        /** Qué le falta al jugador para subir al nivel siguiente. */
        fun progress(totalMatches: Int, attendancePct: Double): CromoTierProgress {
            val current = of(totalMatches, attendancePct)
            val next = current.next
                ?: return CromoTierProgress(current, next = null, matchesLeft = 0, needsAttendance = false)
            return CromoTierProgress(
                current = current,
                next = next,
                matchesLeft = (next.minMatches - totalMatches).coerceAtLeast(0),
                needsAttendance = next == IDOLO && attendancePct < IDOLO_MIN_ATTENDANCE_PCT,
            )
        }

        /**
         * True si hay que celebrar la subida de [previous] a [current]. Sin nivel
         * previo (primera vez que se ve el Cromo) no se celebra, y bajar tampoco.
         */
        fun didLevelUp(previous: CromoTier?, current: CromoTier): Boolean =
            previous != null && current.ordinal > previous.ordinal
    }
}

/**
 * Avance hacia el nivel siguiente. [next] es null en Ídolo (no hay más arriba;
 * entonces [matchesLeft] = 0 y [needsAttendance] = false). [matchesLeft] son los
 * partidos que faltan para el umbral de [next]; [needsAttendance] indica que para
 * llegar a Ídolo además hay que subir la asistencia al 95 %.
 */
data class CromoTierProgress(
    val current: CromoTier,
    val next: CromoTier?,
    val matchesLeft: Int,
    val needsAttendance: Boolean,
)
