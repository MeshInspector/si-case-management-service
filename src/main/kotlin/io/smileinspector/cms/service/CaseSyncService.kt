package io.smileinspector.cms.service

import io.micronaut.transaction.annotation.Transactional
import io.smileinspector.cms.dto.LockStateDto
import io.smileinspector.cms.projection.SyncingCaseProjection
import io.smileinspector.cms.repository.CaseRepository
import jakarta.inject.Singleton
import org.slf4j.LoggerFactory
import java.time.OffsetDateTime
import java.util.Optional
import kotlin.jvm.optionals.getOrNull

@Singleton
open class CaseSyncService(
    private val caseRepository: CaseRepository,
    private val userSecurityContext: UserSecurityContext,
    private val history: CaseHistoryService,
    private val accessControlService: AccessControlService,
) {
    private val log = LoggerFactory.getLogger(this::class.java)

    open suspend fun findSyncingByCurrentUser(): List<SyncingCaseProjection> =
        caseRepository.findSyncingStartedBy(userSecurityContext.getCurrentUserUid())

    @Transactional
    open suspend fun startSync(code: String): Optional<LockStateDto> {
        val userUid = userSecurityContext.getCurrentUserUid()
        val case = caseRepository.findOneByCode(code).getOrNull() ?: return Optional.empty()

        when {
            case.isSyncing && case.syncStartedByUid != userUid ->
                throw IllegalAccessException("Case ${case.code} is already being synced by another user")

            case.isSyncing -> {
                log.warn("Case {} is already being synced by user {}", code, case.syncStartedByUid)
                return Optional.of(accessControlService.getLockState(case))
            }
        }

        val updatedCase = case.copy(
            isSyncing = true,
            syncStartedByUid = userUid,
            syncStartedAt = OffsetDateTime.now()
        )
        
        history.logSyncStarted(case)

        val savedCase = caseRepository.update(updatedCase)
        return Optional.of(accessControlService.getLockState(savedCase).copy(isSyncedByCurrentUser = false))
    }

    @Transactional
    open suspend fun stopSync(code: String): Optional<LockStateDto> {
        val userUid = userSecurityContext.getCurrentUserUid()
        val case = caseRepository.findOneByCode(code).getOrNull() ?: return Optional.empty()
        val lockState = accessControlService.getLockState(case)

        if (!case.isSyncing) {
            log.warn("Case {} is not in sync state", code)
            return Optional.of(lockState)
        }

        if (!lockState.canSyncingBeInterrupted) {
            log.error("User {} cannot stop sync started by {}", userUid, case.syncStartedByUid)
            throw IllegalAccessException("You're not allowed to stop sync for case $code")
        }

        val updatedCase = case.copy(
            isSyncing = false,
            syncStartedByUid = null,
            syncStartedAt = null
        )

        history.logSyncCompleted(updatedCase)

        val savedCase = caseRepository.update(updatedCase)
        return Optional.of(accessControlService.getLockState(savedCase))
    }
}