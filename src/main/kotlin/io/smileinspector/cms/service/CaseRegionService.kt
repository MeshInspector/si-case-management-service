package io.smileinspector.cms.service

import io.micronaut.context.annotation.Value
import io.smileinspector.cms.entity.Case
import io.smileinspector.cms.storage.region.AccountRegionRepository
import io.smileinspector.cms.storage.region.RegionalStorageResolver
import jakarta.inject.Singleton
import java.util.UUID

@Singleton
open class CaseRegionService(
    private val accountRegionRepository: AccountRegionRepository,
    private val regionalStorageResolver: RegionalStorageResolver,
    @Value("\${regional-storage.default-region:us-east-1}") private val defaultRegion: String,
) {
    open suspend fun regionForNewCase(accountUid: UUID, requestedRegion: String?, parentCase: Case? = null): String {
        if (parentCase != null) {
            regionalStorageResolver.regionOf(parentCase)?.let { return it }
        }

        if (requestedRegion == null) {
            return accountRegionRepository.findAccountRegion(accountUid)?.defaultRegion ?: defaultRegion
        }
        checkRegionAvailable(accountUid, requestedRegion)
        return requestedRegion
    }

    open suspend fun checkRegionAvailable(accountUid: UUID, requestedRegion: String) {
        val accountRegion = accountRegionRepository.findAccountRegion(accountUid)
        val accountDefaultRegion = accountRegion?.defaultRegion ?: defaultRegion
        val availableRegions = accountRegionRepository.findPublicRegions() +
            accountRegion?.hiddenRegions.orEmpty() + accountDefaultRegion
        val enabledRegions = accountRegion?.enabledRegions.orEmpty() + accountDefaultRegion
        require(requestedRegion in availableRegions && requestedRegion in enabledRegions) {
            "Region '$requestedRegion' is not available for account $accountUid"
        }
    }
}
