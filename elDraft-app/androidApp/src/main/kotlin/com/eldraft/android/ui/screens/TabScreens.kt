package com.eldraft.android.ui.screens

import com.eldraft.android.ui.feedback.Sfx
import com.eldraft.android.ui.feedback.LocalFeedback
import com.eldraft.android.ui.components.ElDraftButtonVariant
import com.eldraft.android.ui.components.ElDraftButton
import com.eldraft.android.ui.theme.ElDraftTheme

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Directions
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.ReportProblem
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.WhereToVote
import androidx.compose.ui.draw.clip
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.eldraft.android.util.LOCATION_PERMISSIONS
import com.eldraft.android.util.rememberLocationProvider
import com.eldraft.data.models.DomainCatalogs.CANCELLATION_REASONS
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.compose.rememberCameraPositionState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.eldraft.android.R
import com.eldraft.android.ui.attendance.NoShowViewModel
import com.eldraft.android.ui.components.floatingTabBarInset
import com.eldraft.android.ui.components.floatingTabBarPadding
import com.eldraft.android.ui.components.EmptyState
import com.eldraft.android.ui.components.IconFee
import com.eldraft.android.ui.components.IconGroups
import com.eldraft.android.ui.components.IconPlace
import com.eldraft.android.ui.components.LoadingState
import com.eldraft.android.ui.components.MatchListTab
import com.eldraft.android.ui.components.MatchListTabs
import com.eldraft.android.ui.components.MetaItem
import com.eldraft.android.ui.components.ScanWindowHint
import com.eldraft.android.ui.components.ScheduleBanner
import com.eldraft.android.ui.components.rememberScanWindow
import com.eldraft.android.ui.components.scanWindowHintText
import com.eldraft.android.ui.rules.LocalGameRules
import com.eldraft.android.ui.components.ScreenHeader
import com.eldraft.android.ui.components.TeamPriorityCard
import com.eldraft.android.ui.components.rememberMinutesLeft
import com.eldraft.android.ui.team.TeamPriorityReply
import com.eldraft.android.ui.team.TeamPriorityViewModel
import com.eldraft.domain.convocatory.ConvocatoryPhase
import com.eldraft.domain.convocatory.canCancel
import com.eldraft.domain.convocatory.canOpenNow
import com.eldraft.domain.convocatory.phase
import androidx.compose.ui.res.pluralStringResource
import com.eldraft.android.ui.components.MatchStateBadge
import com.eldraft.android.ui.components.formatCardDateTime
import com.eldraft.android.ui.components.formatFee
import com.eldraft.domain.mascot.MascotMoment
import com.eldraft.domain.match.ScanWindow
import com.eldraft.domain.match.canReportNoShowByTime
import com.eldraft.domain.match.hasMatchStarted
import com.eldraft.domain.match.isMatchOver
import com.eldraft.domain.match.organizerPostMatchActions
import com.eldraft.domain.match.playerPostMatchActions
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.eldraft.android.ui.map.LocationPermissionRequired
import com.eldraft.android.util.openAppSettings
import com.eldraft.android.util.openDirections
import com.eldraft.android.ui.draft.CancelConvocatoryViewModel
import com.eldraft.android.ui.draft.MyMatchesViewModel
import com.eldraft.android.ui.map.ConvocatoryListContent
import com.eldraft.android.ui.map.MapTabContent
import com.eldraft.android.ui.map.MapViewModel
import com.eldraft.android.ui.map.PinDetailSheet
import com.eldraft.android.ui.map.PinGroupSheet
import com.eldraft.android.ui.postulation.MyPostulationsViewModel
import com.eldraft.data.models.Convocatory
import com.eldraft.data.models.MyPostulation
import org.koin.androidx.compose.koinViewModel

/**
 * Pantallas de las secciones de la barra de pestañas (Organizo / Juego / Buscar
 * Cupo). Extraídas de la antigua HomeScreen (TabRow + HorizontalPager). El tab
 * Perfil vive en su propio archivo (ProfileTabScreen).
 *
 * La barra flota sobre el contenido (ver `FloatingTabBar`), así que todo lo que
 * se ancle abajo — listas, FAB, snackbars — se reserva el hueco con
 * `floatingTabBarInset()`.
 */

/**
 * Hueco extra que la lista de Organizo deja bajo la barra para que su última card
 * no quede debajo del FAB de "+": alto del FAB (56.dp, el estándar de Material) más
 * la separación que lo despega de la barra.
 */
private val FAB_CLEARANCE = 68.dp

/**
 * Estado a pantalla completa (carga o vacío) que sí es desplazable: el pull-to-refresh
 * solo arranca con un gesto que un contenedor desplazable le reporte, y un `Column`/`Box`
 * estático no lo hace. Ocupa el resto de la columna (`weight`) para que el swipe valga
 * desde cualquier punto bajo las pestañas.
 */
@Composable
private fun ColumnScope.PullableFill(content: @Composable LazyItemScope.() -> Unit) {
    LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
        item { content() }
    }
}

