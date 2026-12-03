package com.eldraft.android.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.LocalOffer
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import com.eldraft.android.R
import com.eldraft.android.ui.rules.LocalGameRules
import com.eldraft.android.ui.theme.ElDraftTheme
import com.eldraft.data.models.Convocatory
import com.eldraft.domain.convocatory.displaySlots
import com.eldraft.domain.match.ScanWindow
import com.eldraft.domain.match.minutesSinceStart
import com.eldraft.domain.match.scanWindow
import kotlinx.coroutines.delay
import kotlinx.datetime.toJavaLocalDateTime
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val CARD_DATE_FMT = DateTimeFormatter.ofPattern("EEE d MMM", Locale("es"))
private val CARD_TIME_FMT = DateTimeFormatter.ofPattern("h:mm a", Locale("es"))

/**
 * Formatea un `scheduledAt` en ISO_LOCAL_DATE_TIME a algo legible
 * (p. ej. "vie 13 jun · 20:30"). Devuelve null si no se puede parsear.
 */
fun formatSchedule(scheduledAt: String): String? = runCatching {
    val dt = LocalDateTime.parse(scheduledAt)
    "${dt.format(CARD_DATE_FMT)} · ${dt.format(CARD_TIME_FMT)}"
}.getOrNull()

/** Hora con el formato de las cards ("6:00 p. m."). */
fun formatCardTime(time: kotlinx.datetime.LocalDateTime): String =
    time.toJavaLocalDateTime().format(CARD_TIME_FMT)

/** Fecha y hora con el formato de las cards ("vie 13 jun · 6:00 p. m."). */
fun formatCardDateTime(time: kotlinx.datetime.LocalDateTime): String {
    val dt = time.toJavaLocalDateTime()
    return "${dt.format(CARD_DATE_FMT)} · ${dt.format(CARD_TIME_FMT)}"
}

/** Cada cuánto se reevalúa la ventana del QR mientras la card está en pantalla. */
private const val SCAN_WINDOW_TICK_MS = 15_000L

/**
 * Estado de la ventana del QR ([scanWindow] de shared), reevaluado cada 15 s para
 * que "Mostrar QR" / "Ya llegué" se habiliten solos al abrirse sin recargar la lista.
 * Usa las reglas vigentes ([LocalGameRules]) y se recalcula al cambiar.
 */
@Composable
fun rememberScanWindow(scheduledAt: String, convocatoryStatus: String?): ScanWindow {
    val rules = LocalGameRules.current
    val window by produceState(
        scanWindow(scheduledAt, rules, convocatoryStatus),
        scheduledAt,
        convocatoryStatus,
        rules,
    ) {
        while (true) {
            value = scanWindow(scheduledAt, rules, convocatoryStatus)
            delay(SCAN_WINDOW_TICK_MS)
        }
    }
    return window
}

/**
 * Por qué el QR está deshabilitado: desde qué hora abre, que ya cerró o que el
 * partido se canceló. Null si está abierto (o la fecha no se pudo leer).
 */
@Composable
fun scanWindowHintText(window: ScanWindow): String? = when (window) {
    is ScanWindow.NotYetOpen -> stringResource(R.string.qr_window_opens_at, formatCardTime(window.opensAt))
    ScanWindow.Cancelled -> stringResource(R.string.qr_window_cancelled)
    // Cerrado: las tarjetas ocultan las acciones del QR, no hace falta explicar nada.
    ScanWindow.Open, ScanWindow.Closed, ScanWindow.Unknown -> null
}

/** Pista visible bajo los accesos rápidos cuando el QR está deshabilitado. */
@Composable
fun ScanWindowHint(text: String?, modifier: Modifier = Modifier) {
    if (text == null) return
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.textMuted),
        textAlign = TextAlign.Center,
        modifier = modifier.fillMaxWidth().padding(top = ElDraftTheme.spacing.xs),
    )
}

/** Formatea el costo: "Gratis" si es 0, si no "$X". */
fun formatFee(fee: Double): String =
    if (fee <= 0.0) "Gratis" else "$" + (if (fee % 1.0 == 0.0) fee.toInt().toString() else fee.toString())

