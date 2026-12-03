package com.eldraft.android.ui.screens

import com.eldraft.android.ui.rules.LocalGameRules
import com.eldraft.android.ui.components.ElDraftButtonVariant
import com.eldraft.android.ui.components.ElDraftButton
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.draw.clip
import com.eldraft.android.ui.feedback.LocalFeedback
import com.eldraft.android.ui.feedback.Sfx
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.eldraft.android.R
import com.eldraft.android.ui.components.formatSchedule
import com.eldraft.android.ui.components.teamWindowLabel
import com.eldraft.android.ui.draft.CreateDraftUiState
import com.eldraft.android.ui.draft.CreateDraftViewModel
import com.eldraft.android.ui.screens.createdraft.DetailsStep
import com.eldraft.android.ui.screens.createdraft.LineupStep
import com.eldraft.android.ui.screens.createdraft.TeamBadge
import com.eldraft.android.ui.components.CardZone
import com.eldraft.data.models.Convocatory
import com.eldraft.android.ui.screens.createdraft.LocationStep
import com.eldraft.android.ui.screens.createdraft.ReviewStep
import com.eldraft.android.ui.theme.ElDraftTheme
import com.eldraft.android.util.LOCATION_PERMISSIONS
import com.eldraft.android.util.rememberLocationProvider
import com.eldraft.data.models.CreateConvocatoryRequest
import com.eldraft.data.models.DomainCatalogs.FORMATS
import com.eldraft.data.models.PositionSlot
import com.eldraft.domain.convocatory.DraftInput
import com.eldraft.domain.convocatory.DraftStep
import com.eldraft.domain.convocatory.Lineups
import com.eldraft.domain.convocatory.MAX_SLOTS
import com.eldraft.domain.convocatory.canAdvance
import com.eldraft.domain.convocatory.canPublish
import com.eldraft.domain.convocatory.isComplete
import com.eldraft.domain.convocatory.resolveTeamSelection
import com.eldraft.domain.rules.GameRules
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
import java.time.format.DateTimeFormatter
import kotlinx.datetime.LocalDate as KLocalDate
import kotlinx.datetime.LocalDateTime as KLocalDateTime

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

// Paso actual del wizard, guardado por nombre.
private val DraftStepSaver = Saver<DraftStep, String>(save = { it.name }, restore = { DraftStep.valueOf(it) })

// Fecha/hora del partido como texto ISO (evita meter un Serializable en el Bundle).
private val LocalDateTimeSaver = Saver<LocalDateTime, String>(
    save = { it.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME) },
    restore = { LocalDateTime.parse(it, DateTimeFormatter.ISO_LOCAL_DATE_TIME) },
)

// Centro por defecto: Medellín (se ajusta si hay ubicación seleccionada)
private val DEFAULT_LOCATION = LatLng(6.2442, -75.5812)

// La lógica de agenda (defaultScheduledAt, toPickerMillis, pickerMillisToLocalDate)
// vive en shared/domain/convocatory/ScheduleDefaults.kt sobre kotlinx-datetime, para
// que iOS la reutilice tal cual. Esta pantalla sigue en java.time porque así habla
// el DatePickerState de Material3 (millis UTC); estos wrappers solo convierten los
// tipos en la frontera antes de delegar el cálculo.

internal fun LocalDateTime.toKotlinx(): KLocalDateTime =
    KLocalDateTime(year, monthValue, dayOfMonth, hour, minute, second, nano)

internal fun KLocalDateTime.toJavaTime(): LocalDateTime =
    LocalDateTime.of(year, monthNumber, dayOfMonth, hour, minute, second, nanosecond)

internal fun LocalDate.toKotlinx(): KLocalDate = KLocalDate(year, monthValue, dayOfMonth)

internal fun KLocalDate.toJavaTime(): LocalDate = LocalDate.of(year, monthNumber, dayOfMonth)

internal fun defaultScheduledAt(rules: GameRules, now: LocalDateTime = LocalDateTime.now()): LocalDateTime =
    sharedDefaultScheduledAt(now.toKotlinx(), rules).toJavaTime()

internal fun LocalDate.toPickerMillis(): Long = toKotlinx().sharedToPickerMillis()

internal fun LocalDateTime.toPickerMillis(): Long = toLocalDate().toPickerMillis()

internal fun pickerMillisToLocalDate(millis: Long): LocalDate =
    sharedPickerMillisToLocalDate(millis).toJavaTime()