/** Sección "Organizo": convocatorias que el usuario ha creado. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OrganizoScreen(
    onCreateDraft: () -> Unit,
    onOpenApplicants: (String) -> Unit,
    onOpenQrGenerator: (String) -> Unit,
    onOpenQrScanner: (String) -> Unit,
    onOpenRating: (String) -> Unit,
    onOpenAttendance: (String) -> Unit,
    onOpenMatchSummary: (String) -> Unit,
    viewModel: MyMatchesViewModel = koinViewModel(),
    cancelViewModel: CancelConvocatoryViewModel = koinViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val cancelState by cancelViewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var cancelTargetId by remember { mutableStateOf<String?>(null) }
    var openTargetId by remember { mutableStateOf<String?>(null) }
    val cancelledMessage = stringResource(R.string.convocatory_cancelled_snackbar)
    val feedback = LocalFeedback.current
    val openedMessage = stringResource(R.string.team_open_now_done)
    // rememberSaveable: la pestaña sobrevive a rotar y a salir y volver al tab.
    var tab by rememberSaveable { mutableStateOf(MatchListTab.PROXIMOS) }

    // Cargar al entrar al primer plano (también al volver de Asistencia, Calificar
    // o de otra app) y armar el refresco por tiempo; al salir se cancela el timer.
    LifecycleStartEffect(Unit) {
        viewModel.onStart()
        onStopOrDispose { viewModel.onStop() }
    }
    LaunchedEffect(state.error) {
        state.error?.let { snackbarHostState.showSnackbar(it) }
    }
    // El error de cancelación NO va al snackbar de la pantalla: el sheet se dibuja
    // en su propia ventana, por encima, y lo tapaba por completo (había que cerrar
    // el sheet para leerlo). Se muestra dentro del sheet, junto a los botones.
    LaunchedEffect(cancelState.success) {
        if (cancelState.success) {
            // Suena cuando el backend confirmó, no al tocar "Confirmar cancelación".
            feedback.play(Sfx.CANCELLED)
            cancelTargetId = null
            cancelViewModel.resetSuccess()
            viewModel.load()
            snackbarHostState.showSnackbar(cancelledMessage)
        }
    }

    LaunchedEffect(state.openSuccess) {
        if (state.openSuccess) {
            openTargetId = null
            viewModel.clearOpenSuccess()
            snackbarHostState.showSnackbar(openedMessage)
        }
    }

    if (openTargetId != null) {
        OpenToPublicDialog(
            isLoading = state.openingId != null,
            // Dentro del diálogo, no en el snackbar: el diálogo está encima y lo taparía.
            error = state.openError,
            onConfirm = { viewModel.openNow(openTargetId!!) },
            onDismiss = {
                openTargetId = null
                viewModel.clearOpenError()
            },
        )
    }

    if (cancelTargetId != null) {
        CancelConvocatorySheet(
            isLoading = cancelState.isLoading,
            error = cancelState.error,
            onConfirm = { reason -> cancelViewModel.cancel(cancelTargetId!!, reason) },
            onDismiss = {
                cancelTargetId = null
                cancelViewModel.clearError()
            },
        )
    }

    PullToRefreshBox(
        isRefreshing = state.isLoading,
        onRefresh = { viewModel.load() },
        modifier = Modifier.fillMaxSize(),
    ) {
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(horizontal = ElDraftTheme.spacing.lg)) {
            Spacer(Modifier.height(ElDraftTheme.spacing.lg))
            ScreenHeader(
                title = stringResource(R.string.organize_header_title),
                subtitle = stringResource(R.string.organize_header_subtitle),
            )
            Spacer(Modifier.height(ElDraftTheme.spacing.lg2))

            // Los terminados que siguen aquí es porque queda algo por hacer
            // (declarar asistencia o calificar): el backend ya retiró los que no
            // piden nada. Van en su propia pestaña para no mezclarse con los que
            // aún no se juegan, y el badge dice cuántos son.
            val (finished, upcoming) = state.matches.partition { isMatchOver(it.scheduledAt, LocalGameRules.current) }

            if (state.isLoading && state.matches.isEmpty()) {
                PullableFill { LoadingState(Modifier.fillParentMaxHeight()) }
            } else if (state.matches.isEmpty()) {
                // Sin nada que conmutar, el conmutador estorba.
                PullableFill {
                    EmptyState(
                        title = stringResource(R.string.organize_empty_title),
                        message = stringResource(R.string.organize_empty_message),
                        modifier = Modifier.fillParentMaxHeight(),
                    )
                }
            } else {
                MatchListTabs(
                    selected = tab,
                    pendingCount = finished.size,
                    onSelect = { tab = it },
                )
                Spacer(Modifier.height(ElDraftTheme.spacing.md))

                val shown = if (tab == MatchListTab.PROXIMOS) upcoming else finished
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.md),
                    contentPadding = floatingTabBarPadding(extra = FAB_CLEARANCE),
                ) {
                    if (shown.isEmpty()) {
                        item {
                            if (tab == MatchListTab.PROXIMOS) {
                                // No es "aún no has creado": creaste, pero ya se
                                // jugaron y están en la otra pestaña.
                                EmptyState(
                                    title = stringResource(R.string.upcoming_empty_title),
                                    message = stringResource(R.string.organize_upcoming_empty_message),
                                    modifier = Modifier.fillParentMaxHeight(),
                                )
                            } else {
                                EmptyState(
                                    title = stringResource(R.string.closed_empty_title),
                                    message = stringResource(R.string.closed_empty_message),
                                    modifier = Modifier.fillParentMaxHeight(),
                                )
                            }
                        }
                    } else {
                        if (tab == MatchListTab.CERRADOS) {
                            // Sin esto parece que la lista no se limpia sola.
                            item {
                                Text(
                                    stringResource(R.string.closed_caption_organize),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onBackground
                                        .copy(alpha = ElDraftTheme.alpha.textSecondary),
                                )
                            }
                        }
                        items(shown, key = { it.id }) { match ->
                            MyMatchCard(
                                match = match,
                                onOpenApplicants = { onOpenApplicants(match.id) },
                                onOpenQrGenerator = { onOpenQrGenerator(match.id) },
                                onOpenQrScanner = { onOpenQrScanner(match.id) },
                                onOpenRating = { onOpenRating(match.id) },
                                onOpenAttendance = { onOpenAttendance(match.id) },
                                onOpenSummary = { onOpenMatchSummary(match.id) },
                                onCancelMatch = { cancelTargetId = match.id },
                                onOpenNow = { openTargetId = match.id },
                            )
                        }
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = onCreateDraft,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(
                    end = ElDraftTheme.spacing.lg,
                    bottom = floatingTabBarInset(extra = ElDraftTheme.spacing.md),
                ),
            containerColor = MaterialTheme.colorScheme.primary,
        ) {
            Text(stringResource(R.string.fab_add))
        }

        SnackbarHost(
            snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = floatingTabBarInset()),
        )
    }
    } // PullToRefreshBox
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CancelConvocatorySheet(
    isLoading: Boolean,
    /** Fallo del último intento de cancelar, o null. Se muestra dentro del sheet. */
    error: String?,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var selectedReason by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = ElDraftTheme.spacing.xl)
                .padding(bottom = ElDraftTheme.spacing.xxl),
        ) {
            // El encabezado y los motivos scrollean si no caben; los botones van
            // fuera de este bloque para que nunca queden fuera de pantalla
            // (weight(fill = false) deja que la hoja siga siendo wrap-content
            // cuando el contenido es corto).
            Column(
                Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.sm),
            ) {
                Text(
                    stringResource(R.string.cancel_match_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    stringResource(R.string.cancel_match_message),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                // Los motivos como chips: cinco filas de radio ocupaban casi toda
                // la hoja; envueltos caben en dos.
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.xs2),
                    verticalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.xs2),
                ) {
                    CANCELLATION_REASONS.forEach { reason ->
                        FilterChip(
                            selected = selectedReason == reason,
                            onClick = { selectedReason = reason },
                            enabled = !isLoading,
                            label = { Text(reason) },
                        )
                    }
                }
            }

            Spacer(Modifier.height(ElDraftTheme.spacing.lg))

            // Va en el footer fijo, no en el bloque scrolleable: un error que hay
            // que buscar scrolleando es un error que no se lee.
            error?.let { message ->
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(
                            horizontal = ElDraftTheme.spacing.md,
                            vertical = ElDraftTheme.spacing.sm,
                        ),
                    )
                }
                Spacer(Modifier.height(ElDraftTheme.spacing.sm))
            }

            ElDraftButton(
                text = stringResource(R.string.cancel_match_confirm),
                onClick = { selectedReason?.let { onConfirm(it) } },
                variant = ElDraftButtonVariant.Danger,
                enabled = selectedReason != null && !isLoading,
                loading = isLoading,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(ElDraftTheme.spacing.sm))
            ElDraftButton(
                text = stringResource(R.string.action_back_short),
                onClick = onDismiss,
                variant = ElDraftButtonVariant.Secondary,
                modifier = Modifier.fillMaxWidth(),
                enabled = !isLoading,
            )
        }
    }
}

