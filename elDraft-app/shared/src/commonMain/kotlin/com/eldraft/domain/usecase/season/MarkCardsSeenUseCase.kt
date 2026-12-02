package com.eldraft.domain.usecase.season

import com.eldraft.domain.repository.SeasonRepository

/** La app ya mostró estas tarjetas ([ids]). Con la lista vacía no llama al backend. */
class MarkCardsSeenUseCase(
    private val repository: SeasonRepository,
) {
    @Throws(Exception::class)
    suspend operator fun invoke(ids: List<String>) {
        if (ids.isEmpty()) return
        repository.markCardsSeen(ids)
    }
}
