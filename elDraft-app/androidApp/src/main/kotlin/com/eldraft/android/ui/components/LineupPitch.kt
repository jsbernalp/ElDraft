package com.eldraft.android.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateOffsetAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.eldraft.android.R
import com.eldraft.android.ui.theme.ElDraftTheme
import com.eldraft.data.models.DomainCatalogs.FORMATS
import com.eldraft.data.models.DomainCatalogs.POSITIONS
import com.eldraft.domain.convocatory.LineupSpot
import com.eldraft.domain.convocatory.Lineups
import android.provider.Settings
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/*
 * Perspectiva 2.5D de la cancha.
 *
 * NO se usa `graphicsLayer { rotationX }` + fichas contra-rotadas: en Android cada
 * capa se aplana a una matriz 2D (no hay `preserve-3d` como en CSS), así que rotar
 * la ficha -42° dentro de un padre rotado +42° la escorza dos veces en vez de
 * ponerla de pie. En su lugar, [PitchProjection] proyecta a mano cada punto del
 * plano de la cancha (cámara estenopeica, plano inclinado [TILT_DEG] sobre su borde
 * cercano). El Canvas dibuja líneas y franjas con esa función, y las fichas son
 * composables planos colocados en el punto proyectado: lo que se ve y lo que recibe
 * el toque salen de la misma cuenta.
 *
 * Toques: las fichas del fondo se ven a ~80% (perspectiva), así que el toque no lo
 * resuelve cada ficha sino la cancha: un cuadrado de `minTouchTarget` (48dp, sin
 * escalar) alrededor del centro de cada disco, y si dos se solapan gana el centro
 * más cercano. Así ninguna ficha baja de 48dp ni le roba el toque a su vecina.
 */

// Media cancha en "metros" de dibujo: 68 de ancho × 54 de hondo (0 = mitad de cancha).
private const val PITCH_W = 68f
private const val PITCH_D = 54f
// Inclinación del plano. El mockup usa rotateX(42deg), pero a ancho de teléfono eso
// deja ~50dp entre líneas y las fichas se pisan; 32° conserva la lectura 2.5D con
// más fondo.
private const val TILT_DEG = 32f
// Distancia de la cámara, en profundidades de media cancha: menor = más fuga.
private const val CAMERA = 2.2f
private val TILT_SIN = sin(TILT_DEG * PI.toFloat() / 180f)
private val TILT_COS = cos(TILT_DEG * PI.toFloat() / 180f)

// Dimensiones de dibujo (one-off de este componente, no son tokens de la app).
private val DISC = 36.dp // diámetro de la ficha
private val RING = 3.dp // aro blanco alrededor de la ficha faltante
private val HALO_MIN = 6.dp // halo del pulso, en reposo (desde el borde de la ficha)
private val HALO_MAX = 10.dp // halo del pulso, en su punto más abierto
private val SHADOW = 32.dp // diámetro de la sombra de la ficha sobre el césped
private val HEADROOM = 36.dp // aire arriba de la línea de mitad para las fichas del fondo de pie
private val FOOT_GAP = 8.dp // aire bajo la línea de fondo para la sombra y la etiqueta del arquero

/** Escala de perspectiva en la profundidad [fy] (0 = mitad de cancha): 1 en el arco propio. */
private fun depthScale(fy: Float): Float = CAMERA * PITCH_D / (CAMERA * PITCH_D + (PITCH_D - fy) * TILT_SIN)

/**
 * Proyección del plano de la cancha a la pantalla. [width] es el ancho en px del
 * borde cercano (arco propio); [top] deja aire arriba para las fichas lejanas.
 */
private class PitchProjection(private val width: Float, top: Float) {
    private val unit = width / PITCH_W
    val bottom: Float = top + PITCH_D * unit * TILT_COS * depthScale(0f)

    /** Punto (fx, fy) del plano, en metros de dibujo, a px de pantalla. */
    fun project(fx: Float, fy: Float): Offset {
        val k = depthScale(fy)
        val v = (PITCH_D - fy) * unit
        return Offset(width / 2 + (fx - PITCH_W / 2) * unit * k, bottom - v * TILT_COS * k)
    }

    /** Longitud de [meters] en px sobre el plano sin proyectar (grosores, radios). */
    fun px(meters: Float): Float = meters * unit
}

/**
 * Media cancha 2.5D de UN equipo. Cada ficha es un puesto de [spots]; las que
 * están en [missing] son "me falta" (naranja, pulsando) y el resto "ya lo tengo".
 * Tocar una ficha llama a [onToggle] con su índice. Al cambiar de formación las
 * fichas se deslizan a su nuevo lugar.
 */