@Composable
private fun MetaChip(
    text: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    primary: Boolean = false,
) {
    val bg = if (primary) MaterialTheme.colorScheme.primary.copy(alpha = ElDraftTheme.alpha.containerSoft)
             else MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.divider)
    val textColor = if (primary) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.textTertiary)
    Surface(color = bg, shape = ElDraftTheme.shape.pill) {
        Row(
            modifier = Modifier.padding(horizontal = ElDraftTheme.spacing.sm, vertical = ElDraftTheme.spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.xs),
        ) {
            icon?.let {
                Icon(it, contentDescription = null, modifier = Modifier.size(ElDraftTheme.size.iconXs), tint = textColor)
            }
            Text(text, style = MaterialTheme.typography.labelSmall, color = textColor)
        }
    }
}

/**
 * Fase de una convocatoria con prioridad de equipo: "Prioridad del equipo · cierra
 * en 42 min · 3/5 respondieron" (con "Abrir ya al público") → "Abierta al público ·
 * faltan 2" → "Tu equipo llenó los cupos". Sin equipo no dibuja nada.
 */
@Composable
private fun TeamPhaseLine(match: Convocatory, onOpenNow: () -> Unit) {
    val phase = match.phase()
    if (phase == ConvocatoryPhase.STANDARD) return
    val minutesLeft = rememberMinutesLeft(match.teamWindowEndsAt)
    Spacer(Modifier.height(ElDraftTheme.spacing.sm))
    val text = when (phase) {
        ConvocatoryPhase.TEAM_PRIORITY -> stringResource(
            R.string.team_phase_priority,
            minutesLeft?.let { pluralStringResource(R.plurals.team_priority_closes_in, it, it) }
                ?: stringResource(R.string.team_priority_section_title),
            match.teamResponded ?: 0,
            match.teamInvited ?: 0,
        )
        ConvocatoryPhase.OPEN_TO_PUBLIC -> {
            val free = match.freeSlots ?: 0
            pluralStringResource(R.plurals.team_phase_open, free, free)
        }
        else -> stringResource(R.string.team_phase_filled)
    }
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
    )
    if (match.canOpenNow()) {
        TextButton(onClick = onOpenNow) {
            Text(stringResource(R.string.team_open_now_button))
        }
    }
}

/** Confirmación de "Abrir ya al público": no se puede deshacer. */
@Composable
private fun OpenToPublicDialog(
    isLoading: Boolean,
    error: String?,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!isLoading) onDismiss() },
        title = { Text(stringResource(R.string.team_open_now_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.sm)) {
                Text(stringResource(R.string.team_open_now_message))
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = !isLoading) {
                Text(stringResource(R.string.team_open_now_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isLoading) {
                Text(stringResource(R.string.action_back_short))
            }
        },
    )
}

