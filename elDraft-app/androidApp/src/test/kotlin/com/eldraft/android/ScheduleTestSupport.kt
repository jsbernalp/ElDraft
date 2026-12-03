package com.eldraft.android

import com.eldraft.domain.match.nextMatchListRefresh
import com.eldraft.domain.rules.ActiveGameRules
import kotlinx.datetime.Clock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Duration

/** `scheduledAt` (hora local, como lo manda el backend) a [offset] de ahora; negativo = pasado. */
internal fun scheduledAtIn(offset: Duration): String =
    (Clock.System.now() + offset).toLocalDateTime(TimeZone.currentSystemDefault()).toString()

/**
 * Cuánto falta (en reloj real) para el próximo límite de [scheduledAts] con las reglas vigentes.
 * El reloj real avanza unos ms mientras corre el test y el `delay` es de tiempo virtual, por
 * eso los asserts usan margen de un segundo a cada lado.
 */
internal fun untilNextRefresh(scheduledAts: List<String>): Duration =
    checkNotNull(nextMatchListRefresh(scheduledAts, ActiveGameRules.current)) { "sin próximo límite" } -
        Clock.System.now()