@Composable
fun LineupPitch(
    spots: List<LineupSpot>,
    missing: Set<Int>,
    onToggle: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val headroomPx = with(density) { HEADROOM.toPx() }
    val footGapPx = with(density) { FOOT_GAP.toPx() }
    val discPx = with(density) { DISC.toPx() }
    val touchPx = with(density) { ElDraftTheme.size.minTouchTarget.toPx() }
    val context = LocalContext.current
    // "Reducir movimiento": con la escala de animaciones del sistema en 0 no hay pulso.
    val animationsOn = remember(context) {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
    }

    // Posición animada de cada ficha, en fracciones (x 0..1 a lo ancho, y 0..1 a lo hondo).
    val positions: List<State<Offset>> = spots.mapIndexed { i, spot ->
        key(i) {
            animateOffsetAsState(
                targetValue = Offset(spot.x, spot.y),
                animationSpec = tween(durationMillis = 500),
                label = "lineupSpot",
            )
        }
    }
    // El pulso solo corre si hay algún faltante y el sistema permite animaciones; si no,
    // queda en 0 y el faltante muestra el anillo estático.
    val pulseState: State<Float> = if (missing.isNotEmpty() && animationsOn) {
        rememberInfiniteTransition(label = "lineupPulse").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(durationMillis = 800), RepeatMode.Reverse),
            label = "lineupPulse",
        )
    } else {
        remember { mutableFloatStateOf(0f) }
    }
    val currentPositions by rememberUpdatedState(positions)
    val currentOnToggle by rememberUpdatedState(onToggle)

    val grass = ElDraftTheme.colors.pitchGrass
    val grassAlt = ElDraftTheme.colors.pitchGrassAlt
    val chalk = ElDraftTheme.colors.pitchLine
    val fade = MaterialTheme.colorScheme.surface
    val shadow = MaterialTheme.colorScheme.scrim.copy(alpha = ElDraftTheme.alpha.containerStrong)

    Column(modifier) {
        Layout(
            content = {
                Canvas(Modifier.fillMaxSize()) {
                    val proj = PitchProjection(size.width, headroomPx)
                    drawPitch(proj, grass, grassAlt, chalk, fade)
                    // Sombras sobre el césped, bajo cada ficha (en perspectiva: elipses).
                    val shadowPx = SHADOW.toPx()
                    positions.forEach { state ->
                        val p = state.value
                        val fy = p.y * PITCH_D
                        val foot = proj.project(p.x * PITCH_W, fy)
                        val w = shadowPx * depthScale(fy)
                        val h = w * TILT_COS
                        drawOval(shadow, topLeft = Offset(foot.x - w / 2, foot.y - h / 2), size = Size(w, h))
                    }
                }
                spots.forEachIndexed { i, spot ->
                    key(i) {
                        LineupToken(
                            position = spot.position,
                            isMissing = i in missing,
                            onToggle = { onToggle(i) },
                            pulse = { pulseState.value },
                            scale = { depthScale(positions[i].value.y * PITCH_D) },
                        )
                    }
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .pointerInput(headroomPx, discPx, touchPx) {
                    detectTapGestures { tap ->
                        val proj = PitchProjection(size.width.toFloat(), headroomPx)
                        val half = touchPx / 2
                        // Centro de cada disco en pantalla (la base apoya en el punto y el
                        // disco se escala desde ahí), y gana el más cercano dentro de 48dp.
                        val hit = currentPositions.indices
                            .map { i ->
                                val p = currentPositions[i].value
                                val fy = p.y * PITCH_D
                                val foot = proj.project(p.x * PITCH_W, fy)
                                i to Offset(foot.x, foot.y - discPx / 2 * depthScale(fy))
                            }
                            .filter { (_, c) -> abs(tap.x - c.x) <= half && abs(tap.y - c.y) <= half }
                            .minByOrNull { (_, c) -> (tap - c).getDistanceSquared() }
                        hit?.let { (i, _) -> currentOnToggle(i) }
                    }
                },
        ) { measurables, constraints ->
            val width = constraints.maxWidth
            val proj = PitchProjection(width.toFloat(), headroomPx)
            val height = (proj.bottom + footGapPx).roundToInt()
            val canvas = measurables.first().measure(Constraints.fixed(width, height))
            val tokens = measurables.drop(1).map { it.measure(Constraints()) }
            layout(width, height) {
                canvas.place(0, 0)
                tokens.forEachIndexed { i, token ->
                    val p = positions[i].value
                    val foot = proj.project(p.x * PITCH_W, p.y * PITCH_D)
                    // El disco apoya en el punto (la etiqueta "Me falta" cuelga debajo, así
                    // la ficha no salta al marcarla). Las más cercanas se dibujan encima.
                    token.place(
                        x = (foot.x - token.width / 2f).roundToInt(),
                        y = (foot.y - discPx).roundToInt(),
                        zIndex = 1f + p.y,
                    )
                }
            }
        }
        LineupLegend()
    }
}

/**
 * Ficha de pie: disco con la etiqueta corta (DEF) y, solo si falta, la etiqueta
 * "Me falta" debajo. Las cubiertas no llevan etiqueta: con nombre completo
 * ("Mediocampista") las fichas vecinas se pisan a ancho de teléfono.
 *
 * No recibe toques directos (los resuelve [LineupPitch]); para lectores de pantalla
 * es una casilla: descripción = posición, estado = "Me falta" / "Ya lo tengo", y la
 * acción de clic la alterna.
 */
@Composable
private fun LineupToken(
    position: String,
    isMissing: Boolean,
    onToggle: () -> Unit,
    pulse: () -> Float,
    scale: () -> Float,
) {
    val primary = MaterialTheme.colorScheme.primary
    val ring = MaterialTheme.colorScheme.surface
    val pulseAlpha = ElDraftTheme.alpha.lineupPulse
    val discColor by animateColorAsState(
        if (isMissing) primary else ElDraftTheme.colors.lineupTokenCovered,
        label = "lineupDisc",
    )
    val discText = if (isMissing) MaterialTheme.colorScheme.onPrimary else ElDraftTheme.colors.onLineupTokenCovered
    val tag = stringResource(R.string.create_lineup_missing)
    val state = if (isMissing) tag else stringResource(R.string.create_lineup_covered)

    Column(
        modifier = Modifier
            .graphicsLayer {
                val s = scale()
                scaleX = s
                scaleY = s
                // Escala desde la base del disco, que es el punto de apoyo.
                transformOrigin = TransformOrigin(0.5f, if (size.height > 0f) DISC.toPx() / size.height else 1f)
            }
            // Lo mismo que pone toggleable(role = Checkbox), sin su manejo de toques.
            .semantics(mergeDescendants = true) {
                contentDescription = position
                stateDescription = state
                role = Role.Checkbox
                toggleableState = ToggleableState(isMissing)
                onClick { onToggle(); true }
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(ElDraftTheme.spacing.xxs),
    ) {
        Box(
            modifier = Modifier
                .size(DISC)
                .drawBehind {
                    if (!isMissing) return@drawBehind
                    val r = size.minDimension / 2
                    val p = pulse()
                    // Halo que se abre y se desvanece, y aro blanco fijo encima.
                    drawCircle(
                        primary.copy(alpha = pulseAlpha * (1f - p)),
                        radius = r + HALO_MIN.toPx() + p * (HALO_MAX - HALO_MIN).toPx(),
                    )
                    drawCircle(ring, radius = r + RING.toPx())
                }
                .clip(CircleShape)
                .background(discColor),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                lineupShortLabel(position),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.ExtraBold,
                color = discText,
                modifier = Modifier.clearAndSetSemantics {},
            )
        }
        if (isMissing) {
            Text(
                tag,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onPrimary,
                maxLines = 1,
                modifier = Modifier
                    .clearAndSetSemantics {}
                    .background(primary, ElDraftTheme.shape.pill)
                    .padding(horizontal = ElDraftTheme.spacing.xs2, vertical = ElDraftTheme.spacing.xxs),
            )
        }
    }
}

/** Leyenda bajo la cancha: qué significa cada color de ficha. */
@Composable
private fun LineupLegend() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = ElDraftTheme.spacing.sm)
            .clearAndSetSemantics {},
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LegendItem(ElDraftTheme.colors.lineupTokenCovered, stringResource(R.string.create_lineup_covered))
        Spacer(Modifier.width(ElDraftTheme.spacing.lg))
        LegendItem(MaterialTheme.colorScheme.primary, stringResource(R.string.create_lineup_missing))
    }
}

