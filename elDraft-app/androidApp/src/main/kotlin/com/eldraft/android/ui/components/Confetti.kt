package com.eldraft.android.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.dp
import com.eldraft.android.ui.theme.ElDraftTheme
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Lluvia de papelitos de una celebración: caen desde arriba con gravedad, se mecen
 * de lado, giran y "voltean" (el ancho late con un coseno, como un papel que da la
 * vuelta). Dura [durationMillis] y se desvanece al final; no se repite.
 *
 * Solo dibuja: no consume toques, así que se puede poner encima de botones. Quien
 * lo usa decide si mostrarlo (con las animaciones del sistema apagadas no se pinta,
 * ver [com.eldraft.android.util.systemAnimationsEnabled]).
 *
 * El tiempo se lee en la fase de dibujo: cada cuadro solo invalida el Canvas, no
 * recompone.
 */
@Composable
fun Confetti(
    modifier: Modifier = Modifier,
    pieceCount: Int = 90,
    durationMillis: Int = 3200,
    seed: Int = 7,
    colors: List<Color> = ElDraftTheme.colors.confetti,
) {
    val pieces = remember(pieceCount, seed) {
        val random = Random(seed)
        List(pieceCount) { ConfettiPiece.random(random) }
    }
    val inPreview = LocalInspectionMode.current
    val totalSeconds = durationMillis / 1000f
    // En la preview no corren efectos: un instante fijo con la lluvia a media caída.
    var elapsed by remember { mutableFloatStateOf(if (inPreview) PREVIEW_SECONDS else 0f) }

    LaunchedEffect(Unit) {
        if (inPreview) return@LaunchedEffect
        val start = withFrameNanos { it }
        while (elapsed < totalSeconds) {
            withFrameNanos { now -> elapsed = (now - start) / 1_000_000_000f }
        }
    }

    Canvas(modifier.fillMaxSize()) {
        val t = elapsed
        if (t >= totalSeconds || colors.isEmpty()) return@Canvas
        val fade = ((totalSeconds - t) / FADE_SECONDS).coerceIn(0f, 1f)
        // Medidas del papelito en px (dibujo de Canvas, one-off).
        val baseWidth = 9.dp.toPx()
        val baseHeight = 5.dp.toPx()
        pieces.forEach { p ->
            val pt = t - p.delay
            if (pt < 0f) return@forEach
            val x = (p.x0 + p.swayAmp * sin(2f * PI.toFloat() * p.swayHz * pt + p.phase)) * size.width
            val y = (p.y0 + p.vy * pt + 0.5f * GRAVITY * pt * pt) * size.height
            if (y > size.height + baseWidth) return@forEach
            val color = colors[p.colorIndex % colors.size]
            val w = baseWidth * p.scale * (FLIP_MIN + (1f - FLIP_MIN) * abs(cos(p.flipHz * pt + p.phase)))
            val h = baseHeight * p.scale
            withTransform({ rotate(p.rotation + p.spin * pt, pivot = Offset(x, y)) }) {
                if (p.round) {
                    drawCircle(color, radius = h * 0.7f, center = Offset(x, y), alpha = fade)
                } else {
                    drawRect(color, topLeft = Offset(x - w / 2f, y - h / 2f), size = Size(w, h), alpha = fade)
                }
            }
        }
    }
}

/**
 * Un papelito. Posiciones y velocidades en fracciones del lienzo (alto o ancho por
 * segundo) para que la lluvia se vea igual en cualquier pantalla.
 */
private class ConfettiPiece(
    val x0: Float,
    val y0: Float,
    val delay: Float,
    val vy: Float,
    val swayAmp: Float,
    val swayHz: Float,
    val phase: Float,
    val rotation: Float,
    val spin: Float,
    val flipHz: Float,
    val scale: Float,
    val round: Boolean,
    val colorIndex: Int,
) {
    companion object {
        fun random(r: Random) = ConfettiPiece(
            x0 = r.nextFloat(),
            y0 = -0.05f - r.nextFloat() * 0.25f,
            delay = r.nextFloat() * 0.6f,
            vy = 0.05f + r.nextFloat() * 0.15f,
            swayAmp = 0.01f + r.nextFloat() * 0.04f,
            swayHz = 0.5f + r.nextFloat() * 1.2f,
            phase = r.nextFloat() * 2f * PI.toFloat(),
            rotation = r.nextFloat() * 360f,
            spin = -300f + r.nextFloat() * 600f,
            flipHz = 3f + r.nextFloat() * 6f,
            scale = 0.7f + r.nextFloat() * 0.6f,
            round = r.nextFloat() < 0.25f,
            colorIndex = r.nextInt(0, 64),
        )
    }
}

/** Gravedad en altos de pantalla por segundo². */
private const val GRAVITY = 0.22f

/** Segundos finales en los que la lluvia se desvanece. */
private const val FADE_SECONDS = 0.7f

/** Ancho mínimo relativo al "voltear": nunca queda en una línea invisible. */
private const val FLIP_MIN = 0.15f

private const val PREVIEW_SECONDS = 1.2f
