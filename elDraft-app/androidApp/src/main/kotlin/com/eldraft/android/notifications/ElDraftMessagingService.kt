package com.eldraft.android.notifications

import com.eldraft.data.local.SessionStore
import com.eldraft.domain.usecase.auth.RegisterFcmTokenUseCase
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

/**
 * Recibe los mensajes FCM y el rotado de token del dispositivo.
 *  - onNewToken: registra el token en el backend (solo si hay sesión).
 *  - onMessageReceived: pinta SIEMPRE la notificación local, en primer plano y en
 *    segundo plano. El backend manda a Android mensajes solo de datos (title, body,
 *    type y los ids en `data`, sin bloque `notification`, prioridad HIGH), así que
 *    el SO nunca la muestra por su cuenta: canal, emoji, deep link y (más adelante)
 *    el gesto de la mascota salen de [NotificationHelper]. El bloque `notification`
 *    del mensaje se sigue leyendo como respaldo por si llega uno viejo.
 */
class ElDraftMessagingService : FirebaseMessagingService() {

    private val registerFcmToken: RegisterFcmTokenUseCase by inject()
    private val sessionStore: SessionStore by inject()
    private val refreshBus: NotificationRefreshBus by inject()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        scope.launch {
            // Solo tiene sentido registrar si el usuario ya inició sesión.
            if (!sessionStore.currentToken().isNullOrBlank()) {
                registerFcmToken(token)
            }
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val title = message.notification?.title
            ?: message.data["title"]
            ?: "elDraft"
        val body = message.notification?.body
            ?: message.data["body"]
            ?: return
        // El `type` (new_convocatory, convocatory_reminder, new_postulation…)
        // elige el canal, el emoji y el grupo de la notificación.
        val type = message.data["type"]
        // Las push de partido traen convocatoryId; team_invite trae teamId.
        val extraId = message.data["convocatoryId"] ?: message.data["teamId"]
        NotificationHelper.show(applicationContext, title, body, type, extraId)
        emitRefreshEvents(type)
    }

    private fun emitRefreshEvents(type: String?) {
        when (type) {
            // team_member_joined / match_filled: un "Voy" del equipo entró aprobado
            // (y quizá llenó el partido); cambian Organizo y la lista de postulantes.
            "new_postulation", "postulation_withdrawn", "team_member_joined", "match_filled" -> {
                refreshBus.emit(RefreshEvent.MY_MATCHES)
                refreshBus.emit(RefreshEvent.APPLICANTS)
            }
            "postulation_approved", "postulation_rejected" -> {
                refreshBus.emit(RefreshEvent.MY_POSTULATIONS)
            }
            // Se le cayó una postulación pendiente: porque lo aprobaron en otro partido
            // a la misma hora, o porque creó su propia convocatoria encima (en ese caso
            // también cambió Organizo).
            "postulation_cancelled" -> {
                refreshBus.emit(RefreshEvent.MY_POSTULATIONS)
                refreshBus.emit(RefreshEvent.MY_MATCHES)
            }
            "convocatory_cancelled" -> {
                refreshBus.emit(RefreshEvent.MY_POSTULATIONS)
                refreshBus.emit(RefreshEvent.MY_MATCHES)
                refreshBus.emit(RefreshEvent.MAP)
            }
            "new_convocatory" -> {
                refreshBus.emit(RefreshEvent.MAP)
            }
            "convocatory_reminder" -> {
                refreshBus.emit(RefreshEvent.MY_POSTULATIONS)
                refreshBus.emit(RefreshEvent.MAP)
            }
            "team_invite" -> {
                refreshBus.emit(RefreshEvent.TEAMS)
            }
            // Un miembro del equipo: aparece la card de prioridad en Juego.
            "team_priority" -> {
                refreshBus.emit(RefreshEvent.MY_POSTULATIONS)
            }
            // El organizador: su convocatoria pasó a abierta (quizá publicada).
            "team_window_opened" -> {
                refreshBus.emit(RefreshEvent.MY_MATCHES)
                refreshBus.emit(RefreshEvent.APPLICANTS)
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