@Composable
private fun LegendItem(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(ElDraftTheme.size.iconXs)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.outline)
                .padding(ElDraftTheme.size.borderHairline)
                .clip(CircleShape)
                .background(color),
        )
        Spacer(Modifier.width(ElDraftTheme.spacing.xs2))
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = ElDraftTheme.alpha.textTertiary),
        )
    }
}

/** Césped a franjas, líneas de cal de media cancha y degradado hacia el rival. */
private fun DrawScope.drawPitch(proj: PitchProjection, grass: Color, grassAlt: Color, chalk: Color, fade: Color) {
    // Franjas a lo hondo (8 en la media cancha, como el mockup).
    val bands = 8
    val band = PITCH_D / bands
    for (b in 0 until bands) {
        val y0 = b * band
        val y1 = y0 + band
        drawPath(
            polygon(listOf(proj.project(0f, y0), proj.project(PITCH_W, y0), proj.project(PITCH_W, y1), proj.project(0f, y1))),
            if (b % 2 == 0) grass else grassAlt,
        )
    }

    val stroke = Stroke(
        width = proj.px(0.45f), // grosor de la cal: 45 cm de dibujo, como el viewBox del mockup
        cap = StrokeCap.Round,
        join = StrokeJoin.Round,
    )
    fun rect(x: Float, y: Float, w: Float, h: Float) =
        listOf(proj.project(x, y), proj.project(x + w, y), proj.project(x + w, y + h), proj.project(x, y + h))
    fun arc(cx: Float, cy: Float, r: Float, from: Float, to: Float, steps: Int = 24) =
        (0..steps).map { i ->
            val t = from + (to - from) * i / steps
            proj.project(cx + r * cos(t), cy + r * sin(t))
        }

    // Medidas reglamentarias (en metros de dibujo) sobre media cancha de 68 × 54.
    drawPath(polygon(rect(1f, 1f, 66f, 52f)), chalk, style = stroke) // contorno
    drawPath(polyline(arc(34f, 1f, 9.15f, 0f, PI.toFloat())), chalk, style = stroke) // semicírculo central
    drawPath(polygon(rect(13.84f, 36.5f, 40.32f, 16.5f)), chalk, style = stroke) // área
    drawPath(polygon(rect(24.84f, 47.5f, 18.32f, 5.5f)), chalk, style = stroke) // área chica
    // Medialuna: el arco de 9,15 m alrededor del punto penal que queda fuera del área.
    val cut = asin(5.5f / 9.15f)
    drawPath(polyline(arc(34f, 42f, 9.15f, -(PI.toFloat() - cut), -cut)), chalk, style = stroke)
    drawPath(polygon(rect(30.34f, 53f, 7.32f, 1f)), chalk) // arco
    drawCircle(chalk, radius = proj.px(0.5f) * depthScale(42f), center = proj.project(34f, 42f)) // punto penal
    drawCircle(chalk, radius = proj.px(0.5f) * depthScale(1f), center = proj.project(34f, 1f)) // punto central

    // La mitad rival se insinúa y se desvanece hacia el fondo.
    val top = proj.project(0f, 0f).y
    val fadeEnd = proj.project(0f, PITCH_D * 0.14f).y
    drawRect(
        Brush.verticalGradient(listOf(fade, Color.Transparent), startY = top, endY = fadeEnd),
        topLeft = Offset(0f, top),
        size = Size(size.width, fadeEnd - top),
    )
}

