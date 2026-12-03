package com.eldraft.backend.notifications

import com.eldraft.backend.service.LeagueDivision
import com.eldraft.backend.service.LeagueRules
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Fija el contrato de los textos de push: títulos cortos (el cliente Android
 * antepone un emoji) aun con los argumentos más largos que admite el backend, y
 * cuerpos que sí llevan los datos que el usuario necesita.
 */
class PushCopyTest {

    // Los máximos reales: users.name es varchar(200), teams.name hasta 40.
    private val longName = "N".repeat(200)
    private val longTeam = "T".repeat(40)
    private val longFormat = "Fútbol 11"
    private val longWhen = "mié. 31 a las 12:59 p. m."
    private val longHour = "12:59 p. m."
    private val position = "Mediocampista"
    private val longZone = "Z".repeat(LeagueRules.ZONE_NAME_MAX)

    private val all: Map<String, PushText> = mapOf(
        "new_postulation" to PushCopy.newPostulation(longName, longFormat),
        "postulation_withdrawn/approved" to PushCopy.postulationWithdrawnApproved(longName, longFormat, 999),
        "postulation_withdrawn/approved_lleno" to PushCopy.postulationWithdrawnApproved(longName, longFormat, 0),
        "postulation_withdrawn/pending" to PushCopy.postulationWithdrawnPending(longName, longFormat),
        "postulation_withdrawn/clash_aprobado" to PushCopy.postulationReleasedByClash(longName, longFormat, false, 3),
        "postulation_withdrawn/clash_propia" to PushCopy.postulationReleasedByClash(longName, longFormat, true, null),
        "postulation_approved" to PushCopy.postulationDecision("approved", longFormat),
        "postulation_rejected" to PushCopy.postulationDecision("rejected", longFormat),
        "postulation_other" to PushCopy.postulationDecision("pending", longFormat),
        "postulation_cancelled/approval" to PushCopy.postulationCancelledByApproval(longFormat),
        "postulation_cancelled/own" to PushCopy.postulationCancelledByOwnConvocatory(longFormat),
        "convocatory_cancelled" to PushCopy.convocatoryCancelled(longFormat, "2026-12-30T19:00:00"),
        "postulation_cancelled/convocatoria" to PushCopy.postulationCancelledByConvocatory(longFormat, "2026-12-30T19:00:00"),
        "new_convocatory" to PushCopy.newConvocatory(longFormat),
        "new_convocatory/free" to PushCopy.newConvocatory(longFormat, 21),
        "convocatory_reminder" to PushCopy.convocatoryReminder(longFormat),
        "team_invite" to PushCopy.teamInvite(longName, longTeam),
        "team_priority" to PushCopy.teamPriority(longTeam, longFormat, longWhen, longHour),
        "team_priority/no_deadline" to PushCopy.teamPriority(longTeam, longFormat, longWhen, null),
        "team_window_opened/published" to PushCopy.teamWindowOpened(published = true, free = 21),
        "team_window_opened/filled" to PushCopy.teamWindowOpened(published = false, free = 0),
        "team_member_joined" to PushCopy.teamMemberJoined(longName, position, longFormat),
        "match_filled" to PushCopy.matchFilled(longName, position, longFormat),
        "streak_at_risk" to PushCopy.streakAtRisk(weeks = 999, hasFreeze = false),
        "streak_at_risk/comodin" to PushCopy.streakAtRisk(weeks = 999, hasFreeze = true),
        "badge_earned/una" to PushCopy.badgeEarned(listOf("Organizador de hierro")),
        "badge_earned/varias" to PushCopy.badgeEarned(BADGE_NAMES),
    ) + LeagueDivision.entries.flatMap { d ->
        listOf(
            "league_promoted/${d.key}" to PushCopy.leaguePromoted(d, 20, longZone),
            "league_promoted/${d.key}/sin_zona" to PushCopy.leaguePromoted(d, 20, null),
            "league_demoted/${d.key}" to PushCopy.leagueDemoted(d, longZone),
            "league_demoted/${d.key}/sin_zona" to PushCopy.leagueDemoted(d, null),
        )
    }

