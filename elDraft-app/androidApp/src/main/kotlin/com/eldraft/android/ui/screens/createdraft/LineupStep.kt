package com.eldraft.android.ui.screens.createdraft

import com.eldraft.android.ui.components.ElDraftButtonVariant
import com.eldraft.android.ui.components.ElDraftButton
import androidx.compose.foundation.background
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Constraints
import com.eldraft.android.ui.components.lineupPitchMinHeight
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import com.eldraft.android.ui.components.LineupLegend
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.eldraft.android.R
import com.eldraft.android.ui.components.LineupPitch
import com.eldraft.android.ui.components.lineupCountLabel
import com.eldraft.android.ui.theme.ElDraftTheme
import com.eldraft.data.models.DomainCatalogs.FORMATS
import com.eldraft.data.models.DomainCatalogs.POSITIONS
import com.eldraft.data.models.PositionSlot
import com.eldraft.domain.convocatory.LineupSpot
import com.eldraft.domain.convocatory.MAX_SLOTS

/**
 * Paso 1 del wizard: formato y, según el modo, la cancha de alineación o la lista
 * de cupos por posición. Solo presenta: el estado y las reglas (formaciones,
 * agrupado, remapeo de faltantes) los resuelve la pantalla.
 *
 * Con cancha y alto suficiente el paso es inmersivo: el césped llena el slide de
 * borde a borde (detrás del encabezado y la barra) y los chips y el resumen flotan
 * encima. El modo lista, y la cancha cuando no cabe (ver [decideImmersive]), usan
 * el layout normal con scroll entre encabezado y barra. [contentPadding] es lo que
 * tapan encabezado y barra, más los insets laterales.
 */
@Composable
internal fun LineupStep(
    format: String,
    formations: List<String>,
    selectedFormation: String?,
    spots: List<LineupSpot>,
    missing: Set<Int>,
    lineupSlots: List<PositionSlot>,
    total: Int,
    listMode: Boolean,
    positionSlots: List<PositionSlot>,
    contentPadding: PaddingValues,
    onSelectFormat: (String) -> Unit,
    onSelectFormation: (String) -> Unit,
    onToggleSpot: (Int) -> Unit,
    onAllMissing: () -> Unit,
    onClearMissing: () -> Unit,
    onAsList: () -> Unit,
    onBackToPitch: () -> Unit,
    onAddPosition: (String) -> Unit,
    onRemovePosition: (Int) -> Unit,
    onChangeSlots: (index: Int, delta: Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val decision = remember { ModeDecision() }
    val margin = ElDraftTheme.spacing.md
    val topPanel: @Composable () -> Unit = {
        TopPanel(format, formations, selectedFormation, spots.size, onSelectFormat, onSelectFormation)
    }
    val bottomPanel: @Composable () -> Unit = {
        BottomPanel(total, missing, lineupSlots, onAllMissing, onClearMissing, onAsList)
    }

    // Layout normal (modo lista, o cancha que no cabe a pantalla completa).
    val scrollLayout: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(contentPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = ElDraftTheme.spacing.xl, vertical = ElDraftTheme.spacing.lg),
        ) {
            ChipLabel(stringResource(R.string.create_format_label))
            FormatChips(format = format, onSelect = onSelectFormat)

            Spacer(Modifier.height(ElDraftTheme.spacing.md))

            if (!listMode) {
                LineupEditor(
                    formations = formations,
                    selectedFormation = selectedFormation,
                    teamSize = spots.size,
                    spots = spots,
                    missing = missing,
                    slots = lineupSlots,
                    total = total,
                    onSelectFormation = onSelectFormation,
                    onToggle = onToggleSpot,
                    onAllMissing = onAllMissing,
                    onClear = onClearMissing,
                    onAsList = onAsList,
                )
            } else {
                PositionSlotsEditor(
                    positionSlots = positionSlots,
                    total = total,
                    onAdd = onAddPosition,
                    onRemove = onRemovePosition,
                    onChangeSlots = onChangeSlots,
                )
                // Al volver se ve la cancha tal como está: la de antes de pasar a la
                // lista, o la reiniciada si se cambió de formato en modo lista. Lo
                // editado en la lista no se lleva a la cancha (más de un equipo no cabe).
                TextButton(onClick = onBackToPitch) {
                    Text(stringResource(R.string.create_lineup_back_to_pitch))
                }
            }
        }
    }

    SubcomposeLayout(modifier) { constraints ->
        val padding = PaddingPx(
            top = contentPadding.calculateTopPadding().roundToPx(),
            bottom = contentPadding.calculateBottomPadding().roundToPx(),
            start = contentPadding.calculateStartPadding(layoutDirection).roundToPx(),
            end = contentPadding.calculateEndPadding(layoutDirection).roundToPx(),
        )
        // Se decide una sola vez por tamaño/padding (rotar, cambiar de barra de
        // sistema) y por modo lista; mientras no cambien, no se vuelve a medir, así que
        // no puede oscilar entre los dos layouts.
        val key = listOf(constraints.maxWidth, constraints.maxHeight, padding.top, padding.bottom, padding.start, padding.end)
        if (listMode) {
            decision.key = null
            decision.immersive = false
        } else if (decision.key != key) {
            decision.key = key
            decision.immersive = decideImmersive(
                constraints = constraints,
                padding = padding,
                margin = margin.roundToPx(),
                measurePanel = { id, panelConstraints ->
                    subcompose(id, if (id == PROBE_TOP) topPanel else bottomPanel).first().measure(panelConstraints).height
                },
                pitchMinHeight = { width -> lineupPitchMinHeight(width, density) },
            )
        }
        val immersive = decision.immersive
        val content = subcompose(CONTENT) {
            if (immersive) {
                ImmersivePitch(
                    spots = spots,
                    missing = missing,
                    contentPadding = contentPadding,
                    onToggleSpot = onToggleSpot,
                    topPanel = topPanel,
                    bottomPanel = bottomPanel,
                )
            } else {
                scrollLayout()
            }
        }
        val fixed = Constraints.fixed(constraints.maxWidth, constraints.maxHeight)
        val placeables = content.map { it.measure(fixed) }
        layout(constraints.maxWidth, constraints.maxHeight) { placeables.forEach { it.place(0, 0) } }
    }
}
private const val PROBE_TOP = "probeTop"
private const val PROBE_BOTTOM = "probeBottom"
private const val CONTENT = "content"

