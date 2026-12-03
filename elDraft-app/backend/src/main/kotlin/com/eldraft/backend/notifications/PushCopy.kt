package com.eldraft.backend.notifications

import com.eldraft.backend.service.LeagueDivision
import com.eldraft.backend.service.parseSchedule
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Título y cuerpo de un push, listos para [FcmService.sendToToken]. */
data class PushText(val title: String, val body: String)

/**
 * Los textos de todos los push de elDraft, en la voz de la mascota: pícara,
 * cercana, que molesta un poquito para que abras la app (estilo Duolingo),
 * en español colombiano neutro y sin groserías.
 *
 * Ningún servicio arma título o cuerpo a mano: todos pasan por aquí, así el
 * tono se cambia en un solo sitio.
 *
 * Los títulos no llevan datos variables (salvo la división de la liga, de un
 * catálogo cerrado) y miden como mucho [MAX_TITLE_LENGTH] caracteres: el
 * cliente Android les antepone un emoji y un espacio, y más largo se corta en
 * la bandeja. Lo fija `PushCopyTest`.
 */
object PushCopy {

    const val MAX_TITLE_LENGTH = 38

    // ── Postulaciones ────────────────────────────────────────────────────────

    /** `new_postulation` → al organizador. */
    fun newPostulation(playerName: String, format: String) = PushText(
        title = "¡Alguien quiere jugar contigo!",
        body = "$playerName se postuló a tu partido de $format. ¿Lo dejas entrar o lo dejas en visto?",
    )

    /**
     * `postulation_withdrawn` → al organizador: se bajó alguien que ya estaba
     * aprobado. [slotsLeft] ya cuenta el cupo liberado. En 0 (había más
     * aprobados que cupos) no se promete un cupo que no se abrió.
     */
    fun postulationWithdrawnApproved(playerName: String, format: String, slotsLeft: Int) = PushText(
        title = "Uno se bajó del bus",
        body = "$playerName se bajó de tu partido de $format. " + when {
            slotsLeft <= 0 -> "Aun así el partido sigue completo."
            else -> "Se reabrió un cupo, ${slotsPhrase(slotsLeft)}."
        },
    )

    /**
     * `postulation_withdrawn` → al organizador: se retiró alguien que aún estaba
     * pendiente. No ocupaba cupo, así que no se habla de cupos.
     */
    fun postulationWithdrawnPending(playerName: String, format: String) = PushText(
        title = "Uno menos en la fila",
        body = "$playerName retiró su postulación a tu partido de $format. Ni había entrado, así que nada cambia.",
    )

    /**
     * `postulation_withdrawn` → al organizador: la postulación se canceló sola
     * por un choque de horario. [ownConvocatory]: el jugador creó su propio
     * partido; si no, lo aceptaron en otro. [slotsLeft] solo viene si ocupaba
     * cupo (estaba aprobado) y ya cuenta el cupo liberado; null si estaba pendiente.
     */
    fun postulationReleasedByClash(playerName: String, format: String, ownConvocatory: Boolean, slotsLeft: Int?) = PushText(
        title = "Se le cruzó el horario",
        body = "$playerName ya no puede ir a tu partido de $format: " +
            (if (ownConvocatory) "armó su propio partido a la misma hora." else "lo aceptaron en otro a la misma hora.") +
            when {
                slotsLeft == null -> ""
                slotsLeft <= 0 -> " Aun así el partido sigue completo."
                else -> " Se reabrió un cupo, ${slotsPhrase(slotsLeft)}."
            },
    )

    private fun slotsPhrase(n: Int) = if (n == 1) "queda 1" else "quedan $n"

    /** `postulation_approved` / `postulation_rejected` → al jugador. */
    fun postulationDecision(status: String, format: String) = when (status) {
        "approved" -> PushText(
            title = "¡Estás convocado!",
            body = "Te aceptaron en el partido de $format. Ve sacando los guayos, que esto va en serio.",
        )
        "rejected" -> PushText(
            title = "Esta vez no se dio…",
            body = "No quedaste en el partido de $format. Tranqui, hay más canchas cerca esperándote.",
        )
        else -> PushText(
            title = "Tu postulación cambió",
            body = "Algo se movió en tu postulación. Échale un ojo, que no muerdo.",
        )
    }

