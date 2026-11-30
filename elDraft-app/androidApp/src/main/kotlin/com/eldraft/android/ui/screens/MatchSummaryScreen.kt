package com.eldraft.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.eldraft.android.R
import com.eldraft.android.ui.attendance.MatchSummaryUiState
import com.eldraft.android.ui.attendance.MatchSummaryViewModel
import com.eldraft.android.ui.components.BackTopBar
import com.eldraft.android.ui.components.Confetti
import com.eldraft.android.ui.components.ElDraftButton
import com.eldraft.android.ui.components.ElDraftButtonVariant
import com.eldraft.android.ui.components.EmptyState
import com.eldraft.android.ui.components.LoadingState
import com.eldraft.android.ui.components.MascotView
import com.eldraft.android.ui.components.labelRes
import com.eldraft.android.ui.theme.ElDraftTheme
import com.eldraft.android.util.systemAnimationsEnabled
import com.eldraft.data.models.DomainCatalogs
import com.eldraft.data.models.MatchSummary
import com.eldraft.domain.mascot.MascotMoment
import com.eldraft.domain.match.Arrival
import com.eldraft.domain.profile.CromoTier
import com.eldraft.domain.profile.CromoTierProgress
import org.koin.androidx.compose.koinViewModel
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Resumen del partido de quien acaba de escanear el QR (o lo abre desde "Resumen"
 * en la tarjeta de Mis partidos): mascota celebrando, a qué hora llegó, partidos
 * jugados, asistencia y cuánto le falta para el siguiente nivel del Cromo.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MatchSummaryScreen(
    convocatoryId: String,
    onClose: () -> Unit,
    viewModel: MatchSummaryViewModel = koinViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(convocatoryId) { viewModel.load(convocatoryId) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0),
        topBar = { BackTopBar(onBack = onClose) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            MatchSummaryContent(
                state = state,
                onRetry = { viewModel.load(convocatoryId) },
                onClose = onClose,
            )
        }
    }
}

