package com.eldraft.android.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Roles de color semánticos que el [androidx.compose.material3.ColorScheme] de
 * Material no cubre. Los roles que SÍ existen en Material (primary, surface,
 * error, tertiary…) se siguen leyendo de `MaterialTheme.colorScheme` y NO se
 * duplican aquí.
 */
@Immutable
data class ElDraftColors(
    /** Verde de éxito: sección completada, asistencia registrada. */
    val success: Color,
    val onSuccess: Color,
    val successContainer: Color,
    /** Fondo a sangre del splash (igual a surface, pero explícito). */
    val splashBackground: Color,
    /** Gris acero del wordmark del splash. */
    val splashSteel: Color,
    /** Gris del tagline del splash. */
    val splashTagline: Color,
    /** Césped de la cancha de alineación: franja clara y franja oscura (alternan a lo hondo). */
    val pitchGrass: Color,
    val pitchGrassAlt: Color,
    /** Líneas de cal de la cancha (blanco con algo de transparencia sobre el césped). */
    val pitchLine: Color,
    /** Ficha de un puesto ya cubierto ("ya lo tengo") y su texto. El faltante usa `colorScheme.primary`. */
    val lineupTokenCovered: Color,
    val onLineupTokenCovered: Color,
    /** Relleno rojo de la acción destructiva confirmada (botón "peligro") y su contenido. */
    val danger: Color,
    val onDanger: Color,
    /**
     * Cantos de los botones (ver [ElDraftDepth]): el color de la cara oscurecido.
     * Uno por variante con relleno; el secundario es gris sobre cara blanca.
     */
    val edgePrimary: Color,
    val edgeSuccess: Color,
    val edgeDanger: Color,
    val edgeSecondary: Color,
    /**
     * Papelitos del confeti de las celebraciones (`Confetti`): naranja y rojo de
     * marca, verde de éxito, amarillo de tarjeta, azul acero y blanco. Se reparten
     * al azar, así que el orden no importa.
     */
    val confetti: List<Color>,
    /**
     * Llama de la racha semanal ("Tu temporada", chip del Perfil, resumen): el
     * naranja de la llama y su núcleo amarillo. Una semana jugada se pinta con
     * [streakFlame].
     */
    val streakFlame: Color,
    val streakFlameCore: Color,
    /**
     * Comodín de la racha (semana "congelada"): azul acero sobre su contenedor
     * hielo, y el texto que va encima del contenedor.
     */
    val freeze: Color,
    val freezeContainer: Color,
    val onFreezeContainer: Color,
    /**
     * Medallón de una insignia ganada (`BadgeMedallion`): disco dorado, su canto
     * y el ícono encima.
     */
    val badgeEarned: Color,
    val badgeEarnedEdge: Color,
    val onBadgeEarned: Color,
    /** Medallón de una insignia bloqueada: disco gris y su ícono apagado. */
    val badgeLocked: Color,
    val onBadgeLocked: Color,
    /**
     * Tarjetas de árbitro (capa 3c): el pictograma amarillo y el rojo, en el
     * Cromo, en postulantes y en la Disciplina de "Tu temporada".
     */
    val cardYellow: Color,
    val cardRed: Color,
)

/** Paleta clara de la app (modo claro siempre). */
fun defaultElDraftColors() = ElDraftColors(
    success = Color(0xFF1E9E5A),
    onSuccess = Color.White,
    successContainer = Color(0xFFE5F5EC),
    splashBackground = Color(0xFFFFFFFF),
    splashSteel = Color(0xFF1C1D20),
    splashTagline = Color(0xFF8A8B90),
    pitchGrass = Color(0xFF2F8A4C),
    pitchGrassAlt = Color(0xFF2A7D45),
    pitchLine = Color(0xD1FFFFFF),
    lineupTokenCovered = Color(0xFFF6F7F5),
    onLineupTokenCovered = Color(0xFF1C1D20),
    danger = Color(0xFFE53935),
    onDanger = Color.White,
    edgePrimary = Color(0xFFC5340A),
    edgeSuccess = Color(0xFF137043),
    edgeDanger = Color(0xFFA82421),
    edgeSecondary = Color(0xFFD0CCC2),
    confetti = listOf(
        Color(0xFFFF5722),
        Color(0xFFE53935),
        Color(0xFF1E9E5A),
        Color(0xFFFFC21A),
        Color(0xFF3A6EA5),
        Color(0xFFFFFFFF),
    ),
    streakFlame = Color(0xFFFF5722),
    streakFlameCore = Color(0xFFFFC928),
    freeze = Color(0xFF3A6EA5),
    freezeContainer = Color(0xFFDCE7F3),
    onFreezeContainer = Color(0xFF1B3A5C),
    badgeEarned = Color(0xFFFFC928),
    badgeEarnedEdge = Color(0xFFD99A00),
    onBadgeEarned = Color(0xFF5C3B00),
    badgeLocked = Color(0xFFE8E6E1),
    onBadgeLocked = Color(0xFFA3A19B),
    cardYellow = Color(0xFFFFC21A),
    cardRed = Color(0xFFD32F2F),
)

val LocalElDraftColors = staticCompositionLocalOf { defaultElDraftColors() }