/** Título de cada paso del wizard (el del encabezado). */
@Composable
private fun stepTitle(step: DraftStep): String = stringResource(
    when (step) {
        DraftStep.LINEUP -> R.string.create_section_lineup
        DraftStep.LOCATION -> R.string.create_location_title
        DraftStep.DETAILS -> R.string.create_section_details
        DraftStep.REVIEW -> R.string.create_review_title
    },
)

/**
 * Crear convocatoria como wizard de 4 pasos (cancha → ubicación → detalles →
 * resumen). Esta pantalla solo orquesta: guarda el estado del formulario, arma el
 * [DraftInput] que shared usa para decidir si cada paso es válido, navega entre
 * pasos y envía el request. Cada paso es un composable sin estado propio de dominio.
 */
@Composable
fun CreateDraftScreen(
    onDraftCreated: () -> Unit,
    onBack: () -> Unit,
    viewModel: CreateDraftViewModel = koinViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val locationProvider = rememberLocationProvider(context)

    // --- Cancha de alineación: formato → formación → puestos que faltan ---
    // La lógica de formaciones, agrupado y remapeo vive en shared (Lineups).
    var format by rememberSaveable { mutableStateOf(FORMATS.first()) }
    val formations = Lineups.forFormat(format)
    var formationName by rememberSaveable { mutableStateOf(formations.firstOrNull()?.name.orEmpty()) }
    val formation = formations.firstOrNull { it.name == formationName } ?: formations.firstOrNull()
    val spots = remember(formation) { formation?.let(Lineups::spots).orEmpty() }
    var missing by rememberSaveable(stateSaver = MissingSaver) { mutableStateOf(emptySet<Int>()) }
    val lineupSlots = Lineups.toPositionSlots(spots, missing)

    // Alternativa "Ajustar como lista" (para más de un equipo, hasta MAX_SLOTS): la
    // posición (clave) y sus cupos, en el orden en que el organizador los agrega.
    var listMode by rememberSaveable { mutableStateOf(false) }
    val positionSlots = rememberSaveable(saver = PositionSlotsSaver) { mutableStateListOf<PositionSlot>() }
    // Lo que se envía: la cancha o la lista, según el modo.
    val requestSlots = if (listMode) positionSlots.toList() else lineupSlots
    val totalSlots = requestSlots.sumOf { it.slots }

    // Todo el formulario es saveable: rotar en cualquier paso conserva paso y datos.
    // (LatLng es Parcelable, así que el autoSaver lo guarda sin Saver propio.)
    var fee by rememberSaveable { mutableStateOf("0") }
    var ambiente by rememberSaveable { mutableStateOf("") }
    var addressText by rememberSaveable { mutableStateOf("") }
    var selectedLocation by rememberSaveable { mutableStateOf<LatLng?>(null) }
    // Reglas vigentes (anticipación mínima, ventanas de equipo): producción o perfil de pruebas.
    val rules = LocalGameRules.current
    // Fecha/hora del partido. Por defecto: el próximo horario habitual (19:00); en el
    // perfil de pruebas, unos minutos después de ahora.
    var scheduledAt by rememberSaveable(stateSaver = LocalDateTimeSaver) { mutableStateOf(defaultScheduledAt(rules)) }
    // Si las reglas llegan (o cambian) después de abrir el formulario y la fecha
    // sigue siendo la sugerida, se vuelve a sugerir con las reglas nuevas.
    var scheduleEdited by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(rules) {
        if (!scheduleEdited) scheduledAt = defaultScheduledAt(rules)
    }

    // "Avisar primero a mi equipo": opcional. La sección solo existe si hay algún
    // equipo con miembros activos (el VM ya los filtra).
    val teams by viewModel.teams.collectAsStateWithLifecycle()
    var teamEnabled by rememberSaveable { mutableStateOf(false) }
    var selectedTeamId by rememberSaveable { mutableStateOf<String?>(null) }
    var teamWindow by rememberSaveable { mutableStateOf<Int?>(null) }

    // --- Wizard ---
    var currentStep by rememberSaveable(stateSaver = DraftStepSaver) { mutableStateOf(DraftStep.LINEUP) }
    // True tras saltar a un paso desde el resumen: el botón principal ofrece volver
    // directo al resumen (si todo sigue válido) en vez de recorrer los pasos.
    var editingFromReview by rememberSaveable { mutableStateOf(false) }

    // Estado de cámara hoisted: el buscador lo recentra al elegir una dirección, y
    // al vivir aquí el mapa conserva su encuadre al salir y volver al paso.
    val cameraPositionState = rememberCameraPositionState {
        this.position = CameraPosition.fromLatLngZoom(DEFAULT_LOCATION, 14f)
    }

    // Permiso de ubicación: se pide al llegar al paso de ubicación (no al abrir el
    // formulario), una sola vez; si lo niega, el mapa sigue usable buscando/tocando.
    var hasLocationPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var askedLocationPermission by rememberSaveable { mutableStateOf(false) }
    var centeredOnUser by rememberSaveable { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result -> hasLocationPermission = result.values.any { it } }

    LaunchedEffect(currentStep) {
        if (currentStep == DraftStep.LOCATION && !hasLocationPermission && !askedLocationPermission) {
            askedLocationPermission = true
            permissionLauncher.launch(LOCATION_PERMISSIONS)
        }
    }
    // Centra el mapa en la ubicación actual del usuario en cuanto hay permiso (sin
    // marcar el punto: el usuario igual elige la cancha tocando/buscando). No pisa
    // una cancha ya elegida.
    LaunchedEffect(hasLocationPermission) {
        if (centeredOnUser || !hasLocationPermission || selectedLocation != null) return@LaunchedEffect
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

    val windowOptions = TeamWindow.options(scheduledAt.toKotlinx(), LocalDateTime.now().toKotlinx(), rules)
    // Cambiar la fecha puede dejar sin cabida la ventana ya elegida: se descarta
    // en vez de dejar elegida una que el backend rechazaría con 400.
    LaunchedEffect(scheduledAt, rules) {
        if (teamWindow != null && !TeamWindow.isValid(teamWindow, scheduledAt.toKotlinx(), LocalDateTime.now().toKotlinx(), rules)) {
            teamWindow = null
        }
    }

    // Lo de equipo solo cuenta si la sección existe: tras recrear el proceso los
    // flags vuelven guardados, pero si la carga de equipos falla la sección se oculta
    // y un equipo "activado" bloquearía DETAILS sin forma de corregirlo. Un equipo
    // guardado que ya no está en la lista se trata como no elegido.
    val teamSelection = resolveTeamSelection(teamEnabled, teams.map { it.id }, selectedTeamId)
    val teamActive = teamSelection.active
    val effectiveTeamId = teamSelection.teamId

    // Lo mínimo del formulario con lo que shared decide la validez de cada paso.
    val now = LocalDateTime.now()
    val input = DraftInput(
        slotCount = totalSlots,
        hasPositions = requestSlots.isNotEmpty(),
        hasLocation = selectedLocation != null,
        scheduledAt = scheduledAt.toKotlinx(),
        now = now.toKotlinx(),
        ambiente = ambiente,
        teamEnabled = teamActive,
        selectedTeamId = effectiveTeamId,
        teamWindow = teamWindow,
        rules = rules,
    )
    val isSaving = state is CreateDraftUiState.Saving
    val canSave = canPublish(input) && !isSaving
    val backToReview = editingFromReview && currentStep != DraftStep.REVIEW && canPublish(input)

    fun goTo(step: DraftStep) {
        focusManager.clearFocus()
        // Cuota borrada en "Otra" al salir del paso: se envía 0, así que se guarda "0"
        // y al volver queda marcado "Gratis" en vez de ningún chip.
        if (fee.isBlank()) fee = "0"
        if (step == DraftStep.REVIEW) editingFromReview = false
        currentStep = step
    }
    // Atrás (sistema, flecha y Volver): mientras publica no hace nada, para no salir
    // a medio envío; editando desde el resumen vuelve al resumen si todo sigue
    // válido; si no, retrocede un paso, y en el primero sale del formulario.
    fun goBack() {
        if (isSaving) return
        if (backToReview) {
            goTo(DraftStep.REVIEW)
            return
        }
        val previous = currentStep.previous()
        if (previous != null) goTo(previous) else onBack()
    }
    fun goNext() {
        if (backToReview) goTo(DraftStep.REVIEW) else currentStep.next()?.let(::goTo)
    }
    fun publish() {
        val loc = selectedLocation ?: return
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
                teamId = if (teamActive) effectiveTeamId else null,
                teamWindowMinutes = if (teamActive) teamWindow else null,
            )
        )
    }

    // Se intercepta también mientras publica (para tragarse el back) y al editar desde
    // el resumen; en el primer paso, sin nada de eso, el back del sistema sale solo.
    BackHandler(enabled = isSaving || backToReview || currentStep.previous() != null) { goBack() }

    // Resumen: la convocatoria tal como la verá el jugador en el feed, armada desde
    // el formulario (solo para mostrar; no pasa por el ViewModel). Lo que falta se
    // muestra con un texto de "falta" para que su zona exista y se pueda tocar.
    val preview = Convocatory(
        id = "",
        organizerId = "",
        lat = selectedLocation?.latitude ?: 0.0,
        lng = selectedLocation?.longitude ?: 0.0,
        addressText = when {
            addressText.isNotBlank() -> addressText
            selectedLocation != null -> stringResource(R.string.create_location_summary_map)
            else -> stringResource(R.string.create_review_location_missing)
        },
        slotsNeeded = totalSlots,
        positionRequired = "",
        positionSlots = requestSlots,
        fee = fee.toDoubleOrNull() ?: 0.0,
        format = format,
        ambiente = ambiente.ifBlank { stringResource(R.string.create_review_ambiente_missing) },
        scheduledAt = scheduledAt.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME),
    )
    val lineupValid = isComplete(DraftStep.LINEUP, input)
    val invalidZones = buildSet {
        if (!lineupValid) addAll(listOf(CardZone.FORMAT, CardZone.SLOTS, CardZone.POSITIONS))
        if (!input.hasLocation) add(CardZone.ADDRESS)
        if (!input.scheduledAtValid) add(CardZone.SCHEDULE)
        if (!input.ambienteReady) add(CardZone.AMBIENTE)
    }
    val teamBadge = if (!teamActive) null else TeamBadge(
        text = teamWindow?.let { stringResource(R.string.create_review_team_label, teamWindowLabel(it)) }
            ?: stringResource(R.string.create_review_team_incomplete),
        valid = input.teamReady,
    )

    // Encabezado y barra flotan siempre encima del contenido (fuera del
    // AnimatedContent, así no saltan al cambiar de paso). Cada uno aplica sus insets
    // y se mide: su alto es el padding que reciben los pasos. Los inmersivos (Cancha,
    // Ubicación) dibujan césped/mapa por debajo y solo lo usan para sus controles;
    // los demás ponen su contenido entre ambos.
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    var headerHeight by remember { mutableIntStateOf(0) }
    var barHeight by remember { mutableIntStateOf(0) }
    val sideInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal).asPaddingValues()
    val contentPadding = PaddingValues(
        start = sideInsets.calculateStartPadding(layoutDirection),
        end = sideInsets.calculateEndPadding(layoutDirection),
        top = with(density) { headerHeight.toDp() },
        bottom = with(density) { barHeight.toDp() },
    )

    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        // Mientras encabezado y barra no estén medidos (primer frame, tras rotar) no se
        // dibuja ningún paso: con padding 0 la cancha elegiría su modo con un alto que
        // no es el real y saltaría de layout un frame después.
        val chromeMeasured = headerHeight > 0 && barHeight > 0
        if (chromeMeasured) AnimatedContent(
            targetState = currentStep,
            transitionSpec = {
                // Adelante: el paso nuevo entra por la derecha; atrás, por la izquierda.
                val direction = if (targetState.ordinal > initialState.ordinal) 1 else -1
                (slideInHorizontally { width -> direction * width } + fadeIn()) togetherWith
                    (slideOutHorizontally { width -> -direction * width } + fadeOut())
            },
            modifier = Modifier.fillMaxSize(),
            label = "draftStep",
        ) { step ->
            // Pasos no inmersivos: su contenido va entre encabezado y barra.
            val stepModifier = Modifier.fillMaxSize().padding(contentPadding)
            when (step) {
                DraftStep.LINEUP -> LineupStep(
                    format = format,
                    formations = formations.map { it.name },
                    selectedFormation = formation?.name,
                    spots = spots,
                    missing = missing,
                    lineupSlots = lineupSlots,
                    total = totalSlots,
                    listMode = listMode,
                    positionSlots = positionSlots,
                    contentPadding = contentPadding,
                    onSelectFormat = { f ->
                        if (f != format) {
                            // Otro formato = otro tamaño de equipo: la cancha SIEMPRE se
                            // reinicia (formación por defecto, sin faltantes), también en
                            // modo lista. La lista no se toca.
                            format = f
                            formationName = Lineups.forFormat(f).firstOrNull()?.name.orEmpty()
                            missing = emptySet()
                        }
                    },
                    onSelectFormation = { name ->
                        val next = formations.firstOrNull { it.name == name }
                        if (next != null && next.name != formation?.name) {
                            // Conserva cuántos faltan por posición en la nueva formación.
                            missing = Lineups.remapMissing(spots, Lineups.spots(next), missing)
                            formationName = next.name
                        }
                    },
                    onToggleSpot = { i -> missing = if (i in missing) missing - i else missing + i },
                    onAllMissing = { missing = spots.indices.toSet() },
                    onClearMissing = { missing = emptySet() },
                    onAsList = {
                        // La lista arranca con lo que ya estaba marcado en la cancha.
                        positionSlots.clear()
                        positionSlots.addAll(lineupSlots)
                        listMode = true
                    },
                    onBackToPitch = { listMode = false },
                    onAddPosition = { pos -> positionSlots.add(PositionSlot(pos, 1)) },
                    onRemovePosition = { idx -> positionSlots.removeAt(idx) },
                    onChangeSlots = { idx, delta ->
                        val current = positionSlots[idx]
                        positionSlots[idx] = current.copy(slots = (current.slots + delta).coerceIn(1, MAX_SLOTS))
                    },
                    modifier = Modifier.fillMaxSize(),
                )
                DraftStep.LOCATION -> LocationStep(
                    selectedLocation = selectedLocation,
                    addressText = addressText,
                    cameraPositionState = cameraPositionState,
                    contentPadding = contentPadding,
                    onPlaceSelected = { selection ->
                        selectedLocation = selection.location
                        if (addressText.isBlank()) addressText = selection.description
                        cameraPositionState.position = CameraPosition.fromLatLngZoom(selection.location, 16f)
                    },
                    onLocationSelected = { selectedLocation = it },
                    onAddressChange = { addressText = it },
                    modifier = Modifier.fillMaxSize(),
                )
                DraftStep.DETAILS -> DetailsStep(
                    scheduledAt = scheduledAt,
                    now = now,
                    scheduledAtValid = input.scheduledAtValid,
                    onScheduledAtChange = {
                        scheduledAt = it
                        scheduleEdited = true
                    },
                    ambiente = ambiente,
                    onAmbienteChange = { ambiente = it },
                    fee = fee,
                    onFeeChange = { fee = it },
                    teams = teams,
                    teamEnabled = teamEnabled,
                    selectedTeamId = effectiveTeamId,
                    teamWindow = teamWindow,
                    windowOptions = windowOptions,
                    onTeamEnabledChange = { on ->
                        teamEnabled = on
                        // Con un solo equipo no hay nada que elegir.
                        if (on && effectiveTeamId == null) selectedTeamId = teams.singleOrNull()?.id
                    },
                    onSelectTeam = { selectedTeamId = it },
                    onSelectWindow = { teamWindow = it },
                    modifier = stepModifier,
                )
                DraftStep.REVIEW -> ReviewStep(
                    preview = preview,
                    invalidZones = invalidZones,
                    teamBadge = teamBadge,
                    onEdit = { target ->
                        editingFromReview = true
                        goTo(target)
                    },
                    modifier = stepModifier,
                )
            }
        }

        WizardHeader(
            step = currentStep,
            title = stepTitle(currentStep),
            backEnabled = !isSaving,
            onBack = ::goBack,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .onSizeChanged { headerHeight = it.height },
        )

        WizardBottomBar(
            showBack = currentStep.previous() != null || backToReview,
            primaryLabel = when {
                currentStep == DraftStep.REVIEW -> stringResource(R.string.create_publish)
                backToReview -> stringResource(R.string.create_review_back_to_summary)
                else -> stringResource(R.string.action_next)
            },
            primaryEnabled = if (currentStep == DraftStep.REVIEW) canSave else canAdvance(currentStep, input),
            isSaving = isSaving,
            onBack = ::goBack,
            onPrimary = { if (currentStep == DraftStep.REVIEW) publish() else goNext() },
            // Avanzar ya suena con la nota del progreso (WizardHeader); publicar, con el toque.
            primarySfx = if (currentStep == DraftStep.REVIEW) Sfx.TAP else null,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .onSizeChanged { barHeight = it.height },
        )

        SnackbarHost(
            snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(contentPadding),
        )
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
}

