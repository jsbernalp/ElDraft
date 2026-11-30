package com.eldraft.android.ui.components

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.eldraft.android.ui.theme.ElDraftTheme
import com.eldraft.domain.mascot.MascotFrame
import com.eldraft.domain.mascot.MascotGesture
import com.eldraft.domain.mascot.MascotMoment
import com.eldraft.domain.mascot.MascotSheet
import com.eldraft.domain.mascot.MascotTimeline
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** La mascota con el gesto que corresponde a [moment]. */
@Composable
fun MascotView(
    moment: MascotMoment,
    modifier: Modifier = Modifier,
    size: Dp = ElDraftTheme.size.mascotMd,
) = MascotView(gesture = moment.gesture, modifier = modifier, size = size)

/**
 * La mascota animada: la cara del logo, recortada en círculo sobre el fondo naranja
 * de su hoja.
 *
 * Qué cuadro se pinta lo decide [MascotTimeline] (shared, igual que en iOS): entrada,
 * bucle, visitas y, al cambiar [gesture], vuelta a la cara base con fundido y
 * rebote. Esta vista solo pone el reloj y pinta:
 *
 * - Las hojas se decodifican fuera del hilo principal ([MascotSheets]); mientras
 *   carga la primera, el hueco queda vacío con su tamaño reservado.
 * - El bucle duerme `millisUntilNextFrame` entre cuadros y solo corre con la
 *   pantalla en RESUMED: en segundo plano no gasta batería, y al volver sigue donde
 *   iba (la línea de tiempo descuenta la pausa).
 * - Con las animaciones del sistema apagadas (escala 0, "quitar animaciones") se
 *   queda en el cuadro fijo del gesto ([MascotGesture.stillFrame]).
 * - El círculo es el cuadro de 300 px entero inscrito: no se recorta más por
 *   arriba porque la cabeza llega casi al borde.
 *
 * TalkBack la anuncia como imagen con `mascot_cd_<key>`.
 */
@Composable
fun MascotView(
    gesture: MascotGesture,
    modifier: Modifier = Modifier,
    size: Dp = ElDraftTheme.size.mascotMd,
) {
    val context = LocalContext.current
    val resources = context.resources
    val inPreview = LocalInspectionMode.current
    val description = stringResource(gesture.contentDescriptionRes())
    val shape = ElDraftTheme.shape.pill

    // Las previews no corren efectos: se decodifica en línea y se pinta el cuadro fijo.
    if (inPreview) {
        val sheet = remember(gesture) { MascotSheets.decode(resources, gesture) }
        Canvas(modifier.size(size).graphicsLayer { this.shape = shape; clip = true }) {
            sheet?.let { drawFrame(it, gesture.stillFrame, alpha = 1f) }
        }
        return
    }

    val timeline = remember { MascotTimeline() }
    // Hojas que esta vista está pintando: la del gesto y, durante el fundido, la del anterior.
    val sheets = remember {
        mutableStateMapOf<MascotGesture, ImageBitmap>().apply {
            MascotSheets.cached(gesture)?.let { put(gesture, it) }
        }
    }
    var frame by remember { mutableStateOf<MascotFrame?>(null) }
    val lifecycleOwner = LocalLifecycleOwner.current

    LaunchedEffect(gesture, lifecycleOwner) {
        // Si la hoja no se pudo decodificar (ya quedó en el log), la mascota no se
        // pinta y la pantalla sigue.
        sheets[gesture] = MascotSheets.load(resources, gesture) ?: return@LaunchedEffect
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            // "Reducir movimiento": con la escala de animaciones del sistema en 0,
            // cuadro fijo. Se relee en cada RESUMED: pudo cambiarlo en Ajustes.
            if (!animationsEnabled(context)) {
                frame = MascotFrame(gesture, gesture.stillFrame)
                sheets.keys.retainAll(setOf(gesture))
                return@repeatOnLifecycle
            }
            // Mismo gesto al volver de segundo plano: no reinicia, sigue donde iba.
            timeline.show(gesture, SystemClock.uptimeMillis())
            while (true) {
                val now = SystemClock.uptimeMillis()
                val next = timeline.frameAt(now)
                frame = next
                if (next != null) {
                    val inUse = setOfNotNull(gesture, next.gesture, next.blendFrom)
                    if (sheets.keys.any { it !in inUse }) sheets.keys.retainAll(inUse)
                }
                delay(timeline.millisUntilNextFrame(now))
            }
        }
    }

    Canvas(
        modifier
            .size(size)
            .semantics {
                contentDescription = description
                role = Role.Image
            }
            .graphicsLayer {
                // Rebote del cambio de gesto; el recorte va dentro de la escala.
                val scale = frame?.scale ?: 1f
                scaleX = scale
                scaleY = scale
                this.shape = shape
                clip = true
            },
    ) {
        val current = frame ?: return@Canvas
        sheets[current.gesture]?.let { drawFrame(it, current.frame, alpha = 1f) }
        val from = current.blendFrom ?: return@Canvas
        sheets[from]?.let { drawFrame(it, MascotSheet.BASE_FRAME, alpha = current.overlayAlpha) }
    }
}

private fun animationsEnabled(context: Context): Boolean =
    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f

/** Pinta el cuadro [frame] de la hoja ocupando todo el lienzo. */
private fun DrawScope.drawFrame(sheet: ImageBitmap, frame: Int, alpha: Float) {
    drawImage(
        image = sheet,
        srcOffset = IntOffset(MascotSheet.offsetX(frame), MascotSheet.offsetY(frame)),
        srcSize = IntSize(MascotSheet.FRAME_PX, MascotSheet.FRAME_PX),
        dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
        alpha = alpha,
        filterQuality = FilterQuality.Medium,
    )
}

@Preview(showBackground = true)
@Composable
private fun MascotViewPreview() {
    ElDraftTheme {
        Row(
            modifier = Modifier.padding(ElDraftTheme.spacing.lg),
            horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.md),
        ) {
            MascotView(MascotGesture.PARPADEO, size = ElDraftTheme.size.mascotSm)
            MascotView(MascotGesture.TRANQUILO)
            MascotView(MascotGesture.TRISTE, size = ElDraftTheme.size.mascotLg)
        }
    }
}