@Composable
private fun MyMatchCard(
    match: Convocatory,
    onOpenApplicants: () -> Unit,
    onOpenQrGenerator: () -> Unit,
    onOpenQrScanner: () -> Unit,
    onOpenRating: () -> Unit,
    onOpenAttendance: () -> Unit,
    onOpenSummary: () -> Unit,
    onCancelMatch: () -> Unit,
    onOpenNow: () -> Unit,
) {
    ElevatedCard(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpenApplicants),
        colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.padding(ElDraftTheme.spacing.lg)) {
            // Fecha/hora destacada + estado.
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                ScheduleBanner(match.scheduledAt)
                MatchStateBadge(match.scheduledAt)
            }

            Spacer(Modifier.height(ElDraftTheme.spacing.md2))

            // Título: formato.
            Text(
                match.format.ifBlank { stringResource(R.string.match_card_fallback_title) },
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )

            Spacer(Modifier.height(ElDraftTheme.spacing.sm))

            // Metadatos como chips: ambiente, dirección, cupos y cuota en una sola línea envolvente.
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.xs2),
                verticalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.xs2),
            ) {
                match.ambiente.takeIf { it.isNotBlank() }?.let {
                    MetaChip(text = it, primary = true)
                }
                match.addressText?.takeIf { it.isNotBlank() }?.let {
                    MetaChip(icon = IconPlace, text = it)
                }
                MetaChip(icon = IconGroups, text = stringResource(R.string.match_slots_summary, match.slotsNeeded, match.positionRequired))
                MetaChip(icon = IconFee, text = formatFee(match.fee))
            }

            // Fase de la prioridad del equipo (solo convocatorias con equipo).
            TeamPhaseLine(match = match, onOpenNow = onOpenNow)

            Spacer(Modifier.height(ElDraftTheme.spacing.md2))

            // Acceso a la gestión de postulantes. Badge con pendientes sin gestionar.
            BadgedBox(
                badge = {
                    if (match.pendingCount > 0) {
                        Badge(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError,
                        ) { Text(match.pendingCount.toString()) }
                    }
                },
            ) {
                AssistChip(
                    onClick = onOpenApplicants,
                    label = { Text(stringResource(R.string.organize_view_applicants)) },
                    leadingIcon = { Icon(IconGroups, contentDescription = null) },
                )
            }

            // Aviso si el consenso marcó al organizador como ausente: no podrá
            // declarar la asistencia (el botón queda deshabilitado).
            if (match.organizerNoShow) {
                Spacer(Modifier.height(ElDraftTheme.spacing.md))
                OrganizerNoShowBanner()
            }

            Spacer(Modifier.height(ElDraftTheme.spacing.sm))
            HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.divider))
            Spacer(Modifier.height(ElDraftTheme.spacing.xs))

            // Acciones del día del partido como accesos rápidos (ícono en pastilla
            // + etiqueta). "Ya llegué" es la acción primaria (pastilla sólida); las
            // demás usan pastilla tonal. La gestión de postulantes vive en el header.
            // Ya escaneó: ofrecerle otra vez "Ya llegué" es pedirle algo que ya
            // hizo. Se cambia por la confirmación de que quedó registrado.
            if (match.attended) {
                AttendanceRegistered()
                Spacer(Modifier.height(ElDraftTheme.spacing.xs))
            }

            // "Ya llegué" y "Mostrar QR" solo dentro de la ventana del QR (regla en
            // shared); fuera de ella, deshabilitados con el motivo debajo.
            val scanWindow = rememberScanWindow(match.scheduledAt, match.status)
            val scanHint = scanWindowHintText(scanWindow)
            // Ya cerró: el QR no vuelve a abrirse, así que no se ofrecen sus acciones.
            val qrClosed = scanWindow == ScanWindow.Closed
            val post = organizerPostMatchActions(
                match.scheduledAt, match.attendanceRecord, match.canRate, match.organizerNoShow,
                LocalGameRules.current,
            )
            val rateHint = if (post.showRate && !post.rateEnabled) stringResource(R.string.rating_locked_organizer) else null

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceAround,
            ) {
                // El organizador marca su propia presencia escaneando el QR que le
                // genere un aprobado: ya no se asume presente.
                // Ya escaneó: en lugar de "Ya llegué", su resumen del partido.
                if (match.attended) {
                    QuickAction(
                        icon = Icons.Filled.EmojiEvents,
                        label = stringResource(R.string.summary_open),
                        onClick = onOpenSummary,
                    )
                } else if (!qrClosed) {
                    QuickAction(
                        icon = Icons.Filled.WhereToVote,
                        label = stringResource(R.string.action_arrived),
                        onClick = onOpenQrScanner,
                        primary = true,
                        enabled = scanWindow.allowsQr,
                        disabledReason = scanHint,
                    )
                }
                if (!qrClosed) {
                    QuickAction(
                        icon = Icons.Filled.QrCode2,
                        label = stringResource(R.string.action_show_qr),
                        onClick = onOpenQrGenerator,
                        enabled = scanWindow.allowsQr,
                        disabledReason = scanHint,
                    )
                }
                // Tras el cierre del partido: la regla (qué se ve, qué se habilita, si el
                // partido quedó sin registro) vive en shared; aquí solo se lee.
                if (post.showAttendance) {
                    QuickAction(
                        icon = Icons.Filled.Checklist,
                        label = stringResource(R.string.action_attendance),
                        onClick = onOpenAttendance,
                        enabled = post.attendanceEnabled,
                    )
                }
                if (post.showRate) {
                    QuickAction(
                        icon = Icons.Filled.Star,
                        label = stringResource(R.string.action_rate),
                        onClick = onOpenRating,
                        enabled = post.rateEnabled,
                        disabledReason = rateHint,
                    )
                }
            }
            ScanWindowHint(scanHint)
            ScanWindowHint(rateHint)
            // Dentro del plazo de declaración: avisa hasta cuándo se puede revisar la asistencia.
            val attendanceUntil = post.attendanceUntil
            if (attendanceUntil != null && rateHint == null) {
                ScanWindowHint(stringResource(R.string.attendance_editable_until, formatCardDateTime(attendanceUntil)))
            }
            if (post.unrecorded) UnrecordedMatchNotice()

            // Botón cancelar: solo visible si el partido aún no comenzó y está
            // activo. Una vez arrancado ya no hay nada que cancelar —la gente está
            // en la cancha— y el backend lo rechaza igual.
            if (match.canCancel() && !hasMatchStarted(match.scheduledAt)) {
                Spacer(Modifier.height(ElDraftTheme.spacing.sm))
                TextButton(
                    onClick = onCancelMatch,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) {
                    Text(stringResource(R.string.cancel_match_button))
                }
            }
        }
    }
}

/**
 * Acceso rápido: ícono en pastilla circular con etiqueta debajo. [primary]
 * resalta la acción principal con pastilla sólida (las demás van tonales).
 */
/**
 * Confirmación de que la asistencia quedó registrada. Sustituye al botón "Ya
 * llegué" en cuanto el escaneo se valida: repetir la acción no haría nada y deja
 * la duda de si funcionó.
 */
@Composable
private fun AttendanceRegistered() {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.xs2),
    ) {
        Icon(
            Icons.Filled.CheckCircle,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(ElDraftTheme.size.iconMd),
        )
        Text(
            stringResource(R.string.attendance_registered),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

/** Partido que nadie registró a tiempo: reemplaza a las acciones post-partido. */
@Composable
private fun UnrecordedMatchNotice() {
    EmptyState(
        title = stringResource(R.string.match_unrecorded_title),
        message = stringResource(R.string.match_unrecorded_message),
        moment = MascotMoment.MATCH_UNRECORDED,
        compact = true,
    )
}

@Composable
private fun QuickAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
    primary: Boolean = false,
    enabled: Boolean = true,
    disabledReason: String? = null,
) {
    val baseContainer = if (primary) MaterialTheme.colorScheme.primary
        else MaterialTheme.colorScheme.primaryContainer
    val baseTint = if (primary) MaterialTheme.colorScheme.onPrimary
        else MaterialTheme.colorScheme.primary
    // Deshabilitado: pastilla y contenido atenuados, sin acción.
    val container = if (enabled) baseContainer else MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.containerSoft)
    val tint = if (enabled) baseTint else MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.disabled)

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.xs2),
        modifier = Modifier
            .clip(ElDraftTheme.shape.sm)
            .clickable(enabled = enabled, onClick = onClick)
            // Deshabilitado con motivo: TalkBack lo anuncia junto a la acción
            // ("Mostrar QR, Disponible desde las 6:00 p. m.").
            .semantics { if (!enabled && disabledReason != null) stateDescription = disabledReason }
            .padding(horizontal = ElDraftTheme.spacing.sm, vertical = ElDraftTheme.spacing.xs),
    ) {
        Box(
            modifier = Modifier
                // Disco del ícono de acceso rápido (one-off de este layout).
                .size(46.dp)
                .clip(CircleShape)
                .background(container),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = label, tint = tint)
        }
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else ElDraftTheme.alpha.disabled),
        )
    }
}