/**
 * Encabezado compacto del wizard, igual en todos los pasos: flecha atrás, título
 * del paso y "N de [DraftStep.total]", y debajo la barra de progreso. Flota sobre el contenido con
 * fondo de "cristal" y aplica él mismo el inset de la barra de estado (y los
 * laterales), así el césped o el mapa pasan por detrás y los íconos del sistema
 * quedan sobre una superficie clara.
 */
@Composable
private fun WizardHeader(
    step: DraftStep,
    title: String,
    backEnabled: Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Ancho con resorte: al avanzar la barra se estira y rebota un poco, como un juego.
    val progress by animateFloatAsState(
        targetValue = step.number / DraftStep.total.toFloat(),
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow),
        label = "draftProgress",
    )
    // Nota ascendente al avanzar (el botón Siguiente va mudo para no sonar doble); al
    // retroceder, silencio. `remember` y no `rememberSaveable`: tras rotar la
    // pantalla el paso no cambió y no debe sonar.
    val feedback = LocalFeedback.current
    var lastNumber by remember { mutableIntStateOf(step.number) }
    LaunchedEffect(step.number) {
        if (step.number > lastNumber) feedback.play(Sfx.TAP, progressRate(step))
        lastNumber = step.number
    }
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface.copy(alpha = ElDraftTheme.alpha.glass),
    ) {
        Column(
            Modifier
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .padding(end = ElDraftTheme.spacing.lg, bottom = ElDraftTheme.spacing.sm),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack, enabled = backEnabled) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                }
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    stringResource(R.string.create_step_counter, step.number, DraftStep.total),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.textTertiary),
                )
            }
            WizardProgressBar(
                progress = progress,
                modifier = Modifier.padding(start = ElDraftTheme.spacing.lg),
            )
        }
    }
}

