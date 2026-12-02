package com.eldraft.android.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.eldraft.android.R
import com.eldraft.android.ui.components.BackTopBar
import com.eldraft.android.ui.components.BadgeMedallion
import com.eldraft.android.ui.components.CelebrationOverlay
import com.eldraft.android.ui.components.ElDraftButton
import com.eldraft.android.ui.components.ElDraftButtonVariant
import com.eldraft.android.ui.components.EmptyState
import com.eldraft.android.ui.components.LoadingState
import com.eldraft.android.ui.components.MascotView
import com.eldraft.android.ui.components.ScreenHeader
import com.eldraft.android.ui.components.badgeCelebrationMessage
import com.eldraft.android.ui.components.badgeCelebrationTitle
import com.eldraft.android.ui.components.howRes
import com.eldraft.android.ui.components.nameRes
import com.eldraft.android.ui.components.quoteRes
import com.eldraft.android.ui.feedback.Sfx
import com.eldraft.android.ui.season.BadgesUiState
import com.eldraft.android.ui.season.BadgesViewModel
import com.eldraft.android.ui.theme.ElDraftTheme
import com.eldraft.data.models.Badge
import com.eldraft.domain.mascot.MascotMoment
import com.eldraft.domain.mascot.momentForBadge
import com.eldraft.domain.season.BadgeKey
import com.eldraft.domain.season.BadgeView
import org.koin.androidx.compose.koinViewModel
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Insignias: la rejilla de las 9 (ganadas a color con su fecha, bloqueadas en gris
 * con su avance "3/10") y, al tocar una, la hoja de detalle con la mascota
 * celebrando y su frase si es tuya, o esperando y "cómo se gana" si no. Al entrar
 * celebra las ganadas sin ver. Se abre desde "Tu temporada", el Cromo propio y el
 * push `badge_earned` (eldraft://badges).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BadgesScreen(
    onBack: () -> Unit,
    viewModel: BadgesViewModel = koinViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.load() }

    if (state.celebration.isNotEmpty()) {
        CelebrationOverlay(
            moment = MascotMoment.BADGE_EARNED,
            title = badgeCelebrationTitle(state.celebration),
            message = badgeCelebrationMessage(state.celebration),
            onDismiss = viewModel::dismissCelebration,
            openingSound = Sfx.BADGE,
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0),
        topBar = { BackTopBar(onBack = onBack) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            BadgesContent(state = state, onRetry = viewModel::load)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BadgesContent(state: BadgesUiState, onRetry: () -> Unit) {
    val badges = state.badges
    when {
        badges == null && state.isLoading -> LoadingState()
        badges == null -> Column(
            modifier = Modifier.fillMaxSize().padding(ElDraftTheme.spacing.xl),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            EmptyState(
                title = state.error ?: stringResource(R.string.badges_empty_title),
                message = stringResource(R.string.badges_empty_hint),
                moment = MascotMoment.IDLE,
                modifier = Modifier.weight(1f, fill = false),
            )
            ElDraftButton(
                text = stringResource(R.string.badges_retry),
                onClick = onRetry,
                variant = ElDraftButtonVariant.Secondary,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        else -> {
            // Se guarda la clave (no la vista) para que la hoja sobreviva a la rotación.
            var selectedKey by rememberSaveable { mutableStateOf<String?>(null) }
            BadgesGrid(badges, onSelect = { selectedKey = it.key.key })
            badges.firstOrNull { it.key.key == selectedKey }?.let { badge ->
                ModalBottomSheet(onDismissRequest = { selectedKey = null }) {
                    BadgeDetail(badge, onClose = { selectedKey = null })
                }
            }
        }
    }
}

@Composable
private fun BadgesGrid(badges: List<BadgeView>, onSelect: (BadgeView) -> Unit) {
    val earned = badges.count { it.earned }
    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            horizontal = ElDraftTheme.spacing.lg,
            vertical = ElDraftTheme.spacing.sm,
        ),
        horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.md),
        verticalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.md),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column {
                ScreenHeader(
                    title = stringResource(R.string.badges_title),
                    subtitle = stringResource(R.string.badges_subtitle, earned, badges.size),
                )
                Spacer(Modifier.height(ElDraftTheme.spacing.sm))
            }
        }
        items(badges, key = { it.key.key }) { badge -> BadgeTile(badge, onClick = { onSelect(badge) }) }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Text(
                stringResource(R.string.badges_fine_print),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = ElDraftTheme.alpha.textTertiary),
                modifier = Modifier.padding(vertical = ElDraftTheme.spacing.lg),
            )
        }
    }
}

private val TILE_DATE_FMT = DateTimeFormatter.ofPattern("d MMM", Locale.forLanguageTag("es"))
private val DETAIL_DATE_FMT = DateTimeFormatter.ofPattern("d 'de' MMMM 'de' yyyy", Locale.forLanguageTag("es"))

/** Fecha corta o larga a partir de un ISO con hora ("2026-12-01T10:51:58"); null si no se entiende. */
private fun formatEarnedAt(iso: String?, formatter: DateTimeFormatter): String? = iso?.let {
    runCatching { LocalDate.parse(it.take(10)).format(formatter) }.getOrNull()
}