/** Sección "Juego": postulaciones del usuario a convocatorias ajenas. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JuegoScreen(
    onOpenQrScanner: (String) -> Unit,
    onOpenQrGenerator: (String) -> Unit,
    onOpenRating: (String) -> Unit,
    onOpenMatchSummary: (String) -> Unit,
    viewModel: MyPostulationsViewModel = koinViewModel(),
    noShowViewModel: NoShowViewModel = koinViewModel(),
    priorityViewModel: TeamPriorityViewModel = koinViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val priority by priorityViewModel.state.collectAsStateWithLifecycle()
    val respondedMessage = stringResource(R.string.team_priority_responded_snackbar)
    val joinedMessage = stringResource(R.string.team_priority_joined_snackbar)
    val snackbarHostState = remember { SnackbarHostState() }

    var withdrawTargetId by remember { mutableStateOf<String?>(null) }
    val withdrawnMessage = stringResource(R.string.postulation_withdrawn)
    val feedback = LocalFeedback.current
    var tab by rememberSaveable { mutableStateOf(MatchListTab.PROXIMOS) }

    LifecycleStartEffect(Unit) {
        viewModel.onStart()
        onStopOrDispose { viewModel.onStop() }
    }
    LaunchedEffect(Unit) { priorityViewModel.load() }
    LaunchedEffect(state.error) {
        state.error?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearError()
        }
    }
    LaunchedEffect(priority.error) {
        priority.error?.let {
            snackbarHostState.showSnackbar(it)
            priorityViewModel.clearError()
        }
    }
    LaunchedEffect(priority.reply) {
        when (priority.reply) {
            // "Voy" entra aprobado: suena como una aprobación y se lo decimos sin rodeos.
            TeamPriorityReply.JOINED -> {
                feedback.play(Sfx.APPROVED)
                priorityViewModel.clearReply()
                snackbarHostState.showSnackbar(joinedMessage)
            }
            TeamPriorityReply.DECLINED -> {
                priorityViewModel.clearReply()
                snackbarHostState.showSnackbar(respondedMessage)
            }
            null -> Unit
        }
    }
    LaunchedEffect(state.withdrawSuccess) {
        if (state.withdrawSuccess) {
            // Suena cuando el backend confirmó el retiro, no al tocar el botón.
            feedback.play(Sfx.CANCELLED)
            withdrawTargetId = null
            viewModel.clearWithdrawSuccess()
            snackbarHostState.showSnackbar(withdrawnMessage)
        }
    }

    if (withdrawTargetId != null) {
        WithdrawPostulationDialog(
            isLoading = state.withdrawingId != null,
            // Dentro del diálogo, no en el snackbar: el diálogo está encima y lo taparía.
            error = state.withdrawError,
            onConfirm = { viewModel.withdraw(withdrawTargetId!!) },
            onDismiss = {
                withdrawTargetId = null
                viewModel.clearWithdrawError()
            },
        )
    }

    PullToRefreshBox(
        isRefreshing = state.isLoading,
        onRefresh = {
            viewModel.load()
            priorityViewModel.load()
        },
        modifier = Modifier.fillMaxSize(),
    ) {
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(horizontal = ElDraftTheme.spacing.lg)) {
            Spacer(Modifier.height(ElDraftTheme.spacing.lg))
            ScreenHeader(
                title = stringResource(R.string.play_header_title),
                subtitle = stringResource(R.string.play_header_subtitle),
            )
            Spacer(Modifier.height(ElDraftTheme.spacing.lg2))

            // Cerrado es todo lo que ya no está en juego para el jugador: los
            // partidos terminados que aún le piden algo (calificar o reportar que
            // el organizador no llegó) y los rechazos, que no piden nada pero
            // tampoco son "próximos" — ese partido se juega sin él.
            val (closed, upcoming) = state.postulations.partition {
                isMatchOver(it.convocatory.scheduledAt, LocalGameRules.current) || it.status == "rejected"
            }
            // El badge cuenta SOLO lo accionable: sumar rechazos lo convertiría en
            // un aviso de nada, y esos se aprenden a ignorar.
            val pendingCount = closed.count { isMatchOver(it.convocatory.scheduledAt, LocalGameRules.current) }

            if (state.isLoading && state.postulations.isEmpty()) {
                PullableFill { LoadingState(Modifier.fillParentMaxHeight()) }
            } else if (state.postulations.isEmpty() && priority.invites.isEmpty()) {
                PullableFill {
                    EmptyState(
                        title = stringResource(R.string.play_empty_title),
                        message = stringResource(R.string.play_empty_message),
                        modifier = Modifier.fillParentMaxHeight(),
                    )
                }
            } else {
                MatchListTabs(
                    selected = tab,
                    pendingCount = pendingCount,
                    onSelect = { tab = it },
                )
                Spacer(Modifier.height(ElDraftTheme.spacing.md))

                val shown = if (tab == MatchListTab.PROXIMOS) upcoming else closed
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.md),
                    contentPadding = floatingTabBarPadding(),
                ) {
                    // Lo que espera tu respuesta va primero: tiene cuenta regresiva.
                    if (tab == MatchListTab.PROXIMOS) {
                        items(priority.invites, key = { "priority-" + it.convocatory.id }) { invite ->
                            TeamPriorityCard(
                                invite = invite,
                                isResponding = priority.respondingId == invite.convocatory.id,
                                onGo = { position ->
                                    priorityViewModel.respond(invite.convocatory.id, true, position)
                                },
                                onCant = { priorityViewModel.respond(invite.convocatory.id, false, null) },
                            )
                        }
                    }
                    if (shown.isEmpty() && !(tab == MatchListTab.PROXIMOS && priority.invites.isNotEmpty())) {
                        item {
                            if (tab == MatchListTab.PROXIMOS) {
                                EmptyState(
                                    title = stringResource(R.string.upcoming_empty_title),
                                    message = stringResource(R.string.play_empty_message),
                                    modifier = Modifier.fillParentMaxHeight(),
                                )
                            } else {
                                EmptyState(
                                    title = stringResource(R.string.closed_empty_title),
                                    message = stringResource(R.string.closed_empty_message),
                                    modifier = Modifier.fillParentMaxHeight(),
                                )
                            }
                        }
                    } else {
                        if (tab == MatchListTab.CERRADOS) {
                            item {
                                Text(
                                    stringResource(R.string.closed_caption_play),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onBackground
                                        .copy(alpha = ElDraftTheme.alpha.textSecondary),
                                )
                            }
                        }
                        items(shown, key = { it.id }) { p ->
                            MyGameCard(
                                postulation = p,
                                onScanQr = { onOpenQrScanner(p.convocatory.id) },
                                onGenerateQr = { onOpenQrGenerator(p.convocatory.id) },
                                onRate = { onOpenRating(p.convocatory.id) },
                                onOpenSummary = { onOpenMatchSummary(p.convocatory.id) },
                                noShowViewModel = noShowViewModel,
                                onWithdraw = { withdrawTargetId = p.id },
                            )
                        }
                    }
                }
            }
        }
        SnackbarHost(
            snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = floatingTabBarInset()),
        )
    }
    } // PullToRefreshBox
}

@Composable
private fun WithdrawPostulationDialog(
    isLoading: Boolean,
    /** Fallo del último intento de retirar, o null. Se muestra dentro del diálogo. */
    error: String?,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!isLoading) onDismiss() },
        title = { Text(stringResource(R.string.withdraw_dialog_title)) },
        text = {
            Column {
                Text(stringResource(R.string.withdraw_dialog_message))
                error?.let { message ->
                    Spacer(Modifier.height(ElDraftTheme.spacing.md))
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(
                                horizontal = ElDraftTheme.spacing.md,
                                vertical = ElDraftTheme.spacing.sm,
                            ),
                        )
                    }
                }
            }
        },
        confirmButton = {
            ElDraftButton(
                text = stringResource(R.string.withdraw_confirm_short),
                onClick = onConfirm,
                variant = ElDraftButtonVariant.Danger,
                enabled = !isLoading,
                loading = isLoading,
            )
        },
        dismissButton = {
            ElDraftButton(
                text = stringResource(R.string.action_cancel),
                onClick = onDismiss,
                variant = ElDraftButtonVariant.Secondary,
                enabled = !isLoading,
            )
        },
    )
}

