package com.eldraft.android.ui.feedback

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** La matriz interruptor × modo de timbre de [FeedbackPolicy]. */
class FeedbackPolicyTest {

    @Test
    fun encendido_y_timbre_normal_suena_y_vibra() {
        assertTrue(FeedbackPolicy.shouldPlaySound(soundsEnabled = true, ringer = RingerMode.NORMAL))
        assertTrue(FeedbackPolicy.shouldVibrate(soundsEnabled = true, ringer = RingerMode.NORMAL))
    }

    @Test
    fun encendido_y_modo_vibracion_vibra_sin_sonar() {
        assertFalse(FeedbackPolicy.shouldPlaySound(soundsEnabled = true, ringer = RingerMode.VIBRATE))
        assertTrue(FeedbackPolicy.shouldVibrate(soundsEnabled = true, ringer = RingerMode.VIBRATE))
    }

    @Test
    fun encendido_y_telefono_en_silencio_no_hace_nada() {
        assertFalse(FeedbackPolicy.shouldPlaySound(soundsEnabled = true, ringer = RingerMode.SILENT))
        assertFalse(FeedbackPolicy.shouldVibrate(soundsEnabled = true, ringer = RingerMode.SILENT))
    }

    @Test
    fun apagado_no_suena_ni_vibra_en_ningun_modo() {
        RingerMode.entries.forEach { ringer ->
            assertFalse(FeedbackPolicy.shouldPlaySound(soundsEnabled = false, ringer = ringer), "suena en $ringer")
            assertFalse(FeedbackPolicy.shouldVibrate(soundsEnabled = false, ringer = ringer), "vibra en $ringer")
        }
    }
}