private fun polyline(points: List<Offset>) = Path().apply {
    points.forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) }
}

private fun polygon(points: List<Offset>) = polyline(points).apply { close() }

/** Etiqueta corta de la ficha ("DEF") para un valor de [POSITIONS]. */
@Composable
fun lineupShortLabel(position: String): String = when (POSITIONS.indexOf(position)) {
    0 -> stringResource(R.string.create_lineup_short_goalkeeper)
    1 -> stringResource(R.string.create_lineup_short_defender)
    2 -> stringResource(R.string.create_lineup_short_midfielder)
    3 -> stringResource(R.string.create_lineup_short_forward)
    4 -> stringResource(R.string.create_lineup_short_winger)
    else -> position.take(3).uppercase()
}

/** "2 Defensas": cupos de una posición de [POSITIONS], con plural. */
@Composable
fun lineupCountLabel(position: String, count: Int): String = when (POSITIONS.indexOf(position)) {
    0 -> pluralStringResource(R.plurals.create_lineup_count_goalkeeper, count, count)
    1 -> pluralStringResource(R.plurals.create_lineup_count_defender, count, count)
    2 -> pluralStringResource(R.plurals.create_lineup_count_midfielder, count, count)
    3 -> pluralStringResource(R.plurals.create_lineup_count_forward, count, count)
    4 -> pluralStringResource(R.plurals.create_lineup_count_winger, count, count)
    else -> "$count $position"
}

@Preview(widthDp = 360, showBackground = true)
@Composable
private fun LineupPitchPreview() {
    ElDraftTheme {
        val formation = Lineups.forFormat(FORMATS[1]).first()
        LineupPitch(
            spots = Lineups.spots(formation),
            missing = setOf(1, 5),
            onToggle = {},
            modifier = Modifier.padding(ElDraftTheme.spacing.lg),
        )
    }
}
