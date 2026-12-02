package com.eldraft.android.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.eldraft.android.R
import com.eldraft.android.ui.theme.ElDraftTheme
import com.eldraft.data.models.Quest
import com.eldraft.domain.season.QuestView

/**
 * Un reto de la semana: ícono de su familia, qué hay que hacer, nivel y puntos, y
 * la barra de avance ("1/2"). Completo, la pastilla pasa a verde con un chulo.
 * TalkBack lo lee como una sola frase.
 */
@Composable
fun QuestRow(quest: QuestView, modifier: Modifier = Modifier) {
    val text = pluralStringResource(quest.family.textRes(), quest.goal, quest.goal)
    val tier = stringResource(quest.tier.labelRes())
    val cd = if (quest.completed) {
        stringResource(R.string.season_quests_cd_done, text, tier, quest.points)
    } else {
        stringResource(R.string.season_quests_cd_progress, text, tier, quest.points, quest.progress, quest.goal)
    }
    val done = quest.completed
    val tint = if (done) ElDraftTheme.colors.success else MaterialTheme.colorScheme.primary
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clearAndSetSemantics { contentDescription = cd },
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
            Icon(
                if (done) Icons.Filled.Check else quest.family.icon(),
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(ElDraftTheme.size.iconLg),
            )
        }
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    stringResource(R.string.points_value, quest.points),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (done) ElDraftTheme.colors.success else MaterialTheme.colorScheme.onSurface,
                )
            }
            Spacer(Modifier.height(ElDraftTheme.spacing.xs))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.sm),
            ) {
                LinearProgressIndicator(
                    progress = { quest.fraction },
                    modifier = Modifier
                        .weight(1f)
                        // Grosor de la barra de avance del reto (igual a la del Cromo).
                        .height(ElDraftTheme.size.progressBar)
                        .clip(ElDraftTheme.shape.pill),
                    color = tint,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    gapSize = 0.dp,
                    drawStopIndicator = {},
                )
                Text(
                    if (done) tier else stringResource(R.string.season_quests_progress, quest.progress, quest.goal, tier),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.textTertiary),
                )
            }
        }
    }
}

@Preview(showBackground = true, widthDp = 360)
@Composable
private fun QuestRowPreview() {
    ElDraftTheme {
        Column(
            modifier = Modifier.padding(ElDraftTheme.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.md),
        ) {
            QuestRow(QuestView.of(Quest("easy", "early_1", 1, 1, 5, "2026-12-01T10:51:58")))
            QuestRow(QuestView.of(Quest("medium", "play_2", 2, 1, 10, null)))
            QuestRow(QuestView.of(Quest("hard", "fair_play_2", 2, 0, 15, null)))
        }
    }
}
