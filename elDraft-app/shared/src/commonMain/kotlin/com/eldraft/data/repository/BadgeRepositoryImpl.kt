package com.eldraft.data.repository

import com.eldraft.data.models.Badge
import com.eldraft.data.remote.BadgeApi
import com.eldraft.domain.repository.BadgeRepository

class BadgeRepositoryImpl(
    private val badgeApi: BadgeApi,
) : BadgeRepository {

    override suspend fun myBadges(): List<Badge> = badgeApi.myBadges().badges

    override suspend fun markSeen(keys: List<String>) = badgeApi.markSeen(keys)
}
