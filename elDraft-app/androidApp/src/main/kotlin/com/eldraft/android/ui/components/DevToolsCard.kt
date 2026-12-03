package com.eldraft.android.ui.components

import android.content.res.Resources
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Science
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import com.eldraft.android.R
import com.eldraft.android.ui.season.DevAction
import com.eldraft.android.ui.season.DevResult
import com.eldraft.android.ui.season.DevToolsUiState
import com.eldraft.android.ui.theme.ElDraftTheme
import com.eldraft.data.models.DevCycleReport
import com.eldraft.domain.season.QuestKey
import com.eldraft.domain.season.QuestTier

private val PICKER_TIERS = listOf(QuestTier.EASY, QuestTier.MEDIUM, QuestTier.HARD)

/**
 * Tarjeta "Herramientas de prueba" de Tu temporada. Solo se pinta con el perfil de
 * pruebas del backend (lo decide quien la llama). Corre el ciclo de gamificación,
 * pasa una semana (con confirmación: mueve los datos de la base local) y cambia los
 * retos de la semana, sorteados o elegidos uno por nivel. Mientras una acción
 * corre, todos los botones se deshabilitan; debajo queda el desenlace de la última.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DevToolsCard(
    state: DevToolsUiState,
    onRunCycle: () -> Unit,
    onAdvanceWeek: () -> Unit,
    onRerollQuests: (keys: List<String>?) -> Unit,
    modifier: Modifier = Modifier,
) {
    var confirmWeek by rememberSaveable { mutableStateOf(false) }
    var showPicker by rememberSaveable { mutableStateOf(false) }
    val picked = remember { mutableStateMapOf<QuestTier, QuestKey>() }
    val busy = state.isBusy
    val resources = LocalContext.current.resources

    Surface(
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        shape = ElDraftTheme.shape.lg,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(ElDraftTheme.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.md),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.sm),
            ) {
                Icon(Icons.Filled.Science, contentDescription = null, modifier = Modifier.size(ElDraftTheme.size.iconLg))
                Text(
                    stringResource(R.string.devtools_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            }
            Text(stringResource(R.string.devtools_subtitle), style = MaterialTheme.typography.bodySmall)

            ElDraftButton(
                text = stringResource(R.string.devtools_run_cycle),
                onClick = onRunCycle,
                variant = ElDraftButtonVariant.Secondary,
                enabled = !busy,
                loading = state.running == DevAction.RUN_CYCLE,
                modifier = Modifier.fillMaxWidth(),
            )
            ElDraftButton(
                text = stringResource(R.string.devtools_advance_week),
                onClick = { confirmWeek = true },
                variant = ElDraftButtonVariant.Danger,
                enabled = !busy,
                loading = state.running == DevAction.ADVANCE_WEEK,
                modifier = Modifier.fillMaxWidth(),
            )
            ElDraftButton(
                text = stringResource(R.string.devtools_reroll_quests),
                onClick = { onRerollQuests(null) },
                variant = ElDraftButtonVariant.Secondary,
                enabled = !busy,
                loading = state.running == DevAction.REROLL_QUESTS && !showPicker,
                modifier = Modifier.fillMaxWidth(),
            )
            TextButton(onClick = { showPicker = !showPicker }, enabled = !busy) {
                Text(stringResource(if (showPicker) R.string.devtools_pick_quests_hide else R.string.devtools_pick_quests))
            }
            if (showPicker) {
                Text(stringResource(R.string.devtools_pick_quests_hint), style = MaterialTheme.typography.bodySmall)
                PICKER_TIERS.forEach { tier ->
                    Text(
                        stringResource(tier.labelRes()),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.xs2)) {
                        QuestKey.entries.filter { it.tier == tier }.forEach { key ->
                            FilterChip(
                                selected = picked[tier] == key,
                                onClick = { picked[tier] = key },
                                enabled = !busy,
                                label = { Text(pluralStringResource(key.family.textRes(), key.goal, key.goal)) },
                            )
                        }
                    }
                }
                ElDraftButton(
                    text = stringResource(R.string.devtools_apply_quests),
                    onClick = { onRerollQuests(PICKER_TIERS.mapNotNull { picked[it]?.key }) },
                    variant = ElDraftButtonVariant.Secondary,
                    enabled = !busy && PICKER_TIERS.all { picked[it] != null },
                    loading = state.running == DevAction.REROLL_QUESTS,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            val outcome = state.error ?: state.result?.let { devResultMessage(resources, it) }
            outcome?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (state.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onTertiaryContainer,
                )
            }
        }
    }

    if (confirmWeek) {
        AlertDialog(
            onDismissRequest = { confirmWeek = false },
            title = { Text(stringResource(R.string.devtools_week_confirm_title)) },
            text = { Text(stringResource(R.string.devtools_week_confirm_message)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmWeek = false
                    onAdvanceWeek()
                }) {
                    Text(stringResource(R.string.devtools_week_confirm_action), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmWeek = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}

/** El desenlace de una acción de pruebas, en una frase (para la tarjeta y el snackbar). */
fun devResultMessage(resources: Resources, result: DevResult): String = when (result) {
    is DevResult.Cycle -> cycleMessage(resources, result.report)
    is DevResult.Week -> resources.getString(
        R.string.devtools_result_week,
        result.report.shiftedRows,
        result.report.currentWeekStart,
    ) + " " + cycleMessage(resources, result.report.cycle)
    is DevResult.Quests -> resources.getString(
        R.string.devtools_result_quests,
        result.result.quests.joinToString(" · ") { quest ->
            val key = QuestKey.fromKey(quest.key)
            resources.getQuantityString(key.family.textRes(), quest.goal, quest.goal)
        },
    )
}

private fun cycleMessage(resources: Resources, report: DevCycleReport): String {
    val base = resources.getString(
        R.string.devtools_result_cycle,
        report.pointsSettled,
        report.badgesEvaluated,
        report.sportsmanshipSettled,
        report.sportsmanshipBadgesEvaluated,
        report.weeksClosed,
        report.streakReminders,
        report.leaguesClosed,
        report.leagueMembersAssigned,
        report.leaguePushes,
    )
    if (!report.hasFailures) return base
    val failed = report.failures.joinToString(", ") { "${it.step} (${it.message})" }
    return base + " " + resources.getString(R.string.devtools_result_failures, failed)
}
