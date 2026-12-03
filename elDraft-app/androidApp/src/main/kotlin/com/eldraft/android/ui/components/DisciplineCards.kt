package com.eldraft.android.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.eldraft.android.R
import com.eldraft.android.ui.theme.ElDraftTheme
import com.eldraft.data.models.DomainCatalogs
import com.eldraft.domain.season.CardColor
import com.eldraft.domain.season.CardReason
import com.eldraft.domain.season.CardTally
import com.eldraft.domain.season.CardView
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/*
 * Tarjetas de árbitro (capa 3c). Las tarjetas no bloquean nada: en el Cromo y en
 * postulantes solo se ve el color y cuántas hay activas ([CardTallyRow]); el
 * motivo y el avance para limpiarlas, solo en la Disciplina propia
 * ([DisciplineCard]).
 */

/** Proporción ancho/alto de una tarjeta de árbitro (más alta que ancha). */
private const val CARD_ASPECT = 0.75f

/** Leve inclinación del pictograma, como la tarjeta en la mano del árbitro. */
private const val CARD_TILT_DEGREES = -8f

/** Color de marca de cada tarjeta. */
@Composable
@ReadOnlyComposable
fun CardColor.tint(): Color = when (this) {
    CardColor.YELLOW -> ElDraftTheme.colors.cardYellow
    CardColor.RED -> ElDraftTheme.colors.cardRed
}

/** Nombre del color ("Amarilla"/"Roja"). */
fun CardColor.nameRes(): Int = when (this) {
    CardColor.YELLOW -> R.string.card_yellow
    CardColor.RED -> R.string.card_red
}

/** Frase del motivo de la tarjeta, en segunda persona. */
fun CardReason.textRes(): Int = when (this) {
    CardReason.LATE_CANCEL -> R.string.discipline_reason_late_cancel
    CardReason.LATE_WITHDRAW -> R.string.discipline_reason_late_withdraw
    CardReason.NO_SHOW -> R.string.discipline_reason_no_show
    CardReason.ORGANIZER_NO_SHOW -> R.string.discipline_reason_organizer_no_show
}

/** Título del aviso de tarjeta nueva (la mascota brava), por color. */
fun CardColor.noticeTitleRes(): Int = when (this) {
    CardColor.YELLOW -> R.string.card_notice_title_yellow
    CardColor.RED -> R.string.card_notice_title_red
}

/** Mensaje del aviso de tarjeta nueva: el regaño y que se limpia jugando. */
fun CardReason.noticeMessageRes(): Int = when (this) {
    CardReason.LATE_CANCEL -> R.string.card_notice_message_late_cancel
    CardReason.LATE_WITHDRAW -> R.string.card_notice_message_late_withdraw
    CardReason.NO_SHOW -> R.string.card_notice_message_no_show
    CardReason.ORGANIZER_NO_SHOW -> R.string.card_notice_message_organizer_no_show
}

/** Rectángulo de tarjeta de árbitro, del color de [color]. Decorativo: no lleva descripción. */
@Composable
fun CardPictogram(
    color: CardColor,
    modifier: Modifier = Modifier,
    height: Dp = ElDraftTheme.size.cardPictogramSm,
) {
    Box(
        modifier
            .height(height)
            .aspectRatio(CARD_ASPECT)
            .rotate(CARD_TILT_DEGREES)
            .clip(ElDraftTheme.shape.cardPictogram)
            .background(color.tint()),
    )
}

/**
 * Conteo de tarjetas activas por color: pictograma y "×N". Si [tally] está vacío
 * no pinta nada. TalkBack la lee como una frase ("1 tarjeta amarilla activa…").
 */
@Composable
fun CardTallyRow(tally: CardTally, modifier: Modifier = Modifier) {
    if (tally.isEmpty) return
    val parts = buildList {
        if (tally.yellow > 0) add(pluralStringResource(R.plurals.cards_yellow_cd, tally.yellow, tally.yellow))
        if (tally.red > 0) add(pluralStringResource(R.plurals.cards_red_cd, tally.red, tally.red))
    }
    val cd = parts.joinToString(", ")
    Row(
        modifier = modifier.clearAndSetSemantics { contentDescription = cd },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.md),
    ) {
        if (tally.yellow > 0) TallyItem(CardColor.YELLOW, tally.yellow)
        if (tally.red > 0) TallyItem(CardColor.RED, tally.red)
    }
}

@Composable
private fun TallyItem(color: CardColor, count: Int) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.xs),
    ) {
        CardPictogram(color)
        Text(
            stringResource(R.string.cards_count, count),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

private val CARD_DATE_FMT = DateTimeFormatter.ofPattern("EEE d MMM", Locale.forLanguageTag("es"))

/** "Fútbol 5 · sáb 12 dic", solo uno de los dos, o null si no hay ninguno. */
@Composable
private fun cardCaption(view: CardView): String? {
    val format = view.format?.takeIf { it.isNotBlank() }
    val date = view.matchDate?.let { runCatching { LocalDate.parse(it).format(CARD_DATE_FMT) }.getOrNull() }
    return when {
        format != null && date != null -> stringResource(R.string.season_line_meta, format, date)
        else -> format ?: date
    }
}

/**
 * Una tarjeta activa en la Disciplina: pictograma, motivo, partido que la causó (si
 * se conoce) y cuánto falta para limpiarla.
 */
@Composable
fun DisciplineCard(view: CardView, modifier: Modifier = Modifier) {
    val tint = view.color.tint()
    val colorName = stringResource(view.color.nameRes())
    val reason = stringResource(view.reason.textRes())
    val caption = cardCaption(view)
    val remaining = pluralStringResource(R.plurals.discipline_remaining, view.remaining, view.remaining)
    val cd = listOfNotNull(colorName, reason, caption, remaining).joinToString(". ")
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clearAndSetSemantics { contentDescription = cd },
        horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.md),
    ) {
        CardPictogram(view.color, Modifier.padding(top = ElDraftTheme.spacing.xxs), height = ElDraftTheme.size.cardPictogram)
        Column(Modifier.weight(1f)) {
            Text(
                colorName,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.textTertiary),
            )
            Text(
                reason,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            caption?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.textSecondary),
                )
            }
            if (view.goal > 0) {
                Spacer(Modifier.height(ElDraftTheme.spacing.sm))
                LinearProgressIndicator(
                    progress = { view.progress.toFloat() / view.goal },
                    modifier = Modifier
                        .fillMaxWidth()
                        // Grosor de la barra de avance (igual a la de los retos y el Cromo).
                        .height(ElDraftTheme.size.progressBar)
                        .clip(ElDraftTheme.shape.pill),
                    color = tint,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    gapSize = 0.dp,
                    drawStopIndicator = {},
                )
            }
            Spacer(Modifier.height(ElDraftTheme.spacing.xs))
            Text(
                remaining,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.textTertiary),
            )
        }
    }
}

@Preview(showBackground = true, widthDp = 360)
@Composable
private fun DisciplineCardsPreview() {
    ElDraftTheme {
        Column(
            Modifier.padding(ElDraftTheme.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.lg),
        ) {
            CardTallyRow(CardTally(yellow = 2, red = 1))
            DisciplineCard(CardView("c1", CardColor.YELLOW, CardReason.LATE_WITHDRAW, 1, 3, DomainCatalogs.FORMATS.first(), "2026-12-12"))
            DisciplineCard(CardView("c2", CardColor.RED, CardReason.NO_SHOW, 0, 5, null, null))
        }
    }
}
