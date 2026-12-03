package com.eldraft.backend.plugins

import com.eldraft.backend.routes.*
import com.eldraft.backend.service.GameRules
import com.eldraft.backend.websocket.mapWebSocketRoute
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.response.*
import io.ktor.server.routing.*

fun Application.configureRouting(rules: GameRules) {
    routing {
        // Healthcheck del hosting (Fly/Railway). Sin auth y sin tocar la BD: solo
        // responde si el proceso está vivo y atendiendo peticiones.
        get("/health") {
            call.respond(HttpStatusCode.OK, mapOf("status" to "ok"))
        }

        // Páginas legales públicas exigidas por Google Play. Sin auth y sin prefijo
        // de API: son URLs que se abren desde un navegador.
        legalRoutes()

        route("/api/v1") {
            authRoutes()
            playerRoutes()
            convocatoryRoutes()
            postulationRoutes()
            attendanceRoutes()
            ratingRoutes()
            noShowRoutes()
            attendanceDeclarationRoutes()
            teamRoutes()
            seasonRoutes()
            badgeRoutes()
            leagueRoutes()
            // Reglas vigentes para la app (pública: hace falta antes del login).
            rulesRoutes()
            // Herramientas del perfil de pruebas. Sin el perfil ni se montan: 404.
            if (rules.isTesting) devRoutes()
        }
        mapWebSocketRoute()
    }
}
