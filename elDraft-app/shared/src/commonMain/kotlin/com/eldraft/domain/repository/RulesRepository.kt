package com.eldraft.domain.repository

import com.eldraft.data.models.GameRulesDto

/** Reglas de tiempo que publica el backend. */
interface RulesRepository {

    /** Reglas tal como las respondió el backend (campos ausentes en null). */
    @Throws(Exception::class)
    suspend fun fetchRules(): GameRulesDto
}
