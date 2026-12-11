package io.smileinspector.cms.service

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.micronaut.data.model.Page
import io.micronaut.data.model.Pageable
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.smileinspector.cms.auth.permission.Permission
import io.smileinspector.cms.client.BillingApiClient
import io.smileinspector.cms.client.UsersApiClient
import io.smileinspector.cms.client.dto.GroupDto
import io.smileinspector.cms.client.dto.UserGroupsDto
import io.smileinspector.cms.dto.CaseDto
import io.smileinspector.cms.dto.LockStateDto
import io.smileinspector.cms.entity.Case
import io.smileinspector.cms.entity.CaseAccess
import io.smileinspector.cms.entity.CaseLink
import io.smileinspector.cms.entity.CaseLinkType
import io.smileinspector.cms.exceptions.ObjectNotFoundException
import io.smileinspector.cms.repository.CaseAccessRepository
import io.smileinspector.cms.repository.CaseLinkRepository
import io.smileinspector.cms.repository.CaseRepository
import io.mockk.slot
import java.util.Optional
import java.util.UUID

class CaseServiceTest : StringSpec({

    val accountUid = UUID.fromString("00000000-0000-0000-0000-000000000002")
    val userUid = UUID.fromString("00000000-0000-0000-0000-000000000001")
    val pageable = Pageable.from(0, 10)

    fun service(
        caseRepository: CaseRepository,
        userSecurityContext: UserSecurityContext,
        usersApiClient: UsersApiClient,
        caseAccessRepository: CaseAccessRepository = mockk(),
        accessControlService: AccessControlService = mockk(),
        history: CaseHistoryService = mockk(relaxed = true),
        caseLinkRepository: CaseLinkRepository = mockk(relaxed = true),
        refinementChargeThreshold: Int = 2,
    ) = CaseService(
        caseRepository = caseRepository,
        userSecurityContext = userSecurityContext,
        accessControlService = accessControlService,
        history = history,
        billingApiClient = mockk<BillingApiClient>(),
        usersApiClient = usersApiClient,
        caseAccessRepository = caseAccessRepository,
        caseLinkRepository = caseLinkRepository,
        domainEvents = mockk(relaxed = true),
        caseTagService = mockk(relaxed = true),
        caseRegionService = mockk(relaxed = true),
        caseLimitsGuard = mockk(relaxed = true),
        refinementChargeThreshold = refinementChargeThreshold,
    )

    "findAll: non-root user without view_all_account_cases gets only cases visible to them or their groups" {
        // given
        val caseRepository = mockk<CaseRepository>()
        val userSecurityContext = mockk<UserSecurityContext>()
        val usersApiClient = mockk<UsersApiClient>()

        val groupA = UUID.randomUUID()
        val groupB = UUID.randomUUID()

        every { userSecurityContext.hasRootPermission() } returns false
        every { userSecurityContext.getAccountUid() } returns accountUid
        every { userSecurityContext.hasPermission(Permission.VIEW_ALL_ACCOUNT_CASES) } returns false
        every { userSecurityContext.getCurrentUserUid() } returns userUid
        coEvery { usersApiClient.getCurrentUserGroups() } returns UserGroupsDto(
            userUid = userUid,
            assignedGroups = listOf(
                GroupDto(name = "A", accountUid = accountUid, uid = groupA),
                GroupDto(name = "B", accountUid = accountUid, uid = groupB),
                GroupDto(name = "no-uid", accountUid = accountUid, uid = null),
            ),
        )
        coEvery {
            caseRepository.searchAccessibleCases(any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        } returns Page.empty()

        // when
        service(caseRepository, userSecurityContext, usersApiClient)
            .findAll(pageable, null, CaseListFilter())

        // then — visible-cases query is used with the resolved group uids (null uid filtered out) and the user uid
        coVerify(exactly = 1) {
            caseRepository.searchAccessibleCases(
                listOf(accountUid),
                listOf(groupA, groupB),
                userUid,
                null, null, null, null, null, null,
                pageable,
            )
        }
        coVerify(exactly = 0) {
            caseRepository.searchByAccountUids(any(), any(), any(), any(), any(), any(), any(), any())
        }
    }

    "findAll: user with view_all_account_cases gets all account cases and never resolves groups" {
        // given
        val caseRepository = mockk<CaseRepository>()
        val userSecurityContext = mockk<UserSecurityContext>()
        val usersApiClient = mockk<UsersApiClient>()

        every { userSecurityContext.hasRootPermission() } returns false
        every { userSecurityContext.getAccountUid() } returns accountUid
        every { userSecurityContext.hasPermission(Permission.VIEW_ALL_ACCOUNT_CASES) } returns true
        coEvery {
            caseRepository.searchByAccountUids(any(), any(), any(), any(), any(), any(), any(), any())
        } returns Page.empty()

        // when
        service(caseRepository, userSecurityContext, usersApiClient)
            .findAll(pageable, null, CaseListFilter())

        // then
        coVerify(exactly = 1) {
            caseRepository.searchByAccountUids(listOf(accountUid), null, null, null, null, null, null, pageable)
        }
        coVerify(exactly = 0) { usersApiClient.getCurrentUserGroups() }
        coVerify(exactly = 0) {
            caseRepository.searchAccessibleCases(any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        }
    }

    "findAll: root user without view_all_account_cases still gets all cases of the selected accounts" {
        // given
        val caseRepository = mockk<CaseRepository>()
        val userSecurityContext = mockk<UserSecurityContext>()
        val usersApiClient = mockk<UsersApiClient>()

        val accountA = UUID.randomUUID()
        val accountB = UUID.randomUUID()

        val accessControlService = mockk<AccessControlService>()

        every { userSecurityContext.hasRootPermission() } returns true
        every { userSecurityContext.hasPermission(Permission.VIEW_ALL_ACCOUNT_CASES) } returns false
        coEvery { accessControlService.restrictedAccountUidsForCurrentUser() } returns emptySet()
        coEvery {
            caseRepository.searchByAccountUids(any(), any(), any(), any(), any(), any(), any(), any())
        } returns Page.empty()

        // when
        service(caseRepository, userSecurityContext, usersApiClient, accessControlService = accessControlService)
            .findAll(pageable, listOf(accountA, accountB), CaseListFilter())

        // then — no case_access filtering for root, and groups are never resolved
        coVerify(exactly = 1) {
            caseRepository.searchByAccountUids(listOf(accountA, accountB), null, null, null, null, null, null, pageable)
        }
        coVerify(exactly = 0) { usersApiClient.getCurrentUserGroups() }
        coVerify(exactly = 0) {
            caseRepository.searchAccessibleCases(any(), any(), any(), any(), any(), any(), any(), any(), any(), any())
        }
    }

    "create: grants the creating user and every group they belong to access to the new case" {
        val caseRepository = mockk<CaseRepository>()
        val userSecurityContext = mockk<UserSecurityContext>()
        val accessControlService = mockk<AccessControlService>()
        val caseAccessRepository = mockk<CaseAccessRepository>()
        val usersApiClient = mockk<UsersApiClient>()

        val groupA = UUID.randomUUID()
        val groupB = UUID.randomUUID()

        every { userSecurityContext.getAccountUid() } returns accountUid
        every { userSecurityContext.getCurrentUserUid() } returns userUid
        coEvery { accessControlService.canCreateCaseForAccount(accountUid) } returns true
        coEvery { caseRepository.existsByCodeIncludingDeleted(any()) } returns false
        coEvery { caseRepository.save(any<Case>()) } answers { (firstArg<Case>()).copy(id = 42L) }
        coEvery { usersApiClient.getCurrentUserGroups() } returns UserGroupsDto(
            userUid = userUid,
            assignedGroups = listOf(
                GroupDto(name = "A", accountUid = accountUid, uid = groupA),
                GroupDto(name = "B", accountUid = accountUid, uid = groupB),
                GroupDto(name = "no-uid", accountUid = accountUid, uid = null),
            ),
        )

        val grantsSlot = slot<List<CaseAccess>>()
        coEvery { caseAccessRepository.saveAll(capture(grantsSlot)) } answers { grantsSlot.captured }

        val service = service(
            caseRepository = caseRepository,
            userSecurityContext = userSecurityContext,
            usersApiClient = usersApiClient,
            caseAccessRepository = caseAccessRepository,
            accessControlService = accessControlService,
        )

        service.create(CaseDto(patientFirstName = "Jane", patientLastName = "Doe", caseName = "New Case"))

        val grants = grantsSlot.captured
        grants.map { it.caseId }.toSet() shouldBe setOf(42L)
        grants.all { it.createdByUserUid == userUid } shouldBe true
        grants.mapNotNull { it.userUid } shouldBe listOf(userUid)
        grants.mapNotNull { it.groupUid } shouldBe listOf(groupA, groupB)
    }

    "create: grants only the creator access when they belong to no group" {
        val caseRepository = mockk<CaseRepository>()
        val userSecurityContext = mockk<UserSecurityContext>()
        val accessControlService = mockk<AccessControlService>()
        val caseAccessRepository = mockk<CaseAccessRepository>()
        val usersApiClient = mockk<UsersApiClient>()

        every { userSecurityContext.getAccountUid() } returns accountUid
        every { userSecurityContext.getCurrentUserUid() } returns userUid
        coEvery { accessControlService.canCreateCaseForAccount(accountUid) } returns true
        coEvery { caseRepository.existsByCodeIncludingDeleted(any()) } returns false
        coEvery { caseRepository.save(any<Case>()) } answers { (firstArg<Case>()).copy(id = 42L) }
        coEvery { usersApiClient.getCurrentUserGroups() } returns UserGroupsDto(userUid = userUid)

        val grantsSlot = slot<List<CaseAccess>>()
        coEvery { caseAccessRepository.saveAll(capture(grantsSlot)) } answers { grantsSlot.captured }

        val service = service(
            caseRepository = caseRepository,
            userSecurityContext = userSecurityContext,
            usersApiClient = usersApiClient,
            caseAccessRepository = caseAccessRepository,
            accessControlService = accessControlService,
        )

        service.create(CaseDto(patientFirstName = "Jane", patientLastName = "Doe", caseName = "New Case"))

        val grants = grantsSlot.captured
        grants.size shouldBe 1
        grants[0].caseId shouldBe 42L
        grants[0].userUid shouldBe userUid
        grants[0].groupUid shouldBe null
        grants[0].createdByUserUid shouldBe userUid
    }

    "grantAccess: persists access for the user and groups, skipping subjects that already have it" {
        // given
        val caseRepository = mockk<CaseRepository>()
        val userSecurityContext = mockk<UserSecurityContext>()
        val accessControlService = mockk<AccessControlService>()
        val caseAccessRepository = mockk<CaseAccessRepository>()

        val case = Case(id = 7L, code = "C1", patientFirstName = "J", patientLastName = "D", accountUid = accountUid)
        val targetUser = UUID.randomUUID()
        val groupA = UUID.randomUUID()
        val groupB = UUID.randomUUID()

        coEvery { caseRepository.findOneByCode("C1") } returns Optional.of(case)
        coEvery { accessControlService.canEditCase(case) } returns true
        coEvery { accessControlService.canManageCaseAccess(case) } returns true
        every { userSecurityContext.getCurrentUserUid() } returns userUid
        coEvery { caseAccessRepository.existsByCaseIdAndUserUid(7L, targetUser) } returns false
        coEvery { caseAccessRepository.existsByCaseIdAndGroupUid(7L, groupA) } returns false
        coEvery { caseAccessRepository.existsByCaseIdAndGroupUid(7L, groupB) } returns true
        coEvery { caseAccessRepository.save(any()) } answers { firstArg() }

        val service = service(caseRepository, userSecurityContext, mockk(), caseAccessRepository, accessControlService)

        // when — groupB already granted, groupA passed twice
        service.grantAccess("C1", targetUser, listOf(groupA, groupB, groupA))

        // then — user row + groupA only
        coVerify(exactly = 2) { caseAccessRepository.save(any()) }
        coVerify(exactly = 1) { caseAccessRepository.save(match { it.userUid == targetUser && it.caseId == 7L && it.createdByUserUid == userUid }) }
        coVerify(exactly = 1) { caseAccessRepository.save(match { it.groupUid == groupA && it.caseId == 7L }) }
        coVerify(exactly = 0) { caseAccessRepository.save(match { it.groupUid == groupB }) }
    }

    "revokeAccess: deletes access rows for the given user and groups" {
        // given
        val caseRepository = mockk<CaseRepository>()
        val userSecurityContext = mockk<UserSecurityContext>()
        val accessControlService = mockk<AccessControlService>()
        val caseAccessRepository = mockk<CaseAccessRepository>()

        val case = Case(id = 7L, code = "C1", patientFirstName = "J", patientLastName = "D", accountUid = accountUid)
        val targetUser = UUID.randomUUID()
        val groupA = UUID.randomUUID()

        coEvery { caseRepository.findOneByCode("C1") } returns Optional.of(case)
        coEvery { accessControlService.canEditCase(case) } returns true
        coEvery { accessControlService.canManageCaseAccess(case) } returns true
        every { userSecurityContext.getCurrentUserUid() } returns userUid
        coEvery { caseAccessRepository.deleteByCaseIdAndUserUid(7L, targetUser) } returns 1L
        coEvery { caseAccessRepository.deleteByCaseIdAndGroupUidIn(7L, listOf(groupA)) } returns 1L

        val service = service(caseRepository, userSecurityContext, mockk(), caseAccessRepository, accessControlService)

        // when
        service.revokeAccess("C1", targetUser, listOf(groupA, groupA))

        // then
        coVerify(exactly = 1) { caseAccessRepository.deleteByCaseIdAndUserUid(7L, targetUser) }
        coVerify(exactly = 1) { caseAccessRepository.deleteByCaseIdAndGroupUidIn(7L, listOf(groupA)) }
    }

    "revokeAccess: refuses to revoke the caller's own access" {
        val caseRepository = mockk<CaseRepository>()
        val userSecurityContext = mockk<UserSecurityContext>()
        val accessControlService = mockk<AccessControlService>()
        val caseAccessRepository = mockk<CaseAccessRepository>()

        val case = Case(id = 7L, code = "C1", patientFirstName = "J", patientLastName = "D", accountUid = accountUid)

        coEvery { caseRepository.findOneByCode("C1") } returns Optional.of(case)
        coEvery { accessControlService.canEditCase(case) } returns true
        coEvery { accessControlService.canManageCaseAccess(case) } returns true
        every { userSecurityContext.getCurrentUserUid() } returns userUid

        val service = service(caseRepository, userSecurityContext, mockk(), caseAccessRepository, accessControlService)

        shouldThrow<IllegalArgumentException> {
            service.revokeAccess("C1", userUid, emptyList())
        }

        coVerify(exactly = 0) { caseAccessRepository.deleteByCaseIdAndUserUid(any(), any()) }
    }

    "grantAccess: throws ObjectNotFoundException when the case does not exist" {
        // given
        val caseRepository = mockk<CaseRepository>()
        coEvery { caseRepository.findOneByCode("NOPE") } returns Optional.empty()

        val service = service(caseRepository, mockk(), mockk(), mockk(), mockk())

        // when / then
        shouldThrow<ObjectNotFoundException> {
            service.grantAccess("NOPE", UUID.randomUUID(), emptyList())
        }
    }

    "exportCase: refinement charge threshold is read from config and gates billing" {
        // given — a refinement with exactly 2 other refinements (3 total for the original).
        // With the default threshold of 2 this would be billed; a configured threshold of 3 must skip it.
        val caseRepository = mockk<CaseRepository>()
        val userSecurityContext = mockk<UserSecurityContext>()
        val accessControlService = mockk<AccessControlService>()
        val billingApiClient = mockk<BillingApiClient>()
        val caseLinkRepository = mockk<CaseLinkRepository>()

        val refinement = Case(
            id = 5L,
            code = "REF",
            patientFirstName = "J",
            patientLastName = "D",
            accountUid = accountUid,
        )

        coEvery { caseRepository.findOneByCode("REF") } returns Optional.of(refinement)
        coEvery { accessControlService.canEditCase(refinement) } returns true
        coEvery { accessControlService.getLockState(refinement) } returns LockStateDto(caseCode = "REF")
        coEvery { caseRepository.update(any<Case>()) } answers { firstArg() }
        coEvery {
            caseLinkRepository.findByFromCaseIdAndLinkType(5L, CaseLinkType.REFINEMENT)
        } returns listOf(CaseLink(fromCaseId = 5L, toCaseId = 1L, linkType = CaseLinkType.REFINEMENT))
        coEvery {
            caseLinkRepository.countExportedSiblings(1L, 5L, CaseLinkType.REFINEMENT)
        } returns 2L

        val history = mockk<CaseHistoryService>(relaxed = true)

        val service = CaseService(
            caseRepository = caseRepository,
            userSecurityContext = userSecurityContext,
            accessControlService = accessControlService,
            history = history,
            billingApiClient = billingApiClient,
            usersApiClient = mockk(),
            caseAccessRepository = mockk(),
            caseLinkRepository = caseLinkRepository,
            domainEvents = mockk(relaxed = true),
            caseTagService = mockk(relaxed = true),
            caseRegionService = mockk(relaxed = true),
            caseLimitsGuard = mockk(relaxed = true),
            refinementChargeThreshold = 3,
        )

        // when
        val (exported, billings) = service.exportCase("REF", listOf("Veneer"))

        // then — threshold 3 not met by 2 other refinements, so no billing occurs
        billings shouldBe emptyList()
        exported.isChargeable shouldBe false
        coVerify(exactly = 0) { billingApiClient.performOperation(any(), any()) }
    }

    "grantAccess: throws IllegalAccessException when caller cannot manage the case" {
        // given
        val caseRepository = mockk<CaseRepository>()
        val accessControlService = mockk<AccessControlService>()

        val case = Case(id = 7L, code = "C1", patientFirstName = "J", patientLastName = "D", accountUid = accountUid)
        coEvery { caseRepository.findOneByCode("C1") } returns Optional.of(case)
        coEvery { accessControlService.canEditCase(case) } returns false

        val service = service(caseRepository, mockk(), mockk(), mockk(), accessControlService)

        // when / then
        shouldThrow<IllegalAccessException> {
            service.grantAccess("C1", UUID.randomUUID(), emptyList())
        }
    }
})
