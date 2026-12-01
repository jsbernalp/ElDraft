package com.eldraft.domain.repository

import com.eldraft.data.models.Badge

/** Insignias del usuario autenticado (capa 3b). */
interface BadgeRepository {

    /** Las 9 insignias con su avance, en el orden del catálogo. */
    @Throws(Exception::class)
    suspend fun myBadges(): List<Badge>

    /** Marca como ya celebradas estas insignias. [keys] no vacía. */
    @Throws(Exception::class)
    suspend fun markSeen(keys: List<String>)
}
