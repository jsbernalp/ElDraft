package com.eldraft.domain.mascot

import kotlin.random.Random

/**
 * Lo que hay que pintar en un instante.
 *
 * Se dibuja [frame] de la hoja de [gesture] con opacidad 1 y, si [blendFrom] no es
 * null, encima el cuadro [MascotSheet.BASE_FRAME] de la hoja de [blendFrom] con
 * opacidad [overlayAlpha] (= 1 − [blend]). Todo escalado por [scale] (rebote).
 */
data class MascotFrame(
    val gesture: MascotGesture,
    val frame: Int,
    val blendFrom: MascotGesture? = null,
    /** Peso del gesto nuevo en el fundido: 1 = sin fundido. */
    val blend: Float = 1f,
    val scale: Float = 1f,
) {
    val overlayAlpha: Float get() = 1f - blend
}

/**
 * Línea de tiempo de la mascota (la misma del prototipo), sin reloj ni plataforma:
 * cada llamada recibe `nowMs` y el azar de las visitas se inyecta.
 *
 * 1. Primer [show]: entrada 0→29 a ~18 fps.
 * 2. Cambio de gesto: vuelve del cuadro actual al 0 a ~45 fps, funde 5 pasos el
 *    cuadro 0 del gesto viejo con el del nuevo (con rebote) y reproduce la
 *    entrada del nuevo 1→29 a ~18 fps.
 * 3. Bucle: ida y vuelta entre [MascotGesture.loopStart] y [MascotGesture.loopEnd]
 *    a 10 fps.
 * 4. Visita (si el gesto tiene): cada 3–6 s baja hasta [MascotGesture.visitFrame]
 *    y vuelve a `loopStart` a ~22 fps.
 *
 * `nowMs` debe ser monótono (p. ej. el reloj de frames). Si entre dos llamadas pasa
 * más de [MAX_GAP_MS] (app en segundo plano, vista fuera de pantalla), la animación
 * se reanuda donde iba en vez de saltar: el tiempo de la pausa no cuenta.
 */
class MascotTimeline(private val random: Random) {

    constructor() : this(Random.Default)

    private class Step(
        val atMs: Long,
        val gesture: MascotGesture,
        val frame: Int,
        val blendFrom: MascotGesture? = null,
        val blend: Float = 1f,
        val bounce: Boolean = false,
    )

    private val queue = ArrayDeque<Step>()

    /** Último gesto pedido con [show]. */
    var target: MascotGesture? = null
        private set

    private var gesture: MascotGesture? = null
    private var frame = 0
    private var blendFrom: MascotGesture? = null
    private var blend = 1f
    private var bounceStartMs: Long? = null

    private var looping = false
    private var direction = -1
    private var nextTickMs = 0L
    private var nextVisitMs = Long.MAX_VALUE
    private var lastNowMs: Long? = null

    /**
     * Pide un gesto. Si ya es el pedido, no hace nada (no reinicia la animación).
     */
    fun show(gesture: MascotGesture, nowMs: Long) {
        if (gesture == target) return
        advance(nowMs)
        target = gesture
        queue.clear()
        looping = false
        var t = nowMs
        val current = this.gesture
        if (current == null) {
            this.gesture = gesture
            frame = MascotSheet.BASE_FRAME
            blendFrom = null
            blend = 1f
        } else {
            for (f in frame - 1 downTo MascotSheet.BASE_FRAME) {
                t += RETURN_STEP_MS
                queue.addLast(Step(t, current, f))
            }
            for (k in 1..BLEND_STEPS) {
                t += BLEND_STEP_MS
                queue.addLast(
                    Step(
                        atMs = t,
                        gesture = gesture,
                        frame = MascotSheet.BASE_FRAME,
                        blendFrom = current,
                        blend = k.toFloat() / BLEND_STEPS,
                        bounce = k == 1,
                    ),
                )
            }
        }
        for (f in MascotSheet.BASE_FRAME + 1..MascotSheet.LAST_FRAME) {
            t += ENTRY_STEP_MS
            queue.addLast(Step(t, gesture, f))
        }
    }

    /** Cuadro a pintar en [nowMs], o null si todavía no se llamó a [show]. */
    fun frameAt(nowMs: Long): MascotFrame? {
        advance(nowMs)
        val g = gesture ?: return null
        val from = blendFrom.takeIf { blend < 1f }
        return MascotFrame(
            gesture = g,
            frame = frame,
            blendFrom = from,
            blend = if (from == null) 1f else blend,
            scale = bounceScale(nowMs),
        )
    }

    /**
     * Milisegundos hasta que cambie lo que se pinta (siempre ≥ 1). Mientras dura el
     * rebote devuelve [BOUNCE_TICK_MS] para que la escala se vea suave.
     */
    fun millisUntilNextFrame(nowMs: Long): Long {
        advance(nowMs)
        val next = nextEventMs() ?: return IDLE_TICK_MS
        var wait = next - nowMs
        val bounceStart = bounceStartMs
        if (bounceStart != null && nowMs - bounceStart < BOUNCE_MS) wait = minOf(wait, BOUNCE_TICK_MS)
        return wait.coerceAtLeast(1L)
    }

