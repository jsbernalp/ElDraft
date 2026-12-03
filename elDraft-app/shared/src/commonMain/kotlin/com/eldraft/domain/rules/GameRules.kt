package com.eldraft.domain.rules

import com.eldraft.data.models.GameRulesDto
import com.eldraft.data.models.MatchPoints
import com.eldraft.domain.convocatory.MIN_HOURS_AHEAD
import com.eldraft.domain.match.MATCH_END_MINUTES
import com.eldraft.domain.match.DECLARATION_CLOSES_AFTER_MINUTES
import com.eldraft.domain.match.NO_SHOW_CLOSES_AFTER_MINUTES
import com.eldraft.domain.match.NO_SHOW_OPEN_MINUTES
import com.eldraft.domain.match.SCAN_CLOSES_AFTER_MINUTES
import com.eldraft.domain.match.UNRECORDED_VISIBLE_FOR_MINUTES
import com.eldraft.domain.match.SCAN_OPENS_BEFORE_MINUTES
import com.eldraft.domain.team.TeamWindow

/** Perfil de reglas que sirve el backend. [key] es el valor de `GET /api/v1/rules`. */
enum class RulesProfile(val key: String) {
    PRODUCTION("production"),

    /** Perfil de pruebas del backend local: ventanas cortas. Nunca en Railway. */
    TESTING("testing");

    companion object {
        /** Un valor desconocido o ausente cuenta como producción: nunca se activa el perfil por error. */
        fun fromKey(key: String?): RulesProfile = entries.firstOrNull { it.key == key } ?: PRODUCTION
    }
}

/**
 * Las reglas de tiempo que decide el CLIENTE (qué pinta y qué deja elegir), en
 * minutos enteros. El backend las publica en `GET /api/v1/rules` y la app las
 * sigue: las vigentes están en [ActiveGameRules.current], que arranca en
 * [PRODUCTION].
 *
 * - [createMinLeadMinutes]: crear exige MÁS de esto de anticipación (estricto).
 * - [scanOpensBeforeMinutes] / [scanClosesAfterMinutes]: ventana del QR respecto
 *   al inicio, ambos extremos incluidos.
 * - [matchEndMinutes]: el partido termina a inicio + esto (calificar, "Terminado").
 * - [noShowOpensAfterMinutes]: desde inicio + esto se reporta que el organizador no llegó.
 * - [noShowClosesAfterMinutes]: hasta inicio + esto se puede reportar el no-show; después se cierra.
 * - [declarationClosesAfterMinutes]: hasta inicio + esto se puede declarar la asistencia; no antes de [matchEndMinutes].
 * - [unrecordedVisibleForMinutes]: un partido sin registrar sigue visible hasta inicio + esto.
 * - [teamWindowOptionsMinutes]: duraciones elegibles de la ventana del equipo.
 * - [teamWindowMinLeadMinutes]: la ventana debe cerrar al menos esto antes del partido.
 * - [minAttendees]: asistencias para que el partido dé puntos ("Van N de M").
 */
