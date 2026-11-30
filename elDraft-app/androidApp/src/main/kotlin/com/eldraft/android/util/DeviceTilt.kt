package com.eldraft.android.util

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Inclinación del teléfono normalizada a -1..1 por eje, respecto de cómo lo tiene
 * agarrado el usuario: [x] = hacia los lados (roll), [y] = hacia adelante/atrás
 * (pitch). 1 equivale a [MAX_TILT_RAD] o más.
 */
@Immutable
data class Tilt(val x: Float, val y: Float) {
    companion object {
        val Zero = Tilt(0f, 0f)
    }
}

/**
 * Inclinación del teléfono para el Cromo, leída de `TYPE_GAME_ROTATION_VECTOR`
 * (giroscopio + acelerómetro, sin brújula: no salta cerca de metales).
 *
 * - Solo escucha con la pantalla en RESUMED: en segundo plano suelta el sensor y
 *   la carta vuelve al centro.
 * - Con las animaciones del sistema apagadas, o si el teléfono no tiene el sensor,
 *   queda quieta en [Tilt.Zero] y no registra nada.
 * - El "centro" es la postura del primer evento y se recentra despacio, así que
 *   cambiar de postura no deja la carta torcida.
 *
 * Devuelve un [State]: léelo dentro de `graphicsLayer {}` o de una fase de dibujo
 * para que cada evento del sensor no recomponga.
 */
@Composable
fun rememberDeviceTilt(enabled: Boolean = true): State<Tilt> {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val tilt = remember { mutableStateOf(Tilt.Zero) }

    LaunchedEffect(enabled, lifecycleOwner) {
        if (!enabled) {
            tilt.value = Tilt.Zero
            return@LaunchedEffect
        }
        val sensorManager = context.getSystemService(SensorManager::class.java) ?: return@LaunchedEffect
        val sensor = sensorManager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) ?: return@LaunchedEffect
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            // Se relee en cada RESUMED: pudo cambiarlo en Ajustes.
            if (!systemAnimationsEnabled(context)) {
                tilt.value = Tilt.Zero
                return@repeatOnLifecycle
            }
            try {
                listenTilt(sensorManager, sensor, tilt)
            } finally {
                tilt.value = Tilt.Zero
            }
        }
    }
    return tilt
}

/** Escucha el sensor hasta que se cancele la corrutina (sale de RESUMED). */
private suspend fun listenTilt(sensorManager: SensorManager, sensor: Sensor, tilt: MutableState<Tilt>) {
    val rotation = FloatArray(9)
    val orientation = FloatArray(3)
    var basePitch = Float.NaN
    var baseRoll = Float.NaN
    suspendCancellableCoroutine<Unit> { continuation ->
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                SensorManager.getRotationMatrixFromVector(rotation, event.values)
                SensorManager.getOrientation(rotation, orientation)
                val pitch = orientation[1]
                val roll = orientation[2]
                if (basePitch.isNaN()) {
                    basePitch = pitch
                    baseRoll = roll
                }
                val dPitch = angleDelta(pitch, basePitch)
                val dRoll = angleDelta(roll, baseRoll)
                // Recentrado lento hacia la postura actual.
                basePitch += dPitch * RECENTER
                baseRoll += dRoll * RECENTER
                val targetX = (dRoll / MAX_TILT_RAD).coerceIn(-1f, 1f)
                val targetY = (dPitch / MAX_TILT_RAD).coerceIn(-1f, 1f)
                val previous = tilt.value
                tilt.value = Tilt(
                    x = previous.x + (targetX - previous.x) * SMOOTHING,
                    y = previous.y + (targetY - previous.y) * SMOOTHING,
                )
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        sensorManager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
        continuation.invokeOnCancellation { sensorManager.unregisterListener(listener) }
    }
}

/** Diferencia de ángulos en -π..π (el roll da la vuelta en ±π). */
private fun angleDelta(a: Float, b: Float): Float {
    val d = a - b
    return atan2(sin(d), cos(d))
}

/** Inclinación (≈ 20°) que lleva la carta a su giro máximo. */
private const val MAX_TILT_RAD = 0.35f

/** Filtro paso bajo: cuánto se acerca la carta al sensor en cada evento. */
private const val SMOOTHING = 0.2f

/** Fracción del desvío que el centro absorbe en cada evento (recentrado lento). */
private const val RECENTER = 0.005f
