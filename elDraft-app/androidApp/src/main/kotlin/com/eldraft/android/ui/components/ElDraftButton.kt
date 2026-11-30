package com.eldraft.android.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.QrCode
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.eldraft.android.R
import com.eldraft.android.ui.feedback.LocalFeedback
import com.eldraft.android.ui.feedback.Sfx
import com.eldraft.android.ui.theme.ElDraftTheme
import kotlinx.coroutines.launch

/**
 * Variantes de [ElDraftButton]. Cuál usar:
 * - [Primary]: la acción principal de la pantalla (una por vista).
 * - [Success]: decir que sí a otra persona (aprobar, aceptar invitación, "Voy").
 * - [Secondary]: la alternativa (volver, rechazar). Con `contentColor = error` para
 *   acciones delicadas que todavía no son la confirmación (cerrar sesión, salir).
 * - [Danger]: solo la CONFIRMACIÓN de algo destructivo (cancelar el partido, retirarse).
 * - [Ghost]: sin cara ni canto, para acciones de poco peso dentro de un bloque.
 * - [Round]: botón circular con un ícono (cara primaria).
 */
enum class ElDraftButtonVariant { Primary, Success, Secondary, Danger, Ghost, Round }

/**
 * Botón de la app con canto: una cara sobre una franja más oscura que asoma
 * debajo ([ElDraftTheme.depth]). Al presionar, la cara baja y tapa el canto,
 * suena [sfx] y vibra (según el interruptor y el modo del teléfono, ver
 * [com.eldraft.android.ui.feedback.FeedbackPolicy]). Deshabilitado queda plano,
 * gris y abajo; [loading] conserva los colores y pone un spinner sin cambiar el
 * ancho. TalkBack lo anuncia como botón; el área táctil nunca baja de 48 dp.
 *
 * @param sfx efecto al tocar; `null` lo deja mudo (y sin vibración).
 * @param icon ícono decorativo antes del contenido.
 * @param contentColor sobreescribe el color del contenido de la variante (p. ej.
 *   `colorScheme.error` en un [ElDraftButtonVariant.Secondary] de "Cerrar sesión").
 */
