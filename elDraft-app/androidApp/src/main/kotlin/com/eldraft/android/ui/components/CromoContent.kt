package com.eldraft.android.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.eldraft.android.R
import com.eldraft.android.ui.theme.ElDraftTheme
import com.eldraft.data.models.PlayerProfile
import com.eldraft.domain.profile.CromoTier
import com.eldraft.domain.season.BadgeKey
import com.eldraft.domain.season.CardTally

/**
 * Carta visual del Cromo de un jugador (ficha técnica + reputación), con estilo
 * de "carta coleccionable": cabecera de marca, posiciones en chips, ficha en
 * grid y reputación con barras de progreso, dentro del marco de su nivel
 * ([CromoFrame], nivel calculado con [CromoTier.of]).
 *
 * Componente compartido entre [com.eldraft.android.ui.screens.PlayerCromoScreen]
 * (cromo ajeno) y el tab Perfil (cromo propio). El parámetro [footer] permite
 * que el tab Perfil inyecte sus acciones ("Editar perfil" / "Cerrar sesión"), y
 * [header] lo que va encima de la carta (el chip de racha); vacío por defecto, así
 * que el Cromo ajeno no cambia.
 *
 * Debajo de la reputación va la franja de insignias ganadas (`profile.badges`),
 * en el propio y en el ajeno; si no tiene ninguna no se pinta. Con
 * [onOpenBadges] (solo el Cromo propio) tocarla abre Insignias.
 */
@Composable
fun CromoContent(
    profile: PlayerProfile,
    modifier: Modifier = Modifier,
    name: String? = null,
    avatarUrl: String? = null,
    onOpenBadges: (() -> Unit)? = null,
    header: @Composable ColumnScope.() -> Unit = {},
    footer: @Composable ColumnScope.() -> Unit = {},
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(ElDraftTheme.spacing.lg),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        header()

        // Marco por nivel (Novato/Titular/Crack/Ídolo), inclinación y holográfico.
        val tier = remember(profile.totalMatches, profile.attendancePct) {
            CromoTier.of(profile.totalMatches, profile.attendancePct)
        }
        CromoFrame(tier = tier) { innerShape ->
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = innerShape,
                modifier = Modifier.fillMaxWidth(),
            ) {
                CromoHeader(profile = profile, name = name, avatarUrl = avatarUrl)

                Column(Modifier.padding(ElDraftTheme.spacing.lg)) {
                    TechnicalGrid(profile)

                    Spacer(Modifier.height(ElDraftTheme.spacing.lg2))

                    // Reputación entre pares (calificación post-partido en 3 criterios).
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.xs2)) {
                        Icon(
                            MetricIcons.Skill,
                            contentDescription = null,
                            modifier = Modifier.size(ElDraftTheme.spacing.lg),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            stringResource(R.string.cromo_reputation),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.textTertiary),
                        )
                    }
                    Spacer(Modifier.height(ElDraftTheme.spacing.md))

                    ScoreBar(MetricIcons.Skill, stringResource(R.string.cromo_metric_skill), profile.skillScore)
                    Spacer(Modifier.height(ElDraftTheme.spacing.md))
                    ScoreBar(MetricIcons.Sportsmanship, stringResource(R.string.cromo_metric_sportsmanship), profile.sportsmanshipScore)
                    Spacer(Modifier.height(ElDraftTheme.spacing.md))
                    ScoreBar(MetricIcons.Responsibility, stringResource(R.string.cromo_metric_responsibility), profile.responsibilityScore)

                    val badges = remember(profile.badges) { BadgeKey.parseAll(profile.badges) }
                    if (badges.isNotEmpty()) {
                        Spacer(Modifier.height(ElDraftTheme.spacing.lg2))
                        BadgeStrip(badges, onOpenBadges)
                    }

                    val cards = remember(profile.cards) { CardTally.of(profile.cards) }
                    if (!cards.isEmpty) {
                        Spacer(Modifier.height(ElDraftTheme.spacing.lg2))
                        CardsStrip(cards)
                    }
                }
            }
        }

        footer()
    }
}

/**
 * Franja de insignias ganadas: rótulo y medallones chicos (de la más antigua a la
 * más nueva). TalkBack la lee como una frase con los nombres; si [onClick] no es
 * null, toda la franja es un botón que abre Insignias.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BadgeStrip(badges: List<BadgeKey>, onClick: (() -> Unit)?) {
    val cd = stringResource(R.string.cromo_badges_cd, badgeNames(badges))
    val openLabel = stringResource(R.string.cromo_badges_open)
    val clickable = if (onClick != null) {
        Modifier.clip(ElDraftTheme.shape.sm).clickable(onClickLabel = openLabel, onClick = onClick)
    } else {
        Modifier
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(clickable)
            .clearAndSetSemantics { contentDescription = cd },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.xs2)) {
            Icon(
                Icons.Filled.EmojiEvents,
                contentDescription = null,
                modifier = Modifier.size(ElDraftTheme.spacing.lg),
                tint = MaterialTheme.colorScheme.primary,
            )
            Text(
                stringResource(R.string.cromo_badges_title),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.textTertiary),
                modifier = Modifier.weight(1f),
            )
            if (onClick != null) {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    modifier = Modifier.size(ElDraftTheme.size.iconMd),
                    tint = MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.textTertiary),
                )
            }
        }
        Spacer(Modifier.height(ElDraftTheme.spacing.sm))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.sm),
            verticalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.sm),
        ) {
            badges.forEach { BadgeMedallion(it, earned = true, size = ElDraftTheme.size.badgeSm) }
        }
    }
}

/**
 * Tarjetas activas del jugador: rótulo y conteo por color. Sin motivo ni partido
 * (eso solo lo ve el dueño en su Disciplina).
 */
