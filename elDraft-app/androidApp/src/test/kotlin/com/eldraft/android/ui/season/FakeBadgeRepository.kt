package com.eldraft.android.ui.season

import com.eldraft.data.models.Badge
import com.eldraft.domain.repository.BadgeRepository
import com.eldraft.domain.season.BadgeCelebrations
import com.eldraft.domain.usecase.season.MarkBadgesSeenUseCase
import kotlinx.coroutines.test.TestScope

/**
 * Repositorio de insignias en memoria. Devuelve [badges] (o falla con
 * [failWith]) y registra cada llamada a [markSeen] para comprobar que se avisa una
 * sola vez y con qué claves.
 */
class FakeBadgeRepository(
    var badges: List<Badge> = emptyList(),
    var failWith: Exception? = null,
    var markSeenFailWith: Exception? = null,
) : BadgeRepository {
    var loads = 0
    val markSeenCalls = mutableListOf<List<String>>()

    override suspend fun myBadges(): List<Badge> {
        loads++
        failWith?.let { throw it }
        return badges
    }

    override suspend fun markSeen(keys: List<String>) {
        markSeenCalls += keys
        markSeenFailWith?.let { throw it }
    }
}

/**
 * La cola de celebración real de `shared` sobre el fake (un singleton por test,
 * como en Koin). El aviso de "visto" corre en el propio [TestScope] del `runTest`
 * (no en `backgroundScope`) para que `advanceUntilIdle()` lo ejecute.
 */
fun TestScope.celebrationsOver(repo: FakeBadgeRepository) = BadgeCelebrations(MarkBadgesSeenUseCase(repo), this)
