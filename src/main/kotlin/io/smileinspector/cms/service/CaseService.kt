package io.smileinspector.cms.service

import io.micronaut.context.annotation.Value
import io.micronaut.data.model.Page
import io.micronaut.data.model.Pageable
import io.micronaut.http.client.exceptions.HttpClientResponseException
import io.micronaut.transaction.annotation.Transactional
import io.smileinspector.cms.auth.permission.Permission
import io.smileinspector.cms.client.BillingApiClient
import io.smileinspector.cms.client.UsersApiClient
import io.smileinspector.cms.client.dto.GroupDto
import io.smileinspector.cms.client.dto.GroupUidsRequestDto
import io.smileinspector.cms.client.dto.PerformOperationRequestDto
import io.smileinspector.cms.client.dto.PerformOperationResponseDto
import io.smileinspector.cms.client.dto.UserDto
import io.smileinspector.cms.client.dto.UserUidsRequestDto
import io.smileinspector.cms.dto.CaseAccessSubjectDto
import io.smileinspector.cms.dto.CaseDto
import io.smileinspector.cms.dto.CaseLinkDto
import io.smileinspector.cms.dto.CaseGroupAccessDto
import io.smileinspector.cms.dto.CaseLinkRelation
import io.smileinspector.cms.dto.CaseUserAccessDto
import io.smileinspector.cms.dto.LockStateDto
import io.smileinspector.cms.entity.Case
import io.smileinspector.cms.entity.CaseAccess
import io.smileinspector.cms.entity.CaseLink
import io.smileinspector.cms.entity.CaseLinkType
import io.smileinspector.cms.entity.CaseTag
import io.smileinspector.cms.event.DomainEventPublisher
import io.smileinspector.cms.exceptions.BillingOperationException
import io.smileinspector.cms.exceptions.CaseLockedException
import io.smileinspector.cms.exceptions.ObjectNotFoundException
import io.smileinspector.cms.helper.CaseCodeGeneratorHelper
import io.smileinspector.cms.limits.CaseLimitsGuard
import io.smileinspector.cms.repository.CaseAccessRepository
import io.smileinspector.cms.repository.CaseLinkRepository
import io.smileinspector.cms.repository.CaseRepository
import jakarta.inject.Singleton
import org.slf4j.LoggerFactory
import java.time.OffsetDateTime
import java.util.Optional
import java.util.UUID
import kotlin.jvm.optionals.getOrNull

