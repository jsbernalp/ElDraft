package com.eldraft.android.ui.feedback

/**
 * Modo de timbre del teléfono, propio de la app para que [FeedbackPolicy] sea
 * Kotlin puro y se pruebe en la JVM. [Feedback] lo traduce desde
 * `AudioManager.ringerMode`.
 */
enum class RingerMode { NORMAL, VIBRATE, SILENT }

/**
 * La regla de "¿suena? ¿vibra?" de los efectos de la app (botones, aprobado, QR…).
 *
 * | Interruptor | NORMAL          | VIBRATE      | SILENT |
 * |-------------|-----------------|--------------|--------|
 * | encendido   | suena y vibra   | solo vibra   | nada   |
 * | apagado     | nada            | nada         | nada   |
 *
 * El teléfono en silencio total manda sobre la app: quien lo silenció no quiere
 * ni sonido ni zumbido, aunque el interruptor de la app esté encendido.
 */
object FeedbackPolicy {

    fun shouldPlaySound(soundsEnabled: Boolean, ringer: RingerMode): Boolean =
        soundsEnabled && ringer == RingerMode.NORMAL

    fun shouldVibrate(soundsEnabled: Boolean, ringer: RingerMode): Boolean =
        soundsEnabled && ringer != RingerMode.SILENT
}
