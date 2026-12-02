package com.eldraft.android.ui

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.eldraft.android.ui.rules.AppRulesViewModel
import com.eldraft.android.ui.rules.LocalGameRules
import com.eldraft.android.ui.screens.*
import org.koin.androidx.compose.koinViewModel

sealed class Screen(val route: String) {
    object Splash : Screen("splash")
    object Login : Screen("login")
    object OnboardingProfile : Screen("onboarding_profile")
    object Home : Screen("home")
    object ProfileEdit : Screen("profile_edit")
    object CreateDraft : Screen("create_draft")
    object Applicants : Screen("applicants/{convocatoryId}") {
        fun route(id: String) = "applicants/$id"
    }
    object Attendance : Screen("attendance/{convocatoryId}") {
        fun route(id: String) = "attendance/$id"
    }
    object PlayerCromo : Screen("player_cromo/{playerId}") {
        fun route(id: String) = "player_cromo/$id"
    }
    object QRGenerator : Screen("qr_generator/{convocatoryId}") {
        fun route(id: String) = "qr_generator/$id"
    }
    object QRScanner : Screen("qr_scanner/{convocatoryId}?organizer={organizer}") {
        fun route(id: String, isOrganizer: Boolean) = "qr_scanner/$id?organizer=$isOrganizer"
    }
    /** Resumen del partido de quien escaneó el QR. */
    object MatchSummary : Screen("match_summary/{convocatoryId}") {
        fun route(id: String) = "match_summary/$id"
    }
    object PostMatchRating : Screen("post_match_rating/{convocatoryId}") {
        fun route(id: String) = "post_match_rating/$id"
    }
    /** "Mis equipos". `tab` opcional: owned | member | invitations (ver [TeamsTab]). */
    object Teams : Screen("teams?tab={tab}") {
        fun route(tab: TeamsTab? = null) = if (tab == null) "teams" else "teams?tab=${tab.key}"
    }
    object TeamDetail : Screen("team/{teamId}") {
        fun route(id: String) = "team/$id"
    }
    /** "Tu temporada": racha, comodines y puntos de confianza (desde el chip del Perfil). */
    object Season : Screen("season")
    /** Insignias: rejilla de las 9 con su detalle (desde Tu temporada, el Cromo y el push). */
    object Badges : Screen("badges")
    /** Liga del barrio: la tabla semanal (desde Tu temporada y los push `league_promoted` y `league_demoted`). */
    object League : Screen("league")
}

/**
 * Rutas que se dibujan a pantalla completa, sin aplicar insets de sistema.
 * - Splash: fondo a sangre completa.
 * - Home: el MainScaffold gestiona sus propios insets (el de arriba por su
 *   Scaffold, el de abajo la barra de pestañas flotante); aplicar
 *   safeDrawingPadding aquí se los contaría dos veces.
 * - CreateDraft: el wizard es inmersivo en Cancha y Ubicación (césped y mapa por
 *   detrás de las barras del sistema) y aplica él mismo todos sus insets: barra de
 *   estado en su encabezado, navegación + teclado (+ recortes laterales) en su barra
 *   inferior, y el contenido de los pasos no inmersivos entre ambos.
 */
private val FULLSCREEN_ROUTES = setOf(Screen.Splash.route, Screen.Home.route, Screen.CreateDraft.route)

/** Rutas que pintan su propio fondo a sangre completa (no llevan el gris detrás). */
private val EDGE_TO_EDGE_BACKGROUND_ROUTES = setOf(Screen.Splash.route)

/**
 * Resultado de resolver un deep link: a qué ruta del NavHost raíz navegar y,
 * opcionalmente, qué tab abrir dentro del MainScaffold.
 */
private data class DeepLinkTarget(val route: String, val initialTab: String? = null)

/**
 * Convierte un URI de deep link (eldraft://…) al destino de navegación interno.
 * Devuelve null si el URI no corresponde a ningún destino conocido.
 */
private fun resolveDeepLink(uri: Uri?): DeepLinkTarget? {
    if (uri?.scheme != "eldraft") return null
    return when (uri.host) {
        "tab" -> when (uri.pathSegments.firstOrNull()) {
            "organizo" -> DeepLinkTarget(Screen.Home.route, "tab_organizo")
            "juego" -> DeepLinkTarget(Screen.Home.route, "tab_juego")
            "buscar_cupo" -> DeepLinkTarget(Screen.Home.route, "tab_buscar_cupo")
            else -> null
        }
        "applicants" -> uri.pathSegments.getOrNull(0)
            ?.let { DeepLinkTarget(Screen.Applicants.route(it)) }
        // eldraft://teams/invitations (push team_invite) → pestaña Invitaciones.
        "teams" -> DeepLinkTarget(
            Screen.Teams.route(uri.pathSegments.firstOrNull()?.let { TeamsTab.fromKey(it) }),
        )
        // eldraft://season (push streak_at_risk) → "Tu temporada".
        "season" -> DeepLinkTarget(Screen.Season.route)
        // eldraft://badges (push badge_earned) → Insignias.
        "badges" -> DeepLinkTarget(Screen.Badges.route)
        // eldraft://league (push de la liga) → Liga del barrio.
        "league" -> DeepLinkTarget(Screen.League.route)
        else -> null
    }
}

