package com.eldraft.backend.di

import com.eldraft.backend.attendance.QrTokenService
import com.eldraft.backend.auth.FirebaseTokenVerifier
import com.eldraft.backend.auth.JwtService
import com.eldraft.backend.auth.MockTokenVerifier
import com.eldraft.backend.auth.TokenVerifier
import com.eldraft.backend.notifications.FcmService
import com.eldraft.backend.notifications.GamificationNotifier
import com.eldraft.backend.repository.AttendanceDeclarationRepository
import com.eldraft.backend.repository.AttendanceRepository
import com.eldraft.backend.repository.BadgeRepository
import com.eldraft.backend.repository.CardRepository
import com.eldraft.backend.repository.ConvocatoryRepository
import com.eldraft.backend.repository.DevToolsRepository
import com.eldraft.backend.repository.NoShowRepository
import com.eldraft.backend.repository.PostulationRepository
import com.eldraft.backend.repository.QuestRepository
import com.eldraft.backend.repository.RatingRepository
import com.eldraft.backend.repository.LeagueRepository
import com.eldraft.backend.repository.StreakRepository
import com.eldraft.backend.repository.TeamPriorityInviteRepository
import com.eldraft.backend.repository.TeamRepository
import com.eldraft.backend.repository.TrustPointsRepository
import com.eldraft.backend.repository.UserRepository
import com.eldraft.backend.service.AttendanceDeclarationService
import com.eldraft.backend.service.AttendanceService
import com.eldraft.backend.service.AuthService
import com.eldraft.backend.service.BadgeService
import com.eldraft.backend.service.CardHooks
import com.eldraft.backend.service.CardService
import com.eldraft.backend.service.ConvocatoryService
import com.eldraft.backend.service.DevToolsService
import com.eldraft.backend.service.GameRules
import com.eldraft.backend.service.GamificationCycle
import com.eldraft.backend.service.LeagueService
import com.eldraft.backend.service.MatchLifecycle
import com.eldraft.backend.service.NoShowService
import com.eldraft.backend.service.PlayerService
import com.eldraft.backend.service.PostulationService
import com.eldraft.backend.service.QuestService
import com.eldraft.backend.service.RatingService
import com.eldraft.backend.service.SeasonService
import com.eldraft.backend.service.StreakService
import com.eldraft.backend.service.TeamInviteRateLimiter
import com.eldraft.backend.service.NearbyNotifier
import com.eldraft.backend.service.PostulationCreator
import com.eldraft.backend.service.TeamPriorityHooks
import com.eldraft.backend.service.TeamPriorityService
import com.eldraft.backend.service.TeamService
import com.eldraft.backend.service.TrustPointsService
import com.eldraft.backend.websocket.MapPinBroadcaster
import com.eldraft.backend.websocket.PinBroadcaster
import io.ktor.server.config.*
import org.koin.core.module.dsl.singleOf
import org.koin.dsl.module
import org.slf4j.LoggerFactory
import java.io.File
import java.util.Properties

/**
 * Lee local.properties buscando desde el directorio de trabajo hacia arriba
 * (hasta 3 niveles). Devuelve un mapa vacío si no se encuentra el archivo.
 *
 * Esto permite que Run Configurations de tipo Ktor/Kotlin en Android Studio
 * (que no pasan por el task :backend:run) dispongan de las mismas variables
 * locales que el task de Gradle configurado en build.gradle.kts.
 */
private fun readLocalProperties(): Map<String, String> {
    val candidates = listOf(
        File("local.properties"),
        File("../local.properties"),
        File("../../local.properties"),
    )
    val file = candidates.firstOrNull { it.exists() } ?: return emptyMap()
    val props = Properties().also { file.inputStream().use(it::load) }
    return props.entries.associate { (k, v) -> k.toString() to v.toString() }
}

/**
 * Devuelve el valor de [key] buscando en este orden de prioridad:
 * 1. Variable de entorno del sistema (producción / Docker)
 * 2. local.properties (desarrollo local con cualquier tipo de Run Config)
 * Si no se encuentra en ninguna fuente devuelve null.
 */
private fun resolveEnvOrLocal(key: String, localProps: Map<String, String>): String? =
    System.getenv(key) ?: localProps[key]

/**
 * Ruta al JSON de la service account. Sirve en local y en proveedores que montan
 * secretos como archivos (Fly.io, Kubernetes).
 */
