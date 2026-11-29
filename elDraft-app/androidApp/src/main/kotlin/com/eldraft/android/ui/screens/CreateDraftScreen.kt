package com.eldraft.android.ui.screens

import com.eldraft.android.ui.theme.ElDraftTheme

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.eldraft.android.R
import com.eldraft.android.ui.components.BackTopBar
import com.eldraft.android.ui.components.CollapsibleFormSection
import com.eldraft.android.ui.components.ScreenHeader
import com.eldraft.android.ui.components.formatSchedule
import com.eldraft.android.ui.components.LineupPitch
import com.eldraft.android.ui.components.LocationPickerMap
import com.eldraft.android.ui.components.lineupCountLabel
import com.eldraft.android.ui.components.PlaceAutocompleteField
import com.eldraft.android.ui.components.TeamPrioritySection
import com.eldraft.android.ui.draft.CreateDraftUiState
import com.eldraft.android.ui.draft.CreateDraftViewModel
import com.eldraft.android.util.LOCATION_PERMISSIONS
import com.eldraft.android.util.rememberLocationProvider
import com.eldraft.data.models.CreateConvocatoryRequest
import com.eldraft.data.models.DomainCatalogs.AMBIENTES
import com.eldraft.data.models.DomainCatalogs.FORMATS
import com.eldraft.data.models.DomainCatalogs.POSITIONS
import com.eldraft.data.models.PositionSlot
import com.eldraft.domain.convocatory.LineupSpot
import com.eldraft.domain.convocatory.Lineups
import com.eldraft.domain.convocatory.MIN_HOURS_AHEAD
import com.eldraft.domain.team.TeamWindow
import com.eldraft.domain.convocatory.defaultScheduledAt as sharedDefaultScheduledAt
import com.eldraft.domain.convocatory.pickerMillisToLocalDate as sharedPickerMillisToLocalDate
import com.eldraft.domain.convocatory.toPickerMillis as sharedToPickerMillis
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.compose.rememberCameraPositionState
import org.koin.androidx.compose.koinViewModel
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.datetime.LocalDate as KLocalDate
import kotlinx.datetime.LocalDateTime as KLocalDateTime

/** Secciones plegables del formulario. NONE = todas colapsadas. */
private enum class FormSectionId { LINEUP, LOCATION, DATE, EXTRAS, NONE }

// Faltantes de la cancha como lista de índices: un Set de Kotlin no siempre es
// Bundle-able, un ArrayList<Int> sí.
private val MissingSaver = Saver<Set<Int>, ArrayList<Int>>(save = { ArrayList(it) }, restore = { it.toSet() })

// Lista del modo "Ajustar como lista", aplanada como [posición, cupos, posición, cupos…].
private val PositionSlotsSaver = listSaver<SnapshotStateList<PositionSlot>, Any>(
    save = { list -> list.flatMap { listOf(it.position, it.slots) } },
    restore = { flat ->
        mutableStateListOf<PositionSlot>().apply {
            flat.chunked(2).forEach { (position, slots) -> add(PositionSlot(position as String, slots as Int)) }
        }
    },
)
// Centro por defecto: Medellín (se ajusta si hay ubicación seleccionada)
private val DEFAULT_LOCATION = LatLng(6.2442, -75.5812)
// Formatos legibles para mostrar la fecha/hora elegida.
private val DATE_FMT = DateTimeFormatter.ofPattern("EEE d MMM yyyy", Locale("es"))
private val TIME_FMT = DateTimeFormatter.ofPattern("h:mm a", Locale("es"))

// La lógica de agenda (defaultScheduledAt, toPickerMillis, pickerMillisToLocalDate)
// vive en shared/domain/convocatory/ScheduleDefaults.kt sobre kotlinx-datetime, para
// que iOS la reutilice tal cual. Esta pantalla sigue en java.time porque así habla
// el DatePickerState de Material3 (millis UTC); estos wrappers solo convierten los
// tipos en la frontera antes de delegar el cálculo.

private fun LocalDateTime.toKotlinx(): KLocalDateTime =
    KLocalDateTime(year, monthValue, dayOfMonth, hour, minute, second, nano)

