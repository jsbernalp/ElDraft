package com.eldraft.android.ui.rules

import androidx.compose.runtime.compositionLocalOf
import com.eldraft.domain.rules.GameRules

/**
 * Reglas de juego vigentes, provistas desde la raíz ([com.eldraft.android.ui.ElDraftApp]).
 * Es `compositionLocalOf` (no static) porque cambian en caliente: al llegar las del
 * backend recomponen solo quienes las leen. Fuera del proveedor (previews) son las
 * de producción.
 *
 * Las pantallas pasan `LocalGameRules.current` a la sobrecarga con `rules` de
 * `MatchTiming`, `ScheduleDefaults` y `TeamWindow` (y lo incluyen en las claves de
 * `remember`/`produceState`), nunca a la de firma vieja: esa lee el estado global y
 * no recompone cuando cambia.
 */
val LocalGameRules = compositionLocalOf { GameRules.PRODUCTION }
