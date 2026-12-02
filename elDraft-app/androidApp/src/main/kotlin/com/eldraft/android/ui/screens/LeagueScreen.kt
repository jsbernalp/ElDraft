package com.eldraft.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.eldraft.android.R
import com.eldraft.android.ui.components.BackTopBar
import com.eldraft.android.ui.components.CelebrationOverlay
import com.eldraft.android.ui.components.DivisionBadge
import com.eldraft.android.ui.components.DivisionChangeBadge
import com.eldraft.android.ui.components.ElDraftButton
import com.eldraft.android.ui.components.ElDraftButtonVariant
import com.eldraft.android.ui.components.EmptyState
import com.eldraft.android.ui.components.LoadingState
import com.eldraft.android.ui.components.StandingRow
import com.eldraft.android.ui.components.ZoneDivider
import com.eldraft.android.ui.components.nameRes
import com.eldraft.android.ui.feedback.Sfx
import com.eldraft.android.ui.season.LeagueUiState
import com.eldraft.android.ui.season.LeagueViewModel
import com.eldraft.android.ui.theme.ElDraftTheme
import com.eldraft.domain.mascot.MascotMoment
import com.eldraft.domain.season.LeagueOutcome
import com.eldraft.domain.season.LeagueResultView
import com.eldraft.domain.season.LeagueStatus
import com.eldraft.domain.season.LeagueView
import com.eldraft.domain.season.StandingZone
import org.koin.androidx.compose.koinViewModel

/**
 * Liga del barrio: la tabla semanal de tu división, con la zona de ascenso arriba y
 * la de descenso abajo. Al entrar, si la semana cerrada te subió o te bajó y aún no
 * lo habías visto, abre el overlay de celebración (festivo si subiste, sobrio si
 * bajaste) una sola vez. Se abre desde "Tu temporada" y el push (eldraft://league).
 */
@Composable
fun LeagueScreen(
    onBack: () -> Unit,
    viewModel: LeagueViewModel = koinViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.load() }

    state.celebration?.let { LeagueCelebration(it, onDismiss = viewModel::dismissCelebration) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0),
        topBar = { BackTopBar(onBack = onBack, title = stringResource(R.string.league_title)) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            LeagueContent(state = state, onRetry = viewModel::load)
        }
    }
}

/** Overlay de subida (insignia de la vieja a la nueva, festivo) o de bajada (sobrio). */
@Composable
private fun LeagueCelebration(result: LeagueResultView, onDismiss: () -> Unit) {
    val promoted = result.outcome == LeagueOutcome.PROMOTED
    val toName = stringResource(result.to.nameRes())
    if (promoted) {
        CelebrationOverlay(
            moment = MascotMoment.LEAGUE_PROMOTED,
            title = stringResource(R.string.league_result_promoted_title, toName),
            message = stringResource(R.string.league_result_promoted_message),
            onDismiss = onDismiss,
            accessory = { DivisionChangeBadge(from = result.from, to = result.to) },
        )
    } else {
        CelebrationOverlay(
            moment = MascotMoment.LEAGUE_DEMOTED,
            title = stringResource(R.string.league_result_demoted_title, toName),
            message = stringResource(R.string.league_result_demoted_message),
            onDismiss = onDismiss,
            openingSound = Sfx.CANCELLED,
            festive = false,
            accessory = { DivisionBadge(result.to, size = ElDraftTheme.size.badgeLg) },
        )
    }
}