    /** `postulation_cancelled` → al jugador: lo aceptaron en otro partido a la misma hora. */
    fun postulationCancelledByApproval(format: String) = PushText(
        title = "Te cuidé el horario",
        body = "Cancelé tu postulación al partido de $format: se cruzaba con otro donde ya te aceptaron. " +
            "Ni tú puedes estar en dos canchas a la vez.",
    )

    /** `postulation_cancelled` → al jugador: creó una convocatoria a la misma hora. */
    fun postulationCancelledByOwnConvocatory(format: String) = PushText(
        title = "Te cuidé el horario",
        body = "Cancelé tu postulación al partido de $format: creaste un partido a la misma hora. Primero lo tuyo.",
    )

    // ── Convocatorias ────────────────────────────────────────────────────────

    /**
     * `convocatory_cancelled` → a los aprobados. [scheduledAt] es la fecha cruda
     * de la convocatoria; se muestra como "jueves 3 de diciembre".
     */
    fun convocatoryCancelled(format: String, scheduledAt: String) = PushText(
        title = "Se cayó el partido",
        body = "El organizador canceló el partido de $format del ${matchDate(scheduledAt)}. Qué embarrada… " +
            "pero en el mapa hay más esperándote.",
    )

    /**
     * `postulation_cancelled` → a los pendientes cuando el organizador cancela el
     * partido. Nunca recibieron cupo, así que no se habla de "tu cupo".
     */
    fun postulationCancelledByConvocatory(format: String, scheduledAt: String) = PushText(
        title = "Ese partido ya no va",
        body = "El organizador canceló el partido de $format del ${matchDate(scheduledAt)} " +
            "antes de responderte. Mala suerte, pero hay más canchas esperándote.",
    )

    /**
     * `new_convocatory` → a los jugadores cercanos. [free] es null cuando se
     * publica con todos los cupos que pidió el organizador.
     */
    fun newConvocatory(format: String, free: Int? = null) = PushText(
        title = "¡Hay partido cerca de ti!",
        body = "Un partido de $format cerca de tu zona " +
            (free?.let { "y ${missing(it)}" } ?: "busca jugadores") +
            ". ¿Vas a dejar que otro se lleve tu cupo?",
    )

    /** `convocatory_reminder` → a los cercanos cuando nadie se ha postulado. */
    fun convocatoryReminder(format: String) = PushText(
        title = "Psst… siguen faltando jugadores",
        body = "El partido de $format cerca de ti sigue esperando gente. Yo solo digo… postúlate.",
    )

    // ── Equipos ──────────────────────────────────────────────────────────────

    /** `team_invite` → al jugador invitado. */
    fun teamInvite(ownerName: String, teamName: String) = PushText(
        title = "¡Te ficharon!",
        body = "$ownerName te sumó a «$teamName». Acepta antes de que se arrepienta.",
    )

    /**
     * `team_priority` → a los miembros del equipo. [whenText] y [deadline]
     * llegan ya formateados; [deadline] es null si no hay ventana conocida.
     */
    fun teamPriority(teamName: String, format: String, whenText: String, deadline: String?) = PushText(
        title = "Tu equipo te necesita",
        body = "«$teamName» juega $format el $whenText. " +
            (deadline?.let { "Tienes hasta las $it para apartar tu cupo. No me hagas rogarte." }
                ?: "Aparta tu cupo ya, antes de que te lo ganen."),
    )

    /** `team_window_opened` → al organizador cuando vence la ventana del equipo. */
    fun teamWindowOpened(published: Boolean, free: Int) =
        if (published) {
            PushText(
                title = "Tu partido ya es público",
                body = "Tu equipo no llenó todo: ${missing(free)}. Ya les avisé a los de cerca, ahora a esperar.",
            )
        } else {
            PushText(
                title = "¡Tu equipo llenó la cancha!",
                body = "Tu equipo apartó todos los cupos. Ni tuve que insistir… bueno, un poquito.",
            )
        }

    /**
     * `team_member_joined` → al organizador: un miembro dijo "Voy" durante la
     * prioridad y entró aprobado sin pasar por él.
     */
    fun teamMemberJoined(playerName: String, position: String, format: String) = PushText(
        title = "¡Uno de tu equipo ya está dentro!",
        body = "$playerName se apuntó como $position a tu partido de $format. Es de tu equipo, " +
            "así que entró directo: no tienes que aprobar nada.",
    )

    /** `match_filled` → al organizador: el "Voy" de un miembro cerró el último cupo. */
    fun matchFilled(playerName: String, position: String, format: String) = PushText(
        title = "¡Partido completo!",
        body = "$playerName se apuntó como $position y cerró la nómina de tu partido de $format. " +
            "Ya no falta nadie: a calentar.",
    )

