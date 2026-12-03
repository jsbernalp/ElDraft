package com.eldraft.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.eldraft.android.R
import com.eldraft.android.ui.components.BackTopBar
import com.eldraft.android.ui.components.BadgeMedallion
import com.eldraft.android.ui.components.CelebrationOverlay
import com.eldraft.android.ui.components.DevToolsCard
import com.eldraft.android.ui.components.DisciplineCard
import com.eldraft.android.ui.components.devResultMessage
import com.eldraft.android.ui.components.QuestRow
import com.eldraft.android.ui.components.badgeCelebrationMessage
import com.eldraft.android.ui.components.badgeCelebrationTitle
import com.eldraft.android.ui.components.ElDraftButton
import com.eldraft.android.ui.components.ElDraftButtonVariant
import com.eldraft.android.ui.components.EmptyState
import com.eldraft.android.ui.components.LeagueSeasonCard
import com.eldraft.android.ui.components.LoadingState
import com.eldraft.android.ui.components.MascotView
import com.eldraft.android.ui.components.PointLineRow
import com.eldraft.android.ui.components.ScreenHeader
import com.eldraft.android.ui.components.StreakFlame
import com.eldraft.android.ui.components.streakMessage
import com.eldraft.android.ui.feedback.Sfx
import com.eldraft.android.ui.rules.LocalGameRules
import com.eldraft.android.ui.season.DevToolsViewModel
import com.eldraft.android.ui.season.SeasonUiState
import com.eldraft.android.ui.season.SeasonViewModel
import com.eldraft.android.ui.theme.ElDraftTheme
import com.eldraft.data.models.PlayerCard
import com.eldraft.data.models.PointLine
import com.eldraft.data.models.Quest
import com.eldraft.data.models.Season
import com.eldraft.data.models.SeasonDiscipline
import com.eldraft.data.models.SeasonStreak
import com.eldraft.data.models.SeasonWeek
import com.eldraft.domain.mascot.MascotMoment
import com.eldraft.domain.mascot.momentForStreak
import com.eldraft.domain.season.DisciplineView
import com.eldraft.domain.season.LeagueSummaryView
import com.eldraft.domain.season.PointReason
import com.eldraft.domain.season.SeasonBadgesView
import com.eldraft.domain.season.SeasonQuestsView
import com.eldraft.domain.season.StreakView
import com.eldraft.domain.season.WeekMark
import org.koin.androidx.compose.koinViewModel
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * "Tu temporada": la racha semanal con su franja de 8 semanas, los comodines (se
 * gastan solos al cerrar la semana: no hay botón), los retos de la semana, la fila
 * de insignias (abre Insignias), los puntos de confianza y la regla de cómo se
 * ganan. Al entrar celebra las insignias ganadas sin ver. Se abre desde el chip de
 * racha del Perfil y desde el push `streak_at_risk` (eldraft://season).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SeasonScreen(
    onBack: () -> Unit,
    onOpenBadges: () -> Unit,
    onOpenLeague: () -> Unit,
    viewModel: SeasonViewModel = koinViewModel(),
    devToolsViewModel: DevToolsViewModel = koinViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val devState by devToolsViewModel.state.collectAsStateWithLifecycle()
    val isTesting = LocalGameRules.current.isTesting
    val snackbarHostState = remember { SnackbarHostState() }
    val resources = LocalContext.current.resources
    LaunchedEffect(Unit) { viewModel.load() }

    // Al terminar una herramienta de prueba: si salió bien se recarga la temporada
    // (racha, retos, puntos) y se cuenta qué hizo; si falló, el motivo. Va por
    // snackbar porque si el backend ya no está en pruebas la tarjeta desaparece.
    // Lo ya contado sobrevive a rotar: no se repite el aviso ni la recarga.
    var seenFinished by rememberSaveable { mutableIntStateOf(devState.finished) }
    LaunchedEffect(devState.finished) {
        if (devState.finished == seenFinished) return@LaunchedEffect
        seenFinished = devState.finished
        val error = devState.error
        val result = devState.result
        if (error == null) viewModel.load()
        val message = error ?: result?.let { devResultMessage(resources, it) } ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
    }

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
        topBar = { BackTopBar(onBack = onBack) },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            SeasonContent(
                state = state,
                onRetry = viewModel::load,
                onOpenBadges = onOpenBadges,
                onOpenLeague = onOpenLeague,
                devTools = {
                    // Solo con el perfil de pruebas del backend.
                    if (isTesting) {
                        Spacer(Modifier.height(ElDraftTheme.spacing.xl))
                        DevToolsCard(
                            state = devState,
                            onRunCycle = devToolsViewModel::runCycle,
                            onAdvanceWeek = devToolsViewModel::advanceWeek,
                            onRerollQuests = devToolsViewModel::rerollQuests,
                        )
                    }
                },
            )
        }
    }
}

