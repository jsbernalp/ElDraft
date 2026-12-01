package com.eldraft.android.ui.screens.createdraft

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.eldraft.android.R
import com.eldraft.android.ui.components.TeamPrioritySection
import com.eldraft.android.ui.components.formatFee
import com.eldraft.android.ui.screens.toJavaTime
import com.eldraft.android.ui.screens.toKotlinx
import com.eldraft.android.ui.screens.pickerMillisToLocalDate
import com.eldraft.android.ui.screens.toPickerMillis
import com.eldraft.android.ui.rules.LocalGameRules
import com.eldraft.android.ui.theme.ElDraftTheme
import com.eldraft.data.models.DomainCatalogs.AMBIENTES
import com.eldraft.data.models.DomainCatalogs.FEE_PRESETS
import com.eldraft.data.models.DomainCatalogs.FEE_STEP
import com.eldraft.data.models.DomainCatalogs.MAX_FEE
import com.eldraft.data.models.Team
import com.eldraft.domain.convocatory.HOUR_PRESETS
import com.eldraft.domain.convocatory.availableHours
import com.eldraft.domain.convocatory.earliestSchedulable
import com.eldraft.domain.convocatory.isSchedulable
import com.eldraft.domain.convocatory.upcomingDays
import com.eldraft.domain.convocatory.withDate
import com.eldraft.domain.rules.GameRules
import com.eldraft.domain.team.TeamWindowOption
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.datetime.LocalDate as KLocalDate
import kotlinx.datetime.LocalDateTime as KLocalDateTime

private val SPANISH = Locale.forLanguageTag("es")

// Formatos legibles de fecha/hora. TIME_FMT también lo usa la pantalla.
internal val TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("h:mm a", SPANISH)
private val LONG_DATE_FMT = DateTimeFormatter.ofPattern("EEEE d MMM", SPANISH)
private val WEEKDAY_FMT = DateTimeFormatter.ofPattern("EEE", SPANISH)
private val MONTH_FMT = DateTimeFormatter.ofPattern("MMM", SPANISH)

/** "sáb." → "Sáb": abreviaturas de java.time sin el punto y con mayúscula inicial. */
private fun String.asLabel(): String = removeSuffix(".").replaceFirstChar { it.titlecase(SPANISH) }

/**
 * Lo elegido si shared lo acepta como agendable; si queda demasiado cerca, el
 * primer minuto válido (también de shared). La pantalla no hace aritmética de fechas.
 */
private fun clampToSchedulable(candidate: LocalDateTime, now: LocalDateTime, rules: GameRules): LocalDateTime =
    if (isSchedulable(candidate.toKotlinx(), now.toKotlinx(), rules)) candidate
    else earliestSchedulable(now.toKotlinx(), rules).toJavaTime()

/** Emoji de cada valor de [AMBIENTES] (sin idioma: se permite literal). */
private fun ambienteEmoji(index: Int): String = when (index) {
    0 -> "🎉"
    1 -> "🏆"
    else -> "⚽"
}

@Composable
private fun ambienteDescription(index: Int): String? = when (index) {
    0 -> stringResource(R.string.create_ambiente_recocha_desc)
    1 -> stringResource(R.string.create_ambiente_competitivo_desc)
    else -> null
}