@Composable
private fun MyGameCard(
    postulation: MyPostulation,
    onScanQr: () -> Unit,
    onGenerateQr: () -> Unit,
    onRate: () -> Unit,
    onOpenSummary: () -> Unit,
    noShowViewModel: NoShowViewModel,
    onWithdraw: () -> Unit,
) {
    val c = postulation.convocatory
    val approved = postulation.status == "approved"
    ElevatedCard(
        colors = CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(ElDraftTheme.spacing.lg)) {
            // Fecha/hora + estado de la postulación.
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                ScheduleBanner(c.scheduledAt)
                StatusChip(postulation.status)
            }

            Spacer(Modifier.height(ElDraftTheme.spacing.md2))

            Text(
                c.format.ifBlank { stringResource(R.string.match_card_fallback_title) },
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )

            Spacer(Modifier.height(ElDraftTheme.spacing.sm))

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.xs2),
                verticalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.xs2),
            ) {
                c.ambiente.takeIf { it.isNotBlank() }?.let {
                    MetaChip(text = it, primary = true)
                }
                c.addressText?.takeIf { it.isNotBlank() }?.let {
                    MetaChip(icon = IconPlace, text = it)
                }
                MetaChip(icon = IconFee, text = formatFee(c.fee))
            }

            if (approved) {
                // Estado del reporte de no-show (votos, consenso). Decide tanto el
                // bloque de reporte como si "Calificar" debe adelantarse.
                val noShowState by noShowViewModel.stateFor(c.id).collectAsStateWithLifecycle()
                LaunchedEffect(c.id) { noShowViewModel.load(c.id) }
                val consensusNoShow = noShowState.status?.consensusReached == true
                val markedNoShow = noShowState.status?.markedNoShow == true

                // Aviso si el organizador marcó a este convocado como ausente: explica
                // por qué bajó su % de asistencia y su responsabilidad.
                if (markedNoShow) {
                    Spacer(Modifier.height(ElDraftTheme.spacing.md))
                    MarkedNoShowBanner()
                }

                // "Calificar" y el aviso de partido sin registro los decide shared
                // (playerPostMatchActions); aquí solo se leen.
                val post = playerPostMatchActions(
                    c.scheduledAt, postulation.attendanceRecord, postulation.canRate, consensusNoShow,
                    LocalGameRules.current,
                )
                val rateHint = if (post.showRate && !post.rateEnabled) stringResource(R.string.rating_locked_player) else null

                Spacer(Modifier.height(ElDraftTheme.spacing.sm))
                HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.divider))
                Spacer(Modifier.height(ElDraftTheme.spacing.xs))

                // Ya escaneó: "Ya llegué" sobra y en su lugar va la confirmación.
                if (postulation.attended) {
                    AttendanceRegistered()
                    Spacer(Modifier.height(ElDraftTheme.spacing.xs))
                }

                // "Ya llegué" y "Mostrar QR" solo dentro de la ventana del QR (regla
                // en shared); fuera de ella, deshabilitados con el motivo debajo.
                val scanWindow = rememberScanWindow(c.scheduledAt, c.status)
                val scanHint = scanWindowHintText(scanWindow)
                // Ya cerró: el QR no vuelve a abrirse, así que no se ofrecen sus acciones.
                val qrClosed = scanWindow == ScanWindow.Closed

                // Accesos rápidos del día del partido. "Calificar" aparece según la fase.
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceAround,
                ) {
                    // "Cómo llegar": abre Maps con la ruta al destino (solo si la
                    // convocatoria tiene una ubicación definida).
                    val hasLocation = c.lat != 0.0 || c.lng != 0.0
                    if (hasLocation) {
                        val context = LocalContext.current
                        val noMapsMessage = stringResource(R.string.directions_no_maps_app)
                        QuickAction(
                            icon = Icons.Filled.Directions,
                            label = stringResource(R.string.action_directions),
                            onClick = {
                                val ok = openDirections(context, c.lat, c.lng, c.addressText)
                                if (!ok) {
                                    Toast.makeText(
                                        context,
                                        noMapsMessage,
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            },
                        )
                    }
                    // Ya escaneó: en lugar de "Ya llegué", su resumen del partido.
                    if (postulation.attended) {
                        QuickAction(
                            icon = Icons.Filled.EmojiEvents,
                            label = stringResource(R.string.summary_open),
                            onClick = onOpenSummary,
                        )
                    } else if (!qrClosed) {
                        QuickAction(
                            icon = Icons.Filled.WhereToVote,
                            label = stringResource(R.string.action_arrived),
                            onClick = onScanQr,
                            primary = true,
                            enabled = scanWindow.allowsQr,
                            disabledReason = scanHint,
                        )
                    }
                    // Un aprobado puede generar el QR para que el organizador lo escane.
                    if (!qrClosed) {
                        QuickAction(
                            icon = Icons.Filled.QrCode2,
                            label = stringResource(R.string.action_show_qr),
                            onClick = onGenerateQr,
                            enabled = scanWindow.allowsQr,
                            disabledReason = scanHint,
                        )
                    }
                    if (post.showRate) {
                        QuickAction(
                            icon = Icons.Filled.Star,
                            label = stringResource(R.string.action_rate),
                            onClick = onRate,
                            enabled = post.rateEnabled,
                            disabledReason = rateHint,
                        )
                    }
                }
                ScanWindowHint(scanHint)
                ScanWindowHint(rateHint)
                if (post.unrecorded) UnrecordedMatchNotice()

                // Reporte "el organizador no llegó": visible tras la tolerancia de
                // inicio (+15 min) para que el convocado no se quede atascado en el
                // escáner sin un QR que leer.
                NoShowSection(
                    scheduledAt = c.scheduledAt,
                    uiState = noShowState,
                    onReport = { noShowViewModel.report(c.id) },
                )

                // Retirar postulación: solo si aún no comenzó el partido, la
                // postulación sigue activa (pending o approved) y no registró
                // asistencia todavía. Quien ya escaneó está en la cancha:
                // retirarse a esas alturas no significa nada.
                if (postulation.status in listOf("pending", "approved") &&
                    !hasMatchStarted(c.scheduledAt) &&
                    !postulation.attended
                ) {
                    Spacer(Modifier.height(ElDraftTheme.spacing.sm))
                    TextButton(
                        onClick = onWithdraw,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    ) {
                        Text(stringResource(R.string.withdraw_confirm))
                    }
                }
            }
        }
    }
}

