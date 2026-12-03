package com.eldraft.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.eldraft.android.BuildConfig
import com.eldraft.android.R
import com.eldraft.android.ui.components.floatingTabBarInset
import com.eldraft.android.ui.components.CardPictogram
import com.eldraft.android.ui.components.CelebrationOverlay
import com.eldraft.android.ui.components.CromoContent
import com.eldraft.android.ui.components.labelRes
import com.eldraft.android.ui.components.noticeMessageRes
import com.eldraft.android.ui.components.noticeTitleRes
import com.eldraft.android.ui.components.ElDraftButton
import com.eldraft.android.ui.components.ElDraftButtonVariant
import com.eldraft.android.ui.components.StreakChip
import com.eldraft.android.ui.components.badgeCelebrationMessage
import com.eldraft.android.ui.components.badgeCelebrationTitle
import com.eldraft.android.ui.feedback.Feedback
import com.eldraft.android.ui.feedback.Sfx
import com.eldraft.android.ui.theme.ElDraftTheme
import com.eldraft.android.ui.components.LoadingState
import com.eldraft.android.ui.components.MascotView
import com.eldraft.android.ui.profile.ProfileEditViewModel
import com.eldraft.android.ui.season.SeasonViewModel
import com.eldraft.domain.mascot.MascotMoment
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject

/**
 * Tab "Perfil" del NavigationBar: muestra el Cromo del usuario actual (solo
 * lectura) con acciones para editar el perfil y cerrar sesión. La edición vive
 * en [ProfileEditScreen], abierta encima de este tab. Reutiliza
 * [ProfileEditViewModel], que ya carga la cuenta + ficha técnica del usuario, y
 * [SeasonViewModel] para el chip de racha, la celebración de insignias nuevas y el
 * aviso de tarjeta.
 */