@Composable
private fun SeasonContent(
    state: SeasonUiState,
    onRetry: () -> Unit,
    onOpenBadges: () -> Unit,
    onOpenLeague: () -> Unit,
    devTools: @Composable () -> Unit = {},
) {
    val season = state.season
    val streak = state.streak
    when {
        season == null && state.isLoading -> LoadingState()
        season == null || streak == null -> Column(
            modifier = Modifier.fillMaxSize().padding(ElDraftTheme.spacing.xl),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            EmptyState(
                title = state.error ?: stringResource(R.string.season_error_title),
                message = stringResource(R.string.season_error_hint),
                moment = MascotMoment.IDLE,
                modifier = Modifier.weight(1f, fill = false),
            )
            ElDraftButton(
                text = stringResource(R.string.season_retry),
                onClick = onRetry,
                variant = ElDraftButtonVariant.Secondary,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        else -> SeasonBody(season, streak, state.quests, state.badges, state.discipline, state.league, onOpenBadges, onOpenLeague, devTools)
    }
}

@Composable
private fun SeasonBody(
    season: Season,
    streak: StreakView,
    quests: SeasonQuestsView?,
    badges: SeasonBadgesView?,
    discipline: DisciplineView?,
    league: LeagueSummaryView?,
    onOpenBadges: () -> Unit,
    onOpenLeague: () -> Unit,
    devTools: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = ElDraftTheme.spacing.lg, vertical = ElDraftTheme.spacing.sm),
    ) {
        ScreenHeader(title = stringResource(R.string.season_title), subtitle = weekLine(season, streak))
        Spacer(Modifier.height(ElDraftTheme.spacing.lg))
        StreakCard(streak, season.weeks)
        Spacer(Modifier.height(ElDraftTheme.spacing.md))
        FreezeCard(streak)

        quests?.let {
            SectionTitle(stringResource(R.string.season_quests_title))
            SeasonCard { QuestsCard(it) }
        }
        badges?.let {
            Spacer(Modifier.height(ElDraftTheme.spacing.md))
            BadgesRow(it, onOpenBadges)
        }
        // Null = backend anterior a la Liga del barrio: no hay tarjeta.
        league?.let {
            Spacer(Modifier.height(ElDraftTheme.spacing.md))
            LeagueSeasonCard(it, onOpenLeague)
        }
        // Null = backend anterior a las tarjetas: no hay sección.
        discipline?.let {
            SectionTitle(stringResource(R.string.discipline_title))
            SeasonCard { DisciplineSection(it) }
        }

        SectionTitle(stringResource(R.string.season_points_title))
        Row(horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.md)) {
            PointsTile(stringResource(R.string.season_points_total), season.totalPoints, Modifier.weight(1f))
            PointsTile(stringResource(R.string.season_points_week), season.weekPoints, Modifier.weight(1f))
            PointsTile(stringResource(R.string.season_points_pending), season.pendingPoints, Modifier.weight(1f))
        }
        Spacer(Modifier.height(ElDraftTheme.spacing.md))
        SeasonCard { RecentPoints(season) }

        SectionTitle(stringResource(R.string.season_how_title))
        SeasonCard { HowToEarn() }
        devTools()
        Spacer(Modifier.height(ElDraftTheme.spacing.xl))
    }
}

/** "Semana 48 · quedan 3 días"; sin fechas, solo "Semana 48"; sin semana, el lema. */
@Composable
private fun weekLine(season: Season, streak: StreakView): String {
    val days = streak.daysLeft
    return when {
        season.isoWeek <= 0 -> stringResource(R.string.season_subtitle)
        days == null -> stringResource(R.string.season_week, season.isoWeek)
        else -> pluralStringResource(R.plurals.season_week_days, days, season.isoWeek, days)
    }
}

