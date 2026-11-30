package com.eldraft.backend.notifications

import com.eldraft.backend.auth.ServiceAccountCredential
import com.google.auth.oauth2.GoogleCredentials
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.AndroidConfig
import com.google.firebase.messaging.ApnsConfig
import com.google.firebase.messaging.Aps
import com.google.firebase.messaging.ApsAlert
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingException
import com.google.firebase.messaging.Message
import org.slf4j.LoggerFactory

/**
 * Envío de notificaciones push vía Firebase Admin SDK.
 *
 * Diseño "best-effort": si no hay credencial (service account) configurada, el
 * servicio queda DESHABILITADO y los envíos son no-ops que solo loguean. Así el
 * backend funciona en desarrollo sin Firebase y nunca rompe el flujo principal
 * por un fallo de notificación.
 *
 * Para habilitarlo, define una de estas dos variables de entorno:
 *   FIREBASE_SERVICE_ACCOUNT_JSON=<contenido del JSON en Base64>   (Railway)
 *   FIREBASE_SERVICE_ACCOUNT_PATH=/ruta/al/serviceAccountKey.json  (local, Fly.io)
 */
open class FcmService(
    serviceAccountPath: String?,
    serviceAccountJson: String? = null,
) {
    private val log = LoggerFactory.getLogger(FcmService::class.java)

    private val messaging: FirebaseMessaging? = initMessaging(serviceAccountPath, serviceAccountJson)

    val enabled: Boolean get() = messaging != null

    private fun initMessaging(path: String?, inlineJson: String?): FirebaseMessaging? {
        return try {
            val credential = ServiceAccountCredential.resolve(path, inlineJson)
            if (credential == null) {
                log.warn(
                    "FCM deshabilitado: no hay service account (ni FIREBASE_SERVICE_ACCOUNT_JSON " +
                        "ni FIREBASE_SERVICE_ACCOUNT_PATH). Los push serán no-ops."
                )
                return null
            }
            val app = FirebaseApp.getApps().firstOrNull { it.name == FCM_APP_NAME }
                ?: run {
                    // El project_id se toma SIEMPRE del service account JSON; no lo
                    // sobrescribimos para evitar "Permission denied on resource project"
                    // cuando el projectId configurado no coincide con la credencial.
                    val credentials = credential.open().use { GoogleCredentials.fromStream(it) }
                    val options = FirebaseOptions.builder()
                        .setCredentials(credentials)
                        .build()
                    FirebaseApp.initializeApp(options, FCM_APP_NAME)
                }
            log.info(
                "FCM habilitado (credencial desde {}, proyecto {}).",
                credential.origin,
                app.options.projectId,
            )
            FirebaseMessaging.getInstance(app)
        } catch (e: Exception) {
            log.error("No se pudo inicializar Firebase Admin; FCM queda deshabilitado.", e)
            null
        }
    }

    /**
     * Envía una notificación a un token de dispositivo (ver [buildMessage]).
     * Best-effort: nunca lanza.
     * Devuelve true si se envió, false si estaba deshabilitado o falló.
     */
    open fun sendToToken(
        token: String?,
        title: String,
        body: String,
        data: Map<String, String> = emptyMap(),
    ): Boolean {
        val fm = messaging ?: return false
        if (token.isNullOrBlank()) {
            log.debug("Push omitido: el destinatario no tiene token FCM registrado.")
            return false
        }
        return try {
            val message = buildMessage(token, title, body, data)
            val id = fm.send(message)
            log.info("Push enviado (id=$id, título='$title').")
            true
        } catch (e: FirebaseMessagingException) {
            // Token inválido/no registrado u otros errores de FCM: no rompemos el flujo.
            log.warn("Fallo al enviar push (código=${e.messagingErrorCode}): ${e.message}")
            false
        } catch (e: Exception) {
            log.warn("Fallo inesperado al enviar push: ${e.message}")
            false
        }
    }

    /**
     * Android recibe un mensaje SOLO DATOS (sin `Notification`): así
     * `ElDraftMessagingService.onMessageReceived` corre también con la app en
     * segundo plano y `NotificationHelper` pinta siempre la notificación (canal,
     * gesto de la mascota, deep link). Prioridad HIGH para que llegue con Doze.
     *
     * iOS no tiene ese camino: el alert (title/body) y el sonido van en
     * `ApnsConfig` para que el sistema la muestre; los datos viajan igual.
     */
    private fun buildMessage(token: String, title: String, body: String, data: Map<String, String>): Message =
        Message.builder()
            .setToken(token)
            .putAllData(dataPayload(title, body, data))
            .setAndroidConfig(
                AndroidConfig.builder()
                    .setPriority(AndroidConfig.Priority.HIGH)
                    .build(),
            )
            .setApnsConfig(
                ApnsConfig.builder()
                    .setAps(
                        Aps.builder()
                            .setAlert(ApsAlert.builder().setTitle(title).setBody(body).build())
                            .setSound(APNS_SOUND)
                            .build(),
                    )
                    .build(),
            )
            .build()

    companion object {
        private const val FCM_APP_NAME = "eldraft-fcm"
        private const val APNS_SOUND = "default"

        /**
         * Lo que viaja en `data`: los datos del servicio (type, ids…) más
         * `title` y `body`, que es lo que lee el cliente Android. Un `title` o
         * `body` en [data] no pisa los textos del push.
         */
        fun dataPayload(title: String, body: String, data: Map<String, String>): Map<String, String> =
            data + mapOf("title" to title, "body" to body)
    }
}
