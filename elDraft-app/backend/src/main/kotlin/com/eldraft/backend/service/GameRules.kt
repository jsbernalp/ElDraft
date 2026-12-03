package com.eldraft.backend.service

import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDateTime
import java.time.LocalTime

/** Con qué reglas corre el backend; [key] viaja al cliente en `GET /api/v1/rules`. */
enum class RulesProfile(val key: String) {
    PRODUCTION("production"),

    /**
     * Perfil de pruebas: ventanas cortas y umbrales relajados para probar la
     * gamificación a mano en minutos. Solo con `ELDRAFT_TEST_PROFILE=true`,
     * `ktor.development` y base de datos local (ver `plugins/TestingProfile.kt`).
     */
    TESTING("testing"),
}

/** Horario silencioso de los avisos: desde [fromHour] hasta [untilHour] (exclusivo), cruzando la medianoche. */
data class QuietHours(val fromHour: Int, val untilHour: Int)

/** Franja del aviso de "racha en peligro": [day] de [fromHour] a [untilHour] (exclusivo). */
data class StreakReminderWindow(val day: DayOfWeek, val fromHour: Int, val untilHour: Int)

/** Rectángulo en grados, con los cuatro bordes incluidos. */
data class GeoBox(val minLat: Double, val maxLat: Double, val minLng: Double, val maxLng: Double) {
    fun contains(lat: Double, lng: Double): Boolean = lat in minLat..maxLat && lng in minLng..maxLng
}

/**
 * Todos los plazos y umbrales que el perfil de pruebas puede cambiar, en un solo
 * sitio. [PRODUCTION] es la única fuente de los valores de producción: las
 * constantes sueltas que había en cada servicio (MatchWindows, TrustPointsRules,
 * SeasonCalendar, BadgeRules, TeamPriorityService…) se mudaron aquí para que
 * nadie se salte el perfil sin querer. GameRulesTest fija cada valor.
 *
 * Cada servicio recibe las reglas por constructor (con [PRODUCTION] por defecto,
 * solo para los tests), y la DI le pasa las vigentes.
 */