@Composable
fun ElDraftButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    variant: ElDraftButtonVariant = ElDraftButtonVariant.Primary,
    enabled: Boolean = true,
    loading: Boolean = false,
    sfx: Sfx? = Sfx.TAP,
    icon: ImageVector? = null,
    contentColor: Color = Color.Unspecified,
    content: @Composable RowScope.() -> Unit,
) {
    val depth = ElDraftTheme.depth
    val spacing = ElDraftTheme.spacing
    val size = ElDraftTheme.size
    val colors = variantColors(variant, enabled = enabled || loading, contentColor = contentColor)
    val isRound = variant == ElDraftButtonVariant.Round
    val shape: Shape = if (isRound) ElDraftTheme.shape.pill else ElDraftTheme.shape.field
    val clickable = enabled && !loading
    val flatDisabled = !enabled && !loading

    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    // `indication = null` quita el ripple (lo reemplaza el hundimiento), y con él el
    // resalte de foco: quien navega con teclado, D-pad o Switch Access ve en su lugar
    // un borde en la cara.
    val focused by interaction.collectIsFocusedAsState()
    val focusRing = MaterialTheme.colorScheme.onSurface
    // 0 = arriba (canto visible), 1 = hundido. Se anima con el dedo; si el toque es
    // tan corto que no llegó a marcar "presionado" (pasa dentro de listas con
    // scroll, que demoran el press), el click hace un hundimiento completo.
    val sink = remember { Animatable(0f) }
    val pressSeen = remember { PressTracker() }
    val scope = rememberCoroutineScope()
    val pressSpec = tween<Float>(depth.pressMillis)
    LaunchedEffect(pressed) {
        // Al soltar, el click corre antes que este efecto, así que todavía ve `true`;
        // si el gesto se canceló (scroll), aquí vuelve a `false`.
        pressSeen.value = pressed
        sink.animateTo(if (pressed && colors.sinks) 1f else 0f, pressSpec)
    }
    val feedback = LocalFeedback.current
    val pressedOffset = depth.pressedOffset

    Box(
        modifier = modifier.clickable(
            interactionSource = interaction,
            indication = null,
            enabled = clickable,
            role = Role.Button,
            onClick = {
                sfx?.let { feedback.play(it) }
                if (!pressSeen.value && colors.sinks) {
                    scope.launch {
                        sink.animateTo(1f, pressSpec)
                        sink.animateTo(0f, pressSpec)
                    }
                }
                pressSeen.value = false
                onClick()
            },
        ),
        // Si quien llama fija el ancho (fillMaxWidth, weight), la cara lo hereda;
        // si no, el botón envuelve su contenido.
        propagateMinConstraints = true,
    ) {
        // Canto: del tamaño de la cara, corrido hacia abajo lo que mide el canto.
        Box(
            Modifier
                .matchParentSize()
                .padding(top = depth.edge)
                .background(colors.edge, shape),
        )
        // Cara.
        Box(
            modifier = Modifier
                .padding(bottom = depth.edge)
                .offset {
                    val fraction = if (flatDisabled) 1f else sink.value
                    IntOffset(0, (pressedOffset.toPx() * fraction).toInt())
                }
                .then(
                    if (isRound) Modifier.size(size.buttonRound)
                    else Modifier.defaultMinSize(minWidth = size.minTouchTarget, minHeight = size.minTouchTarget),
                )
                .clip(shape)
                .background(colors.face)
                .then(
                    when {
                        focused -> Modifier.border(size.borderStrong, focusRing, shape)
                        colors.border != Color.Unspecified -> Modifier.border(size.borderStrong, colors.border, shape)
                        else -> Modifier
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (colors.shine && !isRound) {
                Box(
                    Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .padding(horizontal = spacing.md2, vertical = spacing.xs)
                        .height(depth.shineHeight)
                        .background(colors.content.copy(alpha = ElDraftTheme.alpha.shine), ElDraftTheme.shape.pill),
                )
            }
            CompositionLocalProvider(LocalContentColor provides colors.content) {
                ProvideTextStyle(MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)) {
                    Row(
                        modifier = Modifier
                            .alpha(if (loading) 0f else 1f)
                            .padding(
                                horizontal = if (isRound) 0.dp else spacing.lg2,
                                vertical = if (isRound) 0.dp else spacing.md,
                            ),
                        horizontalArrangement = Arrangement.spacedBy(spacing.sm, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        icon?.let {
                            Icon(it, contentDescription = null, modifier = Modifier.size(iconSize(isRound)))
                        }
                        content()
                    }
                    if (loading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(size.iconLg),
                            strokeWidth = size.stroke,
                            color = colors.content,
                        )
                    }
                }
            }
        }
    }
}

/** Atajo para el caso común: un texto (y opcionalmente un ícono). */
@Composable
fun ElDraftButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    variant: ElDraftButtonVariant = ElDraftButtonVariant.Primary,
    enabled: Boolean = true,
    loading: Boolean = false,
    sfx: Sfx? = Sfx.TAP,
    icon: ImageVector? = null,
    contentColor: Color = Color.Unspecified,
) {
    ElDraftButton(
        onClick = onClick,
        modifier = modifier,
        variant = variant,
        enabled = enabled,
        loading = loading,
        sfx = sfx,
        icon = icon,
        contentColor = contentColor,
    ) { Text(text) }
}

/** Marca si el gesto en curso llegó a verse como "presionado" (ver el click). */
private class PressTracker(var value: Boolean = false)

@Composable
private fun iconSize(isRound: Boolean): Dp =
    if (isRound) ElDraftTheme.size.iconLg else ElDraftTheme.size.iconMd

private data class ButtonColors(
    val face: Color,
    val edge: Color,
    val content: Color,
    val border: Color = Color.Unspecified,
    val shine: Boolean = false,
    /** Si la cara baja al presionar. El fantasma no tiene canto: no se hunde. */
    val sinks: Boolean = true,
)

