package com.eldraft.android.ui.components

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import android.util.LruCache
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.eldraft.android.R
import com.eldraft.domain.mascot.MascotGesture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Hoja de cuadros del gesto (`res/drawable-nodpi/mascot_<key>.webp`). */
@DrawableRes
fun MascotGesture.sheetRes(): Int = when (this) {
    MascotGesture.PARPADEO -> R.drawable.mascot_parpadeo
    MascotGesture.TRANQUILO -> R.drawable.mascot_tranquilo
    MascotGesture.PREOCUPADO -> R.drawable.mascot_preocupado
    MascotGesture.CELEBRANDO -> R.drawable.mascot_celebrando
    MascotGesture.TRISTE -> R.drawable.mascot_triste
    MascotGesture.PICARO -> R.drawable.mascot_picaro
    MascotGesture.GUINO -> R.drawable.mascot_guino
    MascotGesture.SORPRENDIDO -> R.drawable.mascot_sorprendido
    MascotGesture.ESPERANDO -> R.drawable.mascot_esperando
    MascotGesture.BRAVO -> R.drawable.mascot_bravo
    MascotGesture.DORMIDO -> R.drawable.mascot_dormido
}

/** Descripción para TalkBack del gesto (`mascot_cd_<key>`). */
@StringRes
fun MascotGesture.contentDescriptionRes(): Int = when (this) {
    MascotGesture.PARPADEO -> R.string.mascot_cd_parpadeo
    MascotGesture.TRANQUILO -> R.string.mascot_cd_tranquilo
    MascotGesture.PREOCUPADO -> R.string.mascot_cd_preocupado
    MascotGesture.CELEBRANDO -> R.string.mascot_cd_celebrando
    MascotGesture.TRISTE -> R.string.mascot_cd_triste
    MascotGesture.PICARO -> R.string.mascot_cd_picaro
    MascotGesture.GUINO -> R.string.mascot_cd_guino
    MascotGesture.SORPRENDIDO -> R.string.mascot_cd_sorprendido
    MascotGesture.ESPERANDO -> R.string.mascot_cd_esperando
    MascotGesture.BRAVO -> R.string.mascot_cd_bravo
    MascotGesture.DORMIDO -> R.string.mascot_cd_dormido
}

/**
 * Hojas de la mascota ya decodificadas, compartidas por todo el proceso.
 *
 * Cada hoja es 1800 × 1500 y se decodifica en RGB_565 (la hoja es opaca: fondo
 * naranja), ≈ 5,4 MB en memoria. La caché LRU guarda [MAX_SHEETS]: lo justo para
 * un fundido entre dos gestos más el estado vacío de la pantalla de atrás. Una hoja
 * que sale de la caché no se recicla: la vista que la esté pintando conserva su
 * referencia y el GC la suelta cuando deja de usarla.
 */
object MascotSheets {
    private const val TAG = "MascotSheets"
    private const val MAX_SHEETS = 3

    private val cache = LruCache<MascotGesture, ImageBitmap>(MAX_SHEETS)

    /** Evita decodificar dos veces la misma hoja si dos vistas la piden a la vez. */
    private val decodeLock = Mutex()

    /** La hoja si ya está en memoria, sin decodificar (para pintar sin parpadeo). */
    fun cached(gesture: MascotGesture): ImageBitmap? = cache.get(gesture)

    /**
     * La hoja de [gesture]; si no está en caché la decodifica en [Dispatchers.IO].
     * Null si no se pudo decodificar: la mascota no se pinta, pero la app sigue.
     */
    suspend fun load(resources: Resources, gesture: MascotGesture): ImageBitmap? =
        cache.get(gesture) ?: decodeLock.withLock {
            cache.get(gesture) ?: withContext(Dispatchers.IO) { decode(resources, gesture) }
                ?.also { cache.put(gesture, it) }
        }

    /**
     * Decodifica la hoja en el hilo actual, o null si falla (recurso dañado, sin
     * memoria). [load] la llama en segundo plano; directo solo en las previews de
     * Compose, que no corren efectos.
     */
    fun decode(resources: Resources, gesture: MascotGesture): ImageBitmap? {
        val options = BitmapFactory.Options().apply {
            inScaled = false
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        val bitmap = try {
            BitmapFactory.decodeResource(resources, gesture.sheetRes(), options)
                ?: run {
                    Log.w(TAG, "La hoja de ${gesture.key} no se decodificó")
                    null
                }
        } catch (e: Exception) {
            Log.w(TAG, "No se pudo decodificar la hoja de ${gesture.key}", e)
            null
        } catch (e: OutOfMemoryError) {
            Log.w(TAG, "Sin memoria para la hoja de ${gesture.key}", e)
            null
        }
        return bitmap?.asImageBitmap()
    }
}