/** Última decisión de modo y para qué tamaño se tomó (no es estado: no dispara recomposición). */
private class ModeDecision {
    var key: List<Int>? = null
    var immersive = false
}

private class PaddingPx(val top: Int, val bottom: Int, val start: Int, val end: Int)

/**
 * ¿Cabe la cancha a pantalla completa? Mide los dos paneles flotantes al ancho que
 * tendrán y mira cuánto alto queda para la cancha: inmersivo solo si ese alto deja
 * dibujarla a todo el ancho sin aplastarla más del mínimo permitido
 * ([lineupPitchMinHeight]). Si no (teléfono bajo con 3 botones, horizontal), el
 * paso usa el layout con scroll.
 */
private fun decideImmersive(
    constraints: Constraints,
    padding: PaddingPx,
    margin: Int,
    measurePanel: (id: String, Constraints) -> Int,
    pitchMinHeight: (width: Float) -> Float,
): Boolean {
    if (!constraints.hasBoundedHeight) return false
    val panelWidth = (constraints.maxWidth - padding.start - padding.end - margin * 2).coerceAtLeast(0)
    val panelConstraints = Constraints(minWidth = panelWidth, maxWidth = panelWidth)
    val top = measurePanel(PROBE_TOP, panelConstraints)
    val bottom = measurePanel(PROBE_BOTTOM, panelConstraints)
    // Igual que el padding que recibe la cancha en ImmersivePitch: panel + 2 márgenes por lado.
    val pitchArea = constraints.maxHeight - padding.top - padding.bottom - margin * 4 - top - bottom
    return pitchArea >= pitchMinHeight((constraints.maxWidth - padding.start - padding.end).toFloat())
}

/**
 * Cancha a pantalla completa: [topPanel] (formato y formación) flotando arriba y
 * [bottomPanel] (resumen) abajo. La cancha recibe como padding el alto de esas
 * tarjetas (medido, y animado para que las fichas no salten cuando el resumen gana
 * una fila) y los insets laterales.
 */
@Composable
private fun ImmersivePitch(
    spots: List<LineupSpot>,
    missing: Set<Int>,
    contentPadding: PaddingValues,
    onToggleSpot: (Int) -> Unit,
    topPanel: @Composable () -> Unit,
    bottomPanel: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    var topPanelHeight by remember { mutableIntStateOf(0) }
    var bottomPanelHeight by remember { mutableIntStateOf(0) }
    val margin = ElDraftTheme.spacing.md
    // La primera medición se aplica de golpe (si no, al entrar al paso las fichas
    // llegarían deslizándose desde arriba); después, los cambios se animan.
    val measured = topPanelHeight > 0 && bottomPanelHeight > 0
    var settled by remember { mutableStateOf(false) }
    LaunchedEffect(measured) { if (measured) settled = true }
    val paddingSpec: AnimationSpec<Dp> = if (settled) spring() else snap()
    val pitchTop by animateDpAsState(
        contentPadding.calculateTopPadding() + margin * 2 + with(density) { topPanelHeight.toDp() },
        animationSpec = paddingSpec,
        label = "pitchTop",
    )
    val pitchBottom by animateDpAsState(
        contentPadding.calculateBottomPadding() + margin * 2 + with(density) { bottomPanelHeight.toDp() },
        animationSpec = paddingSpec,
        label = "pitchBottom",
    )

    Box(Modifier.fillMaxSize()) {
        LineupPitch(
            spots = spots,
            missing = missing,
            onToggle = onToggleSpot,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = contentPadding.calculateStartPadding(layoutDirection),
                end = contentPadding.calculateEndPadding(layoutDirection),
                top = pitchTop,
                bottom = pitchBottom,
            ),
        )

        Box(
            Modifier
                .fillMaxSize()
                .padding(contentPadding)
                .padding(margin),
        ) {
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .onSizeChanged { topPanelHeight = it.height },
            ) { topPanel() }
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .onSizeChanged { bottomPanelHeight = it.height },
            ) { bottomPanel() }
        }
    }
}

