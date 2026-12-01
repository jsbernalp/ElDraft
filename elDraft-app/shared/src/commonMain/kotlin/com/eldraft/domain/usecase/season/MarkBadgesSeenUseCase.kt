package com.eldraft.domain.usecase.season

import com.eldraft.domain.repository.BadgeRepository

/**
 * La app ya celebró estas insignias ([keys] = `BadgeKey.key`): no vuelven a
 * salir como nuevas. Quita vacías y repetidas; si no queda ninguna falla sin
 * llamar al backend (que respondería 400).
 */
class MarkBadgesSeenUseCase(
    private val repository: BadgeRepository,
) {
    @Throws(Exception::class)
    suspend operator fun invoke(keys: List<String>) {
        val clean = keys.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        require(clean.isNotEmpty()) { "Indica qué insignias ya se vieron" }
        repository.markSeen(clean)
    }
}