private fun serviceAccountPath(config: ApplicationConfig, localProps: Map<String, String>): String? =
    config.propertyOrNull("firebase.serviceAccountPath")?.getString()
        ?: resolveEnvOrLocal("FIREBASE_SERVICE_ACCOUNT_PATH", localProps)

/**
 * Contenido del JSON de la service account (Base64 o plano). Es la única vía en
 * Railway, que no monta secretos como archivos: solo expone variables de entorno.
 */
private fun serviceAccountJson(config: ApplicationConfig, localProps: Map<String, String>): String? =
    config.propertyOrNull("firebase.serviceAccountJson")?.getString()
        ?: resolveEnvOrLocal("FIREBASE_SERVICE_ACCOUNT_JSON", localProps)

/** Valores de configuración de JWT/auth leídos de application.conf. */
data class AuthConfig(
    val jwtSecret: String,
    val jwtIssuer: String,
    val jwtAudience: String,
    val jwtRealm: String,
    val authMode: String,
)

/** Configuración de notificaciones leída de application.conf. */
data class NotificationsConfig(
    /** Radio (en km) para notificar convocatorias cercanas a un jugador. */
    val nearbyRadiusKm: Double,
)

/**
 * Módulo Koin del backend. Reemplaza el service locator manual basado en
 * AttributeKey por inyección de dependencias.
 *
 * [rules] son las reglas vigentes (producción, salvo el perfil de pruebas; ver
 * `plugins/TestingProfile.kt`). Cada servicio que lee un plazo o un umbral las
 * recibe con `rules = get()`: su default PRODUCTION es solo para los tests.
 */
