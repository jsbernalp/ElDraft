package com.eldraft.android

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.eldraft.android.ui.DeepLinkEvents
import com.eldraft.android.ui.ElDraftApp
import com.eldraft.android.ui.feedback.ProvideFeedback
import com.eldraft.android.ui.theme.ElDraftTheme
import com.eldraft.android.ui.theme.LightBackground
import org.koin.androidx.compose.KoinAndroidContext

class MainActivity : ComponentActivity() {

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* opcional */ }

    // Deep links que llegan por intent (notificación tapada), en frío (onCreate) o con
    // la app abierta (onNewIntent). Son eventos consumibles: ElDraftApp navega a cada
    // uno, incluido el mismo enlace dos veces, y lo marca como atendido.
    private val deepLinks = DeepLinkEvents<Uri>()

    override fun onCreate(savedInstanceState: Bundle?) {
        // Instala el splash nativo (escudo sobre fondo oscuro) y hace el handoff
        // a Theme.ElDraft. Debe ir ANTES de super.onCreate().
        installSplashScreen()
        super.onCreate(savedInstanceState)
        // Solo en el arranque real: si la actividad se recrea (rotación) el intent original
        // sigue ahí y renavegaría a un destino que ya se atendió.
        if (savedInstanceState == null) intent?.data?.let(deepLinks::emit)
        requestNotificationPermissionIfNeeded()
        val barScrim = LightBackground.toArgb()
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(barScrim, barScrim),
            navigationBarStyle = SystemBarStyle.light(barScrim, barScrim),
        )
        setContent {
            KoinAndroidContext {
                ElDraftTheme {
                    ProvideFeedback {
                        val deepLink by deepLinks.pending.collectAsState()
                        ElDraftApp(
                            deepLink = deepLink,
                            onDeepLinkConsumed = deepLinks::consume,
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // La actividad ya estaba abierta (FLAG_ACTIVITY_SINGLE_TOP): recibimos el
        // nuevo intent aquí. Se emite como evento para que Compose navegue.
        setIntent(intent)
        intent.data?.let(deepLinks::emit)
    }

    /** Pide el permiso de notificaciones en Android 13+ (no existe antes). */
    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}
