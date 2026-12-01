package com.eldraft.data.repository

import com.eldraft.data.models.GameRulesDto
import com.eldraft.data.remote.RulesApi
import com.eldraft.domain.repository.RulesRepository

class RulesRepositoryImpl(
    private val rulesApi: RulesApi,
) : RulesRepository {

    override suspend fun fetchRules(): GameRulesDto = rulesApi.rules()
}
