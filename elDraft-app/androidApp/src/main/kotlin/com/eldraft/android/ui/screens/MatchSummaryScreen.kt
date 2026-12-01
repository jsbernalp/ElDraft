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
import androidx.compose.material.icons.filled.Info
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.eldraft.android.R
import com.eldraft.android.ui.attendance.MatchSummaryUiState
import com.eldraft.android.ui.attendance.MatchSummaryViewModel
import com.eldraft.android.ui.components.BackTopBar
import com.eldraft.android.ui.components.BadgeMedallion
import com.eldraft.android.ui.components.CelebrationOverlay
import com.eldraft.android.ui.components.badgeCelebrationMessage
import com.eldraft.android.ui.components.badgeCelebrationTitle
import com.eldraft.android.ui.components.nameRes
import com.eldraft.android.ui.components.Confetti
import com.eldraft.android.ui.components.ElDraftButton
import com.eldraft.android.ui.components.ElDraftButtonVariant
import com.eldraft.android.ui.components.EmptyState
import com.eldraft.android.ui.components.LoadingState
import com.eldraft.android.ui.components.MascotView
import com.eldraft.android.ui.components.PointLineRow
import com.eldraft.android.ui.components.StreakFlame
import com.eldraft.android.ui.components.streakMessage
import com.eldraft.android.ui.components.labelRes
import com.eldraft.android.ui.feedback.Sfx
import com.eldraft.android.ui.theme.ElDraftTheme
import com.eldraft.android.util.systemAnimationsEnabled
import com.eldraft.data.models.DomainCatalogs
import com.eldraft.data.models.MatchBadges
import com.eldraft.data.models.MatchPointLine
import com.eldraft.data.models.MatchPoints
import com.eldraft.data.models.MatchSummary
import com.eldraft.data.models.SeasonStreak
import com.eldraft.domain.mascot.MascotMoment
import com.eldraft.domain.match.Arrival
import com.eldraft.domain.profile.CromoTier
import com.eldraft.domain.profile.CromoTierProgress
import com.eldraft.domain.season.MatchBadgesView
import com.eldraft.domain.season.MatchPointsStatus
import com.eldraft.domain.season.MatchPointsView
import com.eldraft.domain.season.StreakView
import org.koin.androidx.compose.koinViewModel
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Resumen del partido de quien acaba de escanear el QR (o lo abre desde "Resumen"
 * en la tarjeta de Mis partidos): mascota celebrando, puntos de confianza (en juego
 * o ganados), insignias (en juego o ganadas con este partido; las ganadas sin ver
 * se celebran), a qué hora llegó, la racha, partidos jugados, asistencia y cuánto
 * le falta para el siguiente nivel del Cromo.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MatchSummaryScreen(
    convocatoryId: String,
    onClose: () -> Unit,
    onOpenBadges: () -> Unit,
    viewModel: MatchSummaryViewModel = koinViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(convocatoryId) { viewModel.load(convocatoryId) }

    // Insignias ganadas con este partido que aún no se celebraron.
    if (state.celebration.isNotEmpty()) {
        CelebrationOverlay(
            moment = MascotMoment.BADGE_EARNED,
            title = badgeCelebrationTitle(state.celebration),
            message = badgeCelebrationMessage(state.celebration),
            actionLabel = stringResource(R.string.badges_celebration_action),
            onAction = {
                viewModel.dismissCelebration()
                onOpenBadges()
            },
            onDismiss = viewModel::dismissCelebration,
            openingSound = Sfx.BADGE,
        )
    }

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

        state.points?.let { points ->
            Spacer(Modifier.height(ElDraftTheme.spacing.xl))
            PointsBlock(points)
        }

        state.badges?.let { badges ->
            Spacer(Modifier.height(ElDraftTheme.spacing.md))
            BadgesBlock(badges)
        }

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

        state.streak?.let { streak ->
            Spacer(Modifier.height(ElDraftTheme.spacing.md))
            StreakRow(streak)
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

/**
 * Puntos de confianza del partido: "+N puntos de confianza" (o "en juego" si aún
 * no se liquida) con sus líneas, y debajo el motivo cuando no suma o falta gente.
 */
@Composable
private fun PointsBlock(points: MatchPointsView) {
    val showTotal = points.lines.isNotEmpty() &&
        points.status in setOf(MatchPointsStatus.PENDING, MatchPointsStatus.AWARDED, MatchPointsStatus.UNKNOWN)
    if (showTotal) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.sm, Alignment.CenterHorizontally),
        ) {
            Text(
                stringResource(R.string.points_value, points.total),
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Black,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                stringResource(
                    if (points.isProjection) R.string.summary_points_pending_label else R.string.summary_points_awarded_label,
                ),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = ElDraftTheme.alpha.textSecondary),
                modifier = Modifier.padding(bottom = ElDraftTheme.spacing.xs),
            )
        }
        Spacer(Modifier.height(ElDraftTheme.spacing.md))
        SummaryCard {
            Column(verticalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.md)) {
                points.lines.forEach { PointLineRow(reason = it.reason, points = it.points) }
            }
        }
    }
    pointsMessage(points)?.let { message ->
        if (showTotal) Spacer(Modifier.height(ElDraftTheme.spacing.md))
        SummaryCard {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.md),
            ) {
                Icon(
                    Icons.Filled.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(ElDraftTheme.size.iconLg),
                )
                Text(
                    message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

/**
 * Insignias del partido: "Insignias en juego" (se ganan si el partido llega a 4)
 * con los medallones en gris, o "Ganaste N insignias con este partido" a color.
 */
@Composable
private fun BadgesBlock(badges: MatchBadgesView) {
    val projection = badges.isProjection
    SummaryCard {
        Column(verticalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.md)) {
            Column {
                Text(
                    if (projection) {
                        stringResource(R.string.summary_badges_pending_title)
                    } else {
                        pluralStringResource(R.plurals.summary_badges_awarded_title, badges.keys.size, badges.keys.size)
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (projection) {
                    Text(
                        stringResource(R.string.summary_badges_pending_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.textSecondary),
                    )
                }
            }
            badges.keys.forEach { key ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.md),
                ) {
                    BadgeMedallion(key, earned = !projection, size = ElDraftTheme.size.badgeSm)
                    Text(
                        stringResource(key.nameRes()),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

/** El porqué de los puntos según el estado; null cuando las líneas lo dicen todo. */
@Composable
private fun pointsMessage(points: MatchPointsView): String? = when (points.status) {
    MatchPointsStatus.PENDING -> if (points.needsMorePlayers) {
        pluralStringResource(
            R.plurals.summary_points_pending_missing,
            points.missingAttendees,
            points.validatedCount,
            points.minAttendees,
            points.missingAttendees,
        )
    } else {
        stringResource(R.string.summary_points_pending_ready, points.validatedCount, points.minAttendees)
    }
    MatchPointsStatus.NOT_ENOUGH_PLAYERS ->
        stringResource(R.string.summary_points_not_enough, points.validatedCount, points.minAttendees)
    MatchPointsStatus.DAILY_CAP -> stringResource(R.string.summary_points_daily_cap)
    MatchPointsStatus.CANCELLED -> stringResource(R.string.summary_points_cancelled)
    MatchPointsStatus.AWARDED, MatchPointsStatus.UNKNOWN -> null
}

/** Fila de racha: la llama (encendida si esta semana ya cuenta) y qué significa. */
@Composable
private fun StreakRow(streak: StreakView) {
    SummaryCard {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.md),
        ) {
            // Alto de la llama en la fila del resumen (one-off, entre iconLg e iconXl).
            StreakFlame(lit = streak.thisWeekPlayed, modifier = Modifier.height(40.dp))
            Column {
                Text(
                    if (streak.streak > 0) {
                        pluralStringResource(R.plurals.summary_streak_title, streak.streak, streak.streak)
                    } else {
                        stringResource(R.string.summary_streak_none)
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    streakMessage(streak),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.textSecondary),
                )
            }
        }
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

@Preview(showBackground = true, widthDp = 360, heightDp = 1000)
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
                points = MatchPointsView.of(
                    MatchPoints(
                        status = "pending",
                        lines = listOf(MatchPointLine("attendance", 20), MatchPointLine("early_arrival", 10)),
                        validatedCount = 2,
                        minAttendees = 4,
                    ),
                ),
                streak = StreakView.of(SeasonStreak(current = 4, best = 6, freezes = 1, thisWeekPlayed = true)),
                badges = MatchBadgesView.of(MatchBadges(status = "pending", keys = listOf("debut", "puntual"))),
            ),
            onRetry = {},
            onClose = {},
        )
    }
}
