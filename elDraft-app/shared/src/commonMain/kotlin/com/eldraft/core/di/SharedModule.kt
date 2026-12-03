package com.eldraft.core.di

import com.eldraft.core.network.createHttpClient
import com.eldraft.data.remote.AttendanceApi
import com.eldraft.data.remote.AuthApi
import com.eldraft.data.remote.BadgeApi
import com.eldraft.data.remote.LeagueApi
import com.eldraft.data.remote.ConvocatoryApi
import com.eldraft.data.remote.PlayerApi
import com.eldraft.data.remote.PostulationApi
import com.eldraft.data.remote.RatingApi
import com.eldraft.data.remote.SeasonApi
import com.eldraft.data.remote.TeamApi
import com.eldraft.data.remote.DevToolsApi
import com.eldraft.data.remote.RulesApi
import com.eldraft.data.repository.DevToolsRepositoryImpl
import com.eldraft.data.repository.RulesRepositoryImpl
import com.eldraft.domain.repository.DevToolsRepository
import com.eldraft.domain.repository.RulesRepository
import com.eldraft.domain.usecase.devtools.AdvanceWeekUseCase
import com.eldraft.domain.usecase.devtools.RegisterArrivalWithoutQrUseCase
import com.eldraft.domain.usecase.devtools.RerollQuestsUseCase
import com.eldraft.domain.usecase.devtools.RunGamificationCycleUseCase
import com.eldraft.domain.usecase.rules.ObserveGameRulesUseCase
import com.eldraft.domain.usecase.rules.SyncGameRulesUseCase
import com.eldraft.data.repository.TeamPriorityRepositoryImpl
import com.eldraft.data.repository.TeamRepositoryImpl
import com.eldraft.domain.repository.TeamPriorityRepository
import com.eldraft.domain.repository.TeamRepository
import com.eldraft.domain.usecase.team.CreateTeamUseCase
import com.eldraft.domain.usecase.team.DeleteTeamUseCase
import com.eldraft.domain.usecase.team.GetMyTeamMembershipsUseCase
import com.eldraft.domain.usecase.team.GetMyTeamsUseCase
import com.eldraft.domain.usecase.team.GetTeamDetailUseCase
import com.eldraft.domain.usecase.team.GetTeamInvitationsUseCase
import com.eldraft.domain.usecase.team.GetTeamPriorityInvitesUseCase
import com.eldraft.domain.usecase.team.GetTeamSuggestionsUseCase
import com.eldraft.domain.usecase.team.InviteToTeamUseCase
import com.eldraft.domain.usecase.team.LeaveTeamUseCase
import com.eldraft.domain.usecase.team.OpenConvocatoryToPublicUseCase
import com.eldraft.domain.usecase.team.RemoveTeamMemberUseCase
import com.eldraft.domain.usecase.team.RenameTeamUseCase
import com.eldraft.domain.usecase.team.RespondTeamInvitationUseCase
import com.eldraft.domain.usecase.team.RespondTeamPriorityUseCase
import com.eldraft.data.repository.AttendanceRepositoryImpl
import com.eldraft.data.repository.AuthRepositoryImpl
import com.eldraft.data.repository.BadgeRepositoryImpl
import com.eldraft.data.repository.LeagueRepositoryImpl
import com.eldraft.data.repository.ConvocatoryRepositoryImpl
import com.eldraft.data.repository.PostulationRepositoryImpl
import com.eldraft.data.repository.ProfileRepositoryImpl
import com.eldraft.data.repository.RatingRepositoryImpl
import com.eldraft.data.repository.SeasonRepositoryImpl
import com.eldraft.domain.repository.AttendanceRepository
import com.eldraft.domain.repository.AuthRepository
import com.eldraft.domain.repository.BadgeRepository
import com.eldraft.domain.repository.LeagueRepository
import com.eldraft.domain.repository.ConvocatoryRepository
import com.eldraft.domain.repository.PostulationRepository
import com.eldraft.domain.repository.ProfileRepository
import com.eldraft.domain.repository.RatingRepository
import com.eldraft.domain.repository.SeasonRepository
import com.eldraft.domain.usecase.auth.GetMyAccountUseCase
import com.eldraft.domain.usecase.auth.DeleteAccountUseCase
import com.eldraft.domain.usecase.auth.LogoutUseCase
import com.eldraft.domain.usecase.auth.RegisterFcmTokenUseCase
import com.eldraft.domain.usecase.auth.ReportLocationUseCase
import com.eldraft.domain.usecase.auth.SignInWithEmailUseCase
import com.eldraft.domain.usecase.auth.SignInWithGoogleUseCase
import com.eldraft.domain.usecase.auth.UpdateAccountUseCase
import com.eldraft.domain.usecase.convocatory.CancelConvocatoryUseCase
import com.eldraft.domain.usecase.convocatory.CreateConvocatoryUseCase
import com.eldraft.domain.usecase.convocatory.ObserveMapEventsUseCase
import com.eldraft.domain.usecase.attendance.DeclareAttendanceUseCase
import com.eldraft.domain.usecase.attendance.GenerateAttendanceQrUseCase
import com.eldraft.domain.usecase.attendance.GetAttendanceListUseCase
import com.eldraft.domain.usecase.attendance.GetMatchSummaryUseCase
import com.eldraft.domain.usecase.attendance.GetNoShowStatusUseCase
import com.eldraft.domain.usecase.attendance.ReportOrganizerNoShowUseCase
import com.eldraft.domain.usecase.attendance.ScanAttendanceUseCase
import com.eldraft.domain.usecase.rating.GetTeammatesToRateUseCase
import com.eldraft.domain.usecase.rating.SubmitRatingUseCase
import com.eldraft.domain.usecase.postulation.ApplyToConvocatoryUseCase
import com.eldraft.domain.usecase.postulation.ApproveApplicantUseCase
import com.eldraft.domain.usecase.postulation.GetApplicantsUseCase
import com.eldraft.domain.usecase.postulation.GetMyPostulationsUseCase
import com.eldraft.domain.usecase.postulation.RejectApplicantUseCase
import com.eldraft.domain.usecase.postulation.WithdrawPostulationUseCase
import com.eldraft.domain.usecase.profile.SaveProfileUseCase
import com.eldraft.domain.season.BadgeCelebrations
import com.eldraft.domain.usecase.season.GetBadgesUseCase
import com.eldraft.domain.usecase.season.GetCurrentLeagueUseCase
import com.eldraft.domain.usecase.season.GetMatchCelebrationUseCase
import com.eldraft.domain.usecase.season.GetSeasonUseCase
import com.eldraft.domain.usecase.season.MarkBadgesSeenUseCase
import com.eldraft.domain.usecase.season.MarkCardsSeenUseCase
import com.eldraft.domain.usecase.season.MarkLeagueResultSeenUseCase
import org.koin.core.module.dsl.bind
import org.koin.core.module.dsl.factoryOf
import org.koin.core.module.dsl.singleOf
import org.koin.dsl.module