@Composable
private fun SectionTitle(text: String) {
    Spacer(Modifier.height(ElDraftTheme.spacing.xl))
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onBackground,
    )
    Spacer(Modifier.height(ElDraftTheme.spacing.md))
}

@Composable
private fun SeasonCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = ElDraftTheme.shape.lg,
        shadowElevation = ElDraftTheme.elevation.card,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(ElDraftTheme.spacing.lg), content = content)
    }
}

// ---------------------------------------------------------------------------
// Racha
// ---------------------------------------------------------------------------

@Composable
private fun StreakCard(streak: StreakView, weeks: List<SeasonWeek>) {
    SeasonCard {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.md),
        ) {
            Box(contentAlignment = Alignment.BottomCenter) {
                // Alto de la llama grande de la racha (one-off; el ancho sale de su proporción).
                StreakFlame(lit = streak.thisWeekPlayed, modifier = Modifier.height(72.dp))
                Text(
                    streak.streak.toString(),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Black,
                    color = if (streak.thisWeekPlayed) {
                        ElDraftTheme.colors.edgePrimary
                    } else {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.textSecondary)
                    },
                    modifier = Modifier.padding(bottom = ElDraftTheme.spacing.sm),
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    pluralStringResource(R.plurals.season_streak_label, streak.streak, streak.streak),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(ElDraftTheme.spacing.xxs))
                Text(
                    streakMessage(streak),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.textSecondary),
                )
                if (streak.best > 0) {
                    Spacer(Modifier.height(ElDraftTheme.spacing.xs))
                    Text(
                        pluralStringResource(R.plurals.streak_best, streak.best, streak.best),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.textTertiary),
                    )
                }
            }
            MascotView(moment = momentForStreak(streak.status), size = ElDraftTheme.size.mascotSm)
        }
        if (weeks.isNotEmpty()) {
            Spacer(Modifier.height(ElDraftTheme.spacing.lg))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                weeks.forEach { WeekDot(it, streak.thisWeekPlayed) }
            }
        }
    }
}

/** Cómo se pinta un círculo de la franja. */
private enum class DotStyle { PLAYED, FROZEN, MISSED, CURRENT_PENDING, EMPTY }

private fun dotStyle(mark: WeekMark, thisWeekPlayed: Boolean): DotStyle = when (mark) {
    WeekMark.PLAYED -> DotStyle.PLAYED
    WeekMark.CURRENT -> if (thisWeekPlayed) DotStyle.PLAYED else DotStyle.CURRENT_PENDING
    WeekMark.FROZEN -> DotStyle.FROZEN
    WeekMark.MISSED -> DotStyle.MISSED
    WeekMark.NONE, WeekMark.UNKNOWN -> DotStyle.EMPTY
}

