package com.eldraft.android.ui

import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Un deep link recibido, con un [id] que crece en cada emisión: dos eventos con el
 * mismo [payload] (dos push de liga seguidas) son distintos, así que la UI que
 * observa el flujo reacciona a ambos.
 */
data class DeepLinkEvent<T : Any>(val payload: T, val id: Long)

/**
 * Cola de un solo elemento para deep links que llegan con la app abierta
 * (`onNewIntent`) o en el arranque. Es un evento consumible, no un estado: quien
 * lo atiende lo marca con [consume] para no volver a navegar en una recomposición.
 * Sin dependencias de Android (el payload es genérico; en producción es un `Uri`)
 * para poder probarla en la JVM.
 */
class DeepLinkEvents<T : Any> {
    private val counter = AtomicLong(0)
    private val _pending = MutableStateFlow<DeepLinkEvent<T>?>(null)

    /** Evento pendiente de atender, o null si no hay ninguno. */
    val pending: StateFlow<DeepLinkEvent<T>?> = _pending.asStateFlow()

    /** Publica un deep link nuevo; reemplaza a uno anterior que nadie haya atendido. */
    fun emit(payload: T) {
        _pending.value = DeepLinkEvent(payload, counter.incrementAndGet())
    }

    /**
     * Marca [event] como atendido. Si mientras tanto llegó otro más reciente, ese
     * se conserva: solo se limpia el evento que se atendió.
     */
    fun consume(event: DeepLinkEvent<T>) {
        _pending.compareAndSet(event, null)
    }
}
