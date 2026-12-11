package io.smileinspector.cms.region

import com.github.benmanes.caffeine.cache.Cache
import com.github.benmanes.caffeine.cache.Caffeine
import io.micronaut.context.annotation.Value
import io.smileinspector.cms.client.UsersApiClient
import jakarta.inject.Singleton
import java.time.Duration
import java.util.UUID

@Singleton
open class RegionRestrictedAccountsProvider(
    private val usersApiClient: UsersApiClient,
    @Value("\${region-restricted-accounts.cache-ttl-seconds:60}") cacheTtlSeconds: Long,
) {
    private val cache: Cache<Unit, Set<UUID>> = Caffeine.newBuilder()
        .expireAfterWrite(Duration.ofSeconds(cacheTtlSeconds))
        .maximumSize(1)
        .build()

    open suspend fun get(): Set<UUID> {
        cache.getIfPresent(Unit)?.let { return it }
        val accountUids = usersApiClient.getRegionRestrictedAccounts().accountUids
            ?: throw IllegalStateException("UMS returned no region restricted account uids")
        return accountUids.toSet().also { cache.put(Unit, it) }
    }

    open fun invalidateAll() {
        cache.invalidateAll()
    }
}
