package com.eldraft.domain.usecase.auth

import com.eldraft.domain.auth.IdentitySessionCleaner
import com.eldraft.domain.repository.AuthRepository
import com.eldraft.domain.season.BadgeCelebrations

/**
 * Cierra la sesión: primero la del proveedor de identidad (Firebase), después la
 * local (token y userId del SessionStore). También vacía la cola de celebración de
 * insignias ([BadgeCelebrations]): si en este proceso entra otra cuenta, celebra
 * las suyas aunque coincidan con las que ya celebró la anterior.
 */
class LogoutUseCase(
    private val authRepository: AuthRepository,
    private val identitySession: IdentitySessionCleaner,
    private val badgeCelebrations: BadgeCelebrations,
) {
    @Throws(Exception::class)
    suspend operator fun invoke() {
        // Si cerrar la sesión del proveedor falla (sin red, error de Credential
        // Manager), la sesión local se limpia igual: dejar al usuario dentro de la
        // app porque Firebase no respondió es peor que quedar con una sesión de
        // Firebase colgada, y esa se sobrescribe en el siguiente login.
        runCatching { identitySession.clear() }
        // Antes del logout local: aunque este falle, la cola no pasa a otra cuenta.
        badgeCelebrations.reset()
        authRepository.logout()
    }
}