/** Tono del toque al llegar a cada paso: 1,0 / 1,12 / 1,26 / 1,5 (notas que suben). */
private val PROGRESS_RATES = floatArrayOf(1f, 1.12f, 1.26f, 1.5f)

private fun progressRate(step: DraftStep): Float = PROGRESS_RATES.getOrElse(step.number - 1) { 1f }

/**
 * Barra de progreso del wizard: pista gris y relleno de marca con una franja de
 * brillo arriba, como las caras de [ElDraftButton]. [progress] puede pasar de 1 por
 * el rebote del resorte; se acota para no desbordar la pista.
 */
@Composable
private fun WizardProgressBar(progress: Float, modifier: Modifier = Modifier) {
    val shape = ElDraftTheme.shape.pill
    Box(
        modifier
            .fillMaxWidth()
            // Grosor de la barra de pasos (one-off de este wizard): cabe el brillo.
            .height(12.dp)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Box(
            Modifier
                .fillMaxWidth(progress.coerceIn(0f, 1f))
                .fillMaxHeight()
                .clip(shape)
                .background(MaterialTheme.colorScheme.primary),
        ) {
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .padding(horizontal = ElDraftTheme.spacing.sm, vertical = ElDraftTheme.spacing.xxs)
                    .height(ElDraftTheme.depth.shineHeight)
                    .background(MaterialTheme.colorScheme.onPrimary.copy(alpha = ElDraftTheme.alpha.shine), shape),
            )
        }
    }
}