/**
 * Paso 3 del wizard, "Detalles": día (tira de los próximos días), hora (presets y
 * "Otra hora…"), ambiente, cuota y, si hay equipos, la prioridad de equipo. No es
 * inmersivo: va entre encabezado y barra, con scroll si no cabe. Las reglas de
 * agenda (qué días y horas se ofrecen, cómo se cambia de día) vienen de shared.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DetailsStep(
    scheduledAt: LocalDateTime,
    now: LocalDateTime,
    scheduledAtValid: Boolean,
    onScheduledAtChange: (LocalDateTime) -> Unit,
    ambiente: String,
    onAmbienteChange: (String) -> Unit,
    fee: String,
    onFeeChange: (String) -> Unit,
    teams: List<Team>,
    teamEnabled: Boolean,
    selectedTeamId: String?,
    teamWindow: Int?,
    windowOptions: List<TeamWindowOption>,
    onTeamEnabledChange: (Boolean) -> Unit,
    onSelectTeam: (String) -> Unit,
    onSelectWindow: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val rules = LocalGameRules.current
    val nowK = now.toKotlinx()
    val current = scheduledAt.toKotlinx()
    val days = upcomingDays(nowK, rules)
    var showTimePicker by rememberSaveable { mutableStateOf(false) }
    var showDatePicker by rememberSaveable { mutableStateOf(false) }
    val sidePadding = Modifier.padding(horizontal = ElDraftTheme.spacing.xl)

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(vertical = ElDraftTheme.spacing.lg),
    ) {
        // --- Día ---
        SectionLabel(stringResource(R.string.create_details_day), sidePadding)
        DayStrip(
            days = days,
            today = nowK.date,
            selected = current.date,
            onSelect = { day -> onScheduledAtChange(withDate(current, day, nowK, rules).toJavaTime()) },
            onOtherDate = { showDatePicker = true },
        )

        // --- Hora ---
        Spacer(Modifier.height(ElDraftTheme.spacing.lg))
        SectionLabel(stringResource(R.string.create_details_hour), sidePadding)
        val available = availableHours(current.date, nowK, rules)
        val isCustomTime = current.time !in HOUR_PRESETS
        FlowRow(
            modifier = sidePadding,
            horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.xs2),
        ) {
            if (available.isNotEmpty()) {
                HOUR_PRESETS.forEach { preset ->
                    FilterChip(
                        selected = current.time == preset,
                        onClick = { onScheduledAtChange(KLocalDateTime(current.date, preset).toJavaTime()) },
                        enabled = preset in available,
                        label = { Text(KLocalDateTime(current.date, preset).toJavaTime().format(TIME_FMT)) },
                    )
                }
            }
            FilterChip(
                selected = isCustomTime,
                onClick = { showTimePicker = true },
                label = {
                    Text(if (isCustomTime) scheduledAt.format(TIME_FMT) else stringResource(R.string.create_hour_other))
                },
            )
        }
        if (available.isEmpty()) {
            Text(
                stringResource(R.string.create_hour_none_available),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = ElDraftTheme.alpha.textTertiary),
                modifier = sidePadding,
            )
        }

        // Confirmación: lo que quedó elegido, o el error si dejó de valer.
        Spacer(Modifier.height(ElDraftTheme.spacing.sm))
        Text(
            stringResource(
                R.string.create_date_time_summary,
                scheduledAt.format(LONG_DATE_FMT).asLabel(),
                scheduledAt.format(TIME_FMT),
            ),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = if (scheduledAtValid) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.error,
            modifier = sidePadding,
        )
        if (!scheduledAtValid) {
            Text(
                stringResource(R.string.create_time_error),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
                modifier = sidePadding,
            )
        }

        // --- Ambiente ---
        Spacer(Modifier.height(ElDraftTheme.spacing.xl))
        SectionLabel(stringResource(R.string.create_ambiente_label), sidePadding)
        Row(
            modifier = sidePadding.height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.md),
        ) {
            AMBIENTES.forEachIndexed { index, value ->
                AmbienteCard(
                    emoji = ambienteEmoji(index),
                    title = value,
                    description = ambienteDescription(index),
                    selected = ambiente == value,
                    onClick = { onAmbienteChange(value) },
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
            }
        }

        // --- Cuota ---
        Spacer(Modifier.height(ElDraftTheme.spacing.xl))
        SectionLabel(stringResource(R.string.create_fee_label), sidePadding)
        FeePicker(fee = fee, onFeeChange = onFeeChange, modifier = sidePadding)

        // --- Equipo ---
        if (teams.isNotEmpty()) {
            Spacer(Modifier.height(ElDraftTheme.spacing.xl))
            TeamPrioritySection(
                teams = teams,
                enabled = teamEnabled,
                selectedTeamId = selectedTeamId,
                selectedWindow = teamWindow,
                windowOptions = windowOptions,
                onEnabledChange = onTeamEnabledChange,
                onSelectTeam = onSelectTeam,
                onSelectWindow = onSelectWindow,
                modifier = sidePadding,
            )
        }
    }

    if (showDatePicker) {
        DatePickerDialogForDay(
            initial = scheduledAt,
            onConfirm = { picked ->
                // withDate decide la hora (conserva la actual si vale) y puede pasar a otro día.
                onScheduledAtChange(withDate(current, picked.toKotlinx(), LocalDateTime.now().toKotlinx(), rules).toJavaTime())
                showDatePicker = false
            },
            onDismiss = { showDatePicker = false },
        )
    }

    if (showTimePicker) {
        TimePickerDialog(
            initial = scheduledAt,
            onConfirm = { hour, minute ->
                val candidate = scheduledAt.withHour(hour).withMinute(minute).withSecond(0).withNano(0)
                // Si la hora elegida no cumple el mínimo, ajustamos al mínimo.
                onScheduledAtChange(clampToSchedulable(candidate, LocalDateTime.now(), rules))
                showTimePicker = false
            },
            onDismiss = { showTimePicker = false },
        )
    }
}

@Composable
private fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = modifier,
    )
    Spacer(Modifier.height(ElDraftTheme.spacing.sm))
}

/**
 * Tira horizontal de los próximos días. El primero de [days] es hoy o mañana
 * (contrato de `upcomingDays`), así que "Hoy"/"Mañana" salen de su posición, sin
 * sumar fechas aquí. El mes aparece en el primero y donde cambia. Al entrar, y
 * cada vez que cambia el día elegido (p. ej. `withDate` lo pasó a mañana), la
 * tira se desplaza hasta él.
 *
 * Al final va "Otra fecha…", que abre el calendario para ir más allá de la tira.
 * Si el día elegido no está en la tira, esa tarjeta lo muestra y queda resaltada.
 */
