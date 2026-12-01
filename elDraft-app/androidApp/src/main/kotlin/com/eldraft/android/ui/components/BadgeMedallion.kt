package com.eldraft.android.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import com.eldraft.android.ui.theme.ElDraftTheme
import com.eldraft.domain.season.BadgeKey

/**
 * Medallón de una insignia: el ícono de [key] en un disco dorado con canto si está
 * [earned], o gris apagado si sigue bloqueada. Es decorativo: quien lo usa pone el
 * nombre o la descripción de accesibilidad.
 */
@Composable
fun BadgeMedallion(
    key: BadgeKey,
    earned: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = ElDraftTheme.size.badge,
) = BadgeMedallion(icon = key.icon(), earned = earned, modifier = modifier, size = size)

/** Medallón con un [icon] cualquiera (p. ej. el trofeo de la fila "Insignias" de Tu temporada). */
@Composable
fun BadgeMedallion(
    icon: ImageVector,
    earned: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = ElDraftTheme.size.badge,
) {
    val colors = ElDraftTheme.colors
    val background = if (earned) colors.badgeEarned else colors.badgeLocked
    val tint = if (earned) colors.onBadgeEarned else colors.onBadgeLocked
    val border = if (earned) {
        Modifier.border(ElDraftTheme.size.borderStrong, colors.badgeEarnedEdge, CircleShape)
    } else {
        Modifier
    }
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(background)
            .then(border),
        contentAlignment = Alignment.Center,
    ) {
        // El ícono ocupa la mitad del disco en cualquier tamaño de medallón.
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(size / 2))
    }
}

@Preview(showBackground = true)
@Composable
private fun BadgeMedallionPreview() {
    ElDraftTheme {
        Row(
            modifier = Modifier.padding(ElDraftTheme.spacing.lg),
            horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BadgeMedallion(BadgeKey.SALVAVIDAS, earned = true, size = ElDraftTheme.size.badgeSm)
            BadgeMedallion(BadgeKey.MURO, earned = true)
            BadgeMedallion(BadgeKey.MADRUGADOR, earned = false)
            BadgeMedallion(BadgeKey.COMPANERO_DE_ORO, earned = true, size = ElDraftTheme.size.badgeLg)
        }
    }
}
