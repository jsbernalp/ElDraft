package com.eldraft.android.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.eldraft.android.ui.theme.ElDraftTheme
import com.eldraft.android.ui.theme.HOLO_SHEEN_STRENGTH
import com.eldraft.android.ui.theme.tierStyle
import com.eldraft.android.util.Tilt
import com.eldraft.android.util.rememberDeviceTilt
import com.eldraft.domain.profile.CromoTier

/**
 * Marco del Cromo según su nivel ([CromoTier]): un canto de color alrededor de la
 * carta y la etiqueta del nivel arriba a la izquierda (la esquina derecha es de los
 * partidos jugados).
 *
 * - La carta se inclina con el teléfono ([rememberDeviceTilt]); quieta con las
 *   animaciones del sistema apagadas o en segundo plano.
 * - Ídolo: marco holográfico y un brillo suave sobre la carta que se mueve con la
 *   inclinación ([holographic]). Los demás niveles, degradado fijo (`ui/theme/ElDraftTiers`).
 * - [content] se dibuja dentro del marco; usa [innerShape] para que sus esquinas
 *   casen con las del canto.
 */
@Composable
fun CromoFrame(
    tier: CromoTier,
    modifier: Modifier = Modifier,
    content: @Composable (innerShape: Shape) -> Unit,
) {
    val tilt = rememberDeviceTilt()
    CromoFrameLayout(tier = tier, tilt = tilt, modifier = modifier, content = content)
}

@Composable
private fun CromoFrameLayout(
    tier: CromoTier,
    tilt: State<Tilt>,
    modifier: Modifier = Modifier,
    content: @Composable (innerShape: Shape) -> Unit,
) {
    val style = ElDraftTheme.tierStyle(tier)
    val outerShape = ElDraftTheme.shape.lg
    // El canto mide la diferencia entre lg (20) y md (16): así las esquinas casan.
    val innerShape = ElDraftTheme.shape.md
    val frameWidth = 4.dp
    val elevation = ElDraftTheme.elevation.cardRaised

    Box(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                val t = tilt.value
                rotationY = t.x * MAX_TILT_DEGREES
                rotationX = -t.y * MAX_TILT_DEGREES
                // Perspectiva suave: sin esto el giro se ve como un aplastado.
                cameraDistance = CAMERA_DISTANCE * density
                shadowElevation = elevation.toPx()
                shape = outerShape
                clip = true
            }
            .then(
                if (style.holographic) {
                    Modifier.holographic(tilt, strength = 1f, behind = true)
                } else {
                    Modifier.background(Brush.linearGradient(style.frame), outerShape)
                },
            )
            .padding(frameWidth),
    ) {
        Box(
            if (style.holographic) Modifier.holographic(tilt, strength = HOLO_SHEEN_STRENGTH, behind = false)
            else Modifier,
        ) {
            content(innerShape)
        }
        TierBadge(
            tier = tier,
            modifier = Modifier
                .align(Alignment.TopStart)
                // Alineada con el badge de partidos de la cabecera (padding lg × lg2).
                .padding(start = ElDraftTheme.spacing.lg, top = ElDraftTheme.spacing.lg2),
        )
    }
}

/** Etiqueta con el nombre del nivel ("Titular", "Ídolo"…). */
@Composable
fun TierBadge(tier: CromoTier, modifier: Modifier = Modifier) {
    val style = ElDraftTheme.tierStyle(tier)
    Surface(color = style.badge, shape = ElDraftTheme.shape.pill, modifier = modifier) {
        Text(
            stringResource(tier.labelRes()),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = style.onBadge,
            modifier = Modifier.padding(horizontal = ElDraftTheme.spacing.md2, vertical = ElDraftTheme.spacing.xs),
        )
    }
}

/** Giro máximo de la carta a inclinación plena. */
private const val MAX_TILT_DEGREES = 8f

/** Distancia de cámara del `graphicsLayer`, en múltiplos de la densidad. */
private const val CAMERA_DISTANCE = 16f

@Preview(showBackground = true, widthDp = 360)
@Composable
private fun CromoFramePreview() {
    ElDraftTheme {
        Column(Modifier.padding(ElDraftTheme.spacing.lg)) {
            CromoTier.entries.forEach { tier ->
                CromoFrameLayout(tier = tier, tilt = remember { mutableStateOf(Tilt(0.4f, -0.2f)) }) { shape ->
                    Box(
                        Modifier
                            .fillMaxWidth()
                            // Alto de la carta de muestra en la preview (one-off).
                            .height(96.dp)
                            .background(MaterialTheme.colorScheme.primary, shape),
                    )
                }
                Box(Modifier.height(ElDraftTheme.spacing.lg))
            }
        }
    }
}