@Composable
fun ProfileTabScreen(
    onEditProfile: () -> Unit,
    onLoggedOut: () -> Unit,
    onOpenSeason: () -> Unit,
    onOpenBadges: () -> Unit,
    viewModel: ProfileEditViewModel = koinViewModel(),
    seasonViewModel: SeasonViewModel = koinViewModel(),
    feedback: Feedback = koinInject(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val season by seasonViewModel.state.collectAsStateWithLifecycle()
    // Preferencia del dispositivo (DataStore propio): no se borra al cerrar sesión.
    val soundsEnabled by feedback.soundsEnabled.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var showLogoutDialog by remember { mutableStateOf(false) }

    // Recargar al volver al tab (p. ej. tras editar el perfil). Solo este tab
    // comprueba la subida de nivel del Cromo, porque es el que la celebra.
    LaunchedEffect(Unit) { viewModel.load(checkLevelUp = true) }
    // La racha se recarga igual (al volver de jugar o de "Tu temporada"). Si falla,
    // el chip no aparece: el Perfil no muestra un error por algo accesorio.
    LaunchedEffect(Unit) { seasonViewModel.load() }

    LaunchedEffect(state.loggedOut) {
        if (state.loggedOut) onLoggedOut()
    }
    LaunchedEffect(state.error) {
        state.error?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearError()
        }
    }

    // El Cromo subió de nivel desde la última vez que se vio en este teléfono.
    state.levelUp?.let { tier ->
        CelebrationOverlay(
            moment = MascotMoment.LEVEL_UP,
            title = stringResource(R.string.cromo_level_up_title),
            message = stringResource(R.string.cromo_level_up_message, stringResource(tier.labelRes())),
            actionLabel = stringResource(R.string.cromo_level_up_action),
            onDismiss = viewModel::clearLevelUp,
        )
    }

    // Insignias ganadas sin celebrar (las trae la temporada). Espera a que se
    // cierre la subida de nivel para no encimar dos celebraciones.
    val newBadges = season.celebration
    if (state.levelUp == null && newBadges.isNotEmpty()) {
        CelebrationOverlay(
            moment = MascotMoment.BADGE_EARNED,
            title = badgeCelebrationTitle(newBadges),
            message = badgeCelebrationMessage(newBadges),
            actionLabel = stringResource(R.string.badges_celebration_action),
            onAction = {
                seasonViewModel.dismissCelebration()
                onOpenBadges()
            },
            onDismiss = seasonViewModel::dismissCelebration,
            openingSound = Sfx.BADGE,
        )
    }

    // Tarjetas nuevas: la mascota brava, una sola hoja para todas. Va después de
    // la subida de nivel y de las insignias, sin confeti ni fanfarria; al cerrarla
    // quedan vistas.
    val cardNotice = season.cardNotice
    if (state.levelUp == null && newBadges.isEmpty() && cardNotice != null) {
        CelebrationOverlay(
            moment = MascotMoment.CARD_RECEIVED,
            title = stringResource(cardNotice.color.noticeTitleRes()),
            message = stringResource(cardNotice.reason.noticeMessageRes()),
            actionLabel = stringResource(R.string.card_notice_action),
            onDismiss = seasonViewModel::dismissCardNotice,
            openingSound = Sfx.CANCELLED,
            festive = false,
            accessory = { CardPictogram(cardNotice.color, height = ElDraftTheme.size.cardPictogram) },
        )
    }

    if (showLogoutDialog) {
        AlertDialog(
            onDismissRequest = { showLogoutDialog = false },
            title = { Text(stringResource(R.string.logout_dialog_title)) },
            text = { Text(stringResource(R.string.logout_dialog_message)) },
            confirmButton = {
                TextButton(onClick = {
                    showLogoutDialog = false
                    viewModel.logout()
                }) {
                    Text(stringResource(R.string.action_logout), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showLogoutDialog = false }) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }

    Scaffold(
        snackbarHost = {
            SnackbarHost(
                snackbarHostState,
                modifier = Modifier.padding(bottom = floatingTabBarInset()),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0),
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(MaterialTheme.colorScheme.background),
            contentAlignment = Alignment.Center,
        ) {
            val profile = state.profile
            when {
                state.isLoading -> LoadingState()
                profile == null -> ProfileEmptyState(
                    onEditProfile = onEditProfile,
                    onLogout = { showLogoutDialog = true },
                    soundsEnabled = soundsEnabled,
                    onSoundsEnabledChange = feedback::setSoundsEnabled,
                )
                else -> CromoContent(
                    profile = profile,
                    name = state.user?.name,
                    avatarUrl = state.user?.avatarUrl,
                    onOpenBadges = onOpenBadges,
                    // Solo con ficha (este `else`) y con la temporada cargada sin error.
                    header = {
                        val streak = season.streak
                        if (streak != null && season.error == null) {
                            StreakChip(streak = streak, onClick = onOpenSeason)
                            Spacer(Modifier.height(ElDraftTheme.spacing.md))
                        }
                    },
                ) {
                    Spacer(Modifier.height(ElDraftTheme.spacing.xxl))
                    ElDraftButton(
                        text = stringResource(R.string.profile_edit),
                        onClick = onEditProfile,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(ElDraftTheme.spacing.md))
                    SoundsToggle(
                        checked = soundsEnabled,
                        onCheckedChange = feedback::setSoundsEnabled,
                    )
                    Spacer(Modifier.height(ElDraftTheme.spacing.md))
                    ElDraftButton(
                        text = stringResource(R.string.action_logout),
                        onClick = { showLogoutDialog = true },
                        variant = ElDraftButtonVariant.Secondary,
                        contentColor = MaterialTheme.colorScheme.error,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(ElDraftTheme.spacing.xl))
                    AppVersionFooter(Modifier.align(Alignment.CenterHorizontally))
                    // Cierra el scroll del Cromo por encima de la barra flotante.
                    Spacer(Modifier.height(floatingTabBarInset()))
                }
            }
        }
    }
}

/** Usuario sin ficha técnica todavía: invita a completarla. */
@Composable
private fun ProfileEmptyState(
    onEditProfile: () -> Unit,
    onLogout: () -> Unit,
    soundsEnabled: Boolean,
    onSoundsEnabledChange: (Boolean) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(ElDraftTheme.spacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        MascotView(moment = MascotMoment.IDLE)
        Spacer(Modifier.height(ElDraftTheme.spacing.md))
        Text(
            stringResource(R.string.profile_complete_card_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Spacer(Modifier.height(ElDraftTheme.spacing.sm))
        Text(
            stringResource(R.string.profile_complete_card_message),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = ElDraftTheme.alpha.textSecondary),
        )
        Spacer(Modifier.height(ElDraftTheme.spacing.xl))
        ElDraftButton(
            text = stringResource(R.string.profile_edit),
            onClick = onEditProfile,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(ElDraftTheme.spacing.md))
        SoundsToggle(checked = soundsEnabled, onCheckedChange = onSoundsEnabledChange)
        Spacer(Modifier.height(ElDraftTheme.spacing.md))
        ElDraftButton(
            text = stringResource(R.string.action_logout),
            onClick = onLogout,
            variant = ElDraftButtonVariant.Secondary,
            contentColor = MaterialTheme.colorScheme.error,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(ElDraftTheme.spacing.xl))
        AppVersionFooter()
        // Deja el pie por encima de la barra flotante.
        Spacer(Modifier.height(floatingTabBarInset()))
    }
}

/**
 * Interruptor "Sonidos y vibración". Toda la fila es el control (role Switch):
 * TalkBack la lee como interruptor con su estado y un toque en cualquier parte
 * lo cambia. El [Switch] va sin `onCheckedChange` para no duplicar el foco.
 */
@Composable
private fun SoundsToggle(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(vertical = ElDraftTheme.spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            if (checked) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
            contentDescription = null,
            modifier = Modifier.size(ElDraftTheme.size.iconLg),
            tint = MaterialTheme.colorScheme.onBackground.copy(alpha = ElDraftTheme.alpha.icon),
        )
        Spacer(Modifier.width(ElDraftTheme.spacing.md))
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(R.string.profile_sounds_toggle),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                stringResource(R.string.profile_sounds_toggle_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = ElDraftTheme.alpha.textSecondary),
            )
        }
        Spacer(Modifier.width(ElDraftTheme.spacing.md))
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** Pie con la versión de la app (versionName tal cual, incluido "-debug"). */
@Composable
private fun AppVersionFooter(modifier: Modifier = Modifier) {
    Text(
        stringResource(R.string.profile_app_version, BuildConfig.VERSION_NAME),
        modifier = modifier,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onBackground.copy(alpha = ElDraftTheme.alpha.textTertiary),
    )
}
