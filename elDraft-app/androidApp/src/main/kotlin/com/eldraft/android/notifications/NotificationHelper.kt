package com.eldraft.android.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.eldraft.android.MainActivity
import com.eldraft.android.R

/**
 * Centraliza la creación de canales y el despliegue de notificaciones locales.
 *
 * Hay un canal por categoría para que el usuario pueda silenciar unas y no
 * otras (Ajustes de Android → Notificaciones). Cada notificación elige su canal,
 * emoji y grupo según el `type` que envía el backend en el payload de datos, y
 * lleva de ícono grande la mascota con el gesto de ese `type` ([MascotLargeIcon]).
 */
object NotificationHelper {

    /** Color de acento de marca (tiñe ícono y título). Definido en colors.xml. */
    private fun brandColor(context: Context): Int =
        ContextCompat.getColor(context, R.color.orange_vibrant)

    /**
     * Categorías de notificación. Cada una es un canal de Android propio y un
     * grupo para que varias del mismo tipo se apilen en vez de saturar la barra.
     */
    enum class Category(
        val channelId: String,
        val channelName: String,
        val channelDesc: String,
        val groupKey: String,
    ) {
        CONVOCATORIES(
            channelId = "eldraft_convocatories_v2",
            channelName = "Convocatorias",
            channelDesc = "Nuevos partidos y recordatorios cerca de ti",
            groupKey = "com.eldraft.group.CONVOCATORIES",
        ),
        POSTULATIONS(
            channelId = "eldraft_postulations_v2",
            channelName = "Postulaciones",
            channelDesc = "Postulaciones a tus partidos y respuestas a las tuyas",
            groupKey = "com.eldraft.group.POSTULATIONS",
        ),
        TEAMS(
            channelId = "eldraft_teams_v1",
            channelName = "Equipos",
            channelDesc = "Invitaciones para unirte a un equipo",
            groupKey = "com.eldraft.group.TEAMS",
        ),
        GAMIFICATION(
            channelId = "eldraft_gamification_v1",
            channelName = "Racha y temporada",
            channelDesc = "Avisos de tu racha semanal, tus puntos de confianza y tus insignias",
            groupKey = "com.eldraft.group.GAMIFICATION",
        ),
        GENERAL(
            channelId = "eldraft_general_v2",
            channelName = "General",
            channelDesc = "Otras novedades de elDraft",
            groupKey = "com.eldraft.group.GENERAL",
        ),
    }

    /**
     * Mapea el `type` del backend a su categoría y a un emoji que precede el
     * título. Un `type` desconocido cae en GENERAL sin emoji.
     */
    private fun decorate(type: String?): Pair<Category, String> = when (type) {
        "new_convocatory" -> Category.CONVOCATORIES to "⚽ "
        "convocatory_reminder" -> Category.CONVOCATORIES to "⏰ "
        "convocatory_cancelled" -> Category.CONVOCATORIES to "❌ "
        "new_postulation", "postulation_withdrawn" -> Category.POSTULATIONS to "🙋 "
        "postulation_approved" -> Category.POSTULATIONS to "✅ "
        // Un "Voy" del equipo entra aprobado y sustituye a new_postulation: va en
        // Postulaciones para que quien silenció Equipos no pierda los cambios de su nómina.
        "team_member_joined" -> Category.POSTULATIONS to "🙋 "
        "match_filled" -> Category.POSTULATIONS to "🎉 "
        "postulation_rejected" -> Category.POSTULATIONS to "📋 "
        // Se le cayó una postulación por choque de horario: es de las suyas, no general.
        "postulation_cancelled" -> Category.POSTULATIONS to "📋 "
        "team_invite" -> Category.TEAMS to "👥 "
        "team_priority", "team_window_opened" -> Category.TEAMS to "👥 "
        // Canal propio: se puede silenciar la racha sin perder los avisos de partidos.
        "streak_at_risk" -> Category.GAMIFICATION to "🔥 "
        // Insignia ganada (una sola push aunque sean varias): mismo canal que la racha.
        "badge_earned" -> Category.GAMIFICATION to "🏅 "
        // Ascenso o descenso de división al cerrar la semana: mismo canal.
        "league_promoted" -> Category.GAMIFICATION to "🏆 "
        "league_demoted" -> Category.GAMIFICATION to "📉 "
        else -> Category.GENERAL to ""
    }