@Composable
private fun DayStrip(
    days: List<KLocalDate>,
    today: KLocalDate,
    selected: KLocalDate,
    onSelect: (KLocalDate) -> Unit,
    onOtherDate: () -> Unit,
) {
    val listState = rememberLazyListState()
    val inStrip = selected in days
    // Fuera de la tira, el elegido es la tarjeta "Otra fecha…" (la última).
    val selectedIndex = if (inStrip) days.indexOf(selected) else days.size
    LaunchedEffect(selectedIndex) {
        listState.animateScrollToItem(maxOf(0, selectedIndex - 1))
    }
    val todayIndex = if (days.firstOrNull() == today) 0 else -1
    val tomorrowIndex = todayIndex + 1

    LazyRow(
        state = listState,
        contentPadding = PaddingValues(horizontal = ElDraftTheme.spacing.xl),
        horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.sm),
    ) {
        itemsIndexed(days) { index, day ->
            val javaDay = day.toJavaTime()
            val weekday = when (index) {
                todayIndex -> stringResource(R.string.create_day_today)
                tomorrowIndex -> stringResource(R.string.create_day_tomorrow)
                else -> javaDay.format(WEEKDAY_FMT).asLabel()
            }
            val showMonth = index == 0 || days[index - 1].month != day.month
            DayCard(
                weekday = weekday,
                month = if (showMonth) javaDay.format(MONTH_FMT).asLabel() else "",
                selected = day == selected,
                onClick = { onSelect(day) },
            ) { DayNumber(day.dayOfMonth.toString()) }
        }
        item {
            if (inStrip) {
                DayCard(
                    weekday = stringResource(R.string.create_day_other),
                    month = "",
                    selected = false,
                    onClick = onOtherDate,
                ) {
                    Icon(
                        Icons.Filled.CalendarMonth,
                        contentDescription = null,
                        modifier = Modifier.padding(vertical = ElDraftTheme.spacing.xs),
                    )
                }
            } else {
                val javaDay = selected.toJavaTime()
                DayCard(
                    weekday = javaDay.format(WEEKDAY_FMT).asLabel(),
                    month = javaDay.format(MONTH_FMT).asLabel(),
                    selected = true,
                    onClick = onOtherDate,
                ) { DayNumber(selected.dayOfMonth.toString()) }
            }
        }
    }
}

@Composable
private fun DayNumber(text: String) {
    Text(text, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
}

@Composable
private fun DayCard(
    weekday: String,
    month: String,
    selected: Boolean,
    onClick: () -> Unit,
    center: @Composable () -> Unit,
) {
    val container by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
        label = "dayContainer",
    )
    val content = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        selected = selected,
        onClick = onClick,
        shape = ElDraftTheme.shape.md,
        color = container,
        contentColor = content,
    ) {
        Column(
            // Ancho mínimo de la tarjeta de día, para que "Lun" y "Mañana" no bailen tanto.
            modifier = Modifier
                .widthIn(min = 60.dp)
                .padding(horizontal = ElDraftTheme.spacing.md, vertical = ElDraftTheme.spacing.sm),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(weekday, style = MaterialTheme.typography.labelMedium, maxLines = 1)
            center()
            // Siempre ocupa su línea (vacía si no hay cambio de mes): todas las tarjetas miden igual.
            Text(month, style = MaterialTheme.typography.labelSmall, minLines = 1, maxLines = 1)
        }
    }
}

/**
 * Tarjeta grande de un ambiente. Al elegirla crece un poco y toma el borde y un
 * fondo tenue de la marca, todo animado.
 */