@Singleton
open class CaseService(
    private val caseRepository: CaseRepository,
    private val userSecurityContext: UserSecurityContext,
    private val accessControlService: AccessControlService,
    private val history: CaseHistoryService,
    private val billingApiClient: BillingApiClient,
    private val usersApiClient: UsersApiClient,
    private val caseAccessRepository: CaseAccessRepository,
    private val caseLinkRepository: CaseLinkRepository,
    private val domainEvents: DomainEventPublisher,
    private val caseTagService: CaseTagService,
    private val caseRegionService: CaseRegionService,
    private val caseLimitsGuard: CaseLimitsGuard,
    @Value("\${billing.refinement.charge-threshold:2}") private val refinementChargeThreshold: Int,
) {
    private val logger = LoggerFactory.getLogger(this::class.java)

    private fun normalizeCaseType(caseType: String?): String =
        caseType?.takeIf { it.isNotBlank() } ?: DEFAULT_CASE_TYPE

    open suspend fun findOneByCode(code: String): Optional<Case> {
        val case = caseRepository.findOneByCode(code).getOrNull() ?: return Optional.empty()

        if (!accessControlService.canViewCase(case)) {
            logger.warn("User attempted to view a case they do not have permission to access. Case code: ${case.code}")
            throw IllegalAccessException("Insufficient permissions to view case ${case.code}")
        }

        return Optional.of(case)
    }

    open suspend fun findAll(pageable: Pageable, accountUids: List<UUID>?, filter: CaseListFilter): Page<Case> {
        val normalizedFilter = filter.copy(searchTerm = filter.searchTerm?.trim()?.takeIf { it.isNotEmpty() })

        return if (userSecurityContext.hasRootPermission()) {
            findAllForRootAdmin(accountUids, normalizedFilter, pageable)
        } else {
            findAllForUsers(normalizedFilter, pageable)
        }
    }

    private suspend fun findAllForUsers(filter: CaseListFilter, pageable: Pageable): Page<Case> {
        val curAccountSingletonList = listOf(userSecurityContext.getAccountUid())
        return if (caseVisibilityRestricted()) {
            val assignedGroupUids = currentUserGroupUids()

            caseRepository.searchAccessibleCases(
                curAccountSingletonList,
                assignedGroupUids.ifEmpty { listOf(NO_GROUP_UID) },
                userSecurityContext.getCurrentUserUid(),
                filter.searchTerm,
                filter.caseType,
                filter.caseName,
                filter.externalId,
                filter.createdFrom,
                filter.createdTo,
                pageable
            )
        } else {
            searchByAccountUids(curAccountSingletonList, filter, pageable)
        }
    }

    private fun caseVisibilityRestricted(): Boolean = !userSecurityContext.hasPermission(Permission.VIEW_ALL_ACCOUNT_CASES)

    private suspend fun findAllForRootAdmin(accountUids: List<UUID>?, filter: CaseListFilter, pageable: Pageable): Page<Case> {
        val restrictedAccountUids = accessControlService.restrictedAccountUidsForCurrentUser()
        if (accountUids.isNullOrEmpty()) {
            return caseRepository.searchAll(
                restrictedAccountUids.toList().ifEmpty { listOf(NO_ACCOUNT_UID) },
                filter.searchTerm,
                filter.caseType,
                filter.caseName,
                filter.externalId,
                filter.createdFrom,
                filter.createdTo,
                pageable
            )
        }
        val accessibleAccountUids = accountUids - restrictedAccountUids
        if (accessibleAccountUids.isEmpty()) {
            return Page.of(emptyList(), pageable, 0L)
        }
        return searchByAccountUids(accessibleAccountUids, filter, pageable)
    }

    private suspend fun searchByAccountUids(accountUids: List<UUID>, filter: CaseListFilter, pageable: Pageable): Page<Case> =
        caseRepository.searchByAccountUids(
            accountUids,
            filter.searchTerm,
            filter.caseType,
            filter.caseName,
            filter.externalId,
            filter.createdFrom,
            filter.createdTo,
            pageable
        )

    @Transactional
    open suspend fun create(dto: CaseDto): Case {
        val requestedLinks = getRequestedLinkedCases(dto.linkedCases)
        val refinementParent = requestedLinks
            .firstOrNull { (link, _) -> link.linkType == CaseLinkRelation.REFINED_CASE } // We allow only links to a refined case while creating the case
            ?.second

        val accountUid = refinementParent?.accountUid ?: dto.accountUid ?: userSecurityContext.getAccountUid()

        if (!accessControlService.canCreateCaseForAccount(accountUid)) {
            logger.warn("User attempted to create a case for an account they do not have permission to access. Account uid: $accountUid")
            throw IllegalAccessException("Insufficient permissions to create case for specified account $accountUid")
        }

        caseLimitsGuard.ensureCanCreateCase(accountUid)

        requestedLinks.forEach { (_, linkedCase) ->
            if (linkedCase.accountUid != accountUid) {
                throw IllegalArgumentException("Case ${linkedCase.code} belongs to another account and cannot be linked")
            }
        }

        val requestedRegion = dto.tags.firstOrNull { it.name == CaseTag.REGION }?.value
        val region = caseRegionService.regionForNewCase(accountUid, requestedRegion, refinementParent)

        val code = generateCaseCode()

        val newCase = if (refinementParent != null) {
            Case(
                code = code,
                doctorFirstName = dto.doctorFirstName,
                doctorLastName = dto.doctorLastName,
                patientFirstName = refinementParent.patientFirstName,
                patientLastName = refinementParent.patientLastName,
                externalId = dto.externalId,
                description = dto.description,
                caseName = refinementParent.caseName,
                caseType = refinementParent.caseType,
                accountUid = accountUid,
                createdByUid = userSecurityContext.getCurrentUserUid(),
            )
        } else {
            Case(
                code = code,
                doctorFirstName = dto.doctorFirstName,
                doctorLastName = dto.doctorLastName,
                patientFirstName = dto.patientFirstName,
                patientLastName = dto.patientLastName,
                externalId = dto.externalId,
                description = dto.description,
                caseName = dto.caseName,
                caseType = normalizeCaseType(dto.caseType),
                accountUid = accountUid,
                createdByUid = userSecurityContext.getCurrentUserUid(),
            )
        }

        val savedCase = caseRepository.save(newCase)

        val creatorUid = userSecurityContext.getCurrentUserUid()
        caseAccessRepository.saveAll(
            listOf(CaseAccess(caseId = savedCase.id, userUid = creatorUid, createdByUserUid = creatorUid)) +
                currentUserGroupUids().map { groupUid ->
                    CaseAccess(caseId = savedCase.id, groupUid = groupUid, createdByUserUid = creatorUid)
                }
        )

        if (requestedLinks.isNotEmpty()) {
            caseLinkRepository.saveAll(
                requestedLinks.map { (link, linkedCase) ->
                    CaseLink.of(savedCase.id, linkedCase.id, link.linkType, creatorUid)
                }
            )
        }

        caseTagService.createTags(savedCase, dto.tags, region)

        history.logCaseCreated(savedCase)
        domainEvents.caseCreated(savedCase)
        return savedCase
    }

    private suspend fun getRequestedLinkedCases(linkedCases: List<CaseLinkDto>?): List<Pair<CaseLinkDto, Case>> {
        val links = linkedCases.orEmpty().distinctBy { it.linkType to it.caseCode }
        if (links.isEmpty()) {
            return emptyList()
        }

        if (links.count { it.linkType == CaseLinkRelation.REFINED_CASE } > 1) {
            throw IllegalArgumentException("A case cannot refine more than one other case")
        }

        val linkedCasesByCode = caseRepository.findByCodeIn(links.map { it.caseCode }).associateBy { it.code }
        val requestedLinks = links.map { link ->
            link to (linkedCasesByCode[link.caseCode]
                ?: throw ObjectNotFoundException("Linked case with code ${link.caseCode} not found"))
        }

        val requestedCases = requestedLinks.map { (_, linkedCase) -> linkedCase }

        val viewableCaseIds = accessControlService.viewableCaseIds(requestedCases)
        requestedCases.firstOrNull { it.id !in viewableCaseIds }?.let { inaccessibleCase ->
            logger.warn("User attempted to link a case they do not have permission to access. Case code: ${inaccessibleCase.code}")
            throw IllegalAccessException("Insufficient permissions to link case ${inaccessibleCase.code}")
        }

        val casesBecomingRefinements = requestedLinks
            .filter { (link, _) -> link.linkType == CaseLinkRelation.REFINEMENT }
            .map { (_, linkedCase) -> linkedCase }
        if (casesBecomingRefinements.isNotEmpty()) {
            val caseIdsWithRefinementParent = caseLinkRepository
                .findByFromCaseIdInAndLinkType(casesBecomingRefinements.map { it.id }, CaseLinkType.REFINEMENT)
                .map { it.fromCaseId }
                .toSet()

            casesBecomingRefinements.firstOrNull { it.id in caseIdsWithRefinementParent }?.let { linkedCase ->
                throw IllegalArgumentException("Case ${linkedCase.code} is already a refinement of another case")
            }
        }

        return requestedLinks
    }

    @Transactional
    open suspend fun grantAccess(code: String, userUid: UUID?, groupUids: List<UUID>) {
        val case = findManageableCase(code)
        val granterUid = userSecurityContext.getCurrentUserUid()

        if (userUid != null && !caseAccessRepository.existsByCaseIdAndUserUid(case.id, userUid)) {
            caseAccessRepository.save(
                CaseAccess(caseId = case.id, userUid = userUid, createdByUserUid = granterUid)
            )
        }

        groupUids.distinct().forEach { groupUid ->
            if (!caseAccessRepository.existsByCaseIdAndGroupUid(case.id, groupUid)) {
                caseAccessRepository.save(
                    CaseAccess(caseId = case.id, groupUid = groupUid, createdByUserUid = granterUid)
                )
            }
        }
    }

    @Transactional
    open suspend fun revokeAccess(code: String, userUid: UUID?, groupUids: List<UUID>) {
        val case = findManageableCase(code)

        if (userUid == userSecurityContext.getCurrentUserUid()) {
            throw IllegalArgumentException("You cannot revoke your own access to case $code")
        }

        if (userUid != null) {
            caseAccessRepository.deleteByCaseIdAndUserUid(case.id, userUid)
        }
        val distinctGroupUids = groupUids.distinct()
        if (distinctGroupUids.isNotEmpty()) {
            caseAccessRepository.deleteByCaseIdAndGroupUidIn(case.id, distinctGroupUids)
        }
    }

    open suspend fun listAccess(code: String): List<CaseAccessSubjectDto> {
        val case = findViewableCase(code)
        val caseAccessRows = caseAccessRepository.findByCaseIdOrderByCreatedAt(case.id)
        if (caseAccessRows.isEmpty()) return emptyList()

        val usersByUid = groupUsersByUid(caseAccessRows)
        val groupsByUid = groupGroupsByUid(caseAccessRows)

        return caseAccessRows.map { row ->
            if (row.groupUid != null) {
                val group = groupsByUid[row.groupUid]
                CaseGroupAccessDto(
                    groupUid = row.groupUid,
                    groupName = group?.name,
                    createdByUserUid = row.createdByUserUid,
                    createdAt = row.createdAt,
                )
            } else {
                val user = usersByUid[row.userUid]
                CaseUserAccessDto(
                    userUid = requireNotNull(row.userUid) { "case_access row ${row.id} has neither user_uid nor group_uid" },
                    firstName = user?.firstName,
                    lastName = user?.lastName,
                    email = user?.email,
                    createdByUserUid = row.createdByUserUid,
                    createdAt = row.createdAt,
                )
            }
        }
    }

    private suspend fun groupGroupsByUid(caseAccessRows: List<CaseAccess>): Map<UUID, GroupDto> {
        val groupUids = caseAccessRows.mapNotNull { it.groupUid }.distinct()
        val groupsByUid = if (groupUids.isEmpty()) {
            emptyMap()
        } else {
            usersApiClient.getGroupsByUids(GroupUidsRequestDto(groupUids))
                .items
                .mapNotNull { group -> group.uid?.let { uid -> uid to group } }
                .toMap()
        }
        return groupsByUid
    }

    private suspend fun groupUsersByUid(caseAccessRows: List<CaseAccess>): Map<UUID, UserDto> {
        val userUids = caseAccessRows.mapNotNull { it.userUid }.distinct()
        val usersByUid = if (userUids.isEmpty()) {
            emptyMap()
        } else {
            usersApiClient.getUsersByUids(UserUidsRequestDto(userUids)).items.associateBy { it.uid }
        }
        return usersByUid
    }

    private suspend fun currentUserGroupUids(): List<UUID> =
        usersApiClient.getCurrentUserGroups().assignedGroups.mapNotNull { it.uid }

    private suspend fun findManageableCase(code: String): Case {
        val case = findEditableCase(code)
        if (!accessControlService.canManageCaseAccess(case)) {
            logger.warn("User attempted to manage access for a case they do not own. Case code: ${case.code}")
            throw IllegalAccessException("Insufficient permissions to manage access for case ${case.code}")
        }
        return case
    }

    private suspend fun findViewableCase(code: String): Case {
        val case = caseRepository.findOneByCode(code).orElseThrow {
            ObjectNotFoundException("Case with code $code not found")
        }
        if (!accessControlService.canViewCase(case)) {
            logger.warn("User attempted to view access for a case they do not have permission to access. Case code: ${case.code}")
            throw IllegalAccessException("Insufficient permissions to view case ${case.code}")
        }
        return case
    }

    private suspend fun findEditableCase(code: String): Case {
        val case = caseRepository.findOneByCode(code).orElseThrow {
            ObjectNotFoundException("Case with code $code not found")
        }
        if (!accessControlService.canEditCase(case)) {
            logger.warn("User attempted to manage access for a case they do not have permission to access. Case code: ${case.code}")
            throw IllegalAccessException("Insufficient permissions to manage access for case ${case.code}")
        }
        return case
    }

    suspend fun generateCaseCode(): String {
        var code: String
        do {
            code = CaseCodeGeneratorHelper.next()
        } while (caseRepository.existsByCodeIncludingDeleted(code))
        return code
    }

    @Transactional
    open suspend fun update(code: String, dto: CaseDto): Optional<Case> {
        val maybeCase = caseRepository.findOneByCode(code)

        if (maybeCase.isPresent) {
            val case = maybeCase.get()

            if (!accessControlService.canEditCase(case)) {
                logger.warn("User attempted to edit a case they do not have permission to access. Case code: ${case.code}")
                throw IllegalAccessException("Insufficient permissions to edit case ${case.code}")
            }

            val lockState = getLockState(code)
                .orElse(LockStateDto(caseCode = code))

            if (!lockState.canBeModified) {
                throw CaseLockedException(code, "Case ${case.code} is locked by another user")
            }

            val changes = mutableMapOf<String, Any?>()
            if (case.doctorFirstName != dto.doctorFirstName) changes["doctorFirstName"] = dto.doctorFirstName
            if (case.doctorLastName != dto.doctorLastName) changes["doctorLastName"] = dto.doctorLastName
            if (case.patientFirstName != dto.patientFirstName) changes["patientFirstName"] = dto.patientFirstName
            if (case.patientLastName != dto.patientLastName) changes["patientLastName"] = dto.patientLastName
            if (case.externalId != dto.externalId) changes["externalId"] = dto.externalId
            if (case.description != dto.description) changes["description"] = dto.description
            if (case.caseName != dto.caseName) changes["caseName"] = dto.caseName
            val normalizedCaseType = normalizeCaseType(dto.caseType)
            if (case.caseType != normalizedCaseType) changes["caseType"] = normalizedCaseType

            if (changes.isNotEmpty()) {
                history.logCaseUpdated(case, changes)

                case.doctorFirstName = dto.doctorFirstName
                case.doctorLastName = dto.doctorLastName
                case.patientFirstName = dto.patientFirstName
                case.patientLastName = dto.patientLastName
                case.externalId = dto.externalId
                case.description = dto.description
                case.caseName = dto.caseName
                case.caseType = normalizedCaseType

                caseRepository.update(case.copy(updatedAt = OffsetDateTime.now()))
            }
        }

        return maybeCase
    }

    @Transactional
    open suspend fun delete(code: String): Optional<Case> {
        val maybeCase = caseRepository.findOneByCode(code)
        if (maybeCase.isPresent) {
            val case = maybeCase.get()

            if (!accessControlService.canEditCase(case)) {
                logger.warn("User attempted to delete a case they do not have permission to access. Case code: ${case.code}")
                throw IllegalAccessException("Insufficient permissions to delete case ${case.code}")
            }

            val lockState = getLockState(code)
                .orElse(LockStateDto(caseCode = code))
            if (!lockState.canBeModified) {
                throw CaseLockedException(code, "Case ${case.code} is locked by another user")
            }

            caseRepository.markDeleted(case.id, OffsetDateTime.now())
            history.logCaseDeleted(case)
        }
        return maybeCase
    }

    @Transactional
    open suspend fun getLockState(code: String): Optional<LockStateDto> {
        val case = caseRepository.findOneByCode(code).orElse(null) ?: return Optional.empty()
        return Optional.of(accessControlService.getLockState(case))
    }

    @Transactional
    open suspend fun lockCase(code: String): Optional<LockStateDto> {
        val case = caseRepository.findOneByCode(code).orElse(null) ?: return Optional.empty()
        if (!accessControlService.canLockCase(case)) {
            logger.warn("User attempted to lock a case they do not have permission to access. Case code: ${case.code}")
            throw IllegalAccessException("Insufficient permissions to lock/unlock case ${case.code}")
        }

        val userUid = userSecurityContext.getCurrentUserUid()
        val isRootAdmin = userSecurityContext.hasRootPermission()

        when {
            case.isSyncing && case.syncStartedByUid != userUid && !isRootAdmin ->
                throw CaseLockedException(case.code, "Case ${case.code} is being synchronized by another user")

            case.isLocked && case.lockedByUid == userUid ->
                return Optional.of(accessControlService.getLockState(case).copy(isAlreadyLockedByCurrentUser = true))

            case.isLocked ->
                throw CaseLockedException(case.code, "Case ${case.code} is locked by another user")
        }
        val now = OffsetDateTime.now()
        val updatedCase = case.copy(
            isLocked = true,
            lockedAt = now,
            lockedByUid = userUid,
            updatedAt = now
        )
        history.logCaseLock(case)
        caseRepository.update(updatedCase)
        domainEvents.caseLocked(updatedCase, userUid)
        return Optional.of(accessControlService.getLockState(updatedCase).copy(isAlreadyLockedByCurrentUser = false))
    }

    @Transactional
    open suspend fun exportCase(code: String, caseTypes: List<String>): Pair<Case, List<Pair<String, PerformOperationResponseDto>>> {
        val case = caseRepository.findOneByCode(code).orElseThrow {
            ObjectNotFoundException("Case with code $code not found")
        }

        if (!accessControlService.canEditCase(case)) {
            logger.warn("User attempted to export a case they do not have permission to access. Case code: ${case.code}")
            throw IllegalAccessException("Insufficient permissions to export case ${case.code}")
        }

        val lockState = accessControlService.getLockState(case)
        if (!lockState.canBeModified) {
            throw CaseLockedException(code, "Case ${case.code} is locked by another user")
        }

        val updatedCase = caseRepository.update(
            case.copy(isChargeable = resolveChargeable(case), updatedAt = OffsetDateTime.now())
        )

        val alreadyExportedCaseTypes = history.getAlreadyExportedCaseTypes(updatedCase.code)

        val billingResponses = caseTypes.mapNotNull { caseType ->
            history.logCaseExported(updatedCase, caseType)

            if (caseType in alreadyExportedCaseTypes) {
                logger.info("Skipping billing for already exported caseType '$caseType' for case ${updatedCase.code}")
                return@mapNotNull null
            }

            if (!updatedCase.isChargeable) {
                logger.info("Skipping billing for refinement ${updatedCase.code}: fewer than $refinementChargeThreshold other refinements of the same case have been exported")
                return@mapNotNull null
            }

            val response = try {
                billingApiClient.performOperation(
                    userSecurityContext.getBearerToken(),
                    PerformOperationRequestDto(
                        operationCode = "caseExport:$caseType",
                        idempotencyKey = "caseExport:${updatedCase.code}:${UUID.randomUUID()}",
                        sourceReference = updatedCase.code,
                    )
                )
            } catch (e: HttpClientResponseException) {
                // TODO: Implement reverse operation for the performed billing operations (rollback). See billing API for the detaiils
                logger.error(
                    "Billing API returned ${e.status.code} for case ${updatedCase.code} (caseType=$caseType): ${e.message}",
                    e,
                )
                throw BillingOperationException(
                    upstreamStatus = e.status,
                    message = "Billing operation failed for case ${updatedCase.code}: ${e.message}",
                    cause = e,
                )
            }
            caseType to response
        }
        return updatedCase to billingResponses
    }

    private suspend fun resolveChargeable(case: Case): Boolean {
        val refinementParentId = caseLinkRepository
            .findByFromCaseIdAndLinkType(case.id, CaseLinkType.REFINEMENT)
            .firstOrNull()
            ?.toCaseId
            ?: return true

        val otherExportedRefinementsCount = caseLinkRepository.countExportedSiblings(
            parentCaseId = refinementParentId,
            excludedCaseId = case.id,
            linkType = CaseLinkType.REFINEMENT,
        )

        return otherExportedRefinementsCount >= refinementChargeThreshold
    }

    @Transactional
    open suspend fun setChargeable(code: String, isChargeable: Boolean): Case {
        if (!userSecurityContext.hasRootPermission()) {
            logger.warn("Non-root user attempted to change the chargeable flag of case $code")
            throw IllegalAccessException("Insufficient permissions to change the chargeable flag of case $code")
        }

        val case = caseRepository.findOneByCode(code).orElseThrow {
            ObjectNotFoundException("Case with code $code not found")
        }

        if (case.isChargeable == isChargeable) return case

        history.logCaseUpdatedInternal(case, mutableMapOf("isChargeable" to isChargeable))
        val updatedCase = caseRepository.update(case.copy(isChargeable = isChargeable, updatedAt = OffsetDateTime.now()))
        logger.info("Case ${case.code} was marked as ${if (isChargeable) "chargeable" else "non-chargeable"}")
        return updatedCase
    }

    @Transactional
    open suspend fun resetExports(code: String): Int {
        val case = caseRepository.findOneByCode(code).orElseThrow {
            ObjectNotFoundException("Case with code $code not found")
        }
        val resetCount = history.resetExportedCaseHistory(case.code)
        logger.info("Reset $resetCount exported history record(s) for case ${case.code}")
        return resetCount
    }

    @Transactional
    open suspend fun unlockCase(code: String): Optional<Case> {
        val case = caseRepository.findOneByCode(code).orElse(null) ?: return Optional.empty()

        if (!accessControlService.canEditCase(case)) {
            logger.warn("User attempted to edit a case they do not have permission to access. Case code: ${case.code}")
            throw IllegalAccessException("Insufficient permissions to edit case ${case.code}")
        }

        val lockState = accessControlService.getLockState(case)
        if (case.isLocked && !lockState.canBeUnlocked) {
            logger.warn("User attempted to unlock a case they do not have permission to access. Case code: ${case.code}")
            throw IllegalAccessException("Insufficient permissions to lock/unlock case ${case.code}")
        }

        if (case.isLocked) {
            val now = OffsetDateTime.now()
            val updatedCase = case.copy(
                isLocked = false,
                lockedAt = null,
                lockedByUid = null,
                updatedAt = now
            )
            history.logCaseUnlock(case)
            caseRepository.update(updatedCase)
            domainEvents.caseUnlocked(updatedCase, userSecurityContext.getCurrentUserUid())
            return Optional.of(updatedCase)
        }
        return Optional.of(case)
    }

    companion object {
        const val DEFAULT_CASE_TYPE = "ALIGNER"

        // Micronaut Data renders an empty IN list as `IN ()`, which Postgres rejects.
        private val NO_GROUP_UID: UUID = UUID(0, 0)
        private val NO_ACCOUNT_UID: UUID = UUID(0, 0)
    }
}
