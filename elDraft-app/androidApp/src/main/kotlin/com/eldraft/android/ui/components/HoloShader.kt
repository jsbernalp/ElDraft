package com.eldraft.android.ui.components

import android.graphics.RuntimeShader
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import com.eldraft.android.ui.theme.HoloSpectrum
import com.eldraft.android.util.Tilt

/**
 * Brillo holográfico del Cromo de un Ídolo: un arcoíris en bandas diagonales que
 * se desplaza con la inclinación del teléfono ([tilt]) y una franja de luz blanca
 * que lo recorre.
 *
 * - Android 13+ (API 33): shader AGSL ([HOLO_AGSL]) con `RuntimeShader`. Los
 *   uniformes se actualizan en la fase de dibujo, así que el sensor no recompone.
 * - Antes (minSdk 26), o si el shader no compila en ese equipo: degradado en espejo
 *   de [HoloSpectrum] desplazado por la inclinación.
 *
 * [behind] = true lo pinta como fondo (el marco); false, encima del contenido con
 * [strength] como opacidad (el brillo sobre la carta).
 */
@Composable
fun Modifier.holographic(tilt: State<Tilt>, strength: Float, behind: Boolean): Modifier {
    val shader = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) rememberHoloShader() else null
    val brush = remember(shader) { shader?.let { ShaderBrush(it.shader) } }
    val draw: DrawScope.() -> Unit = {
        // Si hay shader es que es 13+; la comprobación de versión es para que lint lo vea.
        if (shader != null && brush != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            shader.drawWith(this, brush, tilt.value, strength)
        } else {
            drawHoloFallback(tilt.value, strength)
        }
    }
    return if (behind) {
        drawBehind(draw)
    } else {
        drawWithContent {
            drawContent()
            draw()
        }
    }
}

/** El shader compilado, o null si el equipo lo rechazó (se usa el degradado). */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun rememberHoloShader(): HoloShader? = remember {
    runCatching { HoloShader(RuntimeShader(HOLO_AGSL)) }
        .onFailure { Log.w("HoloShader", "AGSL no disponible, uso el degradado", it) }
        .getOrNull()
}

/** Envoltorio para no filtrar la API 33 a las firmas que corren en 26+. */
private class HoloShader(val shader: android.graphics.Shader) {
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun drawWith(scope: DrawScope, brush: ShaderBrush, tilt: Tilt, strength: Float) {
        val runtime = shader as RuntimeShader
        runtime.setFloatUniform("size", scope.size.width, scope.size.height)
        runtime.setFloatUniform("tilt", tilt.x, tilt.y)
        runtime.setFloatUniform("strength", strength)
        scope.drawRect(brush)
    }
}

private fun DrawScope.drawHoloFallback(tilt: Tilt, strength: Float) {
    val shift = Offset(tilt.x * size.width * 0.5f, tilt.y * size.height * 0.5f)
    drawRect(
        brush = Brush.linearGradient(
            colors = HoloSpectrum,
            start = shift,
            end = Offset(size.width * 0.6f, size.height * 0.6f) + shift,
            tileMode = TileMode.Mirror,
        ),
        alpha = strength,
    )
}

/**
 * AGSL del holográfico. `size` en px; `tilt` en -1..1 (ver [Tilt]); `strength`
 * 0..1 es la opacidad final. Devuelve color premultiplicado, como pide AGSL.
 */
private const val HOLO_AGSL = """
uniform float2 size;
uniform float2 tilt;
uniform float strength;

half4 main(float2 coord) {
    float2 uv = coord / size;
    float band = uv.x * 0.9 + uv.y * 0.55 + tilt.x * 0.6 - tilt.y * 0.4;
    float3 rainbow = 0.55 + 0.45 * cos(6.28318 * (float3(band) + float3(0.0, 0.33, 0.67)));
    float shine = 1.0 - smoothstep(0.0, 0.12, abs(fract(band * 1.3) - 0.5));
    float3 color = mix(rainbow, float3(1.0), shine * 0.6);
    float a = strength * (0.75 + 0.25 * shine);
    return half4(half3(color * a), half(a));
}
"""