    @Test
    fun `los titulos caben con el emoji del cliente aun con argumentos maximos`() {
        all.forEach { (type, text) ->
            assertTrue(
                text.title.length <= PushCopy.MAX_TITLE_LENGTH,
                "$type: '${text.title}' mide ${text.title.length} (> ${PushCopy.MAX_TITLE_LENGTH})",
            )
        }
    }

    @Test
    fun `ningun titulo ni cuerpo queda vacio ni con plantilla sin resolver`() {
        all.forEach { (type, text) ->
            assertTrue(text.title.isNotBlank() && text.body.isNotBlank(), "$type vacío")
            assertTrue('$' !in text.title + text.body, "$type con plantilla cruda")
            assertTrue("null" !in text.body, "$type con null en el cuerpo")
        }
    }

    @Test
    fun `los cuerpos llevan los datos que el usuario necesita`() {
        assertTrue(longName in all.getValue("new_postulation").body)
        assertTrue(longFormat in all.getValue("new_postulation").body)
        assertTrue(longName in all.getValue("postulation_withdrawn/approved").body)
        assertTrue("miércoles 30 de diciembre" in all.getValue("convocatory_cancelled").body)
        val invite = all.getValue("team_invite").body
        assertTrue(longName in invite && longTeam in invite)
        val priority = all.getValue("team_priority").body
        assertTrue(longTeam in priority && longWhen in priority && longHour in priority)
        listOf("team_member_joined", "match_filled").forEach { type ->
            val body = all.getValue(type).body
            assertTrue(longName in body && position in body && longFormat in body, "$type sin nombre, posición o formato")
        }
    }

    @Test
    fun `el aviso al pendiente de un partido cancelado dice formato y fecha`() {
        val copy = PushCopy.postulationCancelledByConvocatory("Fútbol 5", "2026-12-03T19:00")
        assertTrue(copy.title.length <= PushCopy.MAX_TITLE_LENGTH, copy.title)
        assertTrue("Fútbol 5" in copy.body && "jueves 3 de diciembre" in copy.body, copy.body)
        // No es el aviso de los aprobados.
        assertTrue(copy.title != PushCopy.convocatoryCancelled("Fútbol 5", "2026-12-03T19:00").title)
    }

    @Test
    fun `los cupos que faltan respetan el singular`() {
        assertTrue("falta 1" in PushCopy.newConvocatory("Fútbol 5", 1).body)
        assertTrue("faltan 3" in PushCopy.newConvocatory("Fútbol 5", 3).body)
        assertTrue("falta 1" in PushCopy.teamWindowOpened(published = true, free = 1).body)
    }

    @Test
    fun `la racha en peligro dice las semanas y si hay comodin`() {
        assertTrue("1 semana de racha" in PushCopy.streakAtRisk(1, hasFreeze = false).body)
        assertTrue("5 semanas de racha" in PushCopy.streakAtRisk(5, hasFreeze = true).body)
        assertTrue("comodín" in PushCopy.streakAtRisk(5, hasFreeze = true).body)
        assertTrue("no te queda comodín" in PushCopy.streakAtRisk(5, hasFreeze = false).body)
    }

    @Test
    fun `la insignia ganada nombra cada insignia y dice cuantas son`() {
        assertTrue("«Trotamundos»" in PushCopy.badgeEarned(listOf("Trotamundos")).body)
        val two = PushCopy.badgeEarned(listOf("Debut", "Salvavidas")).body
        assertTrue("2 insignias" in two && "«Debut» y «Salvavidas»" in two, two)
        val all = PushCopy.badgeEarned(BADGE_NAMES).body
        assertTrue("9 insignias" in all && "«Compañero de oro» y «Madrugador»" in all, all)
        assertTrue(BADGE_NAMES.all { "«$it»" in all })
        // Una o varias: el título cambia, pero ninguno lleva el número.
        assertTrue(PushCopy.badgeEarned(listOf("Debut")).title != PushCopy.badgeEarned(BADGE_NAMES).title)
        assertTrue(PushCopy.badgeEarned(BADGE_NAMES).title.none { it.isDigit() })
    }

