package com.eldraft.android.ui.components

import androidx.annotation.StringRes
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import com.eldraft.android.R
import com.eldraft.android.ui.theme.ElDraftTheme
import com.eldraft.android.ui.theme.divisionStyle
import com.eldraft.android.util.systemAnimationsEnabled
import com.eldraft.domain.season.LeagueDivision
import com.eldraft.domain.season.LeagueRowView
import com.eldraft.domain.season.LeagueStatus
import com.eldraft.domain.season.LeagueSummaryView
import com.eldraft.domain.season.StandingZone
import kotlinx.coroutines.delay

/** Nombre de la división en español (Bronce, Plata, Oro, Platino, Diamante). */
@StringRes
fun LeagueDivision.nameRes(): Int = when (this) {
    LeagueDivision.BRONZE -> R.string.league_division_bronze
    LeagueDivision.SILVER -> R.string.league_division_silver
    LeagueDivision.GOLD -> R.string.league_division_gold
    LeagueDivision.PLATINUM -> R.string.league_division_platinum
    LeagueDivision.DIAMOND -> R.string.league_division_diamond
}

/**
 * Insignia de una división: un disco de su metal ([divisionStyle]) con canto y un
 * escudo encima. Es decorativa: quien la usa pone el nombre o la descripción.
 */
@Composable
fun DivisionBadge(
    division: LeagueDivision,
    modifier: Modifier = Modifier,
    size: Dp = ElDraftTheme.size.badge,
) {
    val style = ElDraftTheme.divisionStyle(division)
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(Brush.linearGradient(style.face))
            .border(ElDraftTheme.size.borderStrong, style.edge, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        // El escudo ocupa la mitad del disco en cualquier tamaño, como en el medallón de insignias.
        Icon(Icons.Filled.Shield, contentDescription = null, tint = style.onFace, modifier = Modifier.size(size / 2))
    }
}

/**
 * La insignia pasando de la división [from] a [to] (overlay de subida): arranca en la
 * vieja, se funde a la nueva y rebota al llegar. Con las animaciones del sistema
 * apagadas se queda directo en [to].
 */
@Composable
fun DivisionChangeBadge(
    from: LeagueDivision,
    to: LeagueDivision,
    modifier: Modifier = Modifier,
    size: Dp = ElDraftTheme.size.badgeLg,
) {
    val context = LocalContext.current
    val animate = remember { systemAnimationsEnabled(context) }
    var shown by remember { mutableStateOf(if (animate) from else to) }
    val scale = remember { Animatable(1f) }
    LaunchedEffect(from, to) {
        if (animate) {
            delay(CHANGE_DELAY_MILLIS)
            shown = to
            scale.snapTo(CHANGE_POP_SCALE)
            scale.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy))
        }
    }
    Crossfade(
        targetState = shown,
        animationSpec = tween(CHANGE_FADE_MILLIS),
        modifier = modifier.graphicsLayer {
            scaleX = scale.value
            scaleY = scale.value
        },
        label = "divisionChange",
    ) { division -> DivisionBadge(division, size = size) }
}

/** Pausa antes de pasar de la división vieja a la nueva: deja ver de dónde venía. */
private const val CHANGE_DELAY_MILLIS = 700L

/** Duración del fundido entre las dos insignias. */
private const val CHANGE_FADE_MILLIS = 350

/** Escala desde la que rebota la insignia nueva al aparecer. */
private const val CHANGE_POP_SCALE = 1.35f

/**
 * Fila de la clasificación: puesto, avatar, nombre y puntos. El color del puesto marca
 * la zona (verde ascenso, rojo descenso). La fila propia lleva fondo de marca y la
 * etiqueta "Tú".
 */
