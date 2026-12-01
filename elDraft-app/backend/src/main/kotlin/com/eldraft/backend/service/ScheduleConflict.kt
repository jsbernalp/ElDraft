package com.eldraft.backend.service

import java.time.LocalDateTime

// Las reglas de solapamiento de horarios ("no puedes jugar/organizar dos
// partidos a la vez") viven en [GameRules.overlaps]: como el modelo no guarda
// duración, se asume una fija ([GameRules.matchDuration]).

/**
 * Parsea un `scheduledAt` en ISO local date-time (p. ej. "2026-06-16T21:05").
 * Tolerante: si no se puede parsear devuelve null y quien lo use debe omitir el
 * chequeo de conflicto para ese registro (mejor permitir que romper).
 */
fun parseSchedule(raw: String): LocalDateTime? =
    runCatching { LocalDateTime.parse(raw) }.getOrNull()