@Composable
private fun CardsStrip(tally: CardTally) {
    Column(Modifier.fillMaxWidth()) {
        Text(
            stringResource(R.string.cromo_cards_title),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.textTertiary),
        )
        Spacer(Modifier.height(ElDraftTheme.spacing.sm))
        CardTallyRow(tally)
    }
}

/** Cabecera tipo carta: banda de marca con avatar, nombre, posiciones y partidos. */
@Composable
private fun CromoHeader(profile: PlayerProfile, name: String?, avatarUrl: String?) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.primary)
            .padding(vertical = ElDraftTheme.spacing.lg2, horizontal = ElDraftTheme.spacing.lg),
    ) {
        // Badge de partidos jugados, esquina superior derecha.
        Surface(
            color = Color.White.copy(alpha = ElDraftTheme.alpha.containerStrong),
            shape = ElDraftTheme.shape.pill,
            modifier = Modifier.align(Alignment.TopEnd),
        ) {
            Text(
                pluralStringResource(R.plurals.cromo_matches_played, profile.totalMatches, profile.totalMatches),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                modifier = Modifier.padding(horizontal = ElDraftTheme.spacing.md2, vertical = ElDraftTheme.spacing.xs),
            )
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Avatar con borde claro.
            Box(
                modifier = Modifier
                    .size(ElDraftTheme.size.avatarLg)
                    .clip(CircleShape)
                    .background(Color.White),
                contentAlignment = Alignment.Center,
            ) {
                if (!avatarUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = avatarUrl,
                        contentDescription = stringResource(R.string.cromo_avatar_content_description),
                        // Diámetro del avatar dentro del cromo (one-off, entre avatarMd y avatarLg).
                        modifier = Modifier.size(82.dp).clip(CircleShape),
                        contentScale = ContentScale.Crop,
                    )
                } else {
                    Text(
                        (name?.trim()?.firstOrNull() ?: profile.positionPrimary.firstOrNull())?.uppercase()
                            ?: stringResource(R.string.cromo_initial_fallback),
                        style = MaterialTheme.typography.headlineLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            if (!name.isNullOrBlank()) {
                Spacer(Modifier.height(ElDraftTheme.spacing.md2))
                Text(
                    name,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
            }

            Spacer(Modifier.height(ElDraftTheme.spacing.sm))
            Row(horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.xs2)) {
                PositionChip(profile.positionPrimary, primary = true)
                profile.positionSecondary?.takeIf { it.isNotBlank() }?.let {
                    PositionChip(it, primary = false)
                }
            }
        }
    }
}

@Composable
private fun PositionChip(text: String, primary: Boolean) {
    Surface(
        color = Color.White.copy(alpha = if (primary) 0.28f else 0.16f), // design-tokens-ignore: píldora sobre el cromo
        shape = ElDraftTheme.shape.pill,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (primary) FontWeight.SemiBold else FontWeight.Normal,
            color = Color.White,
            modifier = Modifier.padding(horizontal = ElDraftTheme.spacing.md, vertical = ElDraftTheme.spacing.xs),
        )
    }
}

/** Ficha técnica en grid 2×2 de mini-cards. */
@Composable
private fun TechnicalGrid(profile: PlayerProfile) {
    val none = stringResource(R.string.cromo_value_none)
    Row(horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.md2)) {
        InfoTile(stringResource(R.string.cromo_dominant_foot), profile.dominantFoot, Modifier.weight(1f))
        InfoTile(
            stringResource(R.string.cromo_tile_height),
            profile.height?.let { stringResource(R.string.cromo_tile_height_value, it) } ?: none,
            Modifier.weight(1f),
        )
    }
    Spacer(Modifier.height(ElDraftTheme.spacing.md2))
    Row(horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.md2)) {
        InfoTile(stringResource(R.string.cromo_tile_build), profile.build ?: none, Modifier.weight(1f))
        InfoTile(
            stringResource(R.string.cromo_tile_attendance),
            stringResource(R.string.cromo_attendance_value, profile.attendancePct.toInt()),
            Modifier.weight(1f),
            accent = true,
        )
    }
}

@Composable
private fun InfoTile(label: String, value: String, modifier: Modifier = Modifier, accent: Boolean = false) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = ElDraftTheme.shape.sm,
        modifier = modifier,
    ) {
        Column(Modifier.padding(horizontal = ElDraftTheme.spacing.md, vertical = ElDraftTheme.spacing.md2)) {
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.icon),
            )
            Spacer(Modifier.height(ElDraftTheme.spacing.xxs))
            Text(
                value,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = if (accent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

/** Una métrica de reputación: ícono + label + nota + barra de progreso (0..5). */
@Composable
private fun ScoreBar(icon: ImageVector, label: String, score: Double) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.xs2)) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(ElDraftTheme.spacing.lg), tint = MaterialTheme.colorScheme.primary)
                Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
            }
            Text(
                fmtScore(score),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        Spacer(Modifier.height(ElDraftTheme.spacing.xs))
        LinearProgressIndicator(
            progress = { (score / 5.0).toFloat().coerceIn(0f, 1f) },
            modifier = Modifier
                .fillMaxWidth()
                // Grosor de la barra de puntaje del cromo (one-off).
                .height(ElDraftTheme.size.progressBar)
                .clip(ElDraftTheme.shape.pill),
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.surfaceVariant,
            gapSize = 0.dp,
            drawStopIndicator = {},
        )
    }
}

/** Formatea una nota 0..5 a un decimal (p. ej. 4.3), sin ceros sobrantes. */
private fun fmtScore(value: Double): String {
    val rounded = kotlin.math.round(value * 10) / 10
    return if (rounded % 1.0 == 0.0) rounded.toInt().toString() else rounded.toString()
}