@Composable
fun StandingRow(row: LeagueRowView, modifier: Modifier = Modifier) {
    val colors = ElDraftTheme.colors
    val points = pluralStringResource(R.plurals.league_points, row.points, row.points)
    val cd = stringResource(
        if (row.isMe) R.string.league_row_me_cd else R.string.league_row_cd,
        row.name,
        row.rank,
        points,
    )
    val rankColor = when (row.zone) {
        StandingZone.PROMOTION -> colors.success
        StandingZone.DEMOTION -> colors.danger
        else -> MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.textSecondary)
    }
    val background = if (row.isMe) {
        Modifier.background(
            MaterialTheme.colorScheme.primary.copy(alpha = ElDraftTheme.alpha.container),
            ElDraftTheme.shape.sm,
        )
    } else {
        Modifier
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(background)
            .padding(horizontal = ElDraftTheme.spacing.md, vertical = ElDraftTheme.spacing.sm)
            .clearAndSetSemantics { contentDescription = cd },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.md),
    ) {
        Text(
            row.rank.toString(),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = rankColor,
            modifier = Modifier.widthIn(min = ElDraftTheme.size.iconLg),
        )
        TeamPlayerAvatar(name = row.name, avatarUrl = row.avatarUrl)
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                row.name,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = if (row.isMe) FontWeight.Bold else FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (row.isMe) {
                Spacer(Modifier.width(ElDraftTheme.spacing.sm))
                Text(
                    stringResource(R.string.league_you),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        Text(
            points,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

/**
 * Separador que abre una zona de la tabla: "Zona de ascenso" (verde, flecha arriba)
 * o "Zona de descenso" (rojo, flecha abajo). Con otra zona no pinta nada.
 */
@Composable
fun ZoneDivider(zone: StandingZone, modifier: Modifier = Modifier) {
    val colors = ElDraftTheme.colors
    val (color, icon, label) = when (zone) {
        StandingZone.PROMOTION -> Triple(colors.success, Icons.Filled.ArrowUpward, R.string.league_zone_promotion)
        StandingZone.DEMOTION -> Triple(colors.danger, Icons.Filled.ArrowDownward, R.string.league_zone_demotion)
        else -> return
    }
    val line = color.copy(alpha = ElDraftTheme.alpha.containerStrong)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = ElDraftTheme.spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.sm),
    ) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(ElDraftTheme.size.iconSm))
        Text(
            stringResource(label),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = color,
        )
        HorizontalDivider(modifier = Modifier.weight(1f), color = line)
    }
}

/**
 * Tarjeta de la liga para "Tu temporada": la insignia de la división, el puesto si
 * está ACTIVE (o el motivo por el que aún no compite) y un punto de marca si hay un
 * resultado de subida o bajada sin ver. Toda la tarjeta abre la pantalla Liga.
 */
@Composable
fun LeagueSeasonCard(
    summary: LeagueSummaryView,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val divisionName = stringResource(summary.division.nameRes())
    val rank = summary.rank
    val subtitle = when {
        summary.status == LeagueStatus.ACTIVE && rank != null ->
            stringResource(R.string.season_league_rank, divisionName, rank, summary.members)
        summary.status == LeagueStatus.ACTIVE -> divisionName
        summary.status == LeagueStatus.PENDING -> stringResource(R.string.league_pending_hint)
        summary.status == LeagueStatus.OUTSIDE_AREA -> stringResource(R.string.league_outside_area_title)
        else -> stringResource(R.string.league_not_joined_title)
    }
    val title = stringResource(R.string.league_title)
    val unseen = stringResource(R.string.season_league_unseen_cd)
    val cd = stringResource(R.string.season_league_open_cd, title, subtitle) +
        if (summary.hasUnseenResult) " $unseen" else ""
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = ElDraftTheme.shape.lg,
        shadowElevation = ElDraftTheme.elevation.card,
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .clearAndSetSemantics {
                contentDescription = cd
                role = Role.Button
            },
    ) {
        Row(
            modifier = Modifier.padding(ElDraftTheme.spacing.lg),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.md),
        ) {
            DivisionBadge(summary.division, size = ElDraftTheme.size.badgeSm)
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.textSecondary),
                )
            }
            if (summary.hasUnseenResult) {
                // El punto mide lo que el espaciado más chico: decorativo, sin token propio.
                Box(
                    Modifier
                        .size(ElDraftTheme.spacing.sm)
                        .background(MaterialTheme.colorScheme.primary, CircleShape),
                )
            }
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(ElDraftTheme.size.iconMd),
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun LeagueUiPreview() {
    ElDraftTheme {
        Column(
            modifier = Modifier.padding(ElDraftTheme.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.sm),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.sm)) {
                LeagueDivision.entries.forEach { DivisionBadge(it, size = ElDraftTheme.size.badgeSm) }
            }
            ZoneDivider(StandingZone.PROMOTION)
            StandingRow(LeagueRowView("1", "Camilo", null, 42, 1, isMe = true, zone = StandingZone.PROMOTION))
            StandingRow(LeagueRowView("2", "Andrea", null, 30, 2, isMe = false, zone = StandingZone.SAFE))
            ZoneDivider(StandingZone.DEMOTION)
            StandingRow(LeagueRowView("3", "Julio", null, 5, 3, isMe = false, zone = StandingZone.DEMOTION))
        }
    }
}