@Composable
private fun variantColors(variant: ElDraftButtonVariant, enabled: Boolean, contentColor: Color): ButtonColors {
    val scheme = MaterialTheme.colorScheme
    val brand = ElDraftTheme.colors
    if (!enabled) {
        val disabledContent = scheme.onSurface.copy(alpha = ElDraftTheme.alpha.disabled)
        return when (variant) {
            ElDraftButtonVariant.Ghost ->
                ButtonColors(face = Color.Transparent, edge = Color.Transparent, content = disabledContent, sinks = false)
            else -> ButtonColors(face = scheme.surfaceVariant, edge = Color.Transparent, content = disabledContent)
        }
    }
    val base = when (variant) {
        ElDraftButtonVariant.Primary, ElDraftButtonVariant.Round ->
            ButtonColors(face = scheme.primary, edge = brand.edgePrimary, content = scheme.onPrimary, shine = true)
        ElDraftButtonVariant.Success ->
            ButtonColors(face = brand.success, edge = brand.edgeSuccess, content = brand.onSuccess, shine = true)
        ElDraftButtonVariant.Danger ->
            ButtonColors(face = brand.danger, edge = brand.edgeDanger, content = brand.onDanger, shine = true)
        ElDraftButtonVariant.Secondary ->
            ButtonColors(
                face = scheme.surface,
                edge = brand.edgeSecondary,
                content = scheme.onSurface,
                border = scheme.outlineVariant,
            )
        ElDraftButtonVariant.Ghost ->
            ButtonColors(face = Color.Transparent, edge = Color.Transparent, content = scheme.onSurfaceVariant, sinks = false)
    }
    return if (contentColor != Color.Unspecified) base.copy(content = contentColor) else base
}

@Preview(showBackground = true, widthDp = 360)
@Composable
private fun ElDraftButtonVariantsPreview() {
    ElDraftTheme {
        Column(
            modifier = Modifier.padding(ElDraftTheme.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.md),
        ) {
            ElDraftButton(stringResource(R.string.pin_choose_position), onClick = {}, modifier = Modifier.fillMaxWidth())
            ElDraftButton(stringResource(R.string.applicants_approve), onClick = {}, variant = ElDraftButtonVariant.Success, modifier = Modifier.fillMaxWidth())
            ElDraftButton(stringResource(R.string.applicants_reject), onClick = {}, variant = ElDraftButtonVariant.Secondary, modifier = Modifier.fillMaxWidth())
            ElDraftButton(
                stringResource(R.string.action_logout),
                onClick = {},
                variant = ElDraftButtonVariant.Secondary,
                contentColor = MaterialTheme.colorScheme.error,
                modifier = Modifier.fillMaxWidth(),
            )
            ElDraftButton(stringResource(R.string.cancel_match_confirm), onClick = {}, variant = ElDraftButtonVariant.Danger, modifier = Modifier.fillMaxWidth())
            ElDraftButton(stringResource(R.string.action_back_short), onClick = {}, variant = ElDraftButtonVariant.Ghost)
            Row(horizontalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.md)) {
                ElDraftButton(onClick = {}, variant = ElDraftButtonVariant.Round) {
                    Icon(Icons.Filled.QrCode, contentDescription = stringResource(R.string.action_show_qr))
                }
                ElDraftButton(stringResource(R.string.team_create_button), onClick = {}, icon = Icons.Filled.Add)
            }
        }
    }
}

@Preview(showBackground = true, widthDp = 360)
@Composable
private fun ElDraftButtonStatesPreview() {
    ElDraftTheme {
        Column(
            modifier = Modifier.padding(ElDraftTheme.spacing.lg),
            verticalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.md),
        ) {
            ElDraftButton(stringResource(R.string.pin_choose_position), onClick = {}, enabled = false, modifier = Modifier.fillMaxWidth())
            ElDraftButton(
                stringResource(R.string.action_back_short),
                onClick = {},
                variant = ElDraftButtonVariant.Secondary,
                enabled = false,
                modifier = Modifier.fillMaxWidth(),
            )
            ElDraftButton(stringResource(R.string.profile_save_changes), onClick = {}, loading = true, enabled = false, modifier = Modifier.fillMaxWidth())
            ElDraftButton(onClick = {}, variant = ElDraftButtonVariant.Round, enabled = false) {
                Icon(Icons.Filled.QrCode, contentDescription = stringResource(R.string.action_show_qr))
            }
        }
    }
}