/**
 * Aviso en la card del organizador cuando el consenso lo marcó como ausente.
 * Coherente con la pantalla de asistencia bloqueada: explica que no llegó y el
 * impacto en su responsabilidad.
 */
@Composable
private fun OrganizerNoShowBanner() {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        shape = ElDraftTheme.shape.sm,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = ElDraftTheme.spacing.md, vertical = ElDraftTheme.spacing.md2),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.sm),
        ) {
            Icon(
                Icons.Filled.ReportProblem,
                contentDescription = null,
                modifier = Modifier.size(ElDraftTheme.size.iconMd),
                tint = MaterialTheme.colorScheme.onErrorContainer,
            )
            Column {
                Text(
                    stringResource(R.string.organizer_no_show_banner_title),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
                Text(
                    stringResource(R.string.attendance_no_show_consensus),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f), // design-tokens-ignore: legibilidad sobre errorContainer
                )
            }
        }
    }
}

/**
 * Aviso en la card del convocado cuando el organizador lo marcó como ausente.
 * Explica el impacto (asistencia + responsabilidad) en tono neutro.
 */
@Composable
private fun MarkedNoShowBanner() {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        shape = ElDraftTheme.shape.sm,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = ElDraftTheme.spacing.md, vertical = ElDraftTheme.spacing.md2),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.sm),
        ) {
            Icon(
                Icons.Filled.ReportProblem,
                contentDescription = null,
                modifier = Modifier.size(ElDraftTheme.size.iconMd),
                tint = MaterialTheme.colorScheme.onErrorContainer,
            )
            Column {
                Text(
                    stringResource(R.string.attendance_no_show_by_organizer),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
                Text(
                    stringResource(R.string.marked_no_show_banner_message),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f), // design-tokens-ignore: legibilidad sobre errorContainer
                )
            }
        }
    }
}

/**
 * Bloque de reporte "el organizador no se presentó". Recibe el estado ya cargado
 * y un callback para emitir el voto. Solo aparece cuando aplica:
 *  - ya hay consenso (aviso) o el usuario ya reportó (progreso), o
 *  - puede reportar Y ya pasó la tolerancia de inicio (scheduled_at + 15 min),
 *    que es justo cuando el convocado se quedaría sin QR que escanear.
 */