    @Test
    fun `el payload de datos lleva title y body sin que los datos del servicio los pisen`() {
        val payload = FcmService.dataPayload(
            title = "T",
            body = "B",
            data = mapOf("type" to "team_invite", "teamId" to "x", "title" to "viejo"),
        )
        assertEquals(
            mapOf("type" to "team_invite", "teamId" to "x", "title" to "T", "body" to "B"),
            payload,
        )
    }

    @Test
    fun `la fecha del partido cancelado se lee en español`() {
        assertEquals("jueves 3 de diciembre", PushCopy.matchDate("2026-12-03T19:00"))
        assertEquals("El organizador canceló el partido de Fútbol 5 del jueves 3 de diciembre. Qué embarrada… pero en el mapa hay más esperándote.", PushCopy.convocatoryCancelled("Fútbol 5", "2026-12-03T19:00").body)
        assertEquals("sin-fecha", PushCopy.matchDate("sin-fecha"))
    }

    private companion object {
        /** Los nombres de todo el catálogo de insignias (capa 3b). */
        val BADGE_NAMES = com.eldraft.backend.service.BadgeKey.entries.map { it.pushName }
    }

    @Test
    fun `retiro de un aprobado dice cuantos cupos quedan con su plural`() {
        val uno = PushCopy.postulationWithdrawnApproved("Ana", "Fútbol 5", 1).body
        val varios = PushCopy.postulationWithdrawnApproved("Ana", "Fútbol 5", 3).body
        assertTrue("queda 1." in uno && "cupo" in uno, uno)
        assertTrue("quedan 3." in varios && "cupo" in varios, varios)
    }

    @Test
    fun `retiro de un aprobado sin cupos libres no promete un cupo reabierto`() {
        val body = PushCopy.postulationWithdrawnApproved("Ana", "Fútbol 5", 0).body
        assertTrue("cupo" !in body, body)
    }

    @Test
    fun `retiro de un pendiente no habla de cupos`() {
        val body = PushCopy.postulationWithdrawnPending("Ana", "Fútbol 5").body
        assertTrue("cupo" !in body.lowercase(), body)
        assertTrue("Ana" in body && "Fútbol 5" in body, body)
    }

    @Test
    fun `choque de horario distingue partido propio de aprobacion y cupos solo si habia`() {
        val propio = PushCopy.postulationReleasedByClash("Ana", "Fútbol 5", true, null).body
        val otro = PushCopy.postulationReleasedByClash("Ana", "Fútbol 5", false, 1).body
        assertTrue("propio" in propio && "cupo" !in propio, propio)
        assertTrue("otro" in otro && "queda 1" in otro, otro)
    }

    @Test
    fun `la liga nombra la division en el titulo y el puesto y la zona en el cuerpo`() {
        assertEquals(
            listOf("Bronce", "Plata", "Oro", "Platino", "Diamante"),
            LeagueDivision.entries.map { PushCopy.divisionName(it) },
        )
        val up = PushCopy.leaguePromoted(LeagueDivision.PLATINUM, 2, "Cancha El Campín")
        assertEquals("¡Subiste a Platino!", up.title)
        assertTrue("Quedaste 2.º en la liga de Cancha El Campín." in up.body)
        val down = PushCopy.leagueDemoted(LeagueDivision.SILVER, "Cancha El Campín")
        assertEquals("Bajaste a Plata", down.title)
        assertTrue("La semana no dio en Cancha El Campín." in down.body)
    }

    @Test
    fun `sin nombre de zona la liga dice tu barrio`() {
        assertTrue("la liga de tu barrio." in PushCopy.leaguePromoted(LeagueDivision.GOLD, 1, null).body)
        assertTrue("no dio en tu barrio." in PushCopy.leagueDemoted(LeagueDivision.BRONZE, null).body)
        assertTrue("tu barrio" in PushCopy.leagueDemoted(LeagueDivision.BRONZE, "  ").body)
    }
}