private fun KLocalDateTime.toJavaTime(): LocalDateTime =
    LocalDateTime.of(year, monthNumber, dayOfMonth, hour, minute, second, nanosecond)

private fun LocalDate.toKotlinx(): KLocalDate = KLocalDate(year, monthValue, dayOfMonth)

private fun KLocalDate.toJavaTime(): LocalDate = LocalDate.of(year, monthNumber, dayOfMonth)

internal fun defaultScheduledAt(now: LocalDateTime = LocalDateTime.now()): LocalDateTime =
    sharedDefaultScheduledAt(now.toKotlinx()).toJavaTime()

internal fun LocalDate.toPickerMillis(): Long = toKotlinx().sharedToPickerMillis()

internal fun LocalDateTime.toPickerMillis(): Long = toLocalDate().toPickerMillis()

internal fun pickerMillisToLocalDate(millis: Long): LocalDate =
    sharedPickerMillisToLocalDate(millis).toJavaTime()

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateDraftScreen(
    onDraftCreated: () -> Unit,
    onBack: () -> Unit,
    viewModel: CreateDraftViewModel = koinViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val locationProvider = rememberLocationProvider(context)

    // --- Cancha de alineación: formato → formación → puestos que faltan ---
    // Formato, formación y faltantes sobreviven a rotaciones (rememberSaveable); la
    // lógica de formaciones, agrupado y remapeo vive en shared (Lineups).
    var format by rememberSaveable { mutableStateOf(FORMATS.first()) }
    val formations = Lineups.forFormat(format)
    var formationName by rememberSaveable { mutableStateOf(formations.firstOrNull()?.name.orEmpty()) }
    val formation = formations.firstOrNull { it.name == formationName } ?: formations.firstOrNull()
    val spots = remember(formation) { formation?.let(Lineups::spots).orEmpty() }
    var missing by rememberSaveable(stateSaver = MissingSaver) { mutableStateOf(emptySet<Int>()) }
    val lineupSlots = Lineups.toPositionSlots(spots, missing)

    // Alternativa "Ajustar como lista" (para más de un equipo, hasta 30): la
    // posición (clave) y sus cupos, en el orden en que el organizador los agrega.
    // Saveable como la cancha: al rotar en modo lista no se pierde la lista ni el modo.
    var listMode by rememberSaveable { mutableStateOf(false) }
    val positionSlots = rememberSaveable(saver = PositionSlotsSaver) { mutableStateListOf<PositionSlot>() }
    // Lo que se envía: la cancha o la lista, según el modo.
    val requestSlots = if (listMode) positionSlots.toList() else lineupSlots
    val totalSlots = requestSlots.sumOf { it.slots }
    var fee by remember { mutableStateOf("0") }
    var ambiente by remember { mutableStateOf("") }
    var addressText by remember { mutableStateOf("") }
    var selectedLocation by remember { mutableStateOf<LatLng?>(null) }

    // Fecha/hora del partido. Por defecto: el próximo horario habitual (19:00).
    var scheduledAt by remember { mutableStateOf(defaultScheduledAt()) }
    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }

    // Estado de cámara hoisted: el buscador lo recentra al elegir una dirección.
    // (this.position evita el shadowing con la variable local `position`.)
    val cameraPositionState = rememberCameraPositionState {
        this.position = CameraPosition.fromLatLngZoom(DEFAULT_LOCATION, 14f)
    }

    // Centra el mapa en la ubicación actual del usuario al abrir el formulario
    // (sin marcar el punto: el usuario igual elige la cancha tocando/buscando).
    var hasLocationPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var centeredOnUser by remember { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result -> hasLocationPermission = result.values.any { it } }

    LaunchedEffect(Unit) {
        if (!hasLocationPermission) permissionLauncher.launch(LOCATION_PERMISSIONS)
    }
    LaunchedEffect(hasLocationPermission) {
        if (centeredOnUser || !hasLocationPermission) return@LaunchedEffect
        locationProvider.current()?.let { here ->
            cameraPositionState.position = CameraPosition.fromLatLngZoom(here, 15f)
        }
        centeredOnUser = true
    }

    LaunchedEffect(state) {
        when (val s = state) {
            is CreateDraftUiState.Created -> onDraftCreated()
            is CreateDraftUiState.Error -> {
                snackbarHostState.showSnackbar(s.message)
                viewModel.resetError()
            }
            else -> Unit
        }
    }

    // "Avisar primero a mi equipo": opcional. La sección solo existe si hay algún
    // equipo con miembros activos (el VM ya los filtra).
    val teams by viewModel.teams.collectAsStateWithLifecycle()
    var teamEnabled by remember { mutableStateOf(false) }
    var selectedTeamId by remember { mutableStateOf<String?>(null) }
    var teamWindow by remember { mutableStateOf<Int?>(null) }
    val windowOptions = TeamWindow.options(scheduledAt.toKotlinx(), LocalDateTime.now().toKotlinx())
    // Cambiar la fecha puede dejar sin cabida la ventana ya elegida: se descarta
    // en vez de dejar elegida una que el backend rechazaría con 400.
    LaunchedEffect(scheduledAt) {
        if (teamWindow != null && !TeamWindow.isValid(teamWindow, scheduledAt.toKotlinx(), LocalDateTime.now().toKotlinx())) {
            teamWindow = null
        }
    }
    val teamReady = !teamEnabled || (selectedTeamId != null && teamWindow != null)

    val isSaving = state is CreateDraftUiState.Saving
    // La hora del partido debe ser al menos 1 hora en el futuro.
    val minScheduledAt = LocalDateTime.now().plusHours(MIN_HOURS_AHEAD)
    val scheduledAtValid = scheduledAt.isAfter(minScheduledAt)
    val canSave = requestSlots.isNotEmpty() &&
        totalSlots in 1..30 &&
        selectedLocation != null &&
        scheduledAtValid &&
        teamReady &&
        !isSaving

    // --- Formulario por secciones plegables ---
    // Fecha/hora arranca con un valor por defecto válido, así que NO debe marcarse
    // completa hasta que el usuario lo confirme: este flag se activa al usar el picker.
    var dateTouched by remember { mutableStateOf(false) }
    // "Ambiente y cuota" se confirma manualmente (la cuota es opcional): no auto-completa.
    var extrasConfirmed by remember { mutableStateOf(false) }

    // Validez de cada sección (alimenta el check de "completada").
    // La cancha está completa con al menos un cupo; Ubicación y Ambiente parten sin
    // valor, así que su validez ya implica que el usuario interactuó.
    val lineupComplete = requestSlots.isNotEmpty() && totalSlots in 1..30
    val locationComplete = selectedLocation != null
    val dateComplete = dateTouched && scheduledAtValid
    val extrasComplete = extrasConfirmed && ambiente.isNotBlank()
    val completedCount = listOf(lineupComplete, locationComplete, dateComplete, extrasComplete).count { it }

    // Sección abierta actualmente (solo una a la vez). Empieza en la cancha.
    var expandedSection by remember { mutableStateOf(FormSectionId.LINEUP) }

    // Resumen que se muestra al colapsar cada sección.
    val slotsText = pluralStringResource(R.plurals.create_slots_count, totalSlots, totalSlots)
    val positionsText = pluralStringResource(R.plurals.create_positions_count, requestSlots.size, requestSlots.size)
    val lineupSummary = when {
        listMode -> stringResource(
            R.string.create_lineup_summary_list, format,
            stringResource(R.string.create_slots_summary, slotsText, positionsText),
        )
        else -> stringResource(R.string.create_lineup_summary_pitch, format, formation?.name.orEmpty(), slotsText)
    }
    val locationSummary = when {
        addressText.isNotBlank() -> addressText
        selectedLocation != null -> stringResource(R.string.create_location_summary_map)
        else -> null
    }
    val dateSummary = stringResource(
        R.string.create_date_time_summary, scheduledAt.format(DATE_FMT), scheduledAt.format(TIME_FMT),
    )
    val extrasSummary = if (ambiente.isBlank()) null
        else stringResource(R.string.create_extras_summary, ambiente, fee.ifBlank { "0" })

    // Auto-avance: al completarse la sección abierta, colapsa y abre la siguiente
    // que aún no esté completa. Si todas están completas, las colapsa todas.
    fun advanceFrom(current: FormSectionId) {
        val completeByOrder = listOf(
            FormSectionId.LINEUP to lineupComplete,
            FormSectionId.LOCATION to locationComplete,
            FormSectionId.DATE to dateComplete,
            FormSectionId.EXTRAS to extrasComplete,
        )
        val next = completeByOrder.firstOrNull { (id, complete) -> id != current && !complete }?.first
        expandedSection = next ?: FormSectionId.NONE
    }
    // Las secciones con un solo dato auto-avanzan al volverse completas. Cancha y
    // Ambiente y cuota NO están aquí: se marcan varias cosas (o una opcional) y se
    // confirman con su botón "Listo", que llama a advanceFrom directo (al re-editarlas
    // ya están completas y un efecto no volvería a dispararse).
    LaunchedEffect(locationComplete) { if (expandedSection == FormSectionId.LOCATION && locationComplete) advanceFrom(FormSectionId.LOCATION) }
    LaunchedEffect(dateComplete) { if (expandedSection == FormSectionId.DATE && dateComplete) advanceFrom(FormSectionId.DATE) }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0),
        topBar = { BackTopBar(onBack = onBack) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(padding)
                .padding(horizontal = ElDraftTheme.spacing.xl)
                .verticalScroll(rememberScrollState()),
        ) {
            ScreenHeader(
                title = stringResource(R.string.create_header_title),
                subtitle = stringResource(R.string.create_header_subtitle),
            )

            Spacer(Modifier.height(ElDraftTheme.spacing.xl))

            // Barra de progreso: cuántas secciones están completas.
            Row(verticalAlignment = Alignment.CenterVertically) {
                LinearProgressIndicator(
                    progress = { completedCount / 4f },
                    modifier = Modifier.weight(1f).height(6.dp),
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                )
                Spacer(Modifier.width(ElDraftTheme.spacing.md))
                Text(
                    stringResource(R.string.create_progress, completedCount),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = ElDraftTheme.alpha.textTertiary),
                )
            }

            Spacer(Modifier.height(ElDraftTheme.spacing.lg))

            // Alterna la sección: si ya está abierta la colapsa, si no la abre
            // (cerrando las demás, porque solo una está abierta a la vez).
            val toggle: (FormSectionId) -> Unit = { id ->
                expandedSection = if (expandedSection == id) FormSectionId.NONE else id
            }

            // --- Sección: Cancha (formato, formación y puestos que faltan) ---
            CollapsibleFormSection(
                title = stringResource(R.string.create_section_lineup),
                expanded = expandedSection == FormSectionId.LINEUP,
                isComplete = lineupComplete,
                summary = lineupSummary,
                onHeaderClick = { toggle(FormSectionId.LINEUP) },
            ) {
                ChipLabel(stringResource(R.string.create_format_label))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.xs2),
                ) {
                    FORMATS.forEach { f ->
                        FilterChip(
                            selected = format == f,
                            onClick = {
                                if (f != format) {
                                    // Otro formato = otro tamaño de equipo: la cancha SIEMPRE se
                                    // reinicia (formación por defecto, sin faltantes), también en
                                    // modo lista. La lista no se toca.
                                    format = f
                                    formationName = Lineups.forFormat(f).firstOrNull()?.name.orEmpty()
                                    missing = emptySet()
                                }
                            },
                            label = { Text(stringResource(R.string.create_lineup_format_short, f.substringAfterLast(' '))) },
                        )
                    }
                }

                Spacer(Modifier.height(ElDraftTheme.spacing.md))

                if (!listMode) {
                    LineupEditor(
                        formations = formations.map { it.name },
                        selectedFormation = formation?.name,
                        teamSize = spots.size,
                        spots = spots,
                        missing = missing,
                        slots = lineupSlots,
                        total = totalSlots,
                        onSelectFormation = { name ->
                            val next = formations.firstOrNull { it.name == name }
                            if (next != null && next.name != formation?.name) {
                                // Conserva cuántos faltan por posición en la nueva formación.
                                missing = Lineups.remapMissing(spots, Lineups.spots(next), missing)
                                formationName = next.name
                            }
                        },
                        onToggle = { i -> missing = if (i in missing) missing - i else missing + i },
                        onAllMissing = { missing = spots.indices.toSet() },
                        onClear = { missing = emptySet() },
                        onAsList = {
                            // La lista arranca con lo que ya estaba marcado en la cancha.
                            positionSlots.clear()
                            positionSlots.addAll(lineupSlots)
                            listMode = true
                        },
                    )
                } else {
                    PositionSlotsEditor(
                        positionSlots = positionSlots,
                        total = totalSlots,
                        onAdd = { pos -> positionSlots.add(PositionSlot(pos, 1)) },
                        onRemove = { idx -> positionSlots.removeAt(idx) },
                        onChangeSlots = { idx, delta ->
                            val current = positionSlots[idx]
                            val next = (current.slots + delta).coerceIn(1, 30)
                            positionSlots[idx] = current.copy(slots = next)
                        },
                    )
                    // Al volver se ve la cancha tal como está: la de antes de pasar a la
                    // lista, o la reiniciada si se cambió de formato en modo lista. Lo
                    // editado en la lista no se lleva a la cancha (más de un equipo no cabe).
                    TextButton(onClick = { listMode = false }) {
                        Text(stringResource(R.string.create_lineup_back_to_pitch))
                    }
                }

                Spacer(Modifier.height(ElDraftTheme.spacing.md))
                Button(
                    onClick = { advanceFrom(FormSectionId.LINEUP) },
                    enabled = lineupComplete,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.create_squad_done)) }
            }

            Spacer(Modifier.height(ElDraftTheme.spacing.md))

            // --- Sección: Ubicación ---
            CollapsibleFormSection(
                title = stringResource(R.string.create_location_title),
                expanded = expandedSection == FormSectionId.LOCATION,
                isComplete = locationComplete,
                summary = locationSummary,
                onHeaderClick = { toggle(FormSectionId.LOCATION) },
            ) {
                Text(
                    if (selectedLocation == null) stringResource(R.string.create_location_placeholder)
                    else stringResource(
                        R.string.create_location_coords,
                        "%.4f".format(selectedLocation!!.latitude),
                        "%.4f".format(selectedLocation!!.longitude),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.textTertiary),
                )
                Spacer(Modifier.height(ElDraftTheme.spacing.sm))

                // Buscador de direcciones (Places Autocomplete): centra el mapa y
                // coloca el marcador al elegir una sugerencia.
                PlaceAutocompleteField(
                    onPlaceSelected = { selection ->
                        selectedLocation = selection.location
                        if (addressText.isBlank()) addressText = selection.description
                        cameraPositionState.position =
                            CameraPosition.fromLatLngZoom(selection.location, 16f)
                    },
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(Modifier.height(ElDraftTheme.spacing.sm))
                LocationPickerMap(
                    cameraPositionState = cameraPositionState,
                    selectedLocation = selectedLocation,
                    onLocationSelected = { selectedLocation = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp),
                )

                Spacer(Modifier.height(ElDraftTheme.spacing.md))

                OutlinedTextField(
                    value = addressText,
                    onValueChange = { addressText = it },
                    label = { Text(stringResource(R.string.create_reference_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Spacer(Modifier.height(ElDraftTheme.spacing.md))

            // --- Sección: Fecha y hora ---
            CollapsibleFormSection(
                title = stringResource(R.string.create_section_date),
                expanded = expandedSection == FormSectionId.DATE,
                isComplete = dateComplete,
                summary = dateSummary,
                onHeaderClick = { toggle(FormSectionId.DATE) },
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.md)) {
                    OutlinedButton(onClick = { showDatePicker = true }, modifier = Modifier.weight(1f)) {
                        Text(scheduledAt.format(DATE_FMT))
                    }
                    OutlinedButton(
                        onClick = { showTimePicker = true },
                        modifier = Modifier.weight(1f),
                        colors = if (!scheduledAtValid) ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        ) else ButtonDefaults.outlinedButtonColors(),
                        border = if (!scheduledAtValid)
                            androidx.compose.foundation.BorderStroke(ElDraftTheme.size.borderHairline, MaterialTheme.colorScheme.error)
                        else null,
                    ) {
                        Text(scheduledAt.format(TIME_FMT))
                    }
                }
                if (!scheduledAtValid) {
                    Spacer(Modifier.height(ElDraftTheme.spacing.xs))
                    Text(
                        stringResource(R.string.create_time_error),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }

            Spacer(Modifier.height(ElDraftTheme.spacing.md))

            // --- Sección: Ambiente y cuota ---
            CollapsibleFormSection(
                title = stringResource(R.string.create_section_extras),
                expanded = expandedSection == FormSectionId.EXTRAS,
                isComplete = extrasComplete,
                summary = extrasSummary,
                onHeaderClick = { toggle(FormSectionId.EXTRAS) },
            ) {
                Text(stringResource(R.string.create_ambiente_label), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.height(ElDraftTheme.spacing.sm))
                Row {
                    AMBIENTES.forEachIndexed { index, opcion ->
                        if (index > 0) Spacer(Modifier.width(ElDraftTheme.spacing.sm))
                        FilterChip(selected = ambiente == opcion, onClick = { ambiente = opcion }, label = { Text(opcion) })
                    }
                }

                Spacer(Modifier.height(ElDraftTheme.spacing.lg))
                OutlinedTextField(
                    value = fee,
                    // El campo arranca en "0" (gratis), así que escribir encima
                    // dejaba "010000". Se quitan los ceros a la izquierda, pero un
                    // "0" solo se conserva: es un valor válido, no un sobrante.
                    onValueChange = { input ->
                        if (input.all(Char::isDigit) && input.length <= 7) {
                            fee = if (input.isEmpty()) "" else input.trimStart('0').ifEmpty { "0" }
                        }
                    },
                    label = { Text(stringResource(R.string.create_fee_label)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(Modifier.height(ElDraftTheme.spacing.lg))
                // La cuota es opcional, así que el usuario confirma manualmente que
                // terminó esta sección (marca el check y colapsa).
                Button(
                    onClick = {
                        extrasConfirmed = true
                        // Colapsa/avanza directamente: no dependemos de un efecto, así
                        // funciona también al re-editar una sección ya completada.
                        advanceFrom(FormSectionId.EXTRAS)
                    },
                    enabled = ambiente.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.create_squad_done)) }
            }

            if (teams.isNotEmpty()) {
                Spacer(Modifier.height(ElDraftTheme.spacing.lg))
                TeamPrioritySection(
                    teams = teams,
                    enabled = teamEnabled,
                    selectedTeamId = selectedTeamId,
                    selectedWindow = teamWindow,
                    windowOptions = windowOptions,
                    onEnabledChange = { on ->
                        teamEnabled = on
                        // Con un solo equipo no hay nada que elegir.
                        if (on && selectedTeamId == null) selectedTeamId = teams.singleOrNull()?.id
                    },
                    onSelectTeam = { selectedTeamId = it },
                    onSelectWindow = { teamWindow = it },
                )
            }

            Spacer(Modifier.height(ElDraftTheme.spacing.xl))

            Button(
                onClick = {
                    val loc = selectedLocation ?: return@Button
                    viewModel.create(
                        CreateConvocatoryRequest(
                            lat = loc.latitude,
                            lng = loc.longitude,
                            addressText = addressText.ifBlank { null },
                            positionSlots = requestSlots,
                            fee = fee.toDoubleOrNull() ?: 0.0,
                            format = format,
                            ambiente = ambiente,
                            scheduledAt = scheduledAt.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME),
                            teamId = if (teamEnabled) selectedTeamId else null,
                            teamWindowMinutes = if (teamEnabled) teamWindow else null,
                        )
                    )
                },
                enabled = canSave,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (isSaving) {
                    CircularProgressIndicator(modifier = Modifier.size(ElDraftTheme.size.iconLg), strokeWidth = ElDraftTheme.size.stroke, color = MaterialTheme.colorScheme.onPrimary)
                } else {
                    Text(stringResource(R.string.create_publish))
                }
            }

            Spacer(Modifier.height(ElDraftTheme.spacing.lg))
        }
    }

    // Diálogo: la convocatoria choca con postulaciones del organizador. Si
    // confirma, se crea y se cancelan esas postulaciones.
    (state as? CreateDraftUiState.ConfirmCancel)?.let { s ->
        AlertDialog(
            onDismissRequest = { viewModel.dismissConfirm() },
            title = { Text(stringResource(R.string.create_conflict_title)) },
            text = {
                Column {
                    Text(
                        stringResource(R.string.create_replace_postulation),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(ElDraftTheme.spacing.sm))
                    s.conflicts.forEach { c ->
                        val schedule = formatSchedule(c.scheduledAt)
                        Text(
                            stringResource(R.string.create_conflict_item, c.format, schedule?.let { " · $it" } ?: ""),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { viewModel.confirmCancelConflicts() }) {
                    Text(stringResource(R.string.create_conflict_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissConfirm() }) { Text(stringResource(R.string.action_back_short)) }
            },
        )
    }

    // --- Diálogos de selección de fecha/hora ---
    if (showDatePicker) {
        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = scheduledAt.toPickerMillis(),
            selectableDates = object : SelectableDates {
                // "Hoy" se calcula en la zona local del usuario; usar
                // LocalDate.now(UTC) adelanta el día por la noche en zonas UTC-
                // (p.ej. UTC-5) y rechazaría incorrectamente el día actual.
                override fun isSelectableDate(utcTimeMillis: Long): Boolean =
                    utcTimeMillis >= LocalDate.now(ZoneId.systemDefault()).toPickerMillis()
            },
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    datePickerState.selectedDateMillis?.let { millis ->
                        val picked = pickerMillisToLocalDate(millis)
                        val candidate = picked.atTime(scheduledAt.toLocalTime())
                        val min = LocalDateTime.now().plusHours(MIN_HOURS_AHEAD)
                            .withSecond(0).withNano(0)
                        // Si al cambiar la fecha la hora queda inválida, ajustamos al mínimo.
                        scheduledAt = if (candidate.isBefore(min)) min else candidate
                    }
                    dateTouched = true
                    showDatePicker = false
                }) { Text(stringResource(R.string.action_accept)) }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        ) {
            DatePicker(state = datePickerState)
        }
    }

    if (showTimePicker) {
        val timePickerState = rememberTimePickerState(
            initialHour = scheduledAt.hour,
            initialMinute = scheduledAt.minute,
            is24Hour = false,
        )
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    val candidate = scheduledAt
                        .withHour(timePickerState.hour)
                        .withMinute(timePickerState.minute)
                        .withSecond(0)
                        .withNano(0)
                    val min = LocalDateTime.now().plusHours(MIN_HOURS_AHEAD)
                        .withSecond(0).withNano(0)
                    // Si la fecha/hora elegida no cumple el mínimo, ajustamos al mínimo.
                    scheduledAt = if (candidate.isBefore(min)) min else candidate
                    dateTouched = true
                    showTimePicker = false
                }) { Text(stringResource(R.string.action_accept)) }
            },
            dismissButton = {
                TextButton(onClick = { showTimePicker = false }) { Text(stringResource(R.string.action_cancel)) }
            },
            text = {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    TimePicker(state = timePickerState)
                }
            },
        )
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
 * Modo cancha de la sección: chips de formación, la cancha 2.5D, y el resumen de lo
 * que se va a pedir (total + chips por posición) con sus atajos. Solo presenta: el
 * estado y las reglas (formaciones, agrupado, remapeo) llegan ya resueltos.
 */
@OptIn(ExperimentalLayoutApi::class)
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
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.xs2),
    ) {
        formations.forEach { name ->
            FilterChip(
                selected = name == selectedFormation,
                onClick = { onSelectFormation(name) },
                label = { Text(name, fontWeight = FontWeight.Bold) },
            )
        }
    }

    Spacer(Modifier.height(ElDraftTheme.spacing.sm))
    Text(
        stringResource(R.string.create_lineup_help),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.textTertiary),
    )
    LineupPitch(spots = spots, missing = missing, onToggle = onToggle)

    // Resumen: lo mismo que verá la tarjeta de la convocatoria.
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant, ElDraftTheme.shape.sm)
            .padding(ElDraftTheme.spacing.md),
        verticalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.sm),
    ) {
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
        if (slots.isNotEmpty()) {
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
                color = if (total in 1..30) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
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
            OutlinedButton(
                onClick = { menuExpanded = true },
                enabled = available.isNotEmpty(),
            ) { Text(stringResource(R.string.create_add_position)) }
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