@Composable
private fun BadgeTile(badge: BadgeView, onClick: () -> Unit) {
    val name = stringResource(badge.key.nameRes())
    val cd = if (badge.earned) {
        stringResource(R.string.badges_earned_cd, name)
    } else {
        stringResource(R.string.badges_locked_cd, name, badge.progress, badge.goal)
    }
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = ElDraftTheme.shape.md,
        shadowElevation = ElDraftTheme.elevation.card,
        modifier = Modifier
            .fillMaxWidth()
            .clip(ElDraftTheme.shape.md)
            .clickable(onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = cd
                role = Role.Button
            },
    ) {
        Column(
            modifier = Modifier.padding(vertical = ElDraftTheme.spacing.md, horizontal = ElDraftTheme.spacing.sm),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            BadgeMedallion(badge.key, earned = badge.earned)
            Spacer(Modifier.height(ElDraftTheme.spacing.sm))
            Text(
                name,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = if (badge.earned) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.textSecondary)
                },
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(ElDraftTheme.spacing.xxs))
            if (badge.earned) {
                Text(
                    formatEarnedAt(badge.earnedAt, TILE_DATE_FMT) ?: stringResource(R.string.badges_earned),
                    style = MaterialTheme.typography.labelSmall,
                    color = ElDraftTheme.colors.success,
                )
            } else {
                Text(
                    stringResource(R.string.badges_progress, badge.progress, badge.goal),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.textTertiary),
                )
            }
        }
    }
}

/** Hoja de detalle: medallón, nombre, según sea tuya o no la frase o cómo se gana, y qué partidos cuentan. */
@Composable
private fun BadgeDetail(badge: BadgeView, onClose: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = ElDraftTheme.spacing.xl)
            .padding(bottom = ElDraftTheme.spacing.xxl),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BadgeMedallion(badge.key, earned = badge.earned, size = ElDraftTheme.size.badgeLg)
        Spacer(Modifier.height(ElDraftTheme.spacing.md))
        Text(
            stringResource(badge.key.nameRes()),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(ElDraftTheme.spacing.xs))
        val subtitle = if (badge.earned) {
            formatEarnedAt(badge.earnedAt, DETAIL_DATE_FMT)?.let { stringResource(R.string.badges_earned_on, it) }
                ?: stringResource(R.string.badges_earned)
        } else {
            stringResource(R.string.badges_progress, badge.progress, badge.goal)
        }
        Text(
            subtitle,
            style = MaterialTheme.typography.labelLarge,
            color = if (badge.earned) {
                ElDraftTheme.colors.success
            } else {
                MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.textTertiary)
            },
        )
        if (!badge.earned) {
            Spacer(Modifier.height(ElDraftTheme.spacing.sm))
            LinearProgressIndicator(
                progress = { badge.fraction },
                modifier = Modifier
                    .fillMaxWidth()
                    // Grosor de la barra de avance (igual a la del Cromo).
                    .height(ElDraftTheme.size.progressBar)
                    .clip(ElDraftTheme.shape.pill),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
                gapSize = 0.dp,
                drawStopIndicator = {},
            )
        }
        Spacer(Modifier.height(ElDraftTheme.spacing.lg))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.md),
        ) {
            MascotView(moment = momentForBadge(badge.earned), size = ElDraftTheme.size.mascotSm)
            Column(Modifier.weight(1f)) {
                if (badge.earned) {
                    Text(
                        stringResource(badge.key.quoteRes()),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                } else {
                    Text(
                        stringResource(R.string.badges_detail_how_title),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        stringResource(badge.key.howRes()),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.height(ElDraftTheme.spacing.xs))
                    Text(
                        pluralStringResource(R.plurals.badges_detail_remaining, badge.remaining, badge.remaining),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.textSecondary),
                    )
                }
            }
        }
        // Cada insignia dice qué partidos cuentan (misma frase que el pie de la rejilla).
        Spacer(Modifier.height(ElDraftTheme.spacing.md))
        Text(
            stringResource(R.string.badges_fine_print),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.textTertiary),
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(ElDraftTheme.spacing.xl))
        ElDraftButton(
            text = stringResource(R.string.badges_detail_close),
            onClick = onClose,
            variant = ElDraftButtonVariant.Secondary,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

private fun previewBadges(): List<BadgeView> = BadgeView.of(
    BadgeKey.catalog.mapIndexed { i, key ->
        Badge(
            key = key.key,
            goal = key.goal,
            progress = if (i < 3) key.goal else i % key.goal.coerceAtLeast(1),
            earned = i < 3,
            earnedAt = if (i < 3) "2026-11-2${i}T19:00:00" else null,
            seen = true,
        )
    },
)

@Preview(showBackground = true, widthDp = 360, heightDp = 900)
@Composable
private fun BadgesPreview() {
    ElDraftTheme {
        BadgesContent(state = BadgesUiState(isLoading = false, badges = previewBadges()), onRetry = {})
    }
}

@Preview(showBackground = true, widthDp = 360)
@Composable
private fun BadgeDetailLockedPreview() {
    ElDraftTheme {
        BadgeDetail(previewBadges().first { !it.earned }, onClose = {})
    }
}

@Preview(showBackground = true, widthDp = 360)
@Composable
private fun BadgeDetailEarnedPreview() {
    ElDraftTheme {
        BadgeDetail(previewBadges().first { it.earned }, onClose = {})
    }
}
