package com.eldraft.android.notifications

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import android.os.Build
import android.util.Log
import com.eldraft.android.ui.components.sheetRes
import com.eldraft.domain.mascot.MascotGesture
import com.eldraft.domain.mascot.MascotSheet
import com.eldraft.domain.mascot.momentForPush
import java.io.InputStream

/**
 * Ícono grande de las push: la cara de la mascota con el gesto del `type`
 * ([momentForPush]) en su cuadro fijo, recortada en círculo.
 *
 * Corre dentro del servicio de FCM (hilo de fondo, poco margen de memoria), así que
 * no carga la hoja entera (1800 × 1500): [BitmapRegionDecoder] decodifica solo el
 * cuadro de 300 px. Si el decodificador de regiones falla, no hay ícono grande:
 * la notificación sale igual con el pequeño.
 */
internal object MascotLargeIcon {
    private const val TAG = "MascotLargeIcon"

    /** Lado del ícono grande en píxeles (el sistema lo reescala a su hueco). */
    private const val ICON_PX = 256

    /** El ícono para [type], o null si el tipo no tiene gesto o no se pudo decodificar. */
    fun forPush(context: Context, type: String?): Bitmap? {
        val gesture = momentForPush(type)?.gesture ?: return null
        return try {
            val frame = decodeFrame(context, gesture, gesture.stillFrame) ?: return null
            circle(frame).also { frame.recycle() }
        } catch (e: Exception) {
            Log.w(TAG, "No se pudo armar el ícono de ${gesture.key}", e)
            null
        }
    }

    private fun decodeFrame(context: Context, gesture: MascotGesture, frame: Int): Bitmap? {
        val x = MascotSheet.offsetX(frame)
        val y = MascotSheet.offsetY(frame)
        val region = Rect(x, y, x + MascotSheet.FRAME_PX, y + MascotSheet.FRAME_PX)
        val options = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
        return context.resources.openRawResource(gesture.sheetRes()).use { input ->
            val decoder = newDecoder(input) ?: return null
            try {
                decoder.decodeRegion(region, options)
            } finally {
                decoder.recycle()
            }
        }
    }

    private fun newDecoder(input: InputStream): BitmapRegionDecoder? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            BitmapRegionDecoder.newInstance(input)
        } else {
            @Suppress("DEPRECATION")
            BitmapRegionDecoder.newInstance(input, false)
        }

    /** Escala el cuadro a [ICON_PX] y lo recorta en círculo (fondo transparente). */
    private fun circle(frame: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(ICON_PX, ICON_PX, Bitmap.Config.ARGB_8888)
        val scale = ICON_PX.toFloat() / frame.width
        val shader = BitmapShader(frame, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setLocalMatrix(Matrix().apply { setScale(scale, scale) })
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { this.shader = shader }
        val r = ICON_PX / 2f
        Canvas(out).drawCircle(r, r, r, paint)
        return out
    }
}