@Composable
private fun WeekDot(week: SeasonWeek, thisWeekPlayed: Boolean) {
    val mark = WeekMark.fromKey(week.mark)
    val style = dotStyle(mark, thisWeekPlayed)
    val cd = when {
        mark == WeekMark.CURRENT && thisWeekPlayed -> stringResource(R.string.season_week_cd_current_played, week.isoWeek)
        mark == WeekMark.CURRENT -> stringResource(R.string.season_week_cd_current_pending, week.isoWeek)
        style == DotStyle.PLAYED -> stringResource(R.string.season_week_cd_played, week.isoWeek)
        style == DotStyle.FROZEN -> stringResource(R.string.season_week_cd_frozen, week.isoWeek)
        style == DotStyle.MISSED -> stringResource(R.string.season_week_cd_missed, week.isoWeek)
        else -> stringResource(R.string.season_week_cd_none, week.isoWeek)
    }
    val colors = ElDraftTheme.colors
    val scheme = MaterialTheme.colorScheme
    val (background, icon, tint) = when (style) {
        DotStyle.PLAYED -> Triple(colors.streakFlame, Icons.Filled.Check, scheme.onPrimary)
        DotStyle.FROZEN -> Triple(colors.freezeContainer, Icons.Filled.AcUnit, colors.freeze)
        DotStyle.MISSED -> Triple(
            scheme.surfaceVariant,
            Icons.Filled.Close,
            scheme.onSurface.copy(alpha = ElDraftTheme.alpha.textMuted),
        )
        DotStyle.CURRENT_PENDING, DotStyle.EMPTY -> Triple<Color, ImageVector?, Color>(scheme.surface, null, scheme.onSurface)
    }
    Column(
        modifier = Modifier.clearAndSetSemantics { contentDescription = cd },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.xs),
    ) {
        val border = when (style) {
            DotStyle.CURRENT_PENDING -> Modifier.border(ElDraftTheme.size.borderStrong, scheme.primary, CircleShape)
            DotStyle.EMPTY -> Modifier.border(ElDraftTheme.size.borderHairline, scheme.outline, CircleShape)
            else -> Modifier
        }
        Box(
            modifier = Modifier
                // Diámetro de cada semana de la franja: caben 8 en un teléfono de 320 dp.
                .size(28.dp)
                .clip(CircleShape)
                .background(background)
                .then(border),
            contentAlignment = Alignment.Center,
        ) {
            icon?.let { Icon(it, contentDescription = null, tint = tint, modifier = Modifier.size(ElDraftTheme.size.iconSm)) }
        }
        Text(
            stringResource(R.string.season_week_short, week.isoWeek),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (mark == WeekMark.CURRENT) FontWeight.Bold else FontWeight.Normal,
            color = if (mark == WeekMark.CURRENT) {
                scheme.primary
            } else {
                scheme.onSurface.copy(alpha = ElDraftTheme.alpha.textTertiary)
            },
        )
    }
}

// ---------------------------------------------------------------------------
// Comodines
// ---------------------------------------------------------------------------

@Composable
private fun FreezeCard(streak: StreakView) {
    val onContainer = ElDraftTheme.colors.onFreezeContainer
    Surface(
        color = ElDraftTheme.colors.freezeContainer,
        shape = ElDraftTheme.shape.lg,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(ElDraftTheme.spacing.lg),
            horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.md),
        ) {
            Icon(
                Icons.Filled.AcUnit,
                contentDescription = null,
                tint = ElDraftTheme.colors.freeze,
                modifier = Modifier.size(ElDraftTheme.size.iconLg),
            )
            Column(Modifier.weight(1f)) {
                Text(
                    pluralStringResource(R.plurals.freeze_title, streak.freezes, streak.freezes, streak.maxFreezes),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = onContainer,
                )
                Spacer(Modifier.height(ElDraftTheme.spacing.xxs))
                Text(
                    stringResource(R.string.freeze_rule),
                    style = MaterialTheme.typography.bodySmall,
                    color = onContainer,
                )
                Spacer(Modifier.height(ElDraftTheme.spacing.sm))
                val next = streak.playsToNextFreeze
                Text(
                    when {
                        next == null -> stringResource(R.string.freeze_max)
                        next == 0 -> stringResource(R.string.freeze_next_secured)
                        else -> pluralStringResource(R.plurals.freeze_next, next, next)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = onContainer,
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Retos de la semana
// ---------------------------------------------------------------------------

/** Los 3 retos (fácil, medio, difícil) con sus barras, los puntos y los días que quedan. */
@Composable
private fun ColumnScope.QuestsCard(quests: SeasonQuestsView) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            quests.daysLeft?.let { pluralStringResource(R.plurals.season_quests_days_left, it, it) }.orEmpty(),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.textTertiary),
            modifier = Modifier.weight(1f),
        )
        Text(
            stringResource(R.string.season_quests_points, quests.earnedPoints, quests.totalPoints),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
        )
    }
    Spacer(Modifier.height(ElDraftTheme.spacing.md))
    Column(verticalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.lg)) {
        quests.quests.forEach { QuestRow(it) }
    }
    Spacer(Modifier.height(ElDraftTheme.spacing.md))
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.md),
    ) {
        if (quests.allCompleted) MascotView(moment = MascotMoment.BADGE_EARNED, size = ElDraftTheme.size.mascotSm)
        Text(
            stringResource(if (quests.allCompleted) R.string.season_quests_all_done else R.string.season_quests_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.textSecondary),
        )
    }
}

