package com.eldraft.domain.mascot

import com.eldraft.domain.season.StreakStatus

/**
 * Geometría de las hojas de cuadros de la mascota (`mascot_<key>.webp`): 30 cuadros
 * de 300 px en una rejilla de 6 columnas × 5 filas (1800 × 1500). El cuadro `i`
 * está en la columna `i % 6`, fila `i / 6`.
 */
object MascotSheet {
    const val FRAME_COUNT = 30
    const val SHEET_COLUMNS = 6
    const val SHEET_ROWS = 5
    const val FRAME_PX = 300

    /** Cuadro de la cara base: todos los clips arrancan aquí. */
    const val BASE_FRAME = 0
    const val LAST_FRAME = FRAME_COUNT - 1

    fun column(frame: Int): Int = frame % SHEET_COLUMNS
    fun row(frame: Int): Int = frame / SHEET_COLUMNS

    /** Píxel x de la esquina del cuadro dentro de la hoja. */
    fun offsetX(frame: Int): Int = column(frame) * FRAME_PX

    /** Píxel y de la esquina del cuadro dentro de la hoja. */
    fun offsetY(frame: Int): Int = row(frame) * FRAME_PX
}

/**
 * Los 11 gestos. Cada clip sale de la cara base (cuadro 0) y termina en el gesto.
 *
 * - [loopStart]..[loopEnd]: cuadros donde el gesto ya está formado; se reproducen
 *   ida y vuelta para que se vea vivo.
 * - [visitFrame]: si no es null, cada pocos segundos el clip vuelve hasta ese
 *   cuadro y regresa (parpadear, guiñar, mirar a los lados).
 * - [stillFrame]: cuadro fijo para movimiento reducido y para el ícono de las push.
 *   Es el último del clip: el gesto en su punto más marcado (igual que el prototipo
 *   con `prefers-reduced-motion`).
 *
 * [key] coincide con el nombre del recurso (`mascot_<key>`) y del GIF de origen.
 */
enum class MascotGesture(
    val key: String,
    val loopStart: Int,
    val loopEnd: Int,
    val visitFrame: Int?,
    val stillFrame: Int,
) {
    PARPADEO("parpadeo", 18, 29, 12, 29),
    TRANQUILO("tranquilo", 16, 29, null, 29),
    PREOCUPADO("preocupado", 20, 29, null, 29),
    CELEBRANDO("celebrando", 20, 29, null, 29),
    TRISTE("triste", 18, 29, null, 29),
    PICARO("picaro", 18, 29, null, 29),
    GUINO("guino", 22, 29, 15, 29),
    SORPRENDIDO("sorprendido", 16, 29, null, 29),
    ESPERANDO("esperando", 23, 29, 15, 29),
    BRAVO("bravo", 14, 29, null, 29),
    DORMIDO("dormido", 14, 29, null, 29);

    val hasVisit: Boolean get() = visitFrame != null

    companion object {
        fun fromKey(key: String?): MascotGesture? = entries.firstOrNull { it.key == key }
    }
}

/**
 * Momentos de la app en los que aparece la mascota, cada uno con su gesto.
 * [pushType] es el `type` del push FCM que lo dispara, o null si no viene de un push.
 */
enum class MascotMoment(val gesture: MascotGesture, val pushType: String?) {
    /** Reposo: estados vacíos. */
    IDLE(MascotGesture.PARPADEO, null),

    /** Revisión de la convocatoria con todo listo. */
    REVIEW_READY(MascotGesture.TRANQUILO, null),

    /** Revisión de la convocatoria con zonas en rojo. */
    REVIEW_INCOMPLETE(MascotGesture.PREOCUPADO, null),

    NEW_CONVOCATORY(MascotGesture.SORPRENDIDO, "new_convocatory"),
    NEW_POSTULATION(MascotGesture.SORPRENDIDO, "new_postulation"),
    TEAM_PRIORITY(MascotGesture.SORPRENDIDO, "team_priority"),
    POSTULATION_APPROVED(MascotGesture.GUINO, "postulation_approved"),
    TEAM_INVITE(MascotGesture.GUINO, "team_invite"),

