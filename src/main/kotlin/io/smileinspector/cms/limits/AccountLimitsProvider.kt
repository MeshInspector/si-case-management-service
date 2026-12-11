package io.smileinspector.cms.limits

import com.github.benmanes.caffeine.cache.Cache
import com.github.benmanes.caffeine.cache.Caffeine
import io.micronaut.context.annotation.Value
import io.smileinspector.cms.client.UsersApiClient
import io.smileinspector.cms.client.dto.AccountLimitsDto
import jakarta.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import org.slf4j.LoggerFactory
import java.time.Duration
import java.util.UUID

@Singleton
open class AccountLimitsProvider(
    private val usersApiClient: UsersApiClient,
    @Value("\${account-limits.cache-ttl-seconds:120}") cacheTtlSeconds: Long,
    @Value("\${account-limits.unavailable-ttl-seconds:30}") unavailableTtlSeconds: Long,
    @Value("\${account-limits.fetch-timeout-ms:2000}") private val fetchTimeoutMs: Long,
) {
    private val logger = LoggerFactory.getLogger(this::class.java)

    private val cache: Cache<UUID, AccountLimitsDto> = Caffeine.newBuilder()
        .expireAfterWrite(Duration.ofSeconds(cacheTtlSeconds))
        .maximumSize(10_000)
        .build()

    private val unavailable: Cache<UUID, Boolean> = Caffeine.newBuilder()
        .expireAfterWrite(Duration.ofSeconds(unavailableTtlSeconds))
        .maximumSize(10_000)
        .build()

    open suspend fun get(accountUid: UUID): AccountLimitsDto? {
        cache.getIfPresent(accountUid)?.let { return it }
        if (unavailable.getIfPresent(accountUid) != null) return null

        return try {
            withTimeout(fetchTimeoutMs) { usersApiClient.fetchAccountLimits(accountUid) }
                .also { cache.put(accountUid, it) }
        } catch (e: Exception) {
            if (e is CancellationException && e !is TimeoutCancellationException) throw e
            logger.warn("Account limits unavailable for account uid: {}", accountUid, e)
            unavailable.put(accountUid, true)
            null
        }
    }

    open fun invalidateAll() {
        cache.invalidateAll()
        unavailable.invalidateAll()
    }
}
