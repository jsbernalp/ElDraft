package com.eldraft.android.ui.components

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import com.eldraft.android.R
import com.eldraft.android.ui.theme.ElDraftTheme
import com.eldraft.domain.season.PointReason

/** Rótulo de un motivo de puntos. Deportividad reutiliza la etiqueta del Cromo. */
@StringRes
fun PointReason.labelRes(): Int = when (this) {
    PointReason.ATTENDANCE -> R.string.points_reason_attendance
    PointReason.EARLY_ARRIVAL -> R.string.points_reason_early_arrival
    PointReason.ORGANIZED -> R.string.points_reason_organized
    PointReason.SPORTSMANSHIP -> R.string.cromo_metric_sportsmanship
    PointReason.QUEST -> R.string.points_reason_quest
    PointReason.UNKNOWN -> R.string.points_reason_unknown
}

private fun PointReason.icon(): ImageVector = when (this) {
    PointReason.ATTENDANCE -> Icons.Filled.CheckCircle
    PointReason.EARLY_ARRIVAL -> Icons.Filled.Schedule
    PointReason.ORGANIZED -> Icons.Filled.SportsSoccer
    PointReason.SPORTSMANSHIP -> MetricIcons.Sportsmanship
    PointReason.QUEST -> Icons.Filled.Flag
    PointReason.UNKNOWN -> Icons.Filled.Star
}

@Composable
private fun PointReason.tint(): Color = when (this) {
    PointReason.ATTENDANCE -> ElDraftTheme.colors.success
    PointReason.EARLY_ARRIVAL, PointReason.ORGANIZED, PointReason.QUEST -> MaterialTheme.colorScheme.primary
    PointReason.SPORTSMANSHIP, PointReason.UNKNOWN -> MaterialTheme.colorScheme.tertiary
}

/**
 * Una línea de puntos: ícono del motivo en su pastilla, rótulo, detalle opcional
 * ([caption], p. ej. "Fútbol 7 · sáb 28 nov") y "+N" a la derecha. Compartida por
 * el resumen del partido y "Tu temporada".
 */
@Composable
fun PointLineRow(
    reason: PointReason,
    points: Int,
    modifier: Modifier = Modifier,
    caption: String? = null,
) {
    val tint = reason.tint()
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.md),
    ) {
        Box(
            modifier = Modifier
                .size(ElDraftTheme.size.avatar)
                .clip(ElDraftTheme.shape.sm)
                .background(tint.copy(alpha = ElDraftTheme.alpha.containerSoft)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(reason.icon(), contentDescription = null, tint = tint, modifier = Modifier.size(ElDraftTheme.size.iconLg))
        }
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(reason.labelRes()),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            caption?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.textSecondary),
                )
            }
        }
        Text(
            stringResource(R.string.points_value, points),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}
