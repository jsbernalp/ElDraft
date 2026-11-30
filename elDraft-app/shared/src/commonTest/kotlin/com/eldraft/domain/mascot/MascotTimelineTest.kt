package com.eldraft.domain.mascot

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MascotTimelineTest {

    /** Lo que se pinta milisegundo a milisegundo en [fromMs, toMs], sin repetidos seguidos. */
    private fun trace(tl: MascotTimeline, fromMs: Long, toMs: Long): List<Pair<Long, MascotFrame>> {
        val out = mutableListOf<Pair<Long, MascotFrame>>()
        for (t in fromMs..toMs) {
            val f = assertNotNull(tl.frameAt(t)).copy(scale = 1f)
            if (out.isEmpty() || out.last().second != f) out += t to f
        }
        return out
    }

    private val entryEnd = MascotSheet.LAST_FRAME * MascotTimeline.ENTRY_STEP_MS

    @Test
    fun antes_del_primer_show_no_hay_cuadro() {
        val tl = MascotTimeline(Random(1))
        assertNull(tl.frameAt(0))
        assertEquals(MascotTimeline.IDLE_TICK_MS, tl.millisUntilNextFrame(0))
    }

    @Test
    fun la_entrada_recorre_0_a_29_a_18_fps() {
        val tl = MascotTimeline(Random(1))
        tl.show(MascotGesture.TRISTE, 0)
        val t = trace(tl, 0, entryEnd)
        assertEquals((0..29).toList(), t.map { it.second.frame })
        assertTrue(t.all { it.second.gesture == MascotGesture.TRISTE && it.second.blendFrom == null })
        assertEquals((0..29).map { it * MascotTimeline.ENTRY_STEP_MS }, t.map { it.first })
    }

    @Test
    fun un_cambio_vuelve_al_cuadro_0_y_funde_en_5_pasos_con_rebote() {
        val tl = MascotTimeline(Random(1))
        tl.show(MascotGesture.TRISTE, 0)
        trace(tl, 0, entryEnd)
        val start = entryEnd
        val from = tl.frameAt(start)!!.frame
        tl.show(MascotGesture.GUINO, start)

        val returnEnd = start + from * MascotTimeline.RETURN_STEP_MS
        val blendEnd = returnEnd + MascotTimeline.BLEND_STEPS * MascotTimeline.BLEND_STEP_MS
        val t = trace(tl, start, blendEnd + entryEnd)

        // Vuelta: del cuadro actual al 0, todavía con el gesto viejo.
        val back = t.takeWhile { it.second.gesture == MascotGesture.TRISTE }.map { it.second.frame }
        assertEquals((from downTo 0).toList(), back)

        // Fundido: 5 pasos sobre el cuadro 0 del nuevo, el último ya sin el viejo.
        val blend = t.drop(back.size).take(MascotTimeline.BLEND_STEPS).map { it.second }
        assertTrue(blend.all { it.gesture == MascotGesture.GUINO && it.frame == 0 })
        assertEquals(listOf(0.2f, 0.4f, 0.6f, 0.8f, 1f), blend.map { it.blend })
        assertEquals(List(4) { MascotGesture.TRISTE } + listOf(null), blend.map { it.blendFrom })

        // Entrada del nuevo.
        val entry = t.drop(back.size + MascotTimeline.BLEND_STEPS).map { it.second }
        assertEquals((1..29).toList(), entry.map { it.frame })
        assertEquals(blendEnd + entryEnd, t.last().first)

        // Rebote: arranca con el primer paso del fundido y vuelve a 1.
        val bounceStart = returnEnd + MascotTimeline.BLEND_STEP_MS
        val scales = (bounceStart until bounceStart + MascotTimeline.BOUNCE_MS).map { scaleAt(it) }
        assertTrue(scales.min() < 0.93f)
        assertTrue(scales.max() > 1f, "sobrepaso del rebote")
        assertEquals(1f, scaleAt(bounceStart + MascotTimeline.BOUNCE_MS))
    }

    /** Escala en [atMs] reproduciendo TRISTE → GUINO como en el test del cambio. */
    private fun scaleAt(atMs: Long): Float {
        val tl = MascotTimeline(Random(1))
        tl.show(MascotGesture.TRISTE, 0)
        trace(tl, 0, entryEnd)
        tl.show(MascotGesture.GUINO, entryEnd)
        var last = 1f
        for (t in entryEnd..atMs) last = tl.frameAt(t)!!.scale
        return last
    }

    @Test
    fun el_bucle_va_y_vuelve_sin_salir_de_su_rango() {
        for (g in MascotGesture.entries.filter { !it.hasVisit }) {
            val tl = MascotTimeline(Random(7))
            tl.show(g, 0)
            val loop = trace(tl, 0, entryEnd + 20_000).filter { it.first >= entryEnd }.map { it.second.frame }
            assertTrue(loop.all { it in g.loopStart..g.loopEnd }, g.key)
            assertTrue(g.loopStart in loop && g.loopEnd in loop, g.key)
            // Ida y vuelta: de un cuadro al siguiente nunca salta más de uno.
            assertTrue(loop.zipWithNext().all { (a, b) -> kotlin.math.abs(a - b) == 1 }, g.key)
        }
    }

    @Test
    fun el_bucle_avanza_a_10_fps() {
        val tl = MascotTimeline(Random(7))
        tl.show(MascotGesture.TRANQUILO, 0)
        val loop = trace(tl, 0, entryEnd + 2_000).filter { it.first >= entryEnd }
        assertEquals(listOf(29, 28, 27), loop.take(3).map { it.second.frame })
        assertTrue(loop.zipWithNext().all { (a, b) -> b.first - a.first == MascotTimeline.LOOP_STEP_MS })
    }

    @Test
    fun la_visita_llega_a_su_cuadro_y_vuelve_al_bucle() {
        for (g in MascotGesture.entries.filter { it.hasVisit }) {
            val visit = g.visitFrame!!
            val tl = MascotTimeline(Random(3))
            tl.show(g, 0)
            val t = trace(tl, 0, entryEnd + 14_000).filter { it.first >= entryEnd }
            val firstVisit = t.indexOfFirst { it.second.frame == visit }
            assertTrue(firstVisit > 0, "${g.key}: llega a la visita")
            assertTrue(t.count { it.second.frame == visit } >= 2, "${g.key}: se repite")

            // Entre el bucle y la visita no hay cuadros por fuera de visit..loopEnd.
            assertTrue(t.all { it.second.frame in visit..g.loopEnd }, g.key)

            // Bajó de uno en uno hasta la visita y vuelve de uno en uno hasta loopStart.
            val after = t.drop(firstVisit).map { it.second.frame }
            assertEquals((visit..g.loopStart).toList(), after.take(g.loopStart - visit + 1), g.key)
            val down = t.take(firstVisit + 1).map { it.second.frame }.takeLast(g.loopStart - visit + 1)
            assertEquals((g.loopStart downTo visit).toList(), down, g.key)
        }
    }

    @Test
    fun la_primera_visita_llega_entre_3_y_6_segundos_despues_de_la_entrada() {
        repeat(20) { seed ->
            val tl = MascotTimeline(Random(seed))
            tl.show(MascotGesture.PARPADEO, 0)
            val t = trace(tl, 0, entryEnd + 8_000).filter { it.first >= entryEnd }
            // La visita arranca en el primer tick pasado el plazo: buscamos el primer cuadro bajo el bucle.
            val leave = t.first { it.second.frame < MascotGesture.PARPADEO.loopStart }.first - entryEnd
            // Tope: plazo máximo + un tick del bucle + bajar desde loopEnd hasta salir del bucle.
            val g = MascotGesture.PARPADEO
            val max = MascotTimeline.VISIT_MAX_MS + MascotTimeline.LOOP_STEP_MS +
                (g.loopEnd - g.loopStart + 1) * MascotTimeline.VISIT_STEP_MS
            assertTrue(leave in MascotTimeline.VISIT_MIN_MS..max, "seed $seed: $leave")
        }
    }

    @Test
    fun mostrar_el_mismo_gesto_no_reinicia() {
        val tl = MascotTimeline(Random(1))
        tl.show(MascotGesture.TRISTE, 0)
        val before = tl.frameAt(500)
        tl.show(MascotGesture.TRISTE, 500)
        assertEquals(before, tl.frameAt(500))
        assertEquals(29, trace(tl, 500, entryEnd).last().second.frame)
    }

    @Test
    fun con_la_misma_semilla_reproduce_lo_mismo() {
        fun run(): List<MascotFrame> {
            val tl = MascotTimeline(Random(99))
            tl.show(MascotGesture.ESPERANDO, 0)
            return (0L..15_000L step 7).map { tl.frameAt(it)!! }
        }
        assertEquals(run(), run())
    }

    @Test
    fun espera_hasta_el_siguiente_cambio() {
        val tl = MascotTimeline(Random(1))
        tl.show(MascotGesture.TRISTE, 0)
        assertEquals(MascotTimeline.ENTRY_STEP_MS, tl.millisUntilNextFrame(0))
        assertEquals(15L, tl.millisUntilNextFrame(40))
        trace(tl, 40, entryEnd)
        assertEquals(MascotTimeline.LOOP_STEP_MS, tl.millisUntilNextFrame(entryEnd))
        // Durante el rebote pide ticks cortos para que la escala se vea suave.
        tl.show(MascotGesture.GUINO, entryEnd)
        val returnEnd = entryEnd + 29 * MascotTimeline.RETURN_STEP_MS
        trace(tl, entryEnd, returnEnd)
        val bounceStart = returnEnd + MascotTimeline.BLEND_STEP_MS
        tl.frameAt(bounceStart)
        assertEquals(MascotTimeline.BOUNCE_TICK_MS, tl.millisUntilNextFrame(bounceStart))
        for (t in bounceStart..bounceStart + 2_000) assertTrue(tl.millisUntilNextFrame(t) >= 1)
    }

    @Test
    fun una_pausa_larga_reanuda_donde_iba() {
        val tl = MascotTimeline(Random(1))
        tl.show(MascotGesture.TRISTE, 0)
        val paused = tl.frameAt(10 * MascotTimeline.ENTRY_STEP_MS)!!
        assertEquals(10, paused.frame)
        // Una hora después: sigue en el 10 y continúa la entrada desde ahí.
        val back = 3_600_000L
        assertEquals(paused, tl.frameAt(back))
        assertEquals(11, tl.frameAt(back + MascotTimeline.ENTRY_STEP_MS)!!.frame)
    }
}
