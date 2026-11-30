package com.eldraft.android.ui.screens.createdraft

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import com.eldraft.android.R
import com.eldraft.android.ui.components.CardZone
import com.eldraft.android.ui.components.ConvocatoryCardContent
import com.eldraft.android.ui.components.MascotView
import com.eldraft.android.ui.theme.ElDraftTheme
import com.eldraft.data.models.Convocatory
import com.eldraft.domain.convocatory.DraftStep
import com.eldraft.domain.mascot.momentForReview

/** A qué paso lleva tocar cada zona de la tarjeta. */
private fun CardZone.step(): DraftStep = when (this) {
    CardZone.FORMAT, CardZone.SLOTS, CardZone.POSITIONS -> DraftStep.LINEUP
    CardZone.ADDRESS -> DraftStep.LOCATION
    CardZone.SCHEDULE, CardZone.FEE, CardZone.AMBIENTE -> DraftStep.DETAILS
}

/** La etiqueta de equipo prioritario, si está activo: su texto y si ya es válida. */
internal data class TeamBadge(val text: String, val valid: Boolean)

/**
 * Paso 4 del wizard: la convocatoria en vivo, como la verá el jugador en el feed
 * (el mismo [ConvocatoryCardContent] de la lista de "Buscar cupo"), armada desde
 * el formulario en [preview]. Cada zona es tocable (mín. 48dp) y lleva a su paso;
 * las de [invalidZones] se marcan en rojo. Debajo, la mascota con el gesto de
 * [momentForReview]. Publicar va en la barra inferior.
 */
@Composable
internal fun ReviewStep(
    preview: Convocatory,
    invalidZones: Set<CardZone>,
    teamBadge: TeamBadge?,
    onEdit: (DraftStep) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = ElDraftTheme.spacing.xl, vertical = ElDraftTheme.spacing.lg),
        verticalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.md),
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = ElDraftTheme.shape.md,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = ElDraftTheme.elevation.cardRaised),
        ) {
            Column(Modifier.padding(ElDraftTheme.spacing.md)) {
                ConvocatoryCardContent(
                    convocatory = preview,
                    zone = { zone, content ->
                        EditableZone(invalid = zone in invalidZones, onClick = { onEdit(zone.step()) }, content = content)
                    },
                )
                if (teamBadge != null) {
                    Spacer(Modifier.height(ElDraftTheme.spacing.sm))
                    EditableZone(invalid = !teamBadge.valid, onClick = { onEdit(DraftStep.DETAILS) }) {
                        Surface(
                            shape = ElDraftTheme.shape.pill,
                            color = MaterialTheme.colorScheme.tertiary.copy(alpha = ElDraftTheme.alpha.container),
                        ) {
                            Text(
                                teamBadge.text,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (teamBadge.valid) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(horizontal = ElDraftTheme.spacing.md2, vertical = ElDraftTheme.spacing.xs),
                            )
                        }
                    }
                }
            }
        }
        // La mascota acompaña la pista: tranquila si todo está listo, preocupada si
        // queda algo en rojo (incluida la etiqueta de equipo).
        val hasInvalid = invalidZones.isNotEmpty() || teamBadge?.valid == false
        MascotView(
            moment = momentForReview(hasInvalid),
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
        Text(
            stringResource(R.string.create_review_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = ElDraftTheme.alpha.textTertiary),
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * Envoltorio de una zona del resumen: área táctil de al menos 48dp con ripple, un
 * lápiz pequeño como pista de que se edita y, si el dato no vale, fondo y aviso en
 * rojo (como el resumen anterior).
 */
@Composable
private fun EditableZone(invalid: Boolean, onClick: () -> Unit, content: @Composable () -> Unit) {
    Row(
        modifier = Modifier
            .clip(ElDraftTheme.shape.sm)
            .then(
                if (invalid) Modifier.background(MaterialTheme.colorScheme.error.copy(alpha = ElDraftTheme.alpha.containerSoft))
                else Modifier,
            )
            .clickable(onClickLabel = stringResource(R.string.create_review_edit), onClick = onClick)
            .heightIn(min = ElDraftTheme.size.minTouchTarget)
            .padding(horizontal = ElDraftTheme.spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.xs),
    ) {
        // Con peso: el lápiz se mide primero y el contenido (p. ej. las pastillas de
        // posiciones, que se reparten en filas) usa lo que quede.
        Box(Modifier.weight(1f, fill = false)) { content() }
        Icon(
            if (invalid) Icons.Filled.Warning else Icons.Filled.Edit,
            contentDescription = null,
            modifier = Modifier.size(ElDraftTheme.size.iconXs),
            tint = if (invalid) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.textMuted),
        )
    }
}
