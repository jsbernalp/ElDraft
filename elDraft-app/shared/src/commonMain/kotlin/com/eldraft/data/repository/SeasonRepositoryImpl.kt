package com.eldraft.data.repository

import com.eldraft.data.models.Season
import com.eldraft.data.remote.SeasonApi
import com.eldraft.domain.repository.SeasonRepository

class SeasonRepositoryImpl(
    private val seasonApi: SeasonApi,
) : SeasonRepository {

    override suspend fun mySeason(): Season = seasonApi.mySeason()

    override suspend fun markCardsSeen(ids: List<String>) = seasonApi.markCardsSeen(ids)
}
