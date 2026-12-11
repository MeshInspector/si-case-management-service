package io.smileinspector.cms.repository

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.extensions.testcontainers.perProject
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.longs.shouldBeExactly
import io.kotest.matchers.shouldBe
import io.micronaut.context.env.Environment
import io.micronaut.data.model.Pageable
import io.micronaut.test.extensions.kotest5.annotation.MicronautTest
import io.smileinspector.cms.config.CaseTableCleaner
import io.smileinspector.cms.config.PostgresTestContainer
import io.smileinspector.cms.entity.Case
import io.smileinspector.cms.entity.CaseAccess
import java.time.OffsetDateTime
import java.util.UUID

@MicronautTest(transactional = false, environments = [Environment.TEST])
class CaseRepositoryAccessTest(
    val caseRepository: CaseRepository,
    private val caseTableCleaner: CaseTableCleaner,
    val caseAccessRepository: CaseAccessRepository,
) : DescribeSpec() {

    companion object {
        private val postgres = PostgresTestContainer()
        private val ACCOUNT_UID = UUID.randomUUID()
        private val USER_UID = UUID.randomUUID()
        private val GROUP_A = UUID.randomUUID()
        private val GROUP_B = UUID.randomUUID()

        init {
            postgres.start()
        }
    }

    private fun newCase(code: String, createdAt: OffsetDateTime = OffsetDateTime.now()) = Case(
        code = code,
        createdAt = createdAt,
        updatedAt = createdAt,
        doctorFirstName = "mr",
        doctorLastName = "doctor",
        patientFirstName = "mr",
        patientLastName = "patient",
        accountUid = ACCOUNT_UID,
        caseName = "Case $code",
    )

    init {
        register(postgres.instance.perProject())

        afterEach {
            caseAccessRepository.deleteAll()
            caseTableCleaner.deleteAllCasesIncludingDeleted()
        }

        describe("searchAccessibleCases") {
            it("returns cases shared directly with the user and via one of the user's groups, and excludes the rest") {
                val byUser = caseRepository.save(newCase("by-user"))
                val byGroup = caseRepository.save(newCase("by-group"))
                val byOtherGroup = caseRepository.save(newCase("by-other-group"))
                caseRepository.save(newCase("not-shared"))

                caseAccessRepository.save(CaseAccess(caseId = byUser.id, userUid = USER_UID))
                caseAccessRepository.save(CaseAccess(caseId = byGroup.id, groupUid = GROUP_A))
                caseAccessRepository.save(CaseAccess(caseId = byOtherGroup.id, groupUid = UUID.randomUUID()))

                val page = caseRepository.searchAccessibleCases(
                    accountUids = listOf(ACCOUNT_UID),
                    groupUids = listOf(GROUP_A, GROUP_B),
                    userUid = USER_UID,
                    searchText = null, caseType = null, caseName = null, externalId = null, createdFrom = null, createdTo = null,
                    pageable = Pageable.from(0, 50),
                )

                page.content.map { it.code } shouldContainExactlyInAnyOrder listOf("by-user", "by-group")
                page.totalSize shouldBeExactly 2
            }

            it("does not return duplicates or inflate the count when a case is shared with the user via several entries") {
                val shared = caseRepository.save(newCase("shared-many-ways"))
                // Same case visible through the user AND two of the user's groups.
                caseAccessRepository.save(CaseAccess(caseId = shared.id, userUid = USER_UID))
                caseAccessRepository.save(CaseAccess(caseId = shared.id, groupUid = GROUP_A))
                caseAccessRepository.save(CaseAccess(caseId = shared.id, groupUid = GROUP_B))

                val page = caseRepository.searchAccessibleCases(
                    accountUids = listOf(ACCOUNT_UID),
                    groupUids = listOf(GROUP_A, GROUP_B),
                    userUid = USER_UID,
                    searchText = null, caseType = null, caseName = null, externalId = null, createdFrom = null, createdTo = null,
                    pageable = Pageable.from(0, 50),
                )

                page.content.map { it.code } shouldBe listOf("shared-many-ways")
                page.totalSize shouldBeExactly 1
            }

            it("works with an empty groupUids list (user has no groups) and returns only user-shared cases") {
                val byUser = caseRepository.save(newCase("by-user"))
                val byGroup = caseRepository.save(newCase("by-group"))
                caseAccessRepository.save(CaseAccess(caseId = byUser.id, userUid = USER_UID))
                caseAccessRepository.save(CaseAccess(caseId = byGroup.id, groupUid = GROUP_A))

                val page = caseRepository.searchAccessibleCases(
                    accountUids = listOf(ACCOUNT_UID),
                    groupUids = emptyList(),
                    userUid = USER_UID,
                    searchText = null, caseType = null, caseName = null, externalId = null, createdFrom = null, createdTo = null,
                    pageable = Pageable.from(0, 50),
                )

                page.content.map { it.code } shouldBe listOf("by-user")
                page.totalSize shouldBeExactly 1
            }

            it("narrows the shared cases to the created at range") {
                val early = caseRepository.save(newCase("early", OffsetDateTime.parse("2020-01-10T00:00:00Z")))
                val inRange = caseRepository.save(newCase("in-range", OffsetDateTime.parse("2020-01-20T00:00:00Z")))
                val late = caseRepository.save(newCase("late", OffsetDateTime.parse("2020-01-30T00:00:00Z")))
                listOf(early, inRange, late).forEach { caseAccessRepository.save(CaseAccess(caseId = it.id, userUid = USER_UID)) }

                val page = caseRepository.searchAccessibleCases(
                    accountUids = listOf(ACCOUNT_UID),
                    groupUids = emptyList(),
                    userUid = USER_UID,
                    searchText = null, caseType = null, caseName = null, externalId = null,
                    createdFrom = OffsetDateTime.parse("2020-01-15T00:00:00Z"),
                    createdTo = OffsetDateTime.parse("2020-01-25T00:00:00Z"),
                    pageable = Pageable.from(0, 50),
                )

                page.content.map { it.code } shouldBe listOf("in-range")
                page.totalSize shouldBeExactly 1
            }
        }
    }
}
