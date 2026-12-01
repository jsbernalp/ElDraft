package com.eldraft.android.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import com.eldraft.android.R
import com.eldraft.android.ui.theme.ElDraftTheme
import com.eldraft.domain.season.StreakStatus
import com.eldraft.domain.season.StreakView

/** Silueta de la llama (la del prototipo), en una caja de 62 × 72. */
private const val FLAME_W = 62f
private const val FLAME_H = 72f
private const val FLAME_OUTER =
    "M31 3c4 12 22 20 22 41a22 22 0 0 1-44 0c0-10 6-15 8-22 3 5 6 7 8 7-1-9 2-18 6-26z"
private const val FLAME_INNER =
    "M31 34c2 6 11 10 11 19a11 11 0 0 1-22 0c0-5 3-8 4-11 2 2 3 3 4 3 0-4 1-8 3-11z"

/** Proporción ancho / alto de la llama, para que quien la usa fije solo el alto. */
const val STREAK_FLAME_ASPECT = FLAME_W / FLAME_H

/**
 * La llama de la racha. [lit]: encendida (naranja con núcleo amarillo) si ya jugó
 * esta semana; apagada (gris) si todavía no. Es decorativa: quien la usa pone el
 * texto o la descripción de accesibilidad.
 */
@Composable
fun StreakFlame(lit: Boolean, modifier: Modifier = Modifier) {
    val outer = remember { PathParser().parsePathString(FLAME_OUTER).toPath() }
    val inner = remember { PathParser().parsePathString(FLAME_INNER).toPath() }
    val colors = ElDraftTheme.colors
    val outerColor = if (lit) colors.streakFlame else MaterialTheme.colorScheme.outline
    val innerColor = if (lit) colors.streakFlameCore else MaterialTheme.colorScheme.surfaceVariant
    val edge = if (lit) colors.edgePrimary else colors.edgeSecondary
    Canvas(modifier.aspectRatio(STREAK_FLAME_ASPECT)) {
        scale(size.width / FLAME_W, size.height / FLAME_H, pivot = Offset.Zero) {
            drawPath(outer, outerColor)
            // Grosor del contorno en unidades de la caja de 62 × 72 (escala con la llama).
            drawPath(outer, edge, style = Stroke(width = 2.5f))
            drawPath(inner, innerColor)
        }
    }
}

/**
 * Qué decirle al jugador sobre su racha según el estado de la semana. Lo comparten
 * "Tu temporada" y el resumen del partido.
 */
@Composable
fun streakMessage(streak: StreakView): String = when (streak.status) {
    StreakStatus.SECURED -> stringResource(R.string.streak_msg_secured)
    StreakStatus.AT_RISK_COVERED -> stringResource(R.string.streak_msg_at_risk_covered)
    StreakStatus.AT_RISK -> pluralStringResource(R.plurals.streak_msg_at_risk, streak.streak, streak.streak)
    StreakStatus.START -> stringResource(R.string.streak_msg_start)
}

/**
 * Chip de racha sobre el Cromo del Perfil: abre "Tu temporada". La llama se
 * enciende si ya jugó esta semana; con la racha en peligro y sin comodín avisa
 * "¡En peligro!". Sin racha invita a arrancarla.
 */
@Composable
fun StreakChip(
    streak: StreakView,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val flameCd = stringResource(
        if (streak.thisWeekPlayed) R.string.streak_chip_flame_lit_cd else R.string.streak_chip_flame_off_cd,
    )
    Row(
        modifier = modifier
            .shadow(ElDraftTheme.elevation.card, ElDraftTheme.shape.pill)
            .clip(ElDraftTheme.shape.pill)
            .background(MaterialTheme.colorScheme.surface)
            .clickable(onClickLabel = stringResource(R.string.streak_chip_open), onClick = onClick)
            .semantics(mergeDescendants = true) {}
            .padding(horizontal = ElDraftTheme.spacing.md, vertical = ElDraftTheme.spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.sm),
    ) {
        StreakFlame(
            lit = streak.thisWeekPlayed,
            modifier = Modifier
                .height(ElDraftTheme.size.iconLg)
                .semantics { contentDescription = flameCd },
        )
        Text(
            if (streak.streak > 0) {
                pluralStringResource(R.plurals.streak_chip_weeks, streak.streak, streak.streak)
            } else {
                stringResource(R.string.streak_chip_start)
            },
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (streak.status == StreakStatus.AT_RISK) {
            Text(
                stringResource(R.string.streak_chip_at_risk),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.error,
            )
        }
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.icon),
            modifier = Modifier.size(ElDraftTheme.size.iconMd),
        )
    }
}

@Preview
@Composable
private fun StreakChipPreview() {
    ElDraftTheme {
        StreakChip(
            streak = StreakView(
                streak = 5,
                best = 7,
                freezes = 0,
                maxFreezes = 2,
                thisWeekPlayed = false,
                status = StreakStatus.AT_RISK,
                playsToNextFreeze = 3,
                daysLeft = 3,
            ),
            onClick = {},
        )
    }
}
