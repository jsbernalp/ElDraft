package com.eldraft.android.util

import android.content.Context
import android.provider.Settings

/**
 * False si el usuario apagó las animaciones del sistema ("Quitar animaciones" o la
 * escala del animador en 0). Con eso apagado la mascota se queda en su cuadro fijo,
 * las celebraciones no tiran confeti y el Cromo no se inclina.
 *
 * Se lee cada vez (no se cachea): el usuario puede cambiarlo en Ajustes con la app
 * abierta, así que quien lo usa lo relee al volver a RESUMED o al mostrarse.
 */
fun systemAnimationsEnabled(context: Context): Boolean =
    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
