package com.eldraft.data.repository

import com.eldraft.data.models.LeagueCurrent
import com.eldraft.data.remote.LeagueApi
import com.eldraft.domain.repository.LeagueRepository

class LeagueRepositoryImpl(
    private val leagueApi: LeagueApi,
) : LeagueRepository {

    override suspend fun current(): LeagueCurrent = leagueApi.current()

    override suspend fun markResultSeen(weekStart: String) = leagueApi.markResultSeen(weekStart)
}