@Composable
private fun MatchSummaryContent(
    state: MatchSummaryUiState,
    onRetry: () -> Unit,
    onClose: () -> Unit,
) {
    val summary = state.summary
    when {
        state.isLoading && summary == null -> LoadingState()
        summary == null -> Column(
            modifier = Modifier.fillMaxSize().padding(ElDraftTheme.spacing.xl),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            // 403/404: el texto viene del backend ("No participas…", "Aún no escaneas…").
            EmptyState(
                title = state.error.orEmpty(),
                message = stringResource(R.string.summary_error_hint),
                moment = MascotMoment.IDLE,
                modifier = Modifier.weight(1f, fill = false),
            )
            ElDraftButton(
                text = stringResource(R.string.summary_retry),
                onClick = onRetry,
                variant = ElDraftButtonVariant.Secondary,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        else -> Box(Modifier.fillMaxSize()) {
            SummaryBody(state, summary, onClose)
            val context = LocalContext.current
            val animate = remember { systemAnimationsEnabled(context) }
            if (animate) Confetti()
        }
    }
}

@Composable
private fun SummaryBody(state: MatchSummaryUiState, summary: MatchSummary, onClose: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = ElDraftTheme.spacing.xl, vertical = ElDraftTheme.spacing.lg),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        MascotView(moment = MascotMoment.MATCH_SUMMARY, size = ElDraftTheme.size.mascotLg)
        Spacer(Modifier.height(ElDraftTheme.spacing.lg))
        Text(
            stringResource(R.string.summary_title),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(ElDraftTheme.spacing.xs))
        val matchLine = summary.addressText?.takeIf { it.isNotBlank() }
            ?.let { stringResource(R.string.summary_match_line, summary.format, it) }
            ?: summary.format
        Text(
            matchLine,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = ElDraftTheme.alpha.textSecondary),
            textAlign = TextAlign.Center,
        )

        state.arrival?.let { arrival ->
            Spacer(Modifier.height(ElDraftTheme.spacing.xl))
            SummaryCard {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.md),
                ) {
                    Icon(
                        Icons.Filled.Schedule,
                        contentDescription = null,
                        tint = if (arrival == Arrival.LATE) MaterialTheme.colorScheme.error else ElDraftTheme.colors.success,
                        modifier = Modifier.size(ElDraftTheme.size.iconLg),
                    )
                    Text(
                        arrivalText(arrival, summary.minutesBeforeStart ?: 0),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }

        val total = summary.totalMatches
        val pct = summary.attendancePct
        if (total != null || pct != null) {
            Spacer(Modifier.height(ElDraftTheme.spacing.md))
            Row(horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.md)) {
                total?.let {
                    StatTile(stringResource(R.string.summary_matches_label), it.toString(), Modifier.weight(1f))
                }
                pct?.let {
                    StatTile(
                        stringResource(R.string.summary_attendance_label),
                        stringResource(R.string.cromo_attendance_value, it.roundToInt()),
                        Modifier.weight(1f),
                    )
                }
            }
        }

        state.tierProgress?.let { progress ->
            Spacer(Modifier.height(ElDraftTheme.spacing.md))
            SummaryCard {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.md),
                ) {
                    Icon(
                        Icons.Filled.EmojiEvents,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(ElDraftTheme.size.iconLg),
                    )
                    Column {
                        Text(
                            stringResource(R.string.summary_level, stringResource(progress.current.labelRes())),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            progressText(progress),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.textSecondary),
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(ElDraftTheme.spacing.xl))
        ElDraftButton(
            text = stringResource(R.string.summary_done),
            onClick = onClose,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun arrivalText(arrival: Arrival, minutesBeforeStart: Int): String {
    val minutes = abs(minutesBeforeStart)
    return when (arrival) {
        Arrival.EARLY -> pluralStringResource(R.plurals.summary_arrival_early, minutes, minutes)
        Arrival.ON_TIME -> stringResource(R.string.summary_arrival_on_time)
        Arrival.LATE -> pluralStringResource(R.plurals.summary_arrival_late, minutes, minutes)
    }
}

@Composable
private fun progressText(progress: CromoTierProgress): String {
    val next = progress.next ?: return stringResource(R.string.summary_progress_max, stringResource(progress.current.labelRes()))
    val nextName = stringResource(next.labelRes())
    val left = progress.matchesLeft
    return when {
        left > 0 && progress.needsAttendance ->
            pluralStringResource(R.plurals.summary_progress_matches_attendance, left, left, nextName)
        left > 0 -> pluralStringResource(R.plurals.summary_progress_matches, left, left, nextName)
        else -> stringResource(R.string.summary_progress_attendance, nextName)
    }
}

@Composable
private fun SummaryCard(content: @Composable () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = ElDraftTheme.shape.md,
        shadowElevation = ElDraftTheme.elevation.card,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Box(Modifier.padding(ElDraftTheme.spacing.lg)) { content() }
    }
}

@Composable
private fun StatTile(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = ElDraftTheme.shape.md,
        shadowElevation = ElDraftTheme.elevation.card,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(ElDraftTheme.spacing.lg),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                value,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.textTertiary),
            )
        }
    }
}

@Preview(showBackground = true, widthDp = 360, heightDp = 760)
@Composable
private fun MatchSummaryPreview() {
    ElDraftTheme {
        MatchSummaryContent(
            state = MatchSummaryUiState(
                isLoading = false,
                summary = MatchSummary(
                    convocatoryId = "c1",
                    validated = true,
                    scannedAt = "2026-06-10T18:52:00",
                    scheduledAt = "2026-06-10T19:00:00",
                    minutesBeforeStart = 8,
                    format = DomainCatalogs.FORMATS.first(),
                    addressText = null,
                    totalMatches = 37,
                    attendancePct = 96.0,
                ),
                arrival = Arrival.EARLY,
                tierProgress = CromoTier.progress(37, 96.0),
            ),
            onRetry = {},
            onClose = {},
        )
    }
}