@Composable
fun ElDraftApp(
    deepLink: DeepLinkEvent<Uri>? = null,
    onDeepLinkConsumed: (DeepLinkEvent<Uri>) -> Unit = {},
) {
    // Reglas de juego del backend (producción o perfil de pruebas): se piden cada vez
    // que la app vuelve al frente y se reparten a todas las pantallas por LocalGameRules.
    val rulesViewModel: AppRulesViewModel = koinViewModel()
    LifecycleEventEffect(Lifecycle.Event.ON_START) { rulesViewModel.onStart() }
    val rules by rulesViewModel.rules.collectAsStateWithLifecycle()
    CompositionLocalProvider(LocalGameRules provides rules) {
        ElDraftNavigation(deepLink, onDeepLinkConsumed)
    }
}

@Composable
private fun ElDraftNavigation(
    deepLink: DeepLinkEvent<Uri>?,
    onDeepLinkConsumed: (DeepLinkEvent<Uri>) -> Unit,
) {
    val navController = rememberNavController()
    // Tab a abrir dentro del MainScaffold. El id del evento acompaña al tab para que
    // el mismo tab pedido dos veces (con el usuario en otra pestaña) vuelva a navegar.
    var initialTab by remember { mutableStateOf<String?>(null) }
    var initialTabEventId by remember { mutableStateOf(0L) }

    // La clave es el evento (uri + id), no el Uri: el mismo enlace dos veces seguidas
    // es un evento nuevo. Se consume al atenderlo para no renavegar al recomponer.
    LaunchedEffect(deepLink) {
        val event = deepLink ?: return@LaunchedEffect
        val target = resolveDeepLink(event.payload)
        if (target != null) {
            initialTab = target.initialTab
            initialTabEventId = event.id
            navController.navigate(target.route) {
                launchSingleTop = true
            }
        }
        onDeepLinkConsumed(event)
    }

    // Edge-to-edge centralizado: aplica safeDrawing a TODAS las pantallas
    // automáticamente (actuales y futuras), excepto las de FULLSCREEN_ROUTES.
    // Las nuevas pantallas no necesitan manejar insets por su cuenta.
    val currentRoute by navController.currentBackStackEntryAsState()
    val route = currentRoute?.destination?.route
    val isFullscreen = route in FULLSCREEN_ROUTES

    // El fondo gris se pinta a sangre completa (detrás de status/navigation bar)
    // para que esas franjas combinen con la app, en vez del blanco del sistema.
    // Se omite en rutas que ya cubren toda la pantalla con su propio fondo (Splash).
    val rootModifier = if (route in EDGE_TO_EDGE_BACKGROUND_ROUTES) {
        Modifier.fillMaxSize()
    } else {
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
    }

    val containerModifier = if (isFullscreen) {
        Modifier.fillMaxSize()
    } else {
        Modifier.fillMaxSize().safeDrawingPadding()
    }

    Box(modifier = rootModifier) {
      Box(modifier = containerModifier) {
        NavHost(navController = navController, startDestination = Screen.Splash.route) {
        composable(Screen.Splash.route) {
            SplashScreen(
                onNavigateToLogin = {
                    navController.navigate(Screen.Login.route) {
                        popUpTo(Screen.Splash.route) { inclusive = true }
                    }
                },
                onNavigateToHome = {
                    navController.navigate(Screen.Home.route) {
                        popUpTo(Screen.Splash.route) { inclusive = true }
                    }
                }
            )
        }
        composable(Screen.Login.route) {
            LoginScreen(
                onLoginSuccess = { needsOnboarding ->
                    val target = if (needsOnboarding) Screen.OnboardingProfile.route else Screen.Home.route
                    navController.navigate(target) {
                        popUpTo(Screen.Login.route) { inclusive = true }
                    }
                }
            )
        }
        composable(Screen.OnboardingProfile.route) {
            OnboardingProfileScreen(
                onProfileComplete = {
                    navController.navigate(Screen.Home.route) {
                        popUpTo(Screen.OnboardingProfile.route) { inclusive = true }
                    }
                }
            )
        }
        composable(Screen.Home.route) {
            MainScaffold(
                initialTab = initialTab,
                initialTabEventId = initialTabEventId,
                onCreateDraft = { navController.navigate(Screen.CreateDraft.route) },
                onOpenApplicants = { id -> navController.navigate(Screen.Applicants.route(id)) },
                onOpenPlayerCromo = { id -> navController.navigate(Screen.PlayerCromo.route(id)) },
                onOpenQrGenerator = { id -> navController.navigate(Screen.QRGenerator.route(id)) },
                onOpenQrScanner = { id, isOrganizer ->
                    navController.navigate(Screen.QRScanner.route(id, isOrganizer))
                },
                onOpenRating = { id -> navController.navigate(Screen.PostMatchRating.route(id)) },
                onOpenAttendance = { id -> navController.navigate(Screen.Attendance.route(id)) },
                onOpenMatchSummary = { id -> navController.navigate(Screen.MatchSummary.route(id)) },
                onEditProfile = { navController.navigate(Screen.ProfileEdit.route) },
                onOpenTeam = { id -> navController.navigate(Screen.TeamDetail.route(id)) },
                onOpenSeason = { navController.navigate(Screen.Season.route) { launchSingleTop = true } },
                onOpenBadges = { navController.navigate(Screen.Badges.route) { launchSingleTop = true } },
                onLoggedOut = {
                    navController.navigate(Screen.Login.route) {
                        popUpTo(Screen.Home.route) { inclusive = true }
                    }
                },
            )
        }
        composable(
            Screen.Teams.route,
            arguments = listOf(
                navArgument("tab") {
                    type = NavType.StringType
                    nullable = true
                    defaultValue = null
                },
            ),
        ) {
            TeamsScreen(
                initialTab = it.arguments?.getString("tab"),
                onOpenTeam = { id -> navController.navigate(Screen.TeamDetail.route(id)) },
                onBack = { navController.popBackStack() },
            )
        }
        composable(Screen.TeamDetail.route) {
            TeamDetailScreen(
                teamId = it.arguments?.getString("teamId") ?: "",
                onBack = { navController.popBackStack() },
            )
        }
        composable(Screen.ProfileEdit.route) {
            ProfileEditScreen(
                onBack = { navController.popBackStack() },
                onLoggedOut = {
                    navController.navigate(Screen.Login.route) {
                        popUpTo(Screen.Home.route) { inclusive = true }
                    }
                },
            )
        }
        composable(Screen.CreateDraft.route) {
            CreateDraftScreen(
                onDraftCreated = { navController.popBackStack() },
                onBack = { navController.popBackStack() },
            )
        }
        composable(Screen.Applicants.route) {
            ApplicantsScreen(
                convocatoryId = it.arguments?.getString("convocatoryId") ?: "",
                onOpenPlayerCromo = { id -> navController.navigate(Screen.PlayerCromo.route(id)) },
                onBack = { navController.popBackStack() },
            )
        }
        composable(Screen.Attendance.route) {
            AttendanceDeclarationScreen(
                convocatoryId = it.arguments?.getString("convocatoryId") ?: "",
                onBack = { navController.popBackStack() },
            )
        }
        composable(Screen.PlayerCromo.route) {
            PlayerCromoScreen(
                playerId = it.arguments?.getString("playerId") ?: "",
                onBack = { navController.popBackStack() },
            )
        }
        composable(Screen.QRGenerator.route) {
            QRGeneratorScreen(
                convocatoryId = it.arguments?.getString("convocatoryId") ?: "",
                onBack = { navController.popBackStack() },
            )
        }
        composable(
            Screen.QRScanner.route,
            arguments = listOf(
                navArgument("organizer") {
                    type = NavType.BoolType
                    defaultValue = false
                },
            ),
        ) {
            QRScannerScreen(
                convocatoryId = it.arguments?.getString("convocatoryId") ?: "",
                isOrganizer = it.arguments?.getBoolean("organizer") ?: false,
                // El escáner sale de la pila: atrás desde el resumen vuelve a Mis partidos.
                onScanComplete = { id ->
                    navController.navigate(Screen.MatchSummary.route(id)) {
                        popUpTo(Screen.QRScanner.route) { inclusive = true }
                    }
                },
                onBack = { navController.popBackStack() },
            )
        }
        composable(Screen.MatchSummary.route) {
            MatchSummaryScreen(
                convocatoryId = it.arguments?.getString("convocatoryId") ?: "",
                onClose = { navController.popBackStack() },
                onOpenBadges = { navController.navigate(Screen.Badges.route) { launchSingleTop = true } },
            )
        }
        composable(Screen.Season.route) {
            SeasonScreen(
                onBack = { navController.popBackStack() },
                onOpenBadges = { navController.navigate(Screen.Badges.route) { launchSingleTop = true } },
                onOpenLeague = { navController.navigate(Screen.League.route) { launchSingleTop = true } },
            )
        }
        composable(Screen.Badges.route) {
            BadgesScreen(onBack = { navController.popBackStack() })
        }
        composable(Screen.League.route) {
            LeagueScreen(onBack = { navController.popBackStack() })
        }
        composable(Screen.PostMatchRating.route) {
            PostMatchRatingScreen(
                convocatoryId = it.arguments?.getString("convocatoryId") ?: "",
                onRatingComplete = { navController.popBackStack() },
                onBack = { navController.popBackStack() },
            )
        }
        }
      }
    }
}
