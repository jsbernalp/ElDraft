package com.eldraft.domain.usecase

import com.eldraft.core.network.eldraftJson
import com.eldraft.data.models.Badge
import com.eldraft.data.models.BadgeList
import com.eldraft.data.models.MarkBadgesSeenRequest
import com.eldraft.data.models.MatchSummary
import com.eldraft.data.models.PlayerProfile
import com.eldraft.data.models.Season
import com.eldraft.domain.repository.BadgeRepository
import com.eldraft.domain.season.BadgeKey
import com.eldraft.domain.season.MatchBadgesStatus
import com.eldraft.domain.season.MatchBadgesView
import com.eldraft.domain.season.SeasonBadgesView
import com.eldraft.domain.season.SeasonQuestsView
import com.eldraft.domain.usecase.season.GetBadgesUseCase
import com.eldraft.domain.usecase.season.MarkBadgesSeenUseCase
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class FakeBadgeRepository(private val badges: List<Badge> = emptyList()) : BadgeRepository {
    var calls = 0
    val seen = mutableListOf<List<String>>()

    override suspend fun myBadges(): List<Badge> {
        calls++
        return badges
    }

    override suspend fun markSeen(keys: List<String>) {
        seen += keys
    }
}

class BadgesUseCasesTest {

    @Test
    fun get_badges_devuelve_la_rejilla_ordenada() = runTest {
        val repo = FakeBadgeRepository(
            listOf(
                Badge(key = "debut", goal = 1, progress = 1, earned = true, earnedAt = "2026-12-01T10:51:58"),
                Badge(key = "trotamundos", goal = 5, progress = 1),
                Badge(key = "recochero", goal = 10, progress = 8),
            ),
        )
        val views = GetBadgesUseCase(repo)()
        assertEquals(1, repo.calls)
        assertEquals(listOf(BadgeKey.DEBUT, BadgeKey.RECOCHERO, BadgeKey.TROTAMUNDOS), views.map { it.key })
    }

    @Test
    fun mark_seen_limpia_vacias_y_repetidas() = runTest {
        val repo = FakeBadgeRepository()
        MarkBadgesSeenUseCase(repo)(listOf("debut", " ", "salvavidas", "debut", " muro "))
        assertEquals(listOf(listOf("debut", "salvavidas", "muro")), repo.seen)
    }

    @Test
    fun mark_seen_con_lista_vacia_falla_sin_llamar_repo() = runTest {
        val repo = FakeBadgeRepository()
        assertFailsWith<IllegalArgumentException> { MarkBadgesSeenUseCase(repo)(emptyList()) }
        assertFailsWith<IllegalArgumentException> { MarkBadgesSeenUseCase(repo)(listOf("", "  ")) }
        assertTrue(repo.seen.isEmpty())
    }

    @Test
    fun la_peticion_de_vistas_viaja_como_la_espera_el_backend() {
        assertEquals(
            """{"keys":["debut","salvavidas"]}""",
            eldraftJson.encodeToString(MarkBadgesSeenRequest.serializer(), MarkBadgesSeenRequest(listOf("debut", "salvavidas"))),
        )
    }

    @Test
    fun lista_de_insignias_del_backend_se_decodifica() {
        val json = """{"badges":[
            {"key":"debut","goal":1,"progress":1,"earned":true,"earnedAt":"2026-12-01T10:51:58",
             "convocatoryId":"00000000-0000-0000-0000-0000000000c2","seen":false},
            {"key":"trotamundos","goal":5,"progress":2,"earned":false,"earnedAt":null,"convocatoryId":null,"seen":false},
            {"key":"goleador","goal":3,"progress":0,"earned":false,"earnedAt":null,"convocatoryId":null,"seen":false,"tier":"oro"}]}"""
        val list = eldraftJson.decodeFromString(BadgeList.serializer(), json)
        assertEquals(3, list.badges.size)
        val debut = list.badges.first()
        assertTrue(debut.earned)
        assertEquals("00000000-0000-0000-0000-0000000000c2", debut.convocatoryId)
        assertNull(list.badges[1].earnedAt)
        assertEquals("goleador", list.badges[2].key)
        assertTrue(eldraftJson.decodeFromString(BadgeList.serializer(), "{}").badges.isEmpty())
    }