/** Panel flotante de arriba: formato, formación y tamaño del equipo. */
@Composable
private fun TopPanel(
    format: String,
    formations: List<String>,
    selectedFormation: String?,
    teamSize: Int,
    onSelectFormat: (String) -> Unit,
    onSelectFormation: (String) -> Unit,
) {
    FloatingPanel(Modifier.fillMaxWidth()) {
        FormatChips(format = format, onSelect = onSelectFormat)
        Row(verticalAlignment = Alignment.CenterVertically) {
            FormationChips(
                formations = formations,
                selected = selectedFormation,
                onSelect = onSelectFormation,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(ElDraftTheme.spacing.sm))
            Text(
                stringResource(R.string.create_lineup_team_size, teamSize),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.textTertiary),
            )
        }
    }
}

/** Panel flotante de abajo: total, atajos, pastillas por posición, leyenda y "Ajustar como lista". */
@Composable
private fun BottomPanel(
    total: Int,
    missing: Set<Int>,
    lineupSlots: List<PositionSlot>,
    onAllMissing: () -> Unit,
    onClearMissing: () -> Unit,
    onAsList: () -> Unit,
) {
    FloatingPanel(Modifier.fillMaxWidth()) {
        SlotsHeadline(total = total, missing = missing, onAllMissing = onAllMissing, onClear = onClearMissing)
        if (lineupSlots.isNotEmpty()) {
            SlotChips(lineupSlots)
        } else {
            Text(
                stringResource(R.string.create_lineup_help),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.textSecondary),
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            LineupLegend(Modifier.weight(1f))
            TextButton(onClick = onAsList) { Text(stringResource(R.string.create_lineup_as_list)) }
        }
    }
}

/** Chips de formato (F5, F6…). */
@Composable
private fun FormatChips(format: String, onSelect: (String) -> Unit) {
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.xs2),
    ) {
        FORMATS.forEach { f ->
            FilterChip(
                selected = format == f,
                onClick = { onSelect(f) },
                label = { Text(stringResource(R.string.create_lineup_format_short, f.substringAfterLast(' '))) },
            )
        }
    }
}

/** Chips de formación del formato elegido. */
@Composable
private fun FormationChips(
    formations: List<String>,
    selected: String?,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.xs2),
    ) {
        formations.forEach { name ->
            FilterChip(
                selected = name == selected,
                onClick = { onSelect(name) },
                label = { Text(name, fontWeight = FontWeight.Bold) },
            )
        }
    }
}

/** Total de cupos con los atajos "Faltan todos" / "Limpiar". */
@Composable
private fun SlotsHeadline(total: Int, missing: Set<Int>, onAllMissing: () -> Unit, onClear: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            pluralStringResource(R.plurals.create_slots_count, total, total),
            style = MaterialTheme.typography.titleLarge,
            color = if (total > 0) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.textMuted),
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = onAllMissing) { Text(stringResource(R.string.create_lineup_all_missing)) }
        TextButton(onClick = onClear, enabled = missing.isNotEmpty()) { Text(stringResource(R.string.create_lineup_clear)) }
    }
}

/** Una pastilla por posición pedida ("2 Defensas"), como en la tarjeta de la convocatoria. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SlotChips(slots: List<PositionSlot>) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.xs2),
        verticalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.xs2),
    ) {
        slots.forEach { slot ->
            Text(
                lineupCountLabel(slot.position, slot.slots),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier
                    .background(MaterialTheme.colorScheme.primaryContainer, ElDraftTheme.shape.pill)
                    .padding(horizontal = ElDraftTheme.spacing.md2, vertical = ElDraftTheme.spacing.xs2),
            )
        }
    }
}

/** Rótulo de un grupo de chips (Formato, Formación), con un texto auxiliar opcional a la derecha. */
@Composable
private fun ChipLabel(text: String, aside: String? = null) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
        if (aside != null) {
            Text(
                aside,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.textTertiary),
            )
        }
    }
    Spacer(Modifier.height(ElDraftTheme.spacing.sm))
}

