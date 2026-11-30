package com.eldraft.android.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import com.eldraft.domain.profile.CromoTier

/**
 * Material del marco del Cromo según el nivel ([CromoTier]).
 *
 * Deliberadamente no son metales (bronce/plata/oro): los niveles se llaman Novato,
 * Titular, Crack e Ídolo, y el marco cuenta esa historia con la paleta de la app —
 * gris de banca, naranja de la camiseta, fuego del crack— hasta el holográfico del
 * Ídolo, que es el único que brilla con la inclinación del teléfono.
 *
 * La banda de la cabecera sigue siendo el naranja de marca en todos los niveles:
 * el nivel vive en el marco y en la etiqueta, no en la identidad de la app.
 *
 * Fijos en el único tema de la app (siempre clara): no pasan por un
 * `CompositionLocal`, igual que la forma de `TierColors` en la rama del OVR.
 */
@Immutable
data class TierStyle(
    /** Paradas del degradado del marco, de la luz (arriba a la izquierda) a la sombra. */
    val frame: List<Color>,
    /** Fondo de la etiqueta del nivel y su texto. */
    val badge: Color,
    val onBadge: Color,
    /** True en Ídolo: el marco es el shader holográfico en vez de [frame]. */
    val holographic: Boolean = false,
)

private val NovatoStyle = TierStyle(
    frame = listOf(Color(0xFFF2F1EC), Color(0xFFD9D7D0), Color(0xFFB9B6AD)),
    badge = Color(0xFFF2F1EC),
    onBadge = Color(0xFF5F5F5F),
)

private val TitularStyle = TierStyle(
    frame = listOf(Color(0xFFFF8A50), Color(0xFFFF5722), Color(0xFFC5340A)),
    badge = Color(0xFFFFEDE6),
    onBadge = Color(0xFFC5340A),
)

private val CrackStyle = TierStyle(
    frame = listOf(Color(0xFFFFC21A), Color(0xFFFF5722), Color(0xFFB71C1C)),
    badge = Color(0xFFB71C1C),
    onBadge = Color.White,
)

private val IdoloStyle = TierStyle(
    // Respaldo si el shader no está disponible: el mismo espectro de [HoloSpectrum].
    frame = listOf(Color(0xFF7CF7FF), Color(0xFFB388FF), Color(0xFFFF80AB), Color(0xFFFFE57F)),
    badge = Color(0xFF1C1D20),
    onBadge = Color.White,
    holographic = true,
)

/** Material del marco para [tier]. Ver [TierStyle]. */
fun ElDraftTheme.tierStyle(tier: CromoTier): TierStyle = when (tier) {
    CromoTier.NOVATO -> NovatoStyle
    CromoTier.TITULAR -> TitularStyle
    CromoTier.CRACK -> CrackStyle
    CromoTier.IDOLO -> IdoloStyle
}

/**
 * Espectro del holográfico en dispositivos sin AGSL (Android < 13): un degradado en
 * espejo que se desplaza con la inclinación. En 13+ lo pinta el shader.
 */
val HoloSpectrum: List<Color> = listOf(
    Color(0xFF7CF7FF),
    Color(0xFFB388FF),
    Color(0xFFFF80AB),
    Color(0xFFFFE57F),
    Color(0xFF7CF7FF),
)

/** Intensidad del brillo holográfico sobre la carta (el marco va a intensidad plena). */
const val HOLO_SHEEN_STRENGTH: Float = 0.16f