    private fun soundUri(context: Context): Uri =
        Uri.parse("android.resource://${context.packageName}/${R.raw.notification_eldraft}")

    private fun soundAttributes(): AudioAttributes =
        AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

    /** Crea todos los canales (idempotente). Llamar al iniciar la app. */
    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java)
        val sound = soundUri(context)
        val attrs = soundAttributes()
        Category.entries.forEach { cat ->
            val channel = NotificationChannel(
                cat.channelId,
                cat.channelName,
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = cat.channelDesc
                setSound(sound, attrs)
            }
            manager.createNotificationChannel(channel)
        }
    }

    /** Compat: algunos llamadores antiguos usaban ensureChannel(). */
    fun ensureChannel(context: Context) = ensureChannels(context)

    /**
     * Devuelve el URI de deep link que corresponde al tipo de notificación.
     * El intent-filter en AndroidManifest.xml acepta el esquema "eldraft://".
     */
    private fun deepLinkUri(type: String?, extraId: String?): android.net.Uri? = when (type) {
        "new_postulation", "team_member_joined", "match_filled" ->
            extraId?.let { android.net.Uri.parse("eldraft://applicants/$it") }
                ?: android.net.Uri.parse("eldraft://tab/organizo")
        "postulation_approved", "postulation_rejected", "postulation_cancelled", "convocatory_cancelled" ->
            android.net.Uri.parse("eldraft://tab/juego")
        "new_convocatory", "convocatory_reminder" ->
            android.net.Uri.parse("eldraft://tab/buscar_cupo")
        // [extraId] es el teamId, pero el detalle del equipo solo lo ve un miembro
        // activo (el backend responde 404 a una invitación pendiente): se abre la
        // pestaña Invitaciones, donde se acepta.
        "team_invite" ->
            android.net.Uri.parse("eldraft://teams/invitations")
        "team_priority" ->
            android.net.Uri.parse("eldraft://tab/juego")
        "team_window_opened" ->
            android.net.Uri.parse("eldraft://tab/organizo")
        "streak_at_risk" ->
            android.net.Uri.parse("eldraft://season")
        "badge_earned" ->
            android.net.Uri.parse("eldraft://badges")
        "league_promoted", "league_demoted" ->
            android.net.Uri.parse("eldraft://league")
        else -> null
    }

    /**
     * Muestra una notificación local, eligiendo canal/emoji/grupo según [type].
     * Comprueba el permiso POST_NOTIFICATIONS (Android 13+) para no lanzar
     * SecurityException si no está concedido.
     * [extraId] es el ID de convocatoria cuando el backend lo incluye en el payload
     * (o el teamId en `team_invite`).
     */
    fun show(
        context: Context,
        title: String,
        body: String,
        type: String? = null,
        extraId: String? = null,
    ) {
        ensureChannels(context)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.POST_NOTIFICATIONS,
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val (category, emoji) = decorate(type)

        val deepLink = deepLinkUri(type, extraId)
        val intent = if (deepLink != null) {
            Intent(Intent.ACTION_VIEW, deepLink, context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
        } else {
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            System.currentTimeMillis().toInt(),
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val notification = NotificationCompat.Builder(context, category.channelId)
            .setSmallIcon(R.drawable.ic_stat_eldraft)
            .setColor(brandColor(context))
            .setLargeIcon(MascotLargeIcon.forPush(context, type))
            .setContentTitle(emoji + title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_SOCIAL)
            .setGroup(category.groupKey)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .setSound(soundUri(context))
            .build()

        val manager = NotificationManagerCompat.from(context)
        manager.notify(System.currentTimeMillis().toInt(), notification)

        // Resumen del grupo: agrupa varias notificaciones de la misma categoría
        // bajo un solo encabezado (Android 7+).
        val summary = NotificationCompat.Builder(context, category.channelId)
            .setSmallIcon(R.drawable.ic_stat_eldraft)
            .setColor(brandColor(context))
            .setGroup(category.groupKey)
            .setGroupSummary(true)
            .setAutoCancel(true)
            .build()
        manager.notify(category.groupKey.hashCode(), summary)
    }
}
