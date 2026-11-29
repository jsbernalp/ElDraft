package com.eldraft.domain.convocatory

import com.eldraft.data.models.DomainCatalogs
import com.eldraft.data.models.PositionSlot

/**
 * Un puesto en media cancha. [x]: 0f..1f a lo ancho (0 = izquierda). [y]: 0f..1f en
 * profundidad (0f = línea de mitad de cancha, 1f = arco propio).
 */
data class LineupSpot(val position: String, val x: Float, val y: Float)

/**
 * Formación de un formato, p. ej. "2-3-1". [lines] son las líneas de atrás hacia
 * adelante, SIN el arquero (siempre se agrega aparte).
 */
data class Formation(val name: String, val lines: List<List<String>>)

/**
 * Cancha de alineación de "Crear convocatoria": el organizador elige formato y
 * formación, marca los puestos que le faltan y eso se convierte en el
 * `positionSlots` de la convocatoria. Vive en shared para que Android e iOS
 * dibujen y calculen exactamente lo mismo.
 */
object Lineups {
    private const val GK = "Arquero"
    private const val DEF = "Defensa"
    private const val MID = "Mediocampista"
    private const val FWD = "Delantero"
    private const val WING = "Extremo"

    private fun line(position: String, n: Int) = List(n) { position }
    private val wingers = listOf(WING, FWD, WING)

    private fun formation(name: String, front: List<String>? = null): Formation {
        val counts = name.split("-").map { it.toInt() }
        val lines = counts.mapIndexed { i, n ->
            when {
                i == 0 -> line(DEF, n)
                i == counts.lastIndex -> front ?: line(FWD, n)
                else -> line(MID, n)
            }
        }
        return Formation(name, lines)
    }

    private val catalog: Map<String, List<Formation>> = mapOf(
        "Fútbol 5" to listOf(formation("1-2-1"), formation("2-2")),
        "Fútbol 7" to listOf(formation("2-3-1"), formation("3-2-1"), formation("3-1-2")),
        "Fútbol 8" to listOf(formation("3-3-1"), formation("3-2-2")),
        "Fútbol 9" to listOf(formation("3-3-2"), formation("3-2-3", wingers)),
        "Fútbol 11" to listOf(formation("4-4-2"), formation("4-3-3", wingers), formation("3-5-2")),
    )

    /** Formaciones del formato (la primera es la por defecto); vacía si el formato no existe. */
    fun forFormat(format: String): List<Formation> = catalog[format].orEmpty()

    /** Puestos de la formación: índice 0 = Arquero; luego las líneas de atrás hacia adelante, de izquierda a derecha. */
    fun spots(formation: Formation): List<LineupSpot> {
        val result = mutableListOf(LineupSpot(GK, 0.5f, 0.90f))
        val n = formation.lines.size
        formation.lines.forEachIndexed { li, players ->
            val y = if (n == 1) 0.5f else 0.70f - li * (0.58f / (n - 1))
            val k = players.size
            players.forEachIndexed { i, position ->
                val x = if (k == 1) {
                    0.5f
                } else {
                    val spread = minOf(0.76f, 0.22f * (k - 1))
                    0.5f - spread / 2 + i * spread / (k - 1)
                }
                result += LineupSpot(position, x, y)
            }
        }
        return result
    }

    /** Agrupa los puestos faltantes por posición, en el orden de [DomainCatalogs.POSITIONS]; índices fuera de rango se ignoran. */
    fun toPositionSlots(spots: List<LineupSpot>, missing: Set<Int>): List<PositionSlot> {
        val counts = missing.filter { it in spots.indices }.groupingBy { spots[it].position }.eachCount()
        return DomainCatalogs.POSITIONS.mapNotNull { p -> counts[p]?.let { PositionSlot(p, it) } }
    }

    /**
     * Al cambiar de formación conserva cuántos faltan por posición: marca los primeros N
     * puestos de esa posición en [to]; lo que no cabe se descarta.
     */
    fun remapMissing(from: List<LineupSpot>, to: List<LineupSpot>, missing: Set<Int>): Set<Int> {
        val counts = missing.filter { it in from.indices }.groupingBy { from[it].position }.eachCount()
        val result = mutableSetOf<Int>()
        for ((position, n) in counts) {
            to.indices.filter { to[it].position == position }.take(n).forEach { result += it }
        }
        return result
    }
}
