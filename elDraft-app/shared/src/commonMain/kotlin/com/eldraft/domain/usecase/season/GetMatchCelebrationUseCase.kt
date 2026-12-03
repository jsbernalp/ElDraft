package com.eldraft.domain.usecase.season

import com.eldraft.domain.season.BadgeCelebrations
import com.eldraft.domain.season.BadgeKey
import com.eldraft.domain.season.BadgeView
import com.eldraft.domain.season.MatchBadgesView
import kotlinx.coroutines.CancellationException

/**
 * Qué insignias celebrar en el resumen del partido: las ganadas con este partido
 * ([MatchBadgesView.toCelebrate]) que el jugador aún no vio y que no se
 * celebraron ya en esta sesión ([BadgeCelebrations]), en el orden del resumen.
 *
 * Vacía si no hay bloque de insignias, si están solo "en juego" (PENDING) o si
 * todas ya se celebraron; en esos casos no consulta al backend. El resumen no
 * depende de esto: si la consulta de insignias falla, devuelve vacía (sin
 * celebración) en vez de propagar.
 *
 * La pantalla pasa el resultado por `BadgeCelebrations.next(celebraciónAbierta, …)`
 * para no reemplazar una celebración que ya está en pantalla.
 */
class GetMatchCelebrationUseCase(
    private val getBadges: GetBadgesUseCase,
    private val celebrations: BadgeCelebrations,
) {
    @Throws(Exception::class)
    suspend operator fun invoke(badges: MatchBadgesView?): List<BadgeKey> {
        if (badges == null || badges.isProjection) return emptyList()
        if (celebrations.next(emptyList(), badges.keys).isEmpty()) return emptyList()
        val unseen = try {
            BadgeView.newOnes(getBadges())
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return emptyList()
        }
        return celebrations.next(emptyList(), badges.toCelebrate(unseen))
    }
}