@Composable
private fun NoShowSection(
    scheduledAt: String,
    uiState: com.eldraft.android.ui.attendance.NoShowUiState,
    onReport: () -> Unit,
) {
    var showConfirm by remember { mutableStateOf(false) }
    val status = uiState.status ?: return

    val canReportNow = status.canReport && canReportNoShowByTime(scheduledAt, LocalGameRules.current)
    val visible = status.consensusReached || status.alreadyReported || canReportNow
    if (!visible) return

    Spacer(Modifier.height(ElDraftTheme.spacing.md2))

    when {
        status.consensusReached -> Surface(
            color = MaterialTheme.colorScheme.errorContainer,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                stringResource(R.string.organizer_no_show_consensus),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.padding(horizontal = ElDraftTheme.spacing.md, vertical = ElDraftTheme.spacing.sm),
            )
        }
        status.alreadyReported -> Text(
            stringResource(R.string.organizer_no_show_reported, status.reports, status.attendees),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.textTertiary),
        )
        canReportNow -> ElDraftButton(
            text = stringResource(R.string.organizer_no_show_button),
            onClick = { showConfirm = true },
            variant = ElDraftButtonVariant.Secondary,
            enabled = !uiState.isReporting,
            icon = Icons.Filled.ReportProblem,
            contentColor = MaterialTheme.colorScheme.error,
            modifier = Modifier.fillMaxWidth(),
        )
    }

    if (showConfirm) {
        AlertDialog(
            onDismissRequest = { showConfirm = false },
            title = { Text(stringResource(R.string.no_show_report_title)) },
            text = {
                Text(stringResource(R.string.organizer_no_show_dialog))
            },
            confirmButton = {
                TextButton(onClick = {
                    showConfirm = false
                    onReport()
                }) { Text(stringResource(R.string.organizer_no_show_dialog_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { showConfirm = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }
}

@Composable
private fun StatusChip(status: String) {
    val (label, color) = when (status) {
        "approved" -> stringResource(R.string.game_status_approved) to MaterialTheme.colorScheme.primary
        "rejected" -> stringResource(R.string.game_status_rejected) to MaterialTheme.colorScheme.error
        "cancelled" -> stringResource(R.string.game_status_cancelled) to MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.textMuted)
        else -> stringResource(R.string.game_status_pending) to MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.textMuted)
    }
    Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = color)
}

// Centro por defecto: Medellín (hasta tener la ubicación del usuario).
private val BUSCAR_CUPO_DEFAULT_CENTER = LatLng(6.2442, -75.5812)

/** Modo de visualización de "Buscar Cupo". La lista es la vista por defecto. */
private enum class BuscarCupoView { LISTA, MAPA }

/**
 * Sección "Buscar Cupo": convocatorias abiertas como lista (vista por defecto,
 * escaneable y ordenada por hora) o como mapa, alternables con un toggle.
 *
 * Ambas vistas comparten el mismo [MapViewModel] (un solo snapshot REST +
 * WebSocket) y abren el mismo [PinDetailSheet] al elegir una convocatoria.
 */
/**
 * Selector Lista | Mapa. Sobre el mapa ([floating]) sus botones llevan fondo de
 * cristal: sin él el texto se perdería entre calles y etiquetas.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BuscarCupoToggle(
    view: BuscarCupoView,
    onChange: (BuscarCupoView) -> Unit,
    modifier: Modifier = Modifier,
    floating: Boolean = false,
) {
    val colors = if (floating) {
        SegmentedButtonDefaults.colors(
            inactiveContainerColor = MaterialTheme.colorScheme.surface.copy(alpha = ElDraftTheme.alpha.glass),
        )
    } else {
        SegmentedButtonDefaults.colors()
    }
    SingleChoiceSegmentedButtonRow(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = ElDraftTheme.spacing.lg, vertical = ElDraftTheme.spacing.md),
    ) {
        SegmentedButton(
            selected = view == BuscarCupoView.LISTA,
            onClick = { onChange(BuscarCupoView.LISTA) },
            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
            colors = colors,
            icon = {},
            label = { Text(stringResource(R.string.search_toggle_list)) },
        )
        SegmentedButton(
            selected = view == BuscarCupoView.MAPA,
            onClick = { onChange(BuscarCupoView.MAPA) },
            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
            colors = colors,
            icon = {},
            label = { Text(stringResource(R.string.search_toggle_map)) },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BuscarCupoScreen() {
    val viewModel: MapViewModel = koinViewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val locationProvider = rememberLocationProvider(context)

    var view by remember { mutableStateOf(BuscarCupoView.LISTA) }
    // Convocatoria en detalle (sheet de postulación), abierta desde lista o mapa.
    var selectedPin by remember { mutableStateOf<Convocatory?>(null) }
    // Grupo de convocatorias en una misma ubicación (sheet de lista del mapa).
    var selectedGroup by remember { mutableStateOf<List<Convocatory>?>(null) }
    // Confirmación de postulación: el sheet se cierra y el snackbar se muestra
    // aquí, en la pantalla principal (no dentro del sheet, donde queda mal).
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val postulationSentMessage = stringResource(R.string.postulation_sent)

    // Permiso, cámara y carga viven AQUÍ (no en el mapa) para que los datos se
    // carguen al entrar a la pestaña aunque la vista por defecto sea la lista.
    var hasLocationPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var centeredOnUser by remember { mutableStateOf(false) }
    val cameraPositionState = rememberCameraPositionState {
        position = CameraPosition.fromLatLngZoom(BUSCAR_CUPO_DEFAULT_CENTER, 13f)
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result -> hasLocationPermission = result.values.any { it } }

    // Solo pedimos el diálogo automáticamente la primera vez. Si lo niega, se
    // muestra la pantalla explicativa con el botón a Ajustes.
    LaunchedEffect(Unit) {
        if (!hasLocationPermission) permissionLauncher.launch(LOCATION_PERMISSIONS)
    }

    // Al volver de Ajustes (ON_RESUME) re-chequeamos el permiso: si lo concedió,
    // hasLocationPermission pasa a true y dispara la carga.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasLocationPermission = ContextCompat.checkSelfPermission(
                    context, Manifest.permission.ACCESS_FINE_LOCATION,
                ) == PackageManager.PERMISSION_GRANTED
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Obtiene la ubicación REAL y carga el área en cuanto hay permiso. Sin
    // permiso no cargamos nada: se muestra la pantalla explicativa. Si el GPS
    // está frío, carga con Medellín como fallback y reintenta para recentrar.
    LaunchedEffect(hasLocationPermission) {
        if (centeredOnUser || !hasLocationPermission) return@LaunchedEffect
        val location = locationProvider.current()
        if (location != null) {
            cameraPositionState.position = CameraPosition.fromLatLngZoom(location, 14f)
            viewModel.loadArea(location.latitude, location.longitude)
            viewModel.reportLocation(location.latitude, location.longitude)
            centeredOnUser = true
        } else {
            viewModel.loadArea(BUSCAR_CUPO_DEFAULT_CENTER.latitude, BUSCAR_CUPO_DEFAULT_CENTER.longitude)
            val retry = locationProvider.current()
            if (retry != null) {
                cameraPositionState.animate(CameraUpdateFactory.newLatLngZoom(retry, 14f))
                viewModel.loadArea(retry.latitude, retry.longitude)
                viewModel.reportLocation(retry.latitude, retry.longitude)
            }
            centeredOnUser = true
        }
    }

    // Sin permiso de ubicación no podemos buscar cupos cerca: pantalla
    // explicativa con acceso a Ajustes, en vez de bloquear con una lista vacía.
    if (!hasLocationPermission) {
        Box(Modifier.fillMaxSize().statusBarsPadding()) {
            LocationPermissionRequired(onOpenSettings = { openAppSettings(context) })
        }
        return
    }

    Box(Modifier.fillMaxSize()) {
        when (view) {
            // La lista sí cuelga debajo del selector: scrollear cards por detrás de
            // él no aporta nada y las deja ilegibles.
            BuscarCupoView.LISTA -> Column(Modifier.fillMaxSize().statusBarsPadding()) {
                BuscarCupoToggle(view = view, onChange = { view = it })
                ConvocatoryListContent(
                    pins = state.pins,
                    isLoading = state.isLoading,
                    hasLoadedOnce = state.hasLoadedOnce,
                    myPostulations = state.myPostulations,
                    onClick = { selectedPin = it },
                    onRefresh = { viewModel.reload() },
                    modifier = Modifier.weight(1f),
                )
            }
            // El mapa ocupa TODA la pantalla, también bajo la barra de estado, y el
            // selector flota encima. Comparte el viewModel; al estar oculto no
            // recarga porque loadArea solo se dispara desde sus LaunchedEffect.
            BuscarCupoView.MAPA -> {
                var toggleHeightPx by remember { mutableIntStateOf(0) }
                val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() +
                    with(LocalDensity.current) { toggleHeightPx.toDp() }
                MapTabContent(
                    viewModel = viewModel,
                    cameraPositionState = cameraPositionState,
                    hasLocationPermission = hasLocationPermission,
                    onPinClick = { selectedPin = it },
                    onGroupClick = { selectedGroup = it },
                    topInset = topInset,
                )
                BuscarCupoToggle(
                    view = view,
                    onChange = { view = it },
                    floating = true,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .onSizeChanged { toggleHeightPx = it.height },
                )
            }
        }

      SnackbarHost(
          snackbarHostState,
          modifier = Modifier
              .align(Alignment.BottomCenter)
              .padding(bottom = floatingTabBarInset()),
      )
    }

    // Lista de convocatorias de una ubicación con varias (oculta si ya se eligió
    // una, para no apilar dos sheets).
    selectedGroup?.takeIf { selectedPin == null }?.let { group ->
        PinGroupSheet(
            convocatories = group,
            myPostulations = state.myPostulations,
            onSelect = { selectedPin = it },
            onDismiss = { selectedGroup = null },
        )
    }

    selectedPin?.let { pin ->
        PinDetailSheet(
            convocatory = pin,
            postulationStatus = state.myPostulations[pin.id],
            onDismiss = {
                selectedPin = null
                selectedGroup = null
            },
            // Al postularse: cierra el sheet, confirma con un snackbar en la
            // pantalla y recarga mis postulaciones para reflejar el nuevo estado.
            onApplied = {
                selectedPin = null
                selectedGroup = null
                viewModel.refreshMyPostulations()
                scope.launch {
                    snackbarHostState.showSnackbar(postulationSentMessage)
                }
            },
        )
    }
}
