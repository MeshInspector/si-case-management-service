package io.smileinspector.cms.service

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.smileinspector.cms.auth.permission.Permission
import io.smileinspector.cms.client.UsersApiClient
import io.smileinspector.cms.client.dto.GroupDto
import io.smileinspector.cms.client.dto.UserGroupsDto
import io.smileinspector.cms.entity.Case
import io.smileinspector.cms.region.RegionRestrictedAccountsProvider
import io.smileinspector.cms.repository.CaseAccessRepository
import java.util.UUID

class AccessControlServiceTest : StringSpec({
    "should allow root admin to create comment for any case" {
        // given
        val userSecurityContext = mockk<UserSecurityContext>()

        val case = createCase(accountUid = UUID.randomUUID())

        every { userSecurityContext.getCurrentUserUid() } returns UUID.randomUUID()
        every { userSecurityContext.getAccountUid() } returns UUID.randomUUID()
        every { userSecurityContext.hasRootPermission() } returns true
        every { userSecurityContext.isRegionRestricted() } returns false

        val accessControlService = AccessControlService(
            userSecurityContext,
            mockk(),
            mockk(),
            mockk(),
            mockk(),
        )

        // when
        val result = accessControlService.canCreateCommentForCase(case)

        // then
        result shouldBe true
    }

    "should allow user to create comment for case from same account" {
        // given
        val userSecurityContext = mockk<UserSecurityContext>()

        val accountUid = UUID.randomUUID()
        val case = createCase(accountUid = accountUid)

        every { userSecurityContext.getCurrentUserUid() } returns UUID.randomUUID()
        every { userSecurityContext.getAccountUid() } returns accountUid
        every { userSecurityContext.hasRootPermission() } returns false

        val accessControlService = AccessControlService(
            userSecurityContext,
            mockk(),
            mockk(),
            mockk(),
            mockk(),
        )

        // when
        val result = accessControlService.canCreateCommentForCase(case)

        // then
        result shouldBe true
    }

    "should not allow user to create comment for case from different account" {
        // given
        val userSecurityContext = mockk<UserSecurityContext>()

        val case = createCase(accountUid = UUID.randomUUID())

        every { userSecurityContext.getCurrentUserUid() } returns UUID.randomUUID()
        every { userSecurityContext.getAccountUid() } returns UUID.randomUUID()
        every { userSecurityContext.hasRootPermission() } returns false

        val accessControlService = AccessControlService(
            userSecurityContext,
            mockk(),
            mockk(),
            mockk(),
            mockk(),
        )

        // when
        val result = accessControlService.canCreateCommentForCase(case)

        // then
        result shouldBe false
    }

    "should allow viewing same-account case when user has view-all-account-cases permission" {
        // given
        val userSecurityContext = mockk<UserSecurityContext>()
        val caseAccessRepository = mockk<CaseAccessRepository>()

        val accountUid = UUID.randomUUID()
        val case = createCase(accountUid = accountUid)

        every { userSecurityContext.hasPermission(Permission.VIEW_ALL_ACCOUNT_CASES) } returns true
        every { userSecurityContext.hasRootPermission() } returns false
        every { userSecurityContext.getAccountUid() } returns accountUid

        val accessControlService = AccessControlService(userSecurityContext, caseAccessRepository, mockk(), mockk(), mockk())

        // when / then
        accessControlService.canViewCase(case) shouldBe true
        accessControlService.canEditCase(case) shouldBe true
    }

    "should deny different-account case when user has view-all-account-cases permission but is not root" {
        // given
        val userSecurityContext = mockk<UserSecurityContext>()
        val caseAccessRepository = mockk<CaseAccessRepository>()

        val case = createCase(accountUid = UUID.randomUUID())

        every { userSecurityContext.hasPermission(Permission.VIEW_ALL_ACCOUNT_CASES) } returns true
        every { userSecurityContext.hasRootPermission() } returns false
        every { userSecurityContext.getAccountUid() } returns UUID.randomUUID()

        val accessControlService = AccessControlService(userSecurityContext, caseAccessRepository, mockk(), mockk(), mockk())

        // when / then
        accessControlService.canViewCase(case) shouldBe false
        accessControlService.canEditCase(case) shouldBe false
    }

    "should grant access via case_access when user lacks view-all-account-cases permission" {
        // given
        val userSecurityContext = mockk<UserSecurityContext>()
        val caseAccessRepository = mockk<CaseAccessRepository>()

        val userUid = UUID.randomUUID()
        val case = createCase(accountUid = UUID.randomUUID())

        every { userSecurityContext.hasPermission(Permission.VIEW_ALL_ACCOUNT_CASES) } returns false
        every { userSecurityContext.hasRootPermission() } returns false
        every { userSecurityContext.getCurrentUserUid() } returns userUid
        coEvery { caseAccessRepository.findGrantedCaseIdsForUser(listOf(case.id), userUid) } returns listOf(case.id)

        val accessControlService = AccessControlService(userSecurityContext, caseAccessRepository, mockk(), mockk(), mockk())

        // when / then
        accessControlService.canViewCase(case) shouldBe true
        accessControlService.canEditCase(case) shouldBe true
    }

    "should deny access when user lacks view-all-account-cases permission and case is shared with no user or group" {
        // given
        val userSecurityContext = mockk<UserSecurityContext>()
        val caseAccessRepository = mockk<CaseAccessRepository>()
        val usersApiClient = mockk<UsersApiClient>()

        val userUid = UUID.randomUUID()
        val case = createCase(accountUid = UUID.randomUUID())

        every { userSecurityContext.hasPermission(Permission.VIEW_ALL_ACCOUNT_CASES) } returns false
        every { userSecurityContext.hasRootPermission() } returns false
        every { userSecurityContext.getCurrentUserUid() } returns userUid
        coEvery { caseAccessRepository.findGrantedCaseIdsForUser(listOf(case.id), userUid) } returns emptyList()
        coEvery { usersApiClient.getCurrentUserGroups() } returns UserGroupsDto(userUid = userUid)

        val accessControlService = AccessControlService(userSecurityContext, caseAccessRepository, usersApiClient, mockk(), mockk())

        // when / then
        accessControlService.canViewCase(case) shouldBe false
        accessControlService.canEditCase(case) shouldBe false
    }

    "should grant access via case_access when case is shared with one of the user's groups" {
        // given
        val userSecurityContext = mockk<UserSecurityContext>()
        val caseAccessRepository = mockk<CaseAccessRepository>()
        val usersApiClient = mockk<UsersApiClient>()

        val userUid = UUID.randomUUID()
        val accountUid = UUID.randomUUID()
        val groupUid = UUID.randomUUID()
        val case = createCase(accountUid = UUID.randomUUID())

        every { userSecurityContext.hasPermission(Permission.VIEW_ALL_ACCOUNT_CASES) } returns false
        every { userSecurityContext.hasRootPermission() } returns false
        every { userSecurityContext.getCurrentUserUid() } returns userUid
        coEvery { caseAccessRepository.findGrantedCaseIdsForUser(listOf(case.id), userUid) } returns emptyList()
        coEvery { usersApiClient.getCurrentUserGroups() } returns UserGroupsDto(
            userUid = userUid,
            assignedGroups = listOf(GroupDto(name = "Group A", accountUid = accountUid, uid = groupUid)),
        )
        coEvery {
            caseAccessRepository.findGrantedCaseIdsForGroups(listOf(case.id), listOf(groupUid))
        } returns listOf(case.id)

        val accessControlService = AccessControlService(userSecurityContext, caseAccessRepository, usersApiClient, mockk(), mockk())

        // when / then
        accessControlService.canViewCase(case) shouldBe true
        accessControlService.canEditCase(case) shouldBe true
    }

    "should deny access when case is not shared with the user nor any of the user's groups" {
        // given
        val userSecurityContext = mockk<UserSecurityContext>()
        val caseAccessRepository = mockk<CaseAccessRepository>()
        val usersApiClient = mockk<UsersApiClient>()

        val userUid = UUID.randomUUID()
        val accountUid = UUID.randomUUID()
        val groupUid = UUID.randomUUID()
        val case = createCase(accountUid = UUID.randomUUID())

        every { userSecurityContext.hasPermission(Permission.VIEW_ALL_ACCOUNT_CASES) } returns false
        every { userSecurityContext.hasRootPermission() } returns false
        every { userSecurityContext.getCurrentUserUid() } returns userUid
        coEvery { caseAccessRepository.findGrantedCaseIdsForUser(listOf(case.id), userUid) } returns emptyList()
        coEvery { usersApiClient.getCurrentUserGroups() } returns UserGroupsDto(
            userUid = userUid,
            assignedGroups = listOf(GroupDto(name = "Group A", accountUid = accountUid, uid = groupUid)),
        )
        coEvery {
            caseAccessRepository.findGrantedCaseIdsForGroups(listOf(case.id), listOf(groupUid))
        } returns emptyList()

        val accessControlService = AccessControlService(userSecurityContext, caseAccessRepository, usersApiClient, mockk(), mockk())

        // when / then
        accessControlService.canViewCase(case) shouldBe false
        accessControlService.canEditCase(case) shouldBe false
    }

    "canManageCaseAccess: allows the case creator in their own account without view-all-account-cases" {
        val userSecurityContext = mockk<UserSecurityContext>()
        val userUid = UUID.randomUUID()
        val accountUid = UUID.randomUUID()
        val case = createCase(accountUid = accountUid, createdByUid = userUid)

        every { userSecurityContext.hasRootPermission() } returns false
        every { userSecurityContext.getAccountUid() } returns accountUid
        every { userSecurityContext.hasPermission(Permission.VIEW_ALL_ACCOUNT_CASES) } returns false
        every { userSecurityContext.getCurrentUserUid() } returns userUid

        val accessControlService = AccessControlService(userSecurityContext, mockk(), mockk(), mockk(), mockk())

        accessControlService.canManageCaseAccess(case) shouldBe true
    }

    "canManageCaseAccess: denies a non-creator without view-all-account-cases" {
        val userSecurityContext = mockk<UserSecurityContext>()
        val accountUid = UUID.randomUUID()
        val case = createCase(accountUid = accountUid, createdByUid = UUID.randomUUID())

        every { userSecurityContext.hasRootPermission() } returns false
        every { userSecurityContext.getAccountUid() } returns accountUid
        every { userSecurityContext.hasPermission(Permission.VIEW_ALL_ACCOUNT_CASES) } returns false
        every { userSecurityContext.getCurrentUserUid() } returns UUID.randomUUID()

        val accessControlService = AccessControlService(userSecurityContext, mockk(), mockk(), mockk(), mockk())

        accessControlService.canManageCaseAccess(case) shouldBe false
    }

    "canManageCaseAccess: denies the creator once the case belongs to another account" {
        val userSecurityContext = mockk<UserSecurityContext>()
        val userUid = UUID.randomUUID()
        val case = createCase(accountUid = UUID.randomUUID(), createdByUid = userUid)

        every { userSecurityContext.hasRootPermission() } returns false
        every { userSecurityContext.getAccountUid() } returns UUID.randomUUID()

        val accessControlService = AccessControlService(userSecurityContext, mockk(), mockk(), mockk(), mockk())

        accessControlService.canManageCaseAccess(case) shouldBe false
    }

    "canManageCaseAccess: allows a root admin on a case of another account" {
        val userSecurityContext = mockk<UserSecurityContext>()
        val case = createCase(accountUid = UUID.randomUUID(), createdByUid = UUID.randomUUID())

        every { userSecurityContext.hasRootPermission() } returns true
        every { userSecurityContext.isRegionRestricted() } returns false

        val accessControlService = AccessControlService(userSecurityContext, mockk(), mockk(), mockk(), mockk())

        accessControlService.canManageCaseAccess(case) shouldBe true
    }

    "restricted root admin cannot see, lock or manage cases of a restricted account" {
        val userSecurityContext = mockk<UserSecurityContext>()
        val provider = mockk<RegionRestrictedAccountsProvider>()
        val usAccountUid = UUID.randomUUID()
        val usCase = createCase(accountUid = usAccountUid)

        every { userSecurityContext.getCurrentUserUid() } returns UUID.randomUUID()
        every { userSecurityContext.getAccountUid() } returns UUID.randomUUID()
        every { userSecurityContext.hasRootPermission() } returns true
        every { userSecurityContext.isRegionRestricted() } returns true
        every { userSecurityContext.hasAccountAdminPermission() } returns false
        every { userSecurityContext.hasPermission(any()) } returns false
        coEvery { provider.get() } returns setOf(usAccountUid)

        val accessControlService = AccessControlService(userSecurityContext, mockk(), mockk(), mockk(), provider)

        accessControlService.canViewCase(usCase) shouldBe false
        accessControlService.canLockCase(usCase) shouldBe false
        accessControlService.canManageCaseAccess(usCase) shouldBe false
        accessControlService.canCreateCommentForCase(usCase) shouldBe false
        accessControlService.canCreateCaseForAccount(usAccountUid) shouldBe false
        accessControlService.getLockState(usCase.copy(isLocked = true, lockedByUid = UUID.randomUUID())).canBeUnlocked shouldBe false
    }

    "restricted root admin keeps root access to cases of other accounts" {
        val userSecurityContext = mockk<UserSecurityContext>()
        val provider = mockk<RegionRestrictedAccountsProvider>()
        val otherCase = createCase(accountUid = UUID.randomUUID())

        every { userSecurityContext.getAccountUid() } returns UUID.randomUUID()
        every { userSecurityContext.hasRootPermission() } returns true
        every { userSecurityContext.isRegionRestricted() } returns true
        coEvery { provider.get() } returns setOf(UUID.randomUUID())

        val accessControlService = AccessControlService(userSecurityContext, mockk(), mockk(), mockk(), provider)

        accessControlService.canViewCase(otherCase) shouldBe true
        accessControlService.canManageCaseAccess(otherCase) shouldBe true
        accessControlService.canCreateCaseForAccount(otherCase.accountUid!!) shouldBe true
    }
}) {
    companion object {
        private fun createCase(accountUid: UUID, createdByUid: UUID? = null): Case {
            return Case(
                id = 1L,
                code = "TEST001",
                doctorFirstName = "John",
                doctorLastName = "Doe",
                patientFirstName = "Jane",
                patientLastName = "Smith",
                externalId = "EXT001",
                accountUid = accountUid,
                createdByUid = createdByUid,
                isLocked = false,
                lockedAt = null,
                lockedByUid = null
            )
        }
    }
}
