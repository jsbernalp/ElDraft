package com.eldraft.backend.routes

import com.eldraft.backend.service.GameRules
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.serialization.Serializable
import org.koin.ktor.ext.get

/**
 * GET /api/v1/rules: las reglas que el CLIENTE decide (ventanas que pinta,
 * opciones del formulario, el "Van N de M"), para que la app siga al backend en
 * vez de tener los números quemados. Solo viaja lo que decide el cliente: los
 * plazos del servidor (liquidación, compañerismo) no.
 *
 * `profile`: production | testing. Todos los plazos en minutos enteros.
 * `createMinLeadMinutes`: hay que crear con MÁS de esto de anticipación (solo
 * lo valida la app). `scanOpensBeforeMinutes` / `scanClosesAfterMinutes`: la
 * ventana del QR, ambos extremos incluidos. `matchEndMinutes`: el partido
 * termina a inicio + esto. `noShowOpensAfterMinutes`: desde cuándo se puede
 * reportar que el organizador no llegó. `teamWindowOptionsMinutes`: duraciones
 * válidas de la ventana del equipo; `teamWindowMinLeadMinutes`: la ventana debe
 * cerrar al menos esto antes del partido. `minAttendees`: asistencias para que
 * un partido dé puntos. `noShowClosesAfterMinutes`: hasta cuándo (desde el
 * inicio) se puede reportar el no-show. `declarationClosesAfterMinutes`: hasta
 * cuándo el organizador puede declarar o corregir la asistencia.
 * `unrecordedVisibleForMinutes`: cuánto más, tras cerrar la declaración, se
 * conserva la tarjeta de un partido sin registro.
 *
 * Sin valores por defecto a propósito (encodeDefaults=false): todos viajan siempre.
 */
@Serializable
data class GameRulesDto(
    val profile: String,
    val createMinLeadMinutes: Int,
    val scanOpensBeforeMinutes: Int,
    val scanClosesAfterMinutes: Int,
    val matchEndMinutes: Int,
    val noShowOpensAfterMinutes: Int,
    val teamWindowOptionsMinutes: List<Int>,
    val teamWindowMinLeadMinutes: Int,
    val minAttendees: Int,
    val noShowClosesAfterMinutes: Int,
    val declarationClosesAfterMinutes: Int,
    val unrecordedVisibleForMinutes: Int,
)

/** Pública (sin auth): la app la necesita antes del login y no expone secretos. */
fun Route.rulesRoutes() {
    val rules = application.get<GameRules>()
    val dto = rules.toDto()
    get("/rules") {
        call.respond(HttpStatusCode.OK, dto)
    }
}

internal fun GameRules.toDto() = GameRulesDto(
    profile = profile.key,
    createMinLeadMinutes = createMinLead.toMinutes().toInt(),
    scanOpensBeforeMinutes = scanOpensBefore.toMinutes().toInt(),
    scanClosesAfterMinutes = scanClosesAfter.toMinutes().toInt(),
    matchEndMinutes = matchEnd.toMinutes().toInt(),
    noShowOpensAfterMinutes = noShowOpensAfter.toMinutes().toInt(),
    teamWindowOptionsMinutes = teamWindowOptionsMinutes,
    teamWindowMinLeadMinutes = teamWindowMinLead.toMinutes().toInt(),
    minAttendees = minAttendees,
    noShowClosesAfterMinutes = noShowClosesAfter.toMinutes().toInt(),
    declarationClosesAfterMinutes = declarationClosesAfter.toMinutes().toInt(),
    unrecordedVisibleForMinutes = unrecordedVisibleFor.toMinutes().toInt(),
)