/**
 * Barra inferior fija: Volver (si hay paso anterior) y el botón principal
 * (Siguiente / Volver al resumen / Publicar). Flota sobre el contenido con fondo
 * de "cristal" y aplica ella misma los insets de abajo y los laterales
 * (`safeDrawing`: barra de navegación, teclado y recortes), así queda siempre
 * encima del teclado y de la navegación por gestos o por 3 botones.
 */
@Composable
private fun WizardBottomBar(
    showBack: Boolean,
    primaryLabel: String,
    primaryEnabled: Boolean,
    isSaving: Boolean,
    onBack: () -> Unit,
    onPrimary: () -> Unit,
    modifier: Modifier = Modifier,
    primarySfx: Sfx? = Sfx.TAP,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface.copy(alpha = ElDraftTheme.alpha.glass),
    ) {
        Row(
            modifier = Modifier
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                .padding(horizontal = ElDraftTheme.spacing.xl, vertical = ElDraftTheme.spacing.md),
            horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showBack) {
                ElDraftButton(
                    text = stringResource(R.string.action_back_short),
                    onClick = onBack,
                    variant = ElDraftButtonVariant.Ghost,
                    enabled = !isSaving,
                )
            }
            ElDraftButton(
                text = primaryLabel,
                onClick = onPrimary,
                enabled = primaryEnabled,
                loading = isSaving,
                sfx = primarySfx,
                modifier = Modifier.weight(1f),
            )
        }
    }
}