/** Banda superior con fecha/hora del partido sobre fondo de acento. */
@Composable
fun ScheduleBanner(scheduledAt: String, modifier: Modifier = Modifier) {
    val text = formatSchedule(scheduledAt) ?: return
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.xs2),
    ) {
        Icon(
            Icons.Filled.CalendarMonth,
            contentDescription = null,
            modifier = Modifier.size(ElDraftTheme.spacing.lg),
            tint = MaterialTheme.colorScheme.primary,
        )
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

/**
 * Chip con el estado del partido según el reloj: sin empezar, en curso o
 * terminado.
 *
 * Sustituye al badge del status del dominio, que mostraba "Activo" y punto: las
 * canceladas no se listan y 'full'/'finished' no se escriben nunca en la base,
 * así que ese chip era el mismo en todas las tarjetas y no informaba de nada.
 *
 * Se calcula con la hora del dispositivo, igual que el resto de decisiones de la
 * card (qué botones mostrar). Eso significa que no cambia solo mientras miras la
 * pantalla: se actualiza al recomponer, al volver a la pestaña o al refrescar.
 */
@Composable
fun MatchStateBadge(scheduledAt: String) {
    val mins = minutesSinceStart(scheduledAt) ?: return // Fecha ilegible: sin chip.
    val matchEnd = LocalGameRules.current.matchEndMinutes
    val (label, container, content) = when {
        mins >= matchEnd -> Triple(
            stringResource(R.string.match_state_finished),
            MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.hairline),
            MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.textTertiary),
        )
        mins >= 0 -> Triple(
            stringResource(R.string.match_state_in_progress),
            MaterialTheme.colorScheme.primary.copy(alpha = ElDraftTheme.alpha.container),
            MaterialTheme.colorScheme.primary,
        )
        else -> Triple(
            stringResource(R.string.match_state_not_started),
            MaterialTheme.colorScheme.tertiary.copy(alpha = ElDraftTheme.alpha.container),
            MaterialTheme.colorScheme.tertiary,
        )
    }
    Surface(
        color = container,
        shape = ElDraftTheme.shape.pill,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = content,
            modifier = Modifier.padding(horizontal = ElDraftTheme.spacing.md2, vertical = ElDraftTheme.spacing.xs),
        )
    }
}

/** Una entrada de la fila de metadatos: ícono + texto. */
@Composable
fun MetaItem(icon: ImageVector, text: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.xs),
    ) {
        Icon(
            icon,
            contentDescription = null,
            modifier = Modifier.size(ElDraftTheme.size.iconSm),
            tint = MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.icon),
        )
        Text(
            text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.textSecondary),
        )
    }
}

/**
 * Zonas de la tarjeta de convocatoria. El feed las pinta tal cual; el resumen del
 * wizard las envuelve para que cada una lleve a su paso y marque lo inválido.
 */
enum class CardZone { SCHEDULE, FORMAT, ADDRESS, SLOTS, FEE, AMBIENTE, POSITIONS }

/**
 * Cuerpo de la tarjeta de convocatoria del feed ("Buscar cupo" en lista): hora,
 * formato, dirección, cupos/cuota/ambiente y posiciones. [scheduleTrailing] va a la
 * derecha de la hora (el estado de mi postulación en el feed). [zone] envuelve
 * cada zona; por defecto no le hace nada.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConvocatoryCardContent(
    convocatory: Convocatory,
    modifier: Modifier = Modifier,
    scheduleTrailing: @Composable () -> Unit = {},
    zone: @Composable (CardZone, @Composable () -> Unit) -> Unit = { _, content -> content() },
) {
    Column(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            zone(CardZone.SCHEDULE) { ScheduleBanner(convocatory.scheduledAt) }
            scheduleTrailing()
        }
        Spacer(Modifier.height(ElDraftTheme.spacing.sm))

        zone(CardZone.FORMAT) {
            Text(
                convocatory.format.ifBlank { stringResource(R.string.map_marker_default) },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }

        convocatory.addressText?.takeIf { it.isNotBlank() }?.let { address ->
            Spacer(Modifier.height(ElDraftTheme.spacing.xs2))
            zone(CardZone.ADDRESS) { MetaItem(icon = IconPlace, text = address) }
        }

        Spacer(Modifier.height(ElDraftTheme.spacing.md2))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.lg),
            verticalArrangement = Arrangement.Center,
        ) {
            zone(CardZone.SLOTS) {
                val slots = convocatory.displaySlots()
                MetaItem(icon = IconGroups, text = pluralStringResource(R.plurals.create_slots_count, slots, slots))
            }
            zone(CardZone.FEE) { MetaItem(icon = IconFee, text = formatFee(convocatory.fee)) }
            if (convocatory.ambiente.isNotBlank()) {
                zone(CardZone.AMBIENTE) { MetaItem(icon = IconGroups, text = convocatory.ambiente) }
            }
        }

        // Desglose de posiciones requeridas como chips.
        val positions = convocatory.positionSlots
            .takeIf { it.isNotEmpty() }
            ?.map { "${it.position} ×${it.slots}" }
            ?: convocatory.positionRequired
                .takeIf { it.isNotBlank() }
                ?.let { listOf(it) }
                .orEmpty()
        if (positions.isNotEmpty()) {
            Spacer(Modifier.height(ElDraftTheme.spacing.md))
            zone(CardZone.POSITIONS) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.sm),
                    verticalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.sm),
                ) {
                    positions.forEach { CardPositionChip(it) }
                }
            }
        }
    }
}

/** Pastilla de una posición requerida ("Defensa ×2"). */
@Composable
private fun CardPositionChip(text: String) {
    Surface(
        shape = ElDraftTheme.shape.pill,
        color = MaterialTheme.colorScheme.primary.copy(alpha = ElDraftTheme.alpha.containerSoft),
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = ElDraftTheme.spacing.md2, vertical = ElDraftTheme.spacing.xs),
        )
    }
}

// Íconos reexportados para que las cards no importen cada uno por separado.
val IconPlace: ImageVector get() = Icons.Filled.Place
val IconGroups: ImageVector get() = Icons.Filled.Groups
val IconFee: ImageVector get() = Icons.Filled.LocalOffer
