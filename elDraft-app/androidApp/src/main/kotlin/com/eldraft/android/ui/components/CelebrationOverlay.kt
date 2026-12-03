package com.eldraft.android.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.eldraft.android.R
import com.eldraft.android.ui.feedback.LocalFeedback
import com.eldraft.android.ui.feedback.Sfx
import com.eldraft.android.ui.theme.ElDraftTheme
import com.eldraft.android.util.systemAnimationsEnabled
import com.eldraft.domain.mascot.MascotMoment
import kotlinx.coroutines.delay

/**
 * Celebración a pantalla completa: la mascota con el gesto de [moment] (celebrando),
 * un título, un mensaje y una acción, sobre un velo oscuro con lluvia de confeti.
 *
 * - Suena [openingSound] (el silbatazo, [Sfx.WHISTLE], salvo las insignias, que
 *   abren con [Sfx.BADGE]) y, al terminar, la fanfarria ([Sfx.FANFARE]), por
 *   [LocalFeedback] (respeta el interruptor y el modo del teléfono). Suena una
 *   sola vez aunque la pantalla rote.
 * - Se cierra tocando en cualquier parte, con atrás o con el botón: todo llama a
 *   [onDismiss] salvo el botón, que llama a [onAction] (por defecto, cerrar).
 * - Va en un [Dialog] a pantalla completa para quedar encima de todo (barra de
 *   pestañas incluida) y recibir el atrás sin `BackHandler`.
 * - TalkBack anuncia el título y el mensaje al aparecer (región viva).
 * - Con las animaciones del sistema apagadas no hay confeti ni rebote de entrada.
 * - Con [festive] en false (avisos que no son un premio, como la tarjeta) suena
 *   solo [openingSound]: sin confeti ni fanfarria.
 * - [accessory], si viene, se pinta entre la mascota y el título (p. ej. el
 *   pictograma de la tarjeta).
 */
@Composable
fun CelebrationOverlay(
    moment: MascotMoment,
    title: String,
    message: String,
    onDismiss: () -> Unit,
    actionLabel: String = stringResource(R.string.celebration_continue),
    onAction: () -> Unit = onDismiss,
    openingSound: Sfx = Sfx.WHISTLE,
    festive: Boolean = true,
    accessory: (@Composable () -> Unit)? = null,
) {
    val context = LocalContext.current
    val animate = remember { systemAnimationsEnabled(context) }
    val feedback = LocalFeedback.current
    // Un flag por sonido: si la pantalla rota entre la apertura y la fanfarria,
    // al recomponer no repite la apertura pero la fanfarria sí suena.
    var openingPlayed by rememberSaveable { mutableStateOf(false) }
    var fanfarePlayed by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (!openingPlayed) {
            openingPlayed = true
            feedback.play(openingSound)
            delay(OPENING_MILLIS)
        }
        if (festive && !fanfarePlayed) {
            fanfarePlayed = true
            feedback.play(Sfx.FANFARE)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        // El velo lo pinta este componente: sin esto el atenuado propio del diálogo
        // se sumaría al nuestro.
        val view = LocalView.current
        SideEffect { (view.parent as? DialogWindowProvider)?.window?.setDimAmount(0f) }

        CelebrationContent(
            moment = moment,
            title = title,
            message = message,
            actionLabel = actionLabel,
            onAction = onAction,
            onDismiss = onDismiss,
            animate = animate,
            festive = festive,
            accessory = accessory,
        )
    }
}

@Composable
private fun CelebrationContent(
    moment: MascotMoment,
    title: String,
    message: String,
    actionLabel: String,
    onAction: () -> Unit,
    onDismiss: () -> Unit,
    animate: Boolean,
    festive: Boolean = true,
    accessory: (@Composable () -> Unit)? = null,
) {
    val closeLabel = stringResource(R.string.celebration_close)
    val scale = remember { Animatable(if (animate) ENTRY_SCALE else 1f) }
    LaunchedEffect(Unit) {
        if (animate) scale.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy))
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = ElDraftTheme.alpha.scrim))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClickLabel = closeLabel,
                onClick = onDismiss,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = ElDraftTheme.shape.lg,
            color = MaterialTheme.colorScheme.surface,
            shadowElevation = ElDraftTheme.elevation.overlay,
            modifier = Modifier
                .safeDrawingPadding()
                .padding(horizontal = ElDraftTheme.spacing.xl)
                // Ancho máximo de la tarjeta de celebración en tablets (one-off).
                .widthIn(max = 380.dp)
                .graphicsLayer {
                    scaleX = scale.value
                    scaleY = scale.value
                }
                .semantics { paneTitle = title },
        ) {
            Column(
                modifier = Modifier.padding(ElDraftTheme.spacing.xl),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                MascotView(moment = moment, size = ElDraftTheme.size.mascotLg)
                Spacer(Modifier.height(ElDraftTheme.spacing.lg))
                if (accessory != null) {
                    accessory()
                    Spacer(Modifier.height(ElDraftTheme.spacing.md))
                }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.semantics(mergeDescendants = true) {
                        liveRegion = LiveRegionMode.Polite
                    },
                ) {
                    Text(
                        title,
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(ElDraftTheme.spacing.sm))
                    Text(
                        message,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.textSecondary),
                        textAlign = TextAlign.Center,
                    )
                }
                Spacer(Modifier.height(ElDraftTheme.spacing.xl))
                ElDraftButton(
                    text = actionLabel,
                    onClick = onAction,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        // Encima de la tarjeta: el Canvas no consume toques, los botones siguen vivos.
        if (animate && festive) Confetti()
    }
}

/**
 * Pausa entre el sonido de apertura y la fanfarria: lo que dura el silbatazo
 * (`notification_eldraft.mp4`, ~0,42 s); el de insignia cabe en el mismo hueco.
 */
private const val OPENING_MILLIS = 450L

/** Escala de la tarjeta al aparecer; rebota hasta 1. */
private const val ENTRY_SCALE = 0.85f

@Preview(showBackground = true, widthDp = 360, heightDp = 640)
@Composable
private fun CelebrationOverlayPreview() {
    ElDraftTheme {
        CelebrationContent(
            moment = MascotMoment.MATCH_FILLED,
            title = stringResource(R.string.applicants_full_title),
            message = stringResource(R.string.applicants_full_message),
            actionLabel = stringResource(R.string.applicants_full_action),
            onAction = {},
            onDismiss = {},
            animate = true,
        )
    }
}