fun backendModule(config: ApplicationConfig, rules: GameRules = GameRules.PRODUCTION) = module {

    // Leemos local.properties una vez al inicio y lo pasamos donde sea necesario.
    val localProps = readLocalProperties()

    single { rules }

    single {
        AuthConfig(
            jwtSecret = config.property("jwt.secret").getString(),
            jwtIssuer = config.property("jwt.issuer").getString(),
            jwtAudience = config.property("jwt.audience").getString(),
            jwtRealm = config.property("jwt.realm").getString(),
            authMode = config.propertyOrNull("firebase.authMode")?.getString() ?: "mock",
        )
    }

    single {
        NotificationsConfig(
            nearbyRadiusKm = config.propertyOrNull("notifications.nearbyRadiusKm")
                ?.getString()?.toDoubleOrNull() ?: 50.0,
        )
    }

    single<JwtService> {
        val c = get<AuthConfig>()
        JwtService(secret = c.jwtSecret, issuer = c.jwtIssuer, audience = c.jwtAudience)
    }

    single<TokenVerifier> {
        val c = get<AuthConfig>()
        val log = LoggerFactory.getLogger("BackendModule")
        when (c.authMode.lowercase()) {
            "firebase" -> {
                // Fail-hard a propósito: si la credencial falta o es inválida el
                // constructor lanza y el backend NO arranca. Antes se caía a
                // MockTokenVerifier con un log.warn, lo que dejaba el servidor
                // aceptando identidades arbitrarias sin que nadie se enterara.
                FirebaseTokenVerifier(
                    serviceAccountPath = serviceAccountPath(config, localProps),
                    serviceAccountJson = serviceAccountJson(config, localProps),
                )
            }
            else -> {
                log.warn(
                    "Auth en modo MOCK: los tokens NO se verifican contra Google y cualquiera " +
                        "puede autenticarse como cualquier usuario. Solo para desarrollo. " +
                        "En producción usa FIREBASE_AUTH_MODE=firebase."
                )
                MockTokenVerifier()
            }
        }
    }

    // Notificaciones push (best-effort: deshabilitado si no hay service account).
    single {
        FcmService(
            serviceAccountPath = serviceAccountPath(config, localProps),
            serviceAccountJson = serviceAccountJson(config, localProps),
        )
    }

    // Tokens QR firmados (reutiliza el secreto JWT para el HMAC)
    single { QrTokenService(secret = get<AuthConfig>().jwtSecret) }

    // Repositorios
    singleOf(::UserRepository)
    singleOf(::ConvocatoryRepository)
    singleOf(::PostulationRepository)
    singleOf(::AttendanceRepository)
    singleOf(::RatingRepository)
    singleOf(::NoShowRepository)
    singleOf(::AttendanceDeclarationRepository)
    singleOf(::TeamRepository)
    singleOf(::TeamPriorityInviteRepository)
    singleOf(::TrustPointsRepository)
    singleOf(::StreakRepository)
    singleOf(::BadgeRepository)
    singleOf(::QuestRepository)
    singleOf(::CardRepository)
    singleOf(::LeagueRepository)
    singleOf(::DevToolsRepository)

    // Servicios por feature (rutas delgadas delegan aquí)
    singleOf(::AuthService)
    singleOf(::PlayerService)
    // Decide qué partidos terminados siguen apareciendo en las listas.
    single { MatchLifecycle(ratings = get(), declarations = get(), noShow = get(), rules = get()) }
    // Piezas compartidas por convocatorias, postulaciones y prioridad de equipo.
    // Existen por separado para que esos servicios no se necesiten entre sí.
    single { NearbyNotifier(users = get(), fcm = get(), nearbyRadiusKm = get<NotificationsConfig>().nearbyRadiusKm) }
    single<PinBroadcaster> { MapPinBroadcaster() }
    single { PostulationCreator(postulations = get(), convocatories = get(), users = get(), fcm = get(), rules = get()) }
    single {
        TeamPriorityService(
            convocatories = get(),
            invites = get(),
            postulations = get(),
            teams = get(),
            users = get(),
            fcm = get(),
            notifier = get(),
            broadcaster = get(),
            creator = get(),
            rules = get(),
        )
    }
    single<TeamPriorityHooks> { get<TeamPriorityService>() }
    // Tarjetas (capa 3c). Los cuatro services del ciclo del partido avisan por
    // CardHooks. Explícito: singleOf no resuelve el `clock` por defecto.
    single { CardService(cards = get(), badges = get(), points = get(), rules = get()) }
    single<CardHooks> { get<CardService>() }
    single {
        ConvocatoryService(
            repository = get(),
            postulations = get(),
            users = get(),
            fcm = get(),
            nearbyRadiusKm = get<NotificationsConfig>().nearbyRadiusKm,
            lifecycle = get(),
            notifier = get(),
            broadcaster = get(),
            teamPriority = get(),
            rules = get(),
            cards = get(),
        )
    }
    single {
        PostulationService(
            postulations = get(),
            convocatories = get(),
            users = get(),
            fcm = get(),
            lifecycle = get(),
            teamPriority = get(),
            rules = get(),
            cards = get(),
        )
    }
    // Explícito: singleOf no resuelve el parámetro por defecto `clock`.
    single { AttendanceService(convocatories = get(), attendance = get(), qrTokens = get(), rules = get()) }
    singleOf(::RatingService)
    single { NoShowService(repository = get(), declarations = get(), lifecycle = get(), rules = get(), cards = get()) }
    single { AttendanceDeclarationService(repository = get(), rules = get(), cards = get()) }
    // Equipos. El rate-limit de invitaciones por correo vive en memoria: debe ser
    // un singleton para que el conteo sobreviva entre peticiones.
    single { TeamInviteRateLimiter() }
    single { TeamService(teams = get(), users = get(), fcm = get(), rateLimiter = get(), teamPriority = get(), rules = get()) }
    // Gamificación (capa 3a). Explícitos: singleOf no resuelve el `clock` por defecto.
    single { TrustPointsService(repo = get(), rules = get()) }
    single { GamificationNotifier(streaks = get(), users = get(), fcm = get(), rules = get()) }
    single { StreakService(streaks = get(), points = get(), notifier = get(), rules = get()) }
    // Insignias y retos (capa 3b). Explícitos por el mismo `clock`.
    single { QuestService(repo = get(), badges = get(), points = get()) }
    single { BadgeService(badges = get(), points = get(), quests = get(), notifier = get(), rules = get()) }
    single { SeasonService(points = get(), streaks = get(), trustPoints = get(), quests = get(), badges = get(), cards = get(), league = get()) }
    // Liga del barrio (capa 3d). Explícito por el mismo `clock`.
    single { LeagueService(leagues = get(), notifier = get(), rules = get()) }
    // Una vuelta del ciclo (Scheduler y /dev/gamification/run), con su mutex: singleton.
    single { GamificationCycle(trustPoints = get(), badges = get(), streaks = get(), leagues = get()) }
    // Herramientas del perfil de pruebas. Se registra siempre (es inerte), pero
    // sus rutas solo se montan con GameRules.TESTING.
    single { DevToolsService(cycle = get(), repo = get(), quests = get(), attendance = get(), rules = get()) }
}