    @Test
    fun temporada_con_retos_e_insignias_se_decodifica() {
        val json = """{"totalPoints":100,"today":"2026-12-01","weekStart":"2026-11-30","weekEnd":"2026-12-06",
            "quests":[
             {"slot":"easy","key":"early_1","goal":1,"progress":1,"points":5,"completedAt":"2026-12-01T10:51:58"},
             {"slot":"medium","key":"play_2","goal":2,"progress":2,"points":10,"completedAt":"2026-12-01T10:51:58"},
             {"slot":"hard","key":"fair_play_2","goal":2,"progress":1,"points":15,"completedAt":null}],
            "badgesEarned":2,"badgesTotal":9,"unseenBadges":["debut","salvavidas"],"mvp":true}"""
        val season = eldraftJson.decodeFromString(Season.serializer(), json)
        assertEquals(3, season.quests.size)
        assertNull(season.quests.last().completedAt)
        val quests = assertNotNull(SeasonQuestsView.of(season))
        assertEquals(15, quests.earnedPoints)
        assertEquals(6, quests.daysLeft)
        val badges = assertNotNull(SeasonBadgesView.of(season))
        assertEquals(2, badges.earned)
        assertEquals(listOf(BadgeKey.DEBUT, BadgeKey.SALVAVIDAS), badges.unseen)
    }

    @Test
    fun temporada_de_un_backend_viejo_no_trae_retos_ni_insignias() {
        val season = eldraftJson.decodeFromString(Season.serializer(), """{"totalPoints":70}""")
        assertTrue(season.quests.isEmpty())
        assertEquals(0, season.badgesEarned)
        assertEquals(0, season.badgesTotal)
        assertTrue(season.unseenBadges.isEmpty())
        assertNull(SeasonBadgesView.of(season))
    }

    @Test
    fun resumen_con_insignias_se_decodifica() {
        val json = """{"convocatoryId":"c1","validated":true,"scannedAt":"2026-12-01T09:50:00",
            "scheduledAt":"2026-12-01T10:00:00","format":"Fútbol 5","points":null,"streak":null,
            "badges":{"status":"awarded","keys":["salvavidas"]}}"""
        val summary = eldraftJson.decodeFromString(MatchSummary.serializer(), json)
        val view = assertNotNull(MatchBadgesView.of(summary.badges))
        assertEquals(MatchBadgesStatus.AWARDED, view.status)
        assertEquals(listOf(BadgeKey.SALVAVIDAS), view.keys)
    }

    @Test
    fun resumen_sin_bloque_de_insignias_o_con_null_se_decodifica() {
        val base = """"convocatoryId":"c1","scannedAt":"2026-12-01T09:50:00","scheduledAt":"2026-12-01T10:00:00","format":"Fútbol 5""""
        val old = eldraftJson.decodeFromString(MatchSummary.serializer(), "{$base}")
        assertNull(old.badges)
        val withNull = eldraftJson.decodeFromString(MatchSummary.serializer(), """{$base,"badges":null}""")
        assertNull(MatchBadgesView.of(withNull.badges))
    }

    @Test
    fun cromo_trae_sus_insignias_y_un_backend_viejo_ninguna() {
        val base = """"userId":"u1","positionPrimary":"Arquero","dominantFoot":"Derecho""""
        val profile = eldraftJson.decodeFromString(
            PlayerProfile.serializer(),
            """{$base,"badges":["debut","goleador","salvavidas"]}""",
        )
        assertEquals(listOf(BadgeKey.DEBUT, BadgeKey.SALVAVIDAS), BadgeKey.parseAll(profile.badges))
        assertTrue(eldraftJson.decodeFromString(PlayerProfile.serializer(), "{$base}").badges.isEmpty())
    }
}