@Composable
private fun AmbienteCard(
    emoji: String,
    title: String,
    description: String?,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Escala de la tarjeta sin elegir: un leve "hundido" que se nota al elegir la otra.
    val scale by animateFloatAsState(if (selected) 1f else 0.97f, label = "ambienteScale")
    val borderColor by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.primary
        else MaterialTheme.colorScheme.outline.copy(alpha = ElDraftTheme.alpha.containerStrong),
        label = "ambienteBorder",
    )
    val container by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.primary.copy(alpha = ElDraftTheme.alpha.containerSoft)
        else MaterialTheme.colorScheme.surface,
        label = "ambienteContainer",
    )
    Surface(
        selected = selected,
        onClick = onClick,
        modifier = modifier.graphicsLayer {
            scaleX = scale
            scaleY = scale
        },
        shape = ElDraftTheme.shape.md,
        color = container,
        border = BorderStroke(
            if (selected) ElDraftTheme.size.stroke else ElDraftTheme.size.borderHairline,
            borderColor,
        ),
    ) {
        Column(Modifier.padding(ElDraftTheme.spacing.lg)) {
            Text(emoji, style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(ElDraftTheme.spacing.sm))
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
            if (description != null) {
                Text(
                    description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.textSecondary),
                )
            }
        }
    }
}

/**
 * Cuota: chips de los montos habituales y "Otra". Con "Otra" aparece un stepper
 * de [FEE_STEP] entre 0 y [MAX_FEE] cuyo monto también se puede escribir. Si el
 * monto coincide con un preset, se marca ese chip.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FeePicker(fee: String, onFeeChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val value = fee.toIntOrNull() ?: 0
    // "Otra" arranca abierta si la cuota guardada no es un preset (p. ej. al volver al paso).
    var custom by rememberSaveable { mutableStateOf(value !in FEE_PRESETS) }

    Column(modifier) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.xs2)) {
            FEE_PRESETS.forEach { preset ->
                FilterChip(
                    selected = value == preset && fee.isNotEmpty(),
                    onClick = {
                        custom = false
                        onFeeChange(preset.toString())
                    },
                    label = {
                        Text(if (preset == 0) stringResource(R.string.create_fee_free) else formatFee(preset.toDouble()))
                    },
                )
            }
            FilterChip(
                selected = custom && (value !in FEE_PRESETS || fee.isEmpty()),
                onClick = { custom = true },
                label = { Text(stringResource(R.string.create_fee_other)) },
            )
        }

        if (custom) {
            Spacer(Modifier.height(ElDraftTheme.spacing.sm))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.sm),
            ) {
                FilledTonalIconButton(
                    onClick = { onFeeChange((value - FEE_STEP).coerceIn(0, MAX_FEE).toString()) },
                    enabled = value > 0,
                ) { Icon(Icons.Filled.Remove, contentDescription = stringResource(R.string.create_fee_decrease)) }
                OutlinedTextField(
                    value = fee,
                    // El campo arranca en "0" (gratis), así que escribir encima
                    // dejaba "010000". Se quitan los ceros a la izquierda, pero un
                    // "0" solo se conserva: es un valor válido, no un sobrante.
                    onValueChange = { input ->
                        if (input.all(Char::isDigit) && input.length <= MAX_FEE.toString().length) {
                            onFeeChange(if (input.isEmpty()) "" else input.trimStart('0').ifEmpty { "0" })
                        }
                    },
                    prefix = { Text("$") },
                    textStyle = MaterialTheme.typography.titleMedium.copy(textAlign = TextAlign.Center),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                FilledTonalIconButton(
                    onClick = { onFeeChange((value + FEE_STEP).coerceIn(0, MAX_FEE).toString()) },
                    enabled = value < MAX_FEE,
                ) { Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.create_fee_increase)) }
            }
        }
    }
}

/**
 * Calendario de Material para una fecha fuera de la tira, desde hoy (en la zona
 * local: con UTC, en zonas UTC- el día de hoy se rechazaría por la noche). Habla
 * en "medianoche UTC del día", por eso pasa por toPickerMillis/pickerMillisToLocalDate.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DatePickerDialogForDay(
    initial: LocalDateTime,
    onConfirm: (LocalDate) -> Unit,
    onDismiss: () -> Unit,
) {
    val datePickerState = rememberDatePickerState(
        initialSelectedDateMillis = initial.toPickerMillis(),
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean =
                utcTimeMillis >= LocalDate.now(ZoneId.systemDefault()).toPickerMillis()
        },
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                val millis = datePickerState.selectedDateMillis
                if (millis != null) onConfirm(pickerMillisToLocalDate(millis)) else onDismiss()
            }) { Text(stringResource(R.string.action_accept)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    ) {
        DatePicker(state = datePickerState)
    }
}

/** Diálogo con el TimePicker de Material para una hora fuera de los presets. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimePickerDialog(initial: LocalDateTime, onConfirm: (hour: Int, minute: Int) -> Unit, onDismiss: () -> Unit) {
    val timePickerState = rememberTimePickerState(
        initialHour = initial.hour,
        initialMinute = initial.minute,
        is24Hour = false,
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = { onConfirm(timePickerState.hour, timePickerState.minute) }) {
                Text(stringResource(R.string.action_accept))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
        text = {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                TimePicker(state = timePickerState)
            }
        },
    )
}
