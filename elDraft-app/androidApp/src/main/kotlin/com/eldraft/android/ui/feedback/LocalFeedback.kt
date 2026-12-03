package com.eldraft.android.ui.feedback

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalView
import org.koin.compose.koinInject

/**
 * Reproductor de efectos para la UI. Fuera de [ProvideFeedback] (previews) es
 * [FeedbackPlayer.Silent]. Uso: `LocalFeedback.current.play(Sfx.QR)`.
 */
val LocalFeedback = staticCompositionLocalOf { FeedbackPlayer.Silent }

/**
 * Provee [LocalFeedback] atado a la vista de esta ventana. Va una vez en
 * `MainActivity`, por encima de toda la app. Los diálogos y hojas modales tienen
 * su propia ventana, pero heredan el CompositionLocal: vibran a través de la vista
 * de la actividad, que sigue adjunta.
 */
@Composable
fun ProvideFeedback(content: @Composable () -> Unit) {
    val feedback = koinInject<Feedback>()
    val view = LocalView.current
    val player = remember(feedback, view) { feedback.bindTo(view) }
    CompositionLocalProvider(LocalFeedback provides player, content = content)
}
