package com.eldraft.android.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Profundidad "2.5D" de los elementos que se pueden tocar (botones con canto). El
 * canto es una franja del color de la cara oscurecido que asoma debajo; al presionar,
 * la cara baja [pressedOffset] y lo tapa. Los colores del canto viven en
 * [ElDraftColors] (`edgePrimary`, `edgeSuccess`, `edgeDanger`, `edgeSecondary`).
 */
@Immutable
data class ElDraftDepth(
    /** Grosor del canto bajo la cara de un botón. */
    val edge: Dp = 4.dp,
    /** Cuánto baja la cara al presionar. Igual al canto: se hunde del todo. */
    val pressedOffset: Dp = 4.dp,
    /** Duración del hundimiento, en milisegundos. Corto para que se sienta inmediato. */
    val pressMillis: Int = 70,
    /** Alto de la franja de brillo en la parte alta de una cara con relleno. */
    val shineHeight: Dp = 4.dp,
)

val LocalElDraftDepth = staticCompositionLocalOf { ElDraftDepth() }