    /** Al organizador: un miembro del equipo dijo "Voy" y entró aprobado directo. */
    TEAM_MEMBER_JOINED(MascotGesture.GUINO, "team_member_joined"),
    POSTULATION_REJECTED(MascotGesture.TRISTE, "postulation_rejected"),
    POSTULATION_CANCELLED(MascotGesture.TRISTE, "postulation_cancelled"),
    POSTULATION_WITHDRAWN(MascotGesture.TRISTE, "postulation_withdrawn"),
    CONVOCATORY_CANCELLED(MascotGesture.TRISTE, "convocatory_cancelled"),
    CONVOCATORY_REMINDER(MascotGesture.PREOCUPADO, "convocatory_reminder"),
    TEAM_WINDOW_OPENED(MascotGesture.TRANQUILO, "team_window_opened"),

    /** Tiene racha y no ha jugado esta semana (push del viernes y "Tu temporada"). */
    STREAK_AT_RISK(MascotGesture.PICARO, "streak_at_risk"),

    /**
     * El partido quedó completo: el organizador aprobó al último postulante, o un
     * "Voy" del equipo llenó el último cupo (llega por push `match_filled`).
     */
    MATCH_FILLED(MascotGesture.CELEBRANDO, "match_filled"),

    /** Resumen del partido tras escanear el QR de asistencia. */
    MATCH_SUMMARY(MascotGesture.CELEBRANDO, null),

    /** El Cromo subió de nivel. */
    LEVEL_UP(MascotGesture.CELEBRANDO, null),

    /** Ya jugó esta semana: la racha está asegurada. */
    STREAK_SECURED(MascotGesture.CELEBRANDO, null),

    /**
     * Ganó una insignia: celebración al entrar a Perfil, Tu temporada, Insignias
     * o el resumen, hoja de detalle de una ganada y push `badge_earned`.
     */
    BADGE_EARNED(MascotGesture.CELEBRANDO, "badge_earned"),

    /** Hoja de detalle de una insignia que aún no se gana ("cómo se gana"). */
    BADGE_LOCKED(MascotGesture.ESPERANDO, null),

    /**
     * Le sacaron una tarjeta (capa 3c): el aviso que sale una vez al entrar a la
     * app. No hay push propio.
     */
    CARD_RECEIVED(MascotGesture.BRAVO, null),

    /**
     * Partido "sin registro": nadie escaneó ni el organizador declaró asistencia.
     * Es el aviso de la card, no hay push propio.
     */
    MATCH_UNRECORDED(MascotGesture.PREOCUPADO, null),

    /** Subió de división en el cierre semanal de la liga (capa 3d); push `league_promoted`. */
    LEAGUE_PROMOTED(MascotGesture.CELEBRANDO, "league_promoted"),

    /** Bajó de división en el cierre semanal de la liga; push `league_demoted`. */
    LEAGUE_DEMOTED(MascotGesture.PICARO, "league_demoted"),
}

/** Momento de la mascota para un push según su `type`, o null si el tipo no se conoce. */
fun momentForPush(type: String?): MascotMoment? =
    if (type == null) null else MascotMoment.entries.firstOrNull { it.pushType == type }

/** Momento de la revisión de la convocatoria: preocupado si quedan zonas en rojo. */
fun momentForReview(hasInvalidZones: Boolean): MascotMoment =
    if (hasInvalidZones) MascotMoment.REVIEW_INCOMPLETE else MascotMoment.REVIEW_READY

/**
 * Momento de la mascota para la racha: pícaro si está en peligro (con o sin
 * comodín), celebrando si ya la aseguró y en reposo si todavía no hay racha.
 */
fun momentForStreak(status: StreakStatus): MascotMoment = when (status) {
    StreakStatus.SECURED -> MascotMoment.STREAK_SECURED
    StreakStatus.AT_RISK, StreakStatus.AT_RISK_COVERED -> MascotMoment.STREAK_AT_RISK
    StreakStatus.START -> MascotMoment.IDLE
}

/** Momento de la mascota en la hoja de detalle de una insignia: celebra si ya es tuya, espera si no. */
fun momentForBadge(earned: Boolean): MascotMoment =
    if (earned) MascotMoment.BADGE_EARNED else MascotMoment.BADGE_LOCKED