/**
 * Módulo Koin común (KMP). Provee la capa de red y las APIs por feature.
 *
 * Requiere que la plataforma provea:
 *  - [com.eldraft.core.config.ApiConfig]
 *  - [com.eldraft.core.network.AuthTokenProvider]
 */
val sharedModule = module {
    // Cliente HTTP único, compartido por todas las APIs
    single { createHttpClient() }

    // APIs por feature (autowiring: client + ApiConfig + AuthTokenProvider)
    singleOf(::AuthApi)
    singleOf(::PlayerApi)
    singleOf(::ConvocatoryApi)
    singleOf(::PostulationApi)
    singleOf(::AttendanceApi)
    singleOf(::RatingApi)
    singleOf(::TeamApi)
    singleOf(::SeasonApi)
    singleOf(::BadgeApi)
    singleOf(::LeagueApi)
    singleOf(::RulesApi)
    singleOf(::DevToolsApi)

    // Repositorios (interfaz de dominio ← implementación de data)
    singleOf(::AuthRepositoryImpl) { bind<AuthRepository>() }
    singleOf(::ProfileRepositoryImpl) { bind<ProfileRepository>() }
    singleOf(::ConvocatoryRepositoryImpl) { bind<ConvocatoryRepository>() }
    singleOf(::PostulationRepositoryImpl) { bind<PostulationRepository>() }
    singleOf(::AttendanceRepositoryImpl) { bind<AttendanceRepository>() }
    singleOf(::RatingRepositoryImpl) { bind<RatingRepository>() }
    singleOf(::TeamRepositoryImpl) { bind<TeamRepository>() }
    singleOf(::TeamPriorityRepositoryImpl) { bind<TeamPriorityRepository>() }
    singleOf(::SeasonRepositoryImpl) { bind<SeasonRepository>() }
    singleOf(::BadgeRepositoryImpl) { bind<BadgeRepository>() }
    singleOf(::LeagueRepositoryImpl) { bind<LeagueRepository>() }
    singleOf(::RulesRepositoryImpl) { bind<RulesRepository>() }
    singleOf(::DevToolsRepositoryImpl) { bind<DevToolsRepository>() }

    // Casos de uso (orquestación de negocio). Requiere GoogleSignInProvider /
    // EmailAuthProvider provistos por la plataforma.
    factoryOf(::SignInWithGoogleUseCase)
    factoryOf(::SignInWithEmailUseCase)
    factoryOf(::RegisterFcmTokenUseCase)
    factoryOf(::ReportLocationUseCase)
    factoryOf(::GetMyAccountUseCase)
    factoryOf(::UpdateAccountUseCase)
    factoryOf(::LogoutUseCase)
    factoryOf(::DeleteAccountUseCase)
    factoryOf(::SaveProfileUseCase)
    factoryOf(::CreateConvocatoryUseCase)
    factoryOf(::CancelConvocatoryUseCase)
    factoryOf(::ObserveMapEventsUseCase)
    factoryOf(::ApplyToConvocatoryUseCase)
    factoryOf(::GetMyPostulationsUseCase)
    factoryOf(::GetApplicantsUseCase)
    factoryOf(::ApproveApplicantUseCase)
    factoryOf(::RejectApplicantUseCase)
    factoryOf(::WithdrawPostulationUseCase)
    factoryOf(::GenerateAttendanceQrUseCase)
    factoryOf(::ScanAttendanceUseCase)
    factoryOf(::ReportOrganizerNoShowUseCase)
    factoryOf(::GetNoShowStatusUseCase)
    factoryOf(::GetAttendanceListUseCase)
    factoryOf(::DeclareAttendanceUseCase)
    factoryOf(::GetMatchSummaryUseCase)
    factoryOf(::GetTeammatesToRateUseCase)
    factoryOf(::SubmitRatingUseCase)
    factoryOf(::GetMyTeamsUseCase)
    factoryOf(::CreateTeamUseCase)
    factoryOf(::RenameTeamUseCase)
    factoryOf(::DeleteTeamUseCase)
    factoryOf(::GetTeamDetailUseCase)
    factoryOf(::GetTeamSuggestionsUseCase)
    factoryOf(::InviteToTeamUseCase)
    factoryOf(::RemoveTeamMemberUseCase)
    factoryOf(::LeaveTeamUseCase)
    factoryOf(::GetTeamInvitationsUseCase)
    factoryOf(::RespondTeamInvitationUseCase)
    factoryOf(::GetMyTeamMembershipsUseCase)
    factoryOf(::GetTeamPriorityInvitesUseCase)
    factoryOf(::RespondTeamPriorityUseCase)
    factoryOf(::OpenConvocatoryToPublicUseCase)
    factoryOf(::GetSeasonUseCase)
    factoryOf(::GetBadgesUseCase)
    factoryOf(::MarkBadgesSeenUseCase)
    factoryOf(::MarkCardsSeenUseCase)
    factoryOf(::GetCurrentLeagueUseCase)
    factoryOf(::MarkLeagueResultSeenUseCase)
    factoryOf(::GetMatchCelebrationUseCase)

    // Reglas de tiempo del backend (perfil de producción o de pruebas). El estado
    // vive en ActiveGameRules (en memoria); estos casos de uso lo leen y escriben.
    factoryOf(::SyncGameRulesUseCase)
    factoryOf(::ObserveGameRulesUseCase)

    // Herramientas del perfil de pruebas (/api/v1/dev/…, solo backend local).
    factoryOf(::RunGamificationCycleUseCase)
    factoryOf(::AdvanceWeekUseCase)
    factoryOf(::RerollQuestsUseCase)
    factoryOf(::RegisterArrivalWithoutQrUseCase)

    // Cola de celebración de insignias: una por proceso, compartida por todas las
    // pantallas que celebran (la vacían LogoutUseCase y DeleteAccountUseCase). El
    // ámbito del aviso de "visto" es el suyo por defecto (vida de la app).
    single { BadgeCelebrations(get()) }
}
