package com.eldraft.domain.usecase.postulation

import com.eldraft.data.models.ApprovalOutcome
import com.eldraft.data.models.Postulation
import com.eldraft.domain.repository.PostulationRepository

/**
 * El organizador aprueba una postulación. Devuelve la postulación actualizada y si
 * esta aprobación llenó el partido ([ApprovalOutcome.filledMatch], lo decide el backend).
 */
class ApproveApplicantUseCase(
    private val repository: PostulationRepository,
) {
    @Throws(Exception::class)
    suspend operator fun invoke(postulationId: String): ApprovalOutcome {
        require(postulationId.isNotBlank()) { "Postulación inválida" }
        return repository.approve(postulationId)
    }
}

/** El organizador rechaza una postulación. */
class RejectApplicantUseCase(
    private val repository: PostulationRepository,
) {
    @Throws(Exception::class)
    suspend operator fun invoke(postulationId: String): Postulation {
        require(postulationId.isNotBlank()) { "Postulación inválida" }
        return repository.reject(postulationId)
    }
}
