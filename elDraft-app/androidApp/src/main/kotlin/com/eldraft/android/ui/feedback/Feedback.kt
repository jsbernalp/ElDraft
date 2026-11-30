package com.eldraft.android.ui.feedback

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.annotation.RawRes
import com.eldraft.android.R
import com.eldraft.android.data.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/** Tipo de vibración que acompaña a un efecto. */
enum class Haptic { TAP, CONFIRM, REJECT }

/**
 * Efectos cortos de la app (`res/raw/sfx_*.ogg`, generados por
 * `scripts/sfx-sounds.sh`) y la vibración que los acompaña. [WHISTLE] reutiliza el
 * silbato del canal de notificaciones (`notification_eldraft`): es el mismo sonido de
 * las push, ahora también dentro de la app para abrir las celebraciones.
 */
enum class Sfx(@RawRes val res: Int, val haptic: Haptic) {
    /** Cualquier [com.eldraft.android.ui.components.ElDraftButton]. */
    TAP(R.raw.sfx_tap, Haptic.TAP),
    /** Una aprobación confirmada por el backend (no al tocar "Aprobar"). */
    APPROVED(R.raw.sfx_approved, Haptic.CONFIRM),
    /** QR leído y validado. */
    QR(R.raw.sfx_qr, Haptic.CONFIRM),
    /** Insignia ganada (capa 3; generado, sin conectar). */
    BADGE(R.raw.sfx_badge, Haptic.CONFIRM),
    /** Cancelación o retiro confirmado por el backend. */
    CANCELLED(R.raw.sfx_cancelled, Haptic.REJECT),
    /** Fanfarria de una celebración (partido completo, subir de nivel); suena tras [WHISTLE]. */
    FANFARE(R.raw.sfx_fanfare, Haptic.CONFIRM),
    /**
     * Silbatazo que abre una celebración (`CelebrationOverlay`), antes de [FANFARE].
     * Es el `notification_eldraft.mp4` del canal de push (~0,42 s, AAC): SoundPool lo
     * decodifica igual que los `.ogg`.
     */
    WHISTLE(R.raw.notification_eldraft, Haptic.CONFIRM),
}

/**
 * Lo que la UI ve del reproductor: tocar un efecto. Se obtiene con
 * [LocalFeedback]`.current`, ya atado a la vista de la ventana (la vibración sale
 * de ahí). En previews y tests es [Silent].
 */
interface FeedbackPlayer {
    /**
     * Reproduce [sfx] y vibra según [FeedbackPolicy]. [rate] cambia el tono
     * (1,0 = original; SoundPool acepta de 0,5 a 2,0): las notas ascendentes del
     * progreso de la convocatoria usan TAP a 1,0 / 1,12 / 1,26 / 1,5.
     */
    fun play(sfx: Sfx, rate: Float = 1f)

    companion object {
        /** No suena ni vibra. Valor por defecto de [LocalFeedback] (previews). */
        val Silent: FeedbackPlayer = object : FeedbackPlayer {
            override fun play(sfx: Sfx, rate: Float) = Unit
        }
    }
}

/**
 * Reproductor de sonidos y vibración de la app. Singleton de proceso (Koin).
 *
 * - Sonido: [SoundPool] con `USAGE_ASSISTANCE_SONIFICATION`; precarga todos
 *   los efectos al crearse para que el primer toque no llegue tarde. Un efecto que
 *   aún no termina de cargar simplemente no suena.
 * - Vibración: `View.performHapticFeedback`, que no pide el permiso VIBRATE y
 *   respeta el ajuste de "respuesta táctil" del sistema. CONFIRM/REJECT existen
 *   desde API 30; antes se usan constantes equivalentes (minSdk 26).
 * - Decide con [FeedbackPolicy] a partir del interruptor de [SettingsStore] y de
 *   `AudioManager.ringerMode`, leído en cada toque (el usuario puede cambiarlo
 *   con la app abierta).
 */
class Feedback(context: Context, private val settings: SettingsStore) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val audioManager = appContext.getSystemService(AudioManager::class.java)

    /** Interruptor "Sonidos y vibración". Arranca encendido mientras DataStore responde. */
    val soundsEnabled: StateFlow<Boolean> =
        settings.soundsEnabled.stateIn(scope, SharingStarted.Eagerly, true)

    private val soundPool: SoundPool = SoundPool.Builder()
        .setMaxStreams(MAX_STREAMS)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build(),
        )
        .build()

    private val loaded: MutableSet<Int> = ConcurrentHashMap.newKeySet()
    private val soundIds: Map<Sfx, Int>

    init {
        soundPool.setOnLoadCompleteListener { _, sampleId, status ->
            if (status == 0) loaded += sampleId
        }
        soundIds = Sfx.entries.associateWith { soundPool.load(appContext, it.res, 1) }
    }

    fun setSoundsEnabled(enabled: Boolean) {
        scope.launch { settings.setSoundsEnabled(enabled) }
    }

    /** Reproduce [sfx]; la vibración necesita una [view] adjunta a una ventana. */
    fun play(sfx: Sfx, view: View?, rate: Float = 1f) {
        val enabled = soundsEnabled.value
        val ringer = ringerMode()
        if (FeedbackPolicy.shouldPlaySound(enabled, ringer)) {
            val id = soundIds[sfx]
            if (id != null && id in loaded) {
                soundPool.play(id, 1f, 1f, 1, 0, rate.coerceIn(MIN_RATE, MAX_RATE))
            }
        }
        if (view != null && FeedbackPolicy.shouldVibrate(enabled, ringer)) {
            view.performHapticFeedback(hapticConstant(sfx.haptic))
        }
    }

    /** Un [FeedbackPlayer] que vibra a través de [view] (la raíz de la ventana de Compose). */
    fun bindTo(view: View): FeedbackPlayer = object : FeedbackPlayer {
        override fun play(sfx: Sfx, rate: Float) = this@Feedback.play(sfx, view, rate)
    }

    private fun ringerMode(): RingerMode = when (audioManager?.ringerMode) {
        AudioManager.RINGER_MODE_SILENT -> RingerMode.SILENT
        AudioManager.RINGER_MODE_VIBRATE -> RingerMode.VIBRATE
        else -> RingerMode.NORMAL
    }

    private fun hapticConstant(haptic: Haptic): Int = when (haptic) {
        Haptic.TAP -> HapticFeedbackConstants.VIRTUAL_KEY
        Haptic.CONFIRM ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) HapticFeedbackConstants.CONFIRM
            else HapticFeedbackConstants.CONTEXT_CLICK
        Haptic.REJECT ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) HapticFeedbackConstants.REJECT
            else HapticFeedbackConstants.LONG_PRESS
    }

    private companion object {
        const val MAX_STREAMS = 4
        const val MIN_RATE = 0.5f
        const val MAX_RATE = 2f
    }
}
