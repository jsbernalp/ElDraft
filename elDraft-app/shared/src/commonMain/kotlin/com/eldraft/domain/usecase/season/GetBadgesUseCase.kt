package com.eldraft.domain.usecase.season

import com.eldraft.domain.repository.BadgeRepository
import com.eldraft.domain.season.BadgeView

/**
 * La rejilla de insignias, ya ordenada para pintar (ver [BadgeView.of]): ganadas
 * de la más antigua a la más nueva y luego bloqueadas por avance.
 */
class GetBadgesUseCase(
    private val repository: BadgeRepository,
) {
    @Throws(Exception::class)
    suspend operator fun invoke(): List<BadgeView> = BadgeView.of(repository.myBadges())
}