// ---------------------------------------------------------------------------
// Insignias
// ---------------------------------------------------------------------------

/** "Insignias 2/9 · Ver todas": una fila tocable que abre la pantalla Insignias. */
@Composable
private fun BadgesRow(badges: SeasonBadgesView, onOpenBadges: () -> Unit) {
    val cd = stringResource(R.string.season_badges_open_cd, badges.earned, badges.total)
    val left = badges.total - badges.earned
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = ElDraftTheme.shape.lg,
        shadowElevation = ElDraftTheme.elevation.card,
        onClick = onOpenBadges,
        modifier = Modifier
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
            BadgeMedallion(Icons.Filled.EmojiEvents, earned = badges.earned > 0, size = ElDraftTheme.size.badgeSm)
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.season_badges_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.width(ElDraftTheme.spacing.sm))
                    Text(
                        stringResource(R.string.season_badges_count, badges.earned, badges.total),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Text(
                    when {
                        badges.earned == 0 -> stringResource(R.string.season_badges_none)
                        left <= 0 -> stringResource(R.string.season_badges_all)
                        else -> pluralStringResource(R.plurals.season_badges_left, left, left)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.textSecondary),
                )
            }
            Text(
                stringResource(R.string.season_badges_see_all),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
            )
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(ElDraftTheme.size.iconMd),
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Disciplina (tarjetas)
// ---------------------------------------------------------------------------

/**
 * Tarjetas activas con su motivo y su avance; sin tarjetas, un mensaje positivo.
 * Siempre cierra con la aclaración de que no bloquean y cómo se limpian.
 */
@Composable
private fun ColumnScope.DisciplineSection(discipline: DisciplineView) {
    if (discipline.isEmpty) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.sm),
        ) {
            Icon(
                Icons.Filled.Check,
                contentDescription = null,
                tint = ElDraftTheme.colors.success,
                modifier = Modifier.size(ElDraftTheme.size.iconMd),
            )
            Text(
                stringResource(R.string.discipline_empty),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.lg)) {
            discipline.cards.forEach { DisciplineCard(it) }
        }
    }
    Spacer(Modifier.height(ElDraftTheme.spacing.md))
    Text(
        stringResource(R.string.discipline_hint),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.textSecondary),
    )
}

// ---------------------------------------------------------------------------
// Puntos
// ---------------------------------------------------------------------------

@Composable
private fun PointsTile(label: String, value: Int, modifier: Modifier = Modifier) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = ElDraftTheme.shape.md,
        shadowElevation = ElDraftTheme.elevation.card,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(vertical = ElDraftTheme.spacing.md, horizontal = ElDraftTheme.spacing.sm),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                value.toString(),
                style = MaterialTheme.typography.headlineSmall,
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

private val LINE_DATE_FMT = DateTimeFormatter.ofPattern("EEE d MMM", Locale.forLanguageTag("es"))

/** "sáb 28 nov" a partir de "yyyy-MM-dd" (o de un ISO con hora); null si no se entiende. */
private fun formatLineDate(date: String?): String? = date?.let {
    runCatching { LocalDate.parse(it.take(10)).format(LINE_DATE_FMT) }.getOrNull()
}

@Composable
private fun lineCaption(line: PointLine): String? {
    val format = line.format?.takeIf { it.isNotBlank() }
    val date = formatLineDate(line.matchDate)
    return when {
        format != null && date != null -> stringResource(R.string.season_line_meta, format, date)
        else -> format ?: date
    }
}

@Composable
private fun RecentPoints(season: Season) {
    val lines = season.recentPoints
    if (lines.isEmpty()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.md),
        ) {
            MascotView(moment = MascotMoment.IDLE, size = ElDraftTheme.size.mascotSm)
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.season_points_empty_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    stringResource(
                        if (season.pendingPoints > 0) R.string.season_points_empty_pending else R.string.season_points_empty_message,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.textSecondary),
                )
            }
        }
        return
    }
    Text(
        stringResource(R.string.season_points_recent),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.textTertiary),
    )
    lines.forEachIndexed { i, line ->
        if (i > 0) {
            HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.divider))
        }
        PointLineRow(
            reason = PointReason.fromKey(line.reason),
            points = line.points,
            caption = lineCaption(line),
            modifier = Modifier.padding(vertical = ElDraftTheme.spacing.sm),
        )
    }
}

