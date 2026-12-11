package io.smileinspector.cms.service

import io.smileinspector.cms.auth.permission.Permission
import io.smileinspector.cms.client.UsersApiClient
import io.smileinspector.cms.dto.LockStateDto
import io.smileinspector.cms.entity.Case
import io.smileinspector.cms.entity.CaseComment
import io.smileinspector.cms.region.RegionRestrictedAccountsProvider
import io.smileinspector.cms.repository.CaseAccessRepository
import io.smileinspector.cms.repository.CaseRepository
import jakarta.inject.Singleton
import kotlinx.coroutines.CancellationException
import org.slf4j.LoggerFactory
import java.util.UUID

/**
 * Admins can only unblock the cases but not edit them unless unblocked.
 */
@Singleton
open class AccessControlService(
    private val userSecurityContext: UserSecurityContext,
    private val caseAccessRepository: CaseAccessRepository,
    private val usersApiClient: UsersApiClient,
    private val caseRepository: CaseRepository,
    private val regionRestrictedAccountsProvider: RegionRestrictedAccountsProvider,
) {
    private val logger = LoggerFactory.getLogger(this::class.java)

    open suspend fun restrictedAccountUidsForCurrentUser(): Set<UUID> {
        if (!userSecurityContext.isRegionRestricted()) return emptySet()
        return try {
            regionRestrictedAccountsProvider.get() - userSecurityContext.getAccountUid()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warn("Region restricted accounts are unavailable, denying access", e)
            throw IllegalAccessException("Account regions cannot be verified")
        }
    }

    open suspend fun canAccessAccountRegion(accountUid: UUID?): Boolean =
        accountUid == null || accountUid !in restrictedAccountUidsForCurrentUser()

    private suspend fun hasRootAccessTo(accountUid: UUID?): Boolean =
        userSecurityContext.hasRootPermission() && canAccessAccountRegion(accountUid)

    open suspend fun getLockState(case: Case): LockStateDto {
        val userUid = userSecurityContext.getCurrentUserUid()
        val isRootAdmin = hasRootAccessTo(case.accountUid)
        val isAccountAdmin = userSecurityContext.hasAccountAdminPermission()
        val hasUnlockPermission = userSecurityContext.hasPermission(Permission.UNLOCK_CASE)
        val isSameAccount = case.accountUid == userSecurityContext.getAccountUid()

        val caseCanBeModified = when { // if not locked or locked by the current user
            case.isSyncing && case.syncStartedByUid != userUid -> false // Can't modify if someone else is syncing
            case.isLocked && case.lockedByUid != userUid -> false // Can't modify if someone else locked
            !isSameAccount && !isRootAdmin -> false
            else -> true
        }
        val canBeUnlocked = when {
            !case.isLocked -> false
            isRootAdmin -> true
            isSameAccount && (case.lockedByUid == userUid || isAccountAdmin || hasUnlockPermission) -> true
            else -> false
        }

        val canSyncingBeInterrupted = when {
            !case.isSyncing -> false
            isRootAdmin -> true
            isSameAccount && (case.syncStartedByUid == userUid || isAccountAdmin || hasUnlockPermission) -> true
            else -> false
        }

        return LockStateDto(
            caseCode = case.code,
            isLocked = case.isLocked,
            canBeUnlocked = canBeUnlocked,
            isAlreadyLockedByCurrentUser = case.lockedByUid == userUid,
            isSyncing = case.isSyncing,
            isSyncedByCurrentUser = case.syncStartedByUid == userUid,
            canSyncingBeInterrupted = canSyncingBeInterrupted,
            canBeModified = caseCanBeModified
        )
    }

    open suspend fun canLockCase(case: Case): Boolean {
        val hasRootPermission = hasRootAccessTo(case.accountUid)
        val isSameAccount = case.accountUid == userSecurityContext.getAccountUid()

        return when {
            hasRootPermission -> true
            isSameAccount -> true
            else -> false
        }
    }

    open suspend fun canCreateCaseForAccount(accountUid: UUID): Boolean {
        val currentAccountUid = userSecurityContext.getAccountUid()
        val hasRootPermission = hasRootAccessTo(accountUid)

        return when {
            hasRootPermission -> true
            accountUid == currentAccountUid -> true
            else -> false
        }
    }

    open suspend fun canSearchCasesInAccount(accountUid: UUID?): Boolean {
        val currentAccountUid = userSecurityContext.getAccountUid()
        val hasRootPermission = hasRootAccessTo(accountUid)

        return when {
            hasRootPermission -> true
            accountUid == currentAccountUid -> true
            else -> false
        }
    }

    open suspend fun canManageCaseAccess(case: Case): Boolean {
        if (hasRootAccessTo(case.accountUid)) {
            return true
        }
        if (case.accountUid != userSecurityContext.getAccountUid()) {
            return false
        }
        return userSecurityContext.hasPermission(Permission.VIEW_ALL_ACCOUNT_CASES) ||
            case.createdByUid == userSecurityContext.getCurrentUserUid()
    }

    open suspend fun canViewCase(case: Case): Boolean = hasCaseAccess(case)

    open suspend fun canEditCase(case: Case): Boolean = hasCaseAccess(case) // the same as canViewCase since we use CASE_WRITE / CASE_READ permissions on API methods

    open suspend fun viewableCaseIds(cases: List<Case>): Set<Long> {
        if (cases.isEmpty()) {
            return emptySet()
        }

        if (userSecurityContext.hasRootPermission()) {
            val restrictedAccountUids = restrictedAccountUidsForCurrentUser()
            return cases.filter { it.accountUid == null || it.accountUid !in restrictedAccountUids }.map { it.id }.toSet()
        }

        if (userSecurityContext.hasPermission(Permission.VIEW_ALL_ACCOUNT_CASES)) {
            val currentAccountUid = userSecurityContext.getAccountUid()
            return cases.filter { it.accountUid == currentAccountUid }.map { it.id }.toSet()
        }

        val caseIds = cases.map { it.id }.distinct()
        val grantedCaseIds = caseAccessRepository
            .findGrantedCaseIdsForUser(caseIds, userSecurityContext.getCurrentUserUid())
            .toMutableSet()

        val ungrantedCaseIds = caseIds - grantedCaseIds
        if (ungrantedCaseIds.isEmpty()) {
            return grantedCaseIds
        }

        val assignedGroupUids = usersApiClient.getCurrentUserGroups()
            .assignedGroups
            .mapNotNull { it.uid }

        if (assignedGroupUids.isEmpty()) {
            return grantedCaseIds
        }

        grantedCaseIds += caseAccessRepository.findGrantedCaseIdsForGroups(ungrantedCaseIds, assignedGroupUids)

        return grantedCaseIds
    }

    private suspend fun hasCaseAccess(case: Case): Boolean = case.id in viewableCaseIds(listOf(case))

    open fun canDeleteComment(comment: CaseComment): Boolean {
        val userUid = userSecurityContext.getCurrentUserUid()
        val hasRootPermission = userSecurityContext.hasRootPermission()
        val hasAccountAdminPermission = userSecurityContext.hasRootPermission()

        return when {
            hasRootPermission -> true
            hasAccountAdminPermission -> true
            comment.createdByUid == userUid -> true
            else -> false
        }
    }

    open suspend fun canCreateCommentForCase(case: Case): Boolean {
        val hasRootPermission = hasRootAccessTo(case.accountUid)
        val isSameAccount = case.accountUid == userSecurityContext.getAccountUid()
        
        return hasRootPermission || isSameAccount
    }

    open fun hasRootPermission(): Boolean = userSecurityContext.hasRootPermission()

    open fun isFileRestricted(): Boolean = userSecurityContext.getRestrictedFilePaths() != null

    open suspend fun checkCaseRestriction(caseCode: String) {
        val restrictedCaseCode = userSecurityContext.getRestrictedCaseCode()
        if (restrictedCaseCode != null && restrictedCaseCode != caseCode) {
            throw IllegalAccessException("Token is restricted to case $restrictedCaseCode and cannot access case $caseCode")
        }
        checkCaseRegion(caseCode)
    }

    private suspend fun checkCaseRegion(caseCode: String) {
        if (!userSecurityContext.isRegionRestricted()) return
        val accountUid = caseRepository.findAccountUidByCode(caseCode) ?: return
        if (!canAccessAccountRegion(accountUid)) {
            throw IllegalAccessException("Access to case $caseCode is restricted by region")
        }
    }

    open fun checkNotCaseRestricted() {
        val restrictedCaseCode = userSecurityContext.getRestrictedCaseCode() ?: return
        throw IllegalAccessException("Token is restricted to case $restrictedCaseCode and cannot access other cases")
    }

    open fun checkFilePathsRestriction(filePaths: Collection<String>) {
        val restrictedFilePaths = userSecurityContext.getRestrictedFilePaths() ?: return
        val notAllowed = filePaths.filterNot { it in restrictedFilePaths }
        if (notAllowed.isNotEmpty()) {
            throw IllegalAccessException("Token does not grant access to files: $notAllowed")
        }
    }

    open fun checkNotFileRestricted() {
        if (isFileRestricted()) {
            throw IllegalAccessException("Token is restricted to specific files; request them by file path")
        }
    }
}
