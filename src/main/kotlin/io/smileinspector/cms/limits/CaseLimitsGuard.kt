package io.smileinspector.cms.limits

import io.smileinspector.cms.exceptions.LimitExceededException
import io.smileinspector.cms.repository.CaseRepository
import io.smileinspector.cms.service.UserSecurityContext
import jakarta.inject.Singleton
import org.slf4j.LoggerFactory
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID

const val MAX_CASES_PER_ACCOUNT_PER_DAY = "maxCasesPerAccountPerDay"

@Singleton
open class CaseLimitsGuard(
    private val accountLimitsProvider: AccountLimitsProvider,
    private val caseRepository: CaseRepository,
    private val userSecurityContext: UserSecurityContext,
) {
    private val logger = LoggerFactory.getLogger(this::class.java)

    open suspend fun ensureCanCreateCase(accountUid: UUID) {
        if (userSecurityContext.hasRootPermission()) return

        val max = accountLimitsProvider.get(accountUid)?.maxCasesPerAccountPerDay ?: return
        val startOfDay = LocalDate.now(ZoneOffset.UTC).atStartOfDay().atOffset(ZoneOffset.UTC)
        val current = caseRepository.countCreatedSinceIncludingDeleted(accountUid, startOfDay)
        if (current >= max) {
            logger.info("Account uid: $accountUid reached $MAX_CASES_PER_ACCOUNT_PER_DAY: $current of $max")
            throw LimitExceededException(MAX_CASES_PER_ACCOUNT_PER_DAY, max, current)
        }
    }
}
