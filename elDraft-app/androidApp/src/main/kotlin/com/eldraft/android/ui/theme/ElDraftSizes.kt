package com.eldraft.android.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Tamaños de ícono de la app. Unifican los `Modifier.size(N.dp)` que se aplicaban
 * a íconos por toda la UI. Las dimensiones one-off de componente (avatares,
 * alturas de mapa/QR, badges) NO viven aquí: se dejan como literal en su archivo.
 */
@Immutable
data class ElDraftSizes(
    /** Ícono diminuto (chips de metadatos compactos). */
    val iconXs: Dp = 12.dp,
    /** Ícono pequeño (metadatos de card). */
    val iconSm: Dp = 16.dp,
    /** Ícono mediano (acciones, banners). El más común. */
    val iconMd: Dp = 18.dp,
    /** Ícono grande (botones destacados, headers). */
    val iconLg: Dp = 20.dp,
    /** Ícono grande de estado (permiso de ubicación, visor de QR). */
    val iconXl: Dp = 56.dp,
    /** Avatar circular estándar (cards de personas). */
    val avatar: Dp = 44.dp,
    /** Avatar mediano (edición de perfil). */
    val avatarMd: Dp = 64.dp,
    /** Avatar grande (cabecera del Cromo). */
    val avatarLg: Dp = 88.dp,
    /**
     * Alto del pill de la barra de pestañas flotante (`FloatingTabBar`). Vive
     * aquí y no en el componente porque las cuatro pestañas lo necesitan para
     * calcular su padding inferior: con la barra flotando sobre el contenido,
     * un valor por pantalla se desincroniza al primer ajuste de diseño.
     */
    val tabBarHeight: Dp = 64.dp,
    /** Grosor de línea de spinners e indicadores de progreso. */
    val stroke: Dp = 2.dp,
    /** Borde fino (outlines de campos en estado de error). */
    val borderHairline: Dp = 1.dp,
    /**
     * Área táctil mínima de un elemento interactivo (48dp, la de Material). Se usa
     * cuando lo visible es más chico, p. ej. las fichas del fondo de la cancha.
     */
    val minTouchTarget: Dp = 48.dp,
    /** Diámetro del botón redondo (`ElDraftButtonVariant.Round`). */
    val buttonRound: Dp = 54.dp,
    /** Borde del botón secundario: más grueso que el hairline para que se lea como botón. */
    val borderStrong: Dp = 2.dp,
    /** Mascota chica (dentro de una hoja o una fila). */
    val mascotSm: Dp = 56.dp,
    /** Mascota mediana (estados vacíos, revisión de la convocatoria). */
    val mascotMd: Dp = 112.dp,
    /** Mascota grande (protagonista de la pantalla). */
    val mascotLg: Dp = 160.dp,
    /** Medallón de insignia chico (franja del Cromo, bloque del resumen). */
    val badgeSm: Dp = 36.dp,
    /** Medallón de insignia en la rejilla de Insignias. */
    val badge: Dp = 64.dp,
    /** Medallón de insignia grande (hoja de detalle). */
    val badgeLg: Dp = 96.dp,
    /** Alto del pictograma de tarjeta en el conteo (Cromo, postulantes). El ancho sale de su proporción. */
    val cardPictogramSm: Dp = 16.dp,
    /** Alto del pictograma de tarjeta en la fila de la Disciplina. */
    val cardPictogram: Dp = 28.dp,
    /** Grosor de las barras de progreso (cromo, retos, insignias, tarjetas). */
    val progressBar: Dp = 7.dp,
)

val LocalElDraftSizes = staticCompositionLocalOf { ElDraftSizes() }