    // ── Gamificación ─────────────────────────────────────────────────────────

    /**
     * `streak_at_risk` → viernes por la tarde, a quien tiene racha y esta semana
     * todavía no juega. Con comodín se le avisa que se gastará solo; sin él, que
     * la racha se cae.
     */
    fun streakAtRisk(weeks: Int, hasFreeze: Boolean) =
        if (hasFreeze) {
            PushText(
                title = "¿Esta semana no hay fútbol?",
                body = "Llevas ${weeksText(weeks)} de racha y esta todavía no juegas. Si no apareces antes " +
                    "del domingo, gasto tu comodín para salvarla… pero qué desperdicio, ¿no?",
            )
        } else {
            PushText(
                title = "Tu racha está en la cuerda floja",
                body = "Llevas ${weeksText(weeks)} de racha y esta todavía no juegas. Ya no te queda comodín: " +
                    "juega antes del domingo o se te cae.",
            )
        }

    /**
     * `badge_earned` → a quien ganó insignias en la última evaluación. Una sola
     * push aunque sean varias; [names] son sus nombres, en el orden del catálogo.
     * El título no lleva datos: el número y los nombres van en el cuerpo.
     */
    fun badgeEarned(names: List<String>) =
        if (names.size <= 1) {
            PushText(
                title = "¡Tienes insignia nueva!",
                body = "Te ganaste ${names.firstOrNull()?.let { "«$it»" } ?: "una insignia"}. Ya brilla en tu " +
                    "Cromo… presúmela, pero con humildad.",
            )
        } else {
            PushText(
                title = "¡Te llovieron insignias!",
                body = "Ganaste ${names.size} insignias: ${namesList(names)}. Ve a verlas antes de que se te " +
                    "suba a la cabeza.",
            )
        }

    // ── Liga del barrio ──────────────────────────────────────────────────────

    /**
     * `league_promoted` → a quien subió en el cierre semanal. [rank] es su puesto
     * final y [zone] el nombre de la zona del grupo (null: «tu barrio»). El
     * título lleva la división: es un catálogo cerrado y cabe con la más larga.
     */
    fun leaguePromoted(division: LeagueDivision, rank: Int, zone: String?) = PushText(
        title = "¡Subiste a ${divisionName(division)}!",
        body = "Quedaste $rank.º en la liga de ${zoneOrDefault(zone)}. Ahora a defender el puesto… " +
            "que abajo ya te están buscando.",
    )

    /** `league_demoted` → a quien bajó en el cierre semanal. [division] es a la que bajó. */
    fun leagueDemoted(division: LeagueDivision, zone: String?) = PushText(
        title = "Bajaste a ${divisionName(division)}",
        body = "La semana no dio en ${zoneOrDefault(zone)}. Nada que un par de partidos no arreglen: ya arrancó otra.",
    )

    /** Nombre de la división en español, como lo ve el jugador. */
    fun divisionName(division: LeagueDivision): String = when (division) {
        LeagueDivision.BRONZE -> "Bronce"
        LeagueDivision.SILVER -> "Plata"
        LeagueDivision.GOLD -> "Oro"
        LeagueDivision.PLATINUM -> "Platino"
        LeagueDivision.DIAMOND -> "Diamante"
    }

    private fun zoneOrDefault(zone: String?) = zone?.takeIf { it.isNotBlank() } ?: "tu barrio"

    private val MATCH_DATE = DateTimeFormatter.ofPattern("EEEE d 'de' MMMM", Locale.forLanguageTag("es-CO"))

    /** "jueves 3 de diciembre"; si la fecha no se puede leer, la deja tal cual. */
    fun matchDate(scheduledAt: String): String =
        parseSchedule(scheduledAt)?.let { MATCH_DATE.format(it) } ?: scheduledAt.take(10)

    private fun missing(n: Int) = if (n == 1) "falta 1" else "faltan $n"

    private fun weeksText(n: Int) = if (n == 1) "1 semana" else "$n semanas"

    /** «A» y «B»; «A», «B» y «C». */
    private fun namesList(names: List<String>): String {
        val quoted = names.map { "«$it»" }
        return if (quoted.size <= 1) quoted.joinToString() else quoted.dropLast(1).joinToString(", ") + " y " + quoted.last()
    }
}
