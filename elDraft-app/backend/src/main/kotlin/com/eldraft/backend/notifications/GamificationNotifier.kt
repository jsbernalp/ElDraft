package com.eldraft.backend.notifications

import com.eldraft.backend.repository.StreakRepository
import com.eldraft.backend.repository.UserRepository
import com.eldraft.backend.service.GameRules
import org.slf4j.LoggerFactory
import java.time.Clock
import java.time.LocalDateTime
import java.util.UUID

/**
 * Puerta única de los avisos de gamificación (racha hoy; insignias, retos y
 * liga en 3b–3d). Aplica las dos reglas comunes antes de molestar a nadie:
 *  - nunca en horario silencioso (21:00 a 07:59, hora del backend);
 *  - máximo un aviso de gamificación por usuario y día.
 *
 * El día se reserva ANTES de enviar (fila única usuario+día): si FCM falla, ese
 * día ya no se reintenta. Mejor un aviso perdido que dos seguidos.
 *
 * Las dos reglas vienen de [GameRules]: el perfil de pruebas no tiene horario
 * silencioso ni tope diario (la reserva se sigue registrando, pero su resultado
 * no frena el envío).
 */
class GamificationNotifier(
    private val streaks: StreakRepository,
    private val users: UserRepository,
    private val fcm: FcmService,
    private val clock: Clock = Clock.systemDefaultZone(),
    private val rules: GameRules = GameRules.PRODUCTION,
) {
    private val log = LoggerFactory.getLogger(GamificationNotifier::class.java)

    /**
     * Intenta enviar [text] a [userId]. [kind] es el `type` del push (lo que
     * decora el cliente) y queda guardado en la reserva. Best-effort: nunca
     * lanza; devuelve true solo si FCM lo aceptó.
     */
    fun trySend(userId: UUID, kind: String, text: PushText, data: Map<String, String> = emptyMap()): Boolean =
        try {
            val now = LocalDateTime.now(clock)
            when {
                rules.isQuietHour(now) -> false
                !streaks.tryReservePush(userId, now.toLocalDate(), kind, now) && rules.pushDailyCap -> false
                else -> {
                    val token = users.getFcmToken(userId)
                    if (token.isNullOrBlank()) {
                        false
                    } else {
                        fcm.sendToToken(token, text.title, text.body, data + ("type" to kind))
                    }
                }
            }
        } catch (e: Exception) {
            log.warn("No se pudo enviar el aviso '$kind' a $userId: ${e.message}")
            false
        }
}