// ---------------------------------------------------------------------------
// ¿Cómo se gana?
// ---------------------------------------------------------------------------

@Composable
private fun HowToEarn() {
    Text(
        stringResource(R.string.season_rule),
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurface,
    )
    Spacer(Modifier.height(ElDraftTheme.spacing.md))
    RuleHeading(stringResource(R.string.season_rule_adds), ElDraftTheme.colors.success)
    listOf(
        R.string.season_rule_attendance,
        R.string.season_rule_early,
        R.string.season_rule_organized,
        R.string.season_rule_sportsmanship,
        R.string.season_rule_quest,
    ).forEach { RuleItem(stringResource(it), Icons.Filled.Add, ElDraftTheme.colors.success) }
    Spacer(Modifier.height(ElDraftTheme.spacing.md))
    RuleHeading(stringResource(R.string.season_rule_not_adds), MaterialTheme.colorScheme.error)
    listOf(R.string.season_rule_apply, R.string.season_rule_open_app)
        .forEach { RuleItem(stringResource(it), Icons.Filled.Close, MaterialTheme.colorScheme.error) }
    Spacer(Modifier.height(ElDraftTheme.spacing.md))
    Text(
        stringResource(R.string.season_rule_fine_print),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.textTertiary),
    )
}

@Composable
private fun RuleHeading(text: String, color: Color) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Bold,
        color = color,
    )
    Spacer(Modifier.height(ElDraftTheme.spacing.xs))
}

@Composable
private fun RuleItem(text: String, icon: ImageVector, tint: Color) {
    Row(
        modifier = Modifier.padding(vertical = ElDraftTheme.spacing.xxs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.sm),
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(ElDraftTheme.size.iconSm))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Preview(showBackground = true, widthDp = 360, heightDp = 2000)
@Composable
private fun SeasonPreview() {
    val season = Season(
        totalPoints = 245,
        weekPoints = 30,
        pendingPoints = 30,
        today = "2026-11-27",
        weekStart = "2026-11-23",
        weekEnd = "2026-11-29",
        isoWeek = 48,
        streak = SeasonStreak(current = 5, best = 7, freezes = 1, maxFreezes = 2, weeksPerFreeze = 4, thisWeekPlayed = false),
        weeks = listOf(
            SeasonWeek("2026-10-05", 41, "played"),
            SeasonWeek("2026-10-12", 42, "missed"),
            SeasonWeek("2026-10-19", 43, "played"),
            SeasonWeek("2026-10-26", 44, "played"),
            SeasonWeek("2026-11-02", 45, "frozen"),
            SeasonWeek("2026-11-09", 46, "played"),
            SeasonWeek("2026-11-16", 47, "played"),
            SeasonWeek("2026-11-23", 48, "current"),
        ),
        recentPoints = listOf(
            PointLine("c1", "attendance", 20, "2026-11-21", format = "Fútbol 7"),
            PointLine("c1", "early_arrival", 10, "2026-11-21", format = "Fútbol 7"),
            PointLine("c2", "sportsmanship", 10, "2026-11-18", format = "Fútbol 5"),
            PointLine("c2", "quest_medium", 10, "2026-11-18", format = "Fútbol 5"),
        ),
        quests = listOf(
            Quest("easy", "early_1", 1, 1, 5, "2026-11-21T18:50:00"),
            Quest("medium", "play_2", 2, 1, 10, null),
            Quest("hard", "new_venue_2", 2, 0, 15, null),
        ),
        badgesEarned = 2,
        badgesTotal = 9,
        discipline = SeasonDiscipline(
            cards = listOf(PlayerCard(id = "k1", color = "yellow", reason = "late_withdraw", progress = 1, goal = 3, seen = true)),
        ),
    )
    ElDraftTheme {
        SeasonContent(
            state = SeasonUiState(
                isLoading = false,
                season = season,
                streak = StreakView.of(season),
                quests = SeasonQuestsView.of(season),
                badges = SeasonBadgesView.of(season),
                discipline = DisciplineView.of(season),
            ),
            onRetry = {},
            onOpenBadges = {},
            onOpenLeague = {},
        )
    }
}