data class GameRules(
    val profile: RulesProfile,
    val createMinLeadMinutes: Int,
    val scanOpensBeforeMinutes: Int,
    val scanClosesAfterMinutes: Int,
    val matchEndMinutes: Int,
    val noShowOpensAfterMinutes: Int,
    val noShowClosesAfterMinutes: Int,
    val declarationClosesAfterMinutes: Int,
    val unrecordedVisibleForMinutes: Int,
    val teamWindowOptionsMinutes: List<Int>,
    val teamWindowMinLeadMinutes: Int,
    val minAttendees: Int,
) {
    /** True con el perfil de pruebas: la app muestra la franja y las herramientas de prueba. */
    val isTesting: Boolean get() = profile == RulesProfile.TESTING

    /**
     * Si las reglas tienen sentido: nada negativo, al menos una opción de ventana
     * (todas positivas), al menos un asistente, el fin del partido no antes de
     * que abra el reporte de no-show, y la declaración de asistencia no cierra
     * antes de que el partido termine.
     */
    val isCoherent: Boolean
        get() = createMinLeadMinutes >= 0 &&
            scanOpensBeforeMinutes >= 0 &&
            scanClosesAfterMinutes >= 0 &&
            matchEndMinutes >= 0 &&
            noShowOpensAfterMinutes >= 0 &&
            noShowClosesAfterMinutes >= 0 &&
            declarationClosesAfterMinutes >= 0 &&
            unrecordedVisibleForMinutes >= 0 &&
            teamWindowMinLeadMinutes >= 0 &&
            minAttendees >= 1 &&
            teamWindowOptionsMinutes.isNotEmpty() &&
            teamWindowOptionsMinutes.all { it > 0 } &&
            matchEndMinutes >= noShowOpensAfterMinutes &&
            declarationClosesAfterMinutes >= matchEndMinutes

    companion object {
        /**
         * Reglas de producción, armadas con las `const val` de siempre (que siguen
         * siendo la fuente de esos números). Es lo que rige al arrancar, sin red o
         * contra un backend que no publica `/rules`.
         */
        val PRODUCTION: GameRules = GameRules(
            profile = RulesProfile.PRODUCTION,
            createMinLeadMinutes = (MIN_HOURS_AHEAD * 60).toInt(),
            scanOpensBeforeMinutes = SCAN_OPENS_BEFORE_MINUTES.toInt(),
            scanClosesAfterMinutes = SCAN_CLOSES_AFTER_MINUTES.toInt(),
            matchEndMinutes = MATCH_END_MINUTES.toInt(),
            noShowOpensAfterMinutes = NO_SHOW_OPEN_MINUTES.toInt(),
            noShowClosesAfterMinutes = NO_SHOW_CLOSES_AFTER_MINUTES.toInt(),
            declarationClosesAfterMinutes = DECLARATION_CLOSES_AFTER_MINUTES.toInt(),
            unrecordedVisibleForMinutes = UNRECORDED_VISIBLE_FOR_MINUTES.toInt(),
            teamWindowOptionsMinutes = TeamWindow.OPTIONS_MINUTES,
            teamWindowMinLeadMinutes = TeamWindow.MIN_LEAD_MINUTES,
            minAttendees = MatchPoints.FALLBACK_MIN_ATTENDEES,
        )

        /**
         * Reglas a partir de lo que respondió el backend. Un campo ausente toma el
         * valor de producción; las opciones de ventana se ordenan sin repetidos. Si
         * el resultado es incoherente ([isCoherent] false) devuelve [PRODUCTION]
         * entero: mejor las reglas conocidas que una mezcla rara.
         */
        fun of(dto: GameRulesDto): GameRules {
            val p = PRODUCTION
            val rules = GameRules(
                profile = RulesProfile.fromKey(dto.profile),
                createMinLeadMinutes = dto.createMinLeadMinutes ?: p.createMinLeadMinutes,
                scanOpensBeforeMinutes = dto.scanOpensBeforeMinutes ?: p.scanOpensBeforeMinutes,
                scanClosesAfterMinutes = dto.scanClosesAfterMinutes ?: p.scanClosesAfterMinutes,
                matchEndMinutes = dto.matchEndMinutes ?: p.matchEndMinutes,
                noShowOpensAfterMinutes = dto.noShowOpensAfterMinutes ?: p.noShowOpensAfterMinutes,
                noShowClosesAfterMinutes = dto.noShowClosesAfterMinutes ?: p.noShowClosesAfterMinutes,
                declarationClosesAfterMinutes = dto.declarationClosesAfterMinutes ?: p.declarationClosesAfterMinutes,
                unrecordedVisibleForMinutes = dto.unrecordedVisibleForMinutes ?: p.unrecordedVisibleForMinutes,
                teamWindowOptionsMinutes = dto.teamWindowOptionsMinutes?.distinct()?.sorted()
                    ?: p.teamWindowOptionsMinutes,
                teamWindowMinLeadMinutes = dto.teamWindowMinLeadMinutes ?: p.teamWindowMinLeadMinutes,
                minAttendees = dto.minAttendees ?: p.minAttendees,
            )
            return if (rules.isCoherent) rules else PRODUCTION
        }
    }
}