    private fun nextEventMs(): Long? = when {
        queue.isNotEmpty() -> queue.first().atMs
        looping -> nextTickMs
        else -> null
    }

    private fun advance(nowMs: Long) {
        val last = lastNowMs
        lastNowMs = nowMs
        if (last != null && nowMs - last > MAX_GAP_MS) shiftTimes(nowMs - last)
        while (true) {
            if (queue.isNotEmpty()) {
                val step = queue.first()
                if (step.atMs > nowMs) return
                queue.removeFirst()
                apply(step)
                if (queue.isEmpty()) enterLoop(step.atMs)
            } else if (looping) {
                if (nextTickMs > nowMs) return
                tick(nextTickMs)
            } else {
                return
            }
        }
    }

    /** Corre todos los tiempos pendientes: la pausa no cuenta. */
    private fun shiftTimes(byMs: Long) {
        if (queue.isNotEmpty()) {
            val shifted = queue.map {
                Step(it.atMs + byMs, it.gesture, it.frame, it.blendFrom, it.blend, it.bounce)
            }
            queue.clear()
            queue.addAll(shifted)
        }
        nextTickMs += byMs
        if (nextVisitMs != Long.MAX_VALUE) nextVisitMs += byMs
        bounceStartMs = bounceStartMs?.let { it + byMs }
    }

    private fun apply(step: Step) {
        gesture = step.gesture
        frame = step.frame
        blendFrom = step.blendFrom
        blend = step.blend
        if (step.bounce) bounceStartMs = step.atMs
    }

    private fun enterLoop(atMs: Long) {
        val g = gesture ?: return
        looping = true
        direction = if (frame >= g.loopEnd) -1 else 1
        nextTickMs = atMs + LOOP_STEP_MS
        nextVisitMs = if (g.visitFrame != null) {
            atMs + random.nextLong(VISIT_MIN_MS, VISIT_MAX_MS + 1)
        } else {
            Long.MAX_VALUE
        }
    }

    private fun tick(atMs: Long) {
        val g = gesture ?: return
        val visit = g.visitFrame
        if (visit != null && atMs > nextVisitMs) {
            looping = false
            var t = atMs
            for (f in frame - 1 downTo visit) {
                t += VISIT_STEP_MS
                queue.addLast(Step(t, g, f))
            }
            for (f in visit + 1..g.loopStart) {
                t += VISIT_STEP_MS
                queue.addLast(Step(t, g, f))
            }
            return
        }
        var next = frame + direction
        if (next > g.loopEnd || next < g.loopStart) {
            direction = -direction
            next = frame + direction
        }
        frame = next.coerceIn(g.loopStart, g.loopEnd)
        nextTickMs = atMs + LOOP_STEP_MS
    }

    /** Rebote: baja a 0,92 en el primer 35 % y vuelve a 1 con un leve sobrepaso. */
    private fun bounceScale(nowMs: Long): Float {
        val start = bounceStartMs ?: return 1f
        val elapsed = nowMs - start
        if (elapsed < 0 || elapsed >= BOUNCE_MS) return 1f
        val p = elapsed.toFloat() / BOUNCE_MS
        val down = 1f - BOUNCE_DEPTH
        return if (p < BOUNCE_LOW_AT) {
            1f - BOUNCE_DEPTH * (p / BOUNCE_LOW_AT)
        } else {
            val q = (p - BOUNCE_LOW_AT) / (1f - BOUNCE_LOW_AT)
            down + BOUNCE_DEPTH * easeOutBack(q)
        }
    }

    private fun easeOutBack(x: Float): Float {
        val c1 = 1.70158f
        val c3 = c1 + 1f
        val y = x - 1f
        return 1f + c3 * y * y * y + c1 * y * y
    }

    companion object {
        /** Vuelta al cuadro 0 (~45 fps). */
        const val RETURN_STEP_MS = 22L

        /** Cada paso del fundido entre caras base. */
        const val BLEND_STEP_MS = 36L
        const val BLEND_STEPS = 5

        /** Entrada 0→29 (~18 fps). */
        const val ENTRY_STEP_MS = 55L

        /** Bucle ida y vuelta (10 fps). */
        const val LOOP_STEP_MS = 100L

        /** Bajada y subida de la visita (~22 fps). */
        const val VISIT_STEP_MS = 45L
        const val VISIT_MIN_MS = 3_000L
        const val VISIT_MAX_MS = 6_000L

        const val BOUNCE_MS = 400L
        const val BOUNCE_TICK_MS = 16L
        const val BOUNCE_DEPTH = 0.08f
        private const val BOUNCE_LOW_AT = 0.35f

        /** Espera sugerida cuando no hay nada que animar (antes del primer show). */
        const val IDLE_TICK_MS = 100L

        /** Huecos mayores entre llamadas se tratan como pausa. */
        const val MAX_GAP_MS = 1_000L
    }
}