@Composable
private fun LeagueContent(state: LeagueUiState, onRetry: () -> Unit) {
    val league = state.league
    when {
        league == null && state.isLoading -> LoadingState()
        league == null -> Column(
            modifier = Modifier.fillMaxSize().padding(ElDraftTheme.spacing.xl),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            EmptyState(
                title = stringResource(R.string.league_error_title),
                message = state.error ?: stringResource(R.string.league_error_hint),
                moment = MascotMoment.IDLE,
                modifier = Modifier.weight(1f, fill = false),
            )
            ElDraftButton(
                text = stringResource(R.string.league_retry),
                onClick = onRetry,
                variant = ElDraftButtonVariant.Secondary,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        league.status == LeagueStatus.ACTIVE -> StandingsList(league)
        else -> Column(Modifier.fillMaxSize()) {
            PreviousResultNote(league.result)
            EmptyStatus(league.status, Modifier.weight(1f))
        }
    }
}

/** Cabecera + tabla de una liga en la que el jugador compite. */
@Composable
private fun StandingsList(league: LeagueView) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            horizontal = ElDraftTheme.spacing.lg,
            vertical = ElDraftTheme.spacing.sm,
        ),
    ) {
        item { LeagueHeader(league) }
        item { PreviousResultNote(league.result) }
        if (league.missingMembers > 0) {
            item { MissingRivalsNotice(league.missingMembers) }
        }
        itemsIndexed(league.rows, key = { _, row -> row.playerId }) { index, row ->
            // La zona se abre con su separador en la primera fila que cae en ella.
            val previous = league.rows.getOrNull(index - 1)?.zone
            if (row.zone != previous && row.zone != StandingZone.SAFE && row.zone != StandingZone.NONE) {
                ZoneDivider(row.zone)
            }
            StandingRow(row)
        }
        item { Spacer(Modifier.height(ElDraftTheme.spacing.xl)) }
    }
}

@Composable
private fun LeagueHeader(league: LeagueView) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = ElDraftTheme.spacing.lg),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.xs),
    ) {
        DivisionBadge(league.division, size = ElDraftTheme.size.badgeLg)
        Spacer(Modifier.height(ElDraftTheme.spacing.sm))
        Text(
            stringResource(league.division.nameRes()),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Text(
            league.zoneName ?: stringResource(R.string.league_zone_fallback),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = ElDraftTheme.alpha.textSecondary),
        )
        if (league.daysLeft > 0) {
            Text(
                pluralStringResource(R.plurals.league_days_left, league.daysLeft, league.daysLeft),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = ElDraftTheme.alpha.textTertiary),
            )
        }
    }
}

/** Aviso de que el grupo no llega al mínimo y por eso nadie sube ni baja. */
@Composable
private fun MissingRivalsNotice(missing: Int) {
    Surface(
        color = MaterialTheme.colorScheme.primary.copy(alpha = ElDraftTheme.alpha.container),
        shape = ElDraftTheme.shape.sm,
        modifier = Modifier.fillMaxWidth().padding(bottom = ElDraftTheme.spacing.sm),
    ) {
        Text(
            pluralStringResource(R.plurals.league_missing_rivals, missing, missing),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(ElDraftTheme.spacing.md),
        )
    }
}

/** Una línea con lo que pasó la semana pasada cuando nadie subió ni bajó (se queda o grupo anulado). */
@Composable
private fun PreviousResultNote(result: LeagueResultView?) {
    if (result == null || !result.isLastWeek) return
    val text = when (result.outcome) {
        LeagueOutcome.STAYED -> stringResource(R.string.league_result_stayed, stringResource(result.to.nameRes()))
        LeagueOutcome.VOID -> stringResource(R.string.league_result_void)
        else -> return
    }
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onBackground.copy(alpha = ElDraftTheme.alpha.textSecondary),
        textAlign = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = ElDraftTheme.spacing.lg, vertical = ElDraftTheme.spacing.sm),
    )
}

/** NOT_JOINED, PENDING y OUTSIDE_AREA: la mascota con el motivo por el que aún no hay tabla. */
@Composable
private fun EmptyStatus(status: LeagueStatus, modifier: Modifier = Modifier) {
    val (title, hint) = when (status) {
        LeagueStatus.PENDING -> R.string.league_pending_title to R.string.league_pending_hint
        LeagueStatus.OUTSIDE_AREA -> R.string.league_outside_area_title to R.string.league_outside_area_hint
        else -> R.string.league_not_joined_title to R.string.league_not_joined_hint
    }
    EmptyState(
        title = stringResource(title),
        message = stringResource(hint),
        moment = MascotMoment.IDLE,
        modifier = modifier,
    )
}
