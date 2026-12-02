package com.eldraft.android.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import com.eldraft.domain.season.LeagueDivision

/**
 * Material de la insignia de una división de la Liga del barrio.
 *
 * Aquí sí son metales (bronce, plata, oro, platino, diamante), a propósito distintos
 * de los niveles del Cromo ([TierStyle]: Novato…Ídolo, con la paleta de la app): el
 * nivel es lo que eres como jugador; la división, dónde vas en la tabla de la semana.
 *
 * Fijos en el único tema de la app (siempre clara), igual que [TierStyle].
 */
@Immutable
data class DivisionStyle(
    /** Paradas del degradado del disco, de la luz (arriba a la izquierda) a la sombra. */
    val face: List<Color>,
    /** Canto del disco: el metal más oscuro. */
    val edge: Color,
    /** Escudo dibujado encima del disco. */
    val onFace: Color,
)

private val BronzeStyle = DivisionStyle(
    face = listOf(Color(0xFFE0A070), Color(0xFFC27A3E), Color(0xFF8D5524)),
    edge = Color(0xFF6B3F18),
    onFace = Color(0xFFFFF1E3),
)

private val SilverStyle = DivisionStyle(
    face = listOf(Color(0xFFF1F3F5), Color(0xFFC3C9CF), Color(0xFF8E959C)),
    edge = Color(0xFF6B7279),
    onFace = Color(0xFF3A4046),
)

private val GoldStyle = DivisionStyle(
    face = listOf(Color(0xFFFFE27A), Color(0xFFFFC21A), Color(0xFFD99A00)),
    edge = Color(0xFFA97300),
    onFace = Color(0xFF5C3B00),
)

private val PlatinumStyle = DivisionStyle(
    face = listOf(Color(0xFFE8F6F4), Color(0xFF9FD3CD), Color(0xFF5FA39C)),
    edge = Color(0xFF3F7C76),
    onFace = Color(0xFF123F3B),
)

private val DiamondStyle = DivisionStyle(
    face = listOf(Color(0xFFD9F3FF), Color(0xFF6EC6F5), Color(0xFF3A7BD5)),
    edge = Color(0xFF2556A3),
    onFace = Color(0xFFFFFFFF),
)

/** Material de la insignia para [division]. Ver [DivisionStyle]. */
fun ElDraftTheme.divisionStyle(division: LeagueDivision): DivisionStyle = when (division) {
    LeagueDivision.BRONZE -> BronzeStyle
    LeagueDivision.SILVER -> SilverStyle
    LeagueDivision.GOLD -> GoldStyle
    LeagueDivision.PLATINUM -> PlatinumStyle
    LeagueDivision.DIAMOND -> DiamondStyle
}
