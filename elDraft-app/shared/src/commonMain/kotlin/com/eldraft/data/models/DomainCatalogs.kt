package com.eldraft.data.models

/**
 * Catálogos de valores de dominio que viajan al backend tal cual (posición,
 * pierna hábil, contextura, formato, ambiente, motivo de cancelación). Antes
 * estaban hardcodeados y duplicados en varias pantallas de Android; una
 * divergencia entre plataformas rompería datos, no solo texto, así que se
 * centralizan aquí para que Android e iOS los consuman del mismo lugar.
 */
object DomainCatalogs {
    val POSITIONS = listOf("Arquero", "Defensa", "Mediocampista", "Delantero", "Extremo")
    val FEET = listOf("Derecho", "Zurdo", "Ambidiestro")
    val BUILDS = listOf("Delgado", "Atlético", "Robusto")
    val FORMATS = listOf("Fútbol 5", "Fútbol 7", "Fútbol 8", "Fútbol 9", "Fútbol 11")
    val AMBIENTES = listOf("Recocha", "Competitivo")
    /** Cuota por jugador (COP, entera en la UI; el request la envía como Double). */
    val FEE_PRESETS = listOf(0, 5000, 10000, 15000)
    const val FEE_STEP = 1000
    const val MAX_FEE = 9_999_999
    val CANCELLATION_REASONS = listOf(
        "Lluvia / mal clima",
        "Cancha no disponible",
        "Pocos jugadores confirmados",
        "Problema personal",
        "Otro",
    )
}