/**
 * Modo cancha con scroll (cuando el área es baja): chips de formación, la cancha
 * 2.5D a su alto natural, y el resumen de lo que se va a pedir con sus atajos.
 */
@Composable
private fun LineupEditor(
    formations: List<String>,
    selectedFormation: String?,
    teamSize: Int,
    spots: List<LineupSpot>,
    missing: Set<Int>,
    slots: List<PositionSlot>,
    total: Int,
    onSelectFormation: (String) -> Unit,
    onToggle: (Int) -> Unit,
    onAllMissing: () -> Unit,
    onClear: () -> Unit,
    onAsList: () -> Unit,
) {
    ChipLabel(
        stringResource(R.string.create_lineup_formation_label),
        aside = stringResource(R.string.create_lineup_team_size, teamSize),
    )
    FormationChips(formations = formations, selected = selectedFormation, onSelect = onSelectFormation)

    Spacer(Modifier.height(ElDraftTheme.spacing.sm))
    Text(
        stringResource(R.string.create_lineup_help),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.textTertiary),
    )
    Spacer(Modifier.height(ElDraftTheme.spacing.sm))
    LineupPitch(
        spots = spots,
        missing = missing,
        onToggle = onToggle,
        modifier = Modifier.fillMaxWidth(),
    )
    LineupLegend(Modifier.fillMaxWidth().padding(vertical = ElDraftTheme.spacing.sm))

    // Resumen: lo mismo que verá la tarjeta de la convocatoria.
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant, ElDraftTheme.shape.sm)
            .padding(ElDraftTheme.spacing.md),
        verticalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.sm),
    ) {
        SlotsHeadline(total = total, missing = missing, onAllMissing = onAllMissing, onClear = onClear)
        if (slots.isNotEmpty()) SlotChips(slots)
        Text(
            stringResource(if (total > 0) R.string.create_lineup_card_hint else R.string.create_lineup_need_one),
            style = MaterialTheme.typography.bodySmall,
            color = if (total > 0) MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.textTertiary)
                else MaterialTheme.colorScheme.error,
        )
    }

    TextButton(onClick = onAsList) { Text(stringResource(R.string.create_lineup_as_list)) }
}

/**
 * Editor de cupos por posición: una fila por posición elegida (con stepper de
 * cupos y botón de quitar) y un menú "Agregar posición" que solo ofrece las
 * posiciones aún no añadidas. Muestra el total de cupos.
 */
@Composable
private fun PositionSlotsEditor(
    positionSlots: List<PositionSlot>,
    total: Int,
    onAdd: (String) -> Unit,
    onRemove: (Int) -> Unit,
    onChangeSlots: (Int, Int) -> Unit,
) {
    val available = POSITIONS.filter { pos -> positionSlots.none { it.position == pos } }
    var menuExpanded by remember { mutableStateOf(false) }

    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.create_slots_title), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onBackground)
            Text(
                stringResource(R.string.create_total, total),
                style = MaterialTheme.typography.bodySmall,
                color = if (total in 1..MAX_SLOTS) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            )
        }
        Spacer(Modifier.height(ElDraftTheme.spacing.sm))

        if (positionSlots.isEmpty()) {
            Text(
                stringResource(R.string.create_slots_help),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = ElDraftTheme.alpha.textTertiary),
            )
            Spacer(Modifier.height(ElDraftTheme.spacing.sm))
        }

        positionSlots.forEachIndexed { index, ps ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = ElDraftTheme.spacing.xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(ps.position, modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onBackground)
                // Stepper de cupos.
                FilledTonalIconButton(
                    onClick = { onChangeSlots(index, -1) },
                    enabled = ps.slots > 1,
                ) { Text("–") }
                Text(
                    ps.slots.toString(),
                    // Ancho mínimo del número del stepper, para que no salte al pasar de 9 a 10.
                    modifier = Modifier.widthIn(min = 24.dp).padding(horizontal = ElDraftTheme.spacing.sm),
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                FilledTonalIconButton(onClick = { onChangeSlots(index, +1) }) { Text("+") }
                IconButton(onClick = { onRemove(index) }) { Text("✕") }
            }
        }

        Spacer(Modifier.height(ElDraftTheme.spacing.sm))
        Box {
            ElDraftButton(
                text = stringResource(R.string.create_add_position),
                onClick = { menuExpanded = true },
                variant = ElDraftButtonVariant.Secondary,
                enabled = available.isNotEmpty(),
            )
            DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                available.forEach { pos ->
                    DropdownMenuItem(
                        text = { Text(pos) },
                        onClick = {
                            onAdd(pos)
                            menuExpanded = false
                        },
                    )
                }
            }
        }
    }
}