data class GameRules(
    val profile: RulesProfile,
    /** Anticipación mínima al crear (estricta: hay que crear con MÁS de esto). Solo se publica: el backend no la valida. */
    val createMinLead: Duration,
    /** El QR se puede leer desde esto antes del inicio... */
    val scanOpensBefore: Duration,
    /** ...hasta esto después (ambos extremos incluidos). */
    val scanClosesAfter: Duration,
    /** Tras el inicio, el partido se considera terminado (calificar, declarar, listas, sugerencias). */
    val matchEnd: Duration,
    /**
     * Margen entre el cierre del QR y la liquidación de puntos. Un escaneo
     * aceptado en el último instante de la ventana hace commit un poco después;
     * si la liquidación leyera los asistentes justo al cierre, ese jugador
     * perdería sus puntos y, si era el que completaba el mínimo, el partido
     * entero quedaría sin puntos para todos.
     */
    val settleGrace: Duration,
    /** Margen de tolerancia tras el inicio antes de poder reportar que el organizador no llegó. */
    val noShowOpensAfter: Duration,
    /** Cierre del reporte de no-show (y de la visibilidad del partido para el jugador). */
    val noShowClosesAfter: Duration,
    /**
     * Cierre de la declaración de asistencia del organizador, contado desde el
     * inicio. Pasado esto no se declara ni se re-declara; la lista se sigue leyendo.
     */
    val declarationClosesAfter: Duration,
    /**
     * Cuánto sigue visible la tarjeta de un partido "sin registro" (cero escaneos y
     * ninguna declaración), contado desde inicio + [declarationClosesAfter].
     */
    val unrecordedVisibleFor: Duration,
    /** Reparto del compañerismo, contado desde el inicio. */
    val sportsmanshipAfter: Duration,
    /**
     * Duración asumida de un partido para los choques de horario: dos partidos
     * chocan si sus inicios distan menos de esto (el modelo no guarda duración).
     */
    val matchDuration: Duration,
    /** El organizador que cancela con aprobados y con ESTOS minutos enteros o menos por delante se penaliza. */
    val cancelPenaltyMinutes: Long,
    /** El aprobado que se retira con MENOS de estos minutos enteros por delante se penaliza. */
    val withdrawPenaltyMinutes: Long,
    /** Duraciones (en minutos) que se pueden elegir para la ventana del equipo. */
    val teamWindowOptionsMinutes: List<Int>,
    /** La ventana del equipo debe cerrar al menos esto antes del partido. */
    val teamWindowMinLead: Duration,
    /** Salvavidas: postulación aprobada creada a menos de esto del inicio. */
    val lastMinutePostulation: Duration,
    /** Asistencias validadas (jugadores distintos, organizador incluido) para que un partido dé puntos. */
    val minAttendees: Int,
    /** Partidos con puntos por jugador y día (fecha local de `scheduled_at`); null = sin tope. */
    val maxMatchesPerDay: Int?,
    /** Calificaciones recibidas en el partido para sumar compañerismo. */
    val minRatings: Int,
    /** Horario silencioso de los avisos de gamificación; null = ninguno. */
    val quietHours: QuietHours?,
    /** Tope de un aviso de gamificación por usuario y día. La reserva se registra igual sin tope. */
    val pushDailyCap: Boolean,
    /** Franja del aviso de "racha en peligro"; null = a cualquier hora (1 por usuario y día). */
    val streakReminder: StreakReminderWindow?,
    /** Ritmo del ciclo y de la revisión de ventanas de equipo; null = el de la configuración. */
    val schedulerTickSeconds: Long?,
    /** Madrugador: partidos que empiezan antes de esta hora; null = a cualquier hora. */
    val earlyBirdBefore: LocalTime?,
    /** Las metas de insignias mayores que esto bajan a esto; null = las de producción. */
    val badgeGoalCap: Int?,
    /** Partidos verificados que limpian una tarjeta amarilla. */
    val yellowCardClearMatches: Int,
    /** Partidos verificados que limpian una tarjeta roja. */
    val redCardClearMatches: Int,
    /** Tope de jugadores por grupo de liga (capa 3d). */
    val leagueGroupMax: Int,
    /** Un grupo con menos de esto al cierre no cuenta: todos `void`, nadie se mueve. */
    val leagueMinMembers: Int,
    /** Los primeros que suben de división al cierre (ninguno en Diamante). */
    val leaguePromote: Int,
    /** Los últimos que bajan de división al cierre (ninguno en Bronce). */
    val leagueDemote: Int,
    /** Área piloto de la liga; null = sin límite. */
    val leagueArea: GeoBox?,
) {

    val isTesting: Boolean get() = profile == RulesProfile.TESTING

    /** Los puntos base se liquidan a inicio + [scanClosesAfter] + [settleGrace]. */
    val pointsSettleAfter: Duration get() = scanClosesAfter.plus(settleGrace)

    /** Cuándo se liquidan los puntos base de un partido que empieza en [scheduledAt]. */
    fun settleDueAt(scheduledAt: LocalDateTime): LocalDateTime = scheduledAt.plus(pointsSettleAfter)

    /** Cuándo se reparte el compañerismo de un partido que empieza en [scheduledAt]. */
    fun sportsmanshipDueAt(scheduledAt: LocalDateTime): LocalDateTime = scheduledAt.plus(sportsmanshipAfter)

    /** True si el partido ya terminó (inicio + [matchEnd]). */
    fun isOver(scheduledAt: LocalDateTime, now: LocalDateTime): Boolean =
        !now.isBefore(scheduledAt.plus(matchEnd))

    /** True si dos partidos que empiezan en [a] y [b] chocan de horario. */
    fun overlaps(a: LocalDateTime, b: LocalDateTime): Boolean =
        Duration.between(a, b).abs() < matchDuration

    /** True si a [at] ningún aviso de gamificación sale. */
    fun isQuietHour(at: LocalDateTime): Boolean {
        val q = quietHours ?: return false
        return at.hour >= q.fromHour || at.hour < q.untilHour
    }

    /** True si a [at] toca el aviso de "racha en peligro". */
    fun isStreakReminderWindow(at: LocalDateTime): Boolean {
        val w = streakReminder ?: return true
        return at.dayOfWeek == w.day && at.hour >= w.fromHour && at.hour < w.untilHour
    }

    /** Meta efectiva de la insignia [key] en este perfil. */
    fun badgeGoal(key: BadgeKey): Int {
        val goal = productionBadgeGoal(key)
        return badgeGoalCap?.let { minOf(goal, it) } ?: goal
    }

    /** Mensaje de la ventana del QR. Con [PRODUCTION] es exactamente el de siempre. */
    fun scanWindowMessage(): String =
        "El QR solo se puede leer desde ${spoken(scanOpensBefore)} antes hasta " +
            "${spoken(scanClosesAfter)} después del inicio del partido"

    /** Mensaje cuando la ventana del equipo no es una de las opciones. */
    fun teamWindowOptionsMessage(): String {
        val labels = teamWindowOptionsMinutes.map { short(Duration.ofMinutes(it.toLong())) }
        val list = if (labels.size <= 1) labels.joinToString("") else labels.dropLast(1).joinToString(", ") + " o " + labels.last()
        return "La ventana debe ser de $list"
    }

    /** Mensaje cuando la ventana del equipo cerraría demasiado cerca del partido. */
    fun teamWindowLeadMessage(): String =
        "La ventana debe cerrar al menos ${short(teamWindowMinLead)} antes del partido"

    /** Valores efectivos, una línea cada uno, para el aviso de arranque del perfil de pruebas. */
    fun describe(): List<String> = listOf(
        "Crear partido: con más de ${short(createMinLead)} de anticipación (solo la app lo valida)",
        "QR: abre ${short(scanOpensBefore)} antes y cierra ${short(scanClosesAfter)} después del inicio",
        "Fin del partido: inicio + ${short(matchEnd)}",
        "Liquidación de puntos: inicio + ${short(pointsSettleAfter)}",
        "No-show: abre a + ${short(noShowOpensAfter)}, cierra a + ${short(noShowClosesAfter)}",
        "Declarar asistencia: cierra a + ${short(declarationClosesAfter)}; " +
            "partido sin registro visible ${short(unrecordedVisibleFor)} más",
        "Compañerismo: inicio + ${short(sportsmanshipAfter)}",
        "Choque de horario: ${short(matchDuration)}",
        "Penalización: cancelar con <= $cancelPenaltyMinutes min, retirarse con < $withdrawPenaltyMinutes min",
        "Ventana de equipo: ${teamWindowOptionsMinutes.joinToString("/")} min, cierra ${short(teamWindowMinLead)} antes",
        "Salvavidas: postulación a menos de ${short(lastMinutePostulation)}",
        "Puntos: mínimo $minAttendees asistente(s), tope diario ${maxMatchesPerDay ?: "sin tope"}, compañerismo con $minRatings calificación(es)",
        "Avisos: horario silencioso ${quietHours?.let { "${it.fromHour}:00-${it.untilHour}:00" } ?: "ninguno"}, " +
            "tope diario ${if (pushDailyCap) "1" else "sin tope"}, racha en peligro ${if (streakReminder == null) "a cualquier hora" else "viernes 18-21"}",
        "Ciclo de gamificación: cada ${schedulerTickSeconds?.let { "$it s" } ?: "lo configurado"}",
        "Insignias: Madrugador ${earlyBirdBefore?.let { "antes de las $it" } ?: "a cualquier hora"}, metas " +
            BadgeKey.entries.joinToString("/") { badgeGoal(it).toString() },
        "Tarjetas: la amarilla se limpia con $yellowCardClearMatches partido(s), la roja con $redCardClearMatches",
        "Liga: grupos de hasta $leagueGroupMax, mínimo $leagueMinMembers, suben $leaguePromote, bajan $leagueDemote, " +
            "área ${leagueArea?.let { "${it.minLat}..${it.maxLat}, ${it.minLng}..${it.maxLng}" } ?: "sin límite"}",
    )

    companion object {
        /**
         * Área piloto de la liga: Tunja, Boyacá (casco urbano con margen). Sur 5.48
         * (Tunja sur y la vía a Paipa), norte 5.61 (Tunja norte, hacia Combita),
         * oeste -73.41 (Soracá y Motavita), este -73.31 (los cerros orientales).
         * La zona es la celda de 0,045° y se cuenta por el centro de la celda, no
         * por el partido: una celda con el centro fuera del rectángulo no entra.
         * Va antes de [PRODUCTION], que la usa.
         */
        val TUNJA = GeoBox(minLat = 5.48, maxLat = 5.61, minLng = -73.41, maxLng = -73.31)

        /** Los valores de producción. Cambiar uno aquí cambia producción: GameRulesTest los fija uno por uno. */
        val PRODUCTION = GameRules(
            profile = RulesProfile.PRODUCTION,
            createMinLead = Duration.ofMinutes(60),
            scanOpensBefore = Duration.ofMinutes(60),
            scanClosesAfter = Duration.ofMinutes(45),
            matchEnd = Duration.ofMinutes(45),
            settleGrace = Duration.ofMinutes(1),
            noShowOpensAfter = Duration.ofMinutes(15),
            noShowClosesAfter = Duration.ofHours(48),
            declarationClosesAfter = Duration.ofHours(48),
            unrecordedVisibleFor = Duration.ofHours(24),
            sportsmanshipAfter = Duration.ofHours(24),
            matchDuration = Duration.ofMinutes(60),
            cancelPenaltyMinutes = 20,
            withdrawPenaltyMinutes = 60,
            teamWindowOptionsMinutes = listOf(30, 60, 120, 360),
            teamWindowMinLead = Duration.ofMinutes(60),
            lastMinutePostulation = Duration.ofMinutes(60),
            minAttendees = 4,
            maxMatchesPerDay = 2,
            minRatings = 2,
            quietHours = QuietHours(fromHour = 21, untilHour = 8),
            pushDailyCap = true,
            streakReminder = StreakReminderWindow(DayOfWeek.FRIDAY, fromHour = 18, untilHour = 21),
            schedulerTickSeconds = null,
            earlyBirdBefore = LocalTime.of(8, 0),
            badgeGoalCap = null,
            yellowCardClearMatches = 2,
            redCardClearMatches = 4,
            leagueGroupMax = 20,
            leagueMinMembers = 6,
            leaguePromote = 3,
            leagueDemote = 2,
            leagueArea = TUNJA,
        )

        /**
         * Perfil de pruebas: el mismo orden de plazos que producción, en minutos.
         * NUNCA contra datos reales (lo impide `plugins/TestingProfile.kt`).
         */
        val TESTING = GameRules(
            profile = RulesProfile.TESTING,
            createMinLead = Duration.ofMinutes(2),
            scanOpensBefore = Duration.ofMinutes(2),
            scanClosesAfter = Duration.ofMinutes(5),
            matchEnd = Duration.ofMinutes(5),
            settleGrace = Duration.ofSeconds(30),
            noShowOpensAfter = Duration.ofMinutes(1),
            noShowClosesAfter = Duration.ofMinutes(30),
            declarationClosesAfter = Duration.ofMinutes(30),
            unrecordedVisibleFor = Duration.ofMinutes(10),
            sportsmanshipAfter = Duration.ofMinutes(15),
            matchDuration = Duration.ofMinutes(5),
            cancelPenaltyMinutes = 1,
            withdrawPenaltyMinutes = 2,
            teamWindowOptionsMinutes = listOf(1, 2, 5, 10),
            teamWindowMinLead = Duration.ofMinutes(2),
            lastMinutePostulation = Duration.ofMinutes(2),
            minAttendees = 1,
            maxMatchesPerDay = null,
            minRatings = 1,
            quietHours = null,
            pushDailyCap = false,
            streakReminder = null,
            schedulerTickSeconds = 10,
            earlyBirdBefore = null,
            badgeGoalCap = 2,
            yellowCardClearMatches = 1,
            redCardClearMatches = 2,
            leagueGroupMax = 5,
            leagueMinMembers = 2,
            leaguePromote = 1,
            leagueDemote = 1,
            leagueArea = null,
        )

        fun of(profile: RulesProfile): GameRules = when (profile) {
            RulesProfile.PRODUCTION -> PRODUCTION
            RulesProfile.TESTING -> TESTING
        }

        /** Metas de producción de cada insignia. Exhaustivo: una insignia nueva obliga a fijar su meta. */
        private fun productionBadgeGoal(key: BadgeKey): Int = when (key) {
            BadgeKey.DEBUT -> 1
            BadgeKey.SALVAVIDAS -> 1
            BadgeKey.TROTAMUNDOS -> 5
            BadgeKey.RECOCHERO -> 10
            BadgeKey.PUNTUAL -> 5
            BadgeKey.MURO -> 10
            BadgeKey.ORGANIZADOR_DE_HIERRO -> 10
            BadgeKey.COMPANERO_DE_ORO -> 10
            BadgeKey.MADRUGADOR -> 3
        }

        /** "una hora", "2 horas", "1 minuto", "45 minutos": como se dice en los mensajes al usuario. */
        private fun spoken(d: Duration): String {
            val minutes = d.toMinutes()
            return when {
                minutes == 60L -> "una hora"
                minutes > 0 && minutes % 60 == 0L -> "${minutes / 60} horas"
                minutes == 1L -> "1 minuto"
                else -> "$minutes minutos"
            }
        }

        /** "30 min", "1 h", "6 h", "30 s": la forma corta de las opciones y del aviso de arranque. */
        private fun short(d: Duration): String {
            val seconds = d.seconds
            return when {
                seconds % 3600 == 0L -> "${seconds / 3600} h"
                seconds % 60 == 0L -> "${seconds / 60} min"
                seconds > 60 -> "${seconds / 60} min ${seconds % 60} s"
                else -> "$seconds s"
            }
        }
    }
}
