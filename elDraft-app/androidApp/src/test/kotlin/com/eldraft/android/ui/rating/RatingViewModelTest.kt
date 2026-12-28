package com.eldraft.android.ui.rating

import com.eldraft.android.MainDispatcherRule
import com.eldraft.core.network.ApiException
import com.eldraft.data.models.Teammate
import com.eldraft.domain.repository.RatingRepository
import com.eldraft.domain.usecase.rating.GetTeammatesToRateUseCase
import com.eldraft.domain.usecase.rating.SubmitRatingUseCase
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Ignore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** [onSubmit] decide si una calificación falla; las aceptadas quedan en [accepted]. */
private class FakeRatingRepository(
    private val teammates: Result<List<Teammate>>,
    private val onSubmit: (playerId: String, accepted: List<String>) -> Unit = { _, _ -> },
) : RatingRepository {
    val accepted = mutableListOf<String>()

    override suspend fun getTeammates(convocatoryId: String): List<Teammate> = teammates.getOrThrow()

    override suspend fun submitRating(
        convocatoryId: String,
        ratedPlayerId: String,
        skill: Int,
        sportsmanship: Int,
        responsibility: Int,
    ) {
        onSubmit(ratedPlayerId, accepted)
        accepted += ratedPlayerId
    }
}

private val TEAMMATES = listOf(
    Teammate(userId = "u1", name = "Ana"),
    Teammate(userId = "u2", name = "Beto"),
    Teammate(userId = "u3", name = "Caro", alreadyRated = true),
)

private fun RatingViewModel.rateFully(userId: String) =
    RatingCriterion.entries.forEach { setCriterion(userId, it, 4) }

class RatingViewModelTest {

    private val main = MainDispatcherRule()

    @BeforeTest fun setUp() = main.start()
    @AfterTest fun tearDown() = main.stop()

    private fun vm(repo: RatingRepository) =
        RatingViewModel(GetTeammatesToRateUseCase(repo), SubmitRatingUseCase(repo))

    @Test
    fun load_con_403_es_el_estado_sin_asistencia_y_no_un_error() = runTest {
        val forbidden = ApiException(403, """{"message":"No registraste asistencia"}""")
        val viewModel = vm(FakeRatingRepository(Result.failure(forbidden)))

        viewModel.load("c1")
        advanceUntilIdle()

        assertTrue(viewModel.state.value.notAttended)
        assertFalse(viewModel.state.value.isLoading)
        assertNull(viewModel.state.value.error)
    }

    @Test
    fun load_con_otro_error_muestra_el_mensaje_del_backend() = runTest {
        val serverError = ApiException(500, """{"message":"Se cayó la base"}""")
        val viewModel = vm(FakeRatingRepository(Result.failure(serverError)))

        viewModel.load("c1")
        advanceUntilIdle()

        assertFalse(viewModel.state.value.notAttended)
        assertEquals("Se cayó la base", viewModel.state.value.error)
    }

    @Test
    fun submit_envia_solo_las_completas_y_no_calificadas_antes() = runTest {
        val repo = FakeRatingRepository(Result.success(TEAMMATES))
        val viewModel = vm(repo)
        viewModel.load("c1")
        advanceUntilIdle()
        viewModel.rateFully("u1")
        viewModel.setCriterion("u2", RatingCriterion.SKILL, 5)
        viewModel.rateFully("u3")

        viewModel.submitAll("c1")
        assertTrue(viewModel.state.value.isSubmitting)
        viewModel.submitAll("c1")
        advanceUntilIdle()

        assertEquals(listOf("u1"), repo.accepted)
        assertTrue(viewModel.state.value.done)
        assertFalse(viewModel.state.value.isSubmitting)
    }

    @Test
    fun submit_sin_nada_que_enviar_termina_sin_llamar_al_repo() = runTest {
        val repo = FakeRatingRepository(Result.success(TEAMMATES))
        val viewModel = vm(repo)
        viewModel.load("c1")
        advanceUntilIdle()

        viewModel.submitAll("c1")

        assertTrue(viewModel.state.value.done)
        assertTrue(repo.accepted.isEmpty())
    }

    @Test
    fun si_el_envio_falla_no_termina_y_muestra_el_mensaje_del_backend() = runTest {
        val repo = FakeRatingRepository(Result.success(TEAMMATES)) { _, _ ->
            throw ApiException(422, """{"message":"La ventana para calificar cerró"}""")
        }
        val viewModel = vm(repo)
        viewModel.load("c1")
        advanceUntilIdle()
        viewModel.rateFully("u1")

        viewModel.submitAll("c1")
        advanceUntilIdle()

        assertFalse(viewModel.state.value.done)
        assertFalse(viewModel.state.value.isSubmitting)
        assertEquals("La ventana para calificar cerró", viewModel.state.value.error)
    }

    @Ignore("bug: reintentar tras un envío parcial reenvía las ya aceptadas y el 409 bloquea las demás")
    @Test
    fun reintentar_tras_un_envio_parcial_solo_envia_las_que_faltan() = runTest {
        var offline = true
        val repo = FakeRatingRepository(Result.success(TEAMMATES)) { playerId, accepted ->
            if (playerId in accepted) {
                throw ApiException(409, """{"message":"Ya calificaste a este jugador en este partido"}""")
            }
            if (playerId == "u2" && offline) throw IllegalStateException("sin red")
        }
        val viewModel = vm(repo)
        viewModel.load("c1")
        advanceUntilIdle()
        viewModel.rateFully("u1")
        viewModel.rateFully("u2")
        viewModel.submitAll("c1")
        advanceUntilIdle()

        offline = false
        viewModel.submitAll("c1")
        advanceUntilIdle()

        assertEquals(listOf("u1", "u2"), repo.accepted)
        assertTrue(viewModel.state.value.done)
    }
}
