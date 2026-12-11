package io.smileinspector.cms.repository

import io.kotest.assertions.throwables.shouldThrowAny
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.extensions.testcontainers.perProject
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.longs.shouldBeExactly
import io.kotest.matchers.shouldBe
import io.micronaut.context.env.Environment
import io.micronaut.test.extensions.kotest5.annotation.MicronautTest
import io.smileinspector.cms.config.CaseTableCleaner
import io.smileinspector.cms.config.PostgresTestContainer
import io.smileinspector.cms.dto.CaseLinkRelation
import io.smileinspector.cms.entity.Case
import io.smileinspector.cms.entity.CaseEventType
import io.smileinspector.cms.entity.CaseHistory
import io.smileinspector.cms.entity.CaseLink
import io.smileinspector.cms.entity.CaseLinkType
import java.time.temporal.ChronoUnit
import java.util.UUID

@MicronautTest(transactional = false, environments = [Environment.TEST])
class CaseLinkRepositoryTest(
    val caseRepository: CaseRepository,
    private val caseTableCleaner: CaseTableCleaner,
    val caseLinkRepository: CaseLinkRepository,
    val caseHistoryRepository: CaseHistoryRepository,
) : DescribeSpec() {

    companion object {
        private val postgres = PostgresTestContainer()
        private val ACCOUNT_UID = UUID.randomUUID()

        init {
            postgres.start()
        }
    }

    private suspend fun logExport(case: Case, caseType: String) = caseHistoryRepository.save(
        CaseHistory(
            case = case,
            eventType = CaseEventType.CASE_EXPORTED,
            payload = mapOf("caseType" to caseType),
        )
    )

    private fun newCase(code: String) = Case(
        code = code,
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
            caseLinkRepository.deleteAll()
            caseHistoryRepository.deleteAll()
            caseTableCleaner.deleteAllCasesIncludingDeleted()
        }

        describe("case_links storage") {
            it("stores a refinement link in the canonical orientation regardless of the requested direction") {
                val parent = caseRepository.save(newCase("parent"))
                val refinement = caseRepository.save(newCase("refinement"))

                val fromRefinementSide = CaseLink.of(refinement.id, parent.id, CaseLinkRelation.REFINED_CASE)
                val fromParentSide = CaseLink.of(parent.id, refinement.id, CaseLinkRelation.REFINEMENT)

                fromRefinementSide.fromCaseId shouldBe refinement.id
                fromRefinementSide.toCaseId shouldBe parent.id
                fromRefinementSide.linkType shouldBe CaseLinkType.REFINEMENT

                fromParentSide.fromCaseId shouldBe refinement.id
                fromParentSide.toCaseId shouldBe parent.id
                fromParentSide.linkType shouldBe CaseLinkType.REFINEMENT
            }

            it("rejects a second refinement parent for the same case") {
                val refinement = caseRepository.save(newCase("refinement"))
                val firstParent = caseRepository.save(newCase("parent-a"))
                val secondParent = caseRepository.save(newCase("parent-b"))

                caseLinkRepository.save(CaseLink.of(refinement.id, firstParent.id, CaseLinkRelation.REFINED_CASE))

                shouldThrowAny {
                    caseLinkRepository.save(CaseLink.of(refinement.id, secondParent.id, CaseLinkRelation.REFINED_CASE))
                }
            }

            it("rejects a duplicate link between the same pair of cases") {
                val parent = caseRepository.save(newCase("parent"))
                val refinement = caseRepository.save(newCase("refinement"))

                caseLinkRepository.save(CaseLink.of(refinement.id, parent.id, CaseLinkRelation.REFINED_CASE))

                shouldThrowAny {
                    caseLinkRepository.save(CaseLink.of(parent.id, refinement.id, CaseLinkRelation.REFINEMENT))
                }
            }

            it("rejects a link of a case to itself") {
                val case = caseRepository.save(newCase("self"))

                shouldThrowAny {
                    caseLinkRepository.save(
                        CaseLink(fromCaseId = case.id, toCaseId = case.id, linkType = CaseLinkType.REFINEMENT)
                    )
                }
            }

            it("deletes links when a linked case is deleted") {
                val parent = caseRepository.save(newCase("parent"))
                val refinement = caseRepository.save(newCase("refinement"))
                caseLinkRepository.save(CaseLink.of(refinement.id, parent.id, CaseLinkRelation.REFINED_CASE))

                caseRepository.delete(parent)

                caseLinkRepository.count() shouldBeExactly 0
            }

            it("finds which of the given cases have a refinement parent") {
                val parent = caseRepository.save(newCase("parent"))
                val refinements = listOf("ref-a", "ref-b").map { caseRepository.save(newCase(it)) }
                val standalone = caseRepository.save(newCase("standalone"))
                caseLinkRepository.saveAll(
                    refinements.map { CaseLink.of(it.id, parent.id, CaseLinkRelation.REFINED_CASE) }
                )

                caseLinkRepository.findByFromCaseIdAndLinkType(refinements.first().id, CaseLinkType.REFINEMENT)
                    .single().toCaseId shouldBe parent.id

                caseLinkRepository.findByFromCaseIdInAndLinkType(
                    listOf(parent.id, standalone.id) + refinements.map { it.id },
                    CaseLinkType.REFINEMENT,
                ).map { it.fromCaseId }.shouldContainExactlyInAnyOrder(refinements.map { it.id })
            }
        }

        describe("countExportedSiblings") {
            it("counts only other refinements of the same parent that have a non-reset export") {
                val parent = caseRepository.save(newCase("parent"))
                val exported = caseRepository.save(newCase("ref-exported"))
                val resetExport = caseRepository.save(newCase("ref-reset"))
                val neverExported = caseRepository.save(newCase("ref-fresh"))
                val current = caseRepository.save(newCase("ref-current"))
                listOf(exported, resetExport, neverExported, current).forEach {
                    caseLinkRepository.save(CaseLink.of(it.id, parent.id, CaseLinkRelation.REFINED_CASE))
                }

                logExport(exported, "Veneer")
                logExport(exported, "Retainer")
                logExport(resetExport, "Veneer")
                logExport(current, "Veneer")
                caseHistoryRepository.resetExportedCaseHistory(resetExport.code)

                caseLinkRepository.countExportedSiblings(
                    parentCaseId = parent.id,
                    excludedCaseId = current.id,
                    linkType = CaseLinkType.REFINEMENT,
                ) shouldBeExactly 1
            }

            it("does not count exports of refinements of another parent") {
                val parent = caseRepository.save(newCase("parent"))
                val current = caseRepository.save(newCase("ref-current"))
                caseLinkRepository.save(CaseLink.of(current.id, parent.id, CaseLinkRelation.REFINED_CASE))

                val otherParent = caseRepository.save(newCase("other-parent"))
                val otherRefinement = caseRepository.save(newCase("other-ref"))
                caseLinkRepository.save(CaseLink.of(otherRefinement.id, otherParent.id, CaseLinkRelation.REFINED_CASE))
                logExport(otherRefinement, "Veneer")
                logExport(parent, "Veneer")

                caseLinkRepository.countExportedSiblings(
                    parentCaseId = parent.id,
                    excludedCaseId = current.id,
                    linkType = CaseLinkType.REFINEMENT,
                ) shouldBeExactly 0
            }
        }

        describe("findLinksForCases") {
            it("returns each link once with both ends resolved, matching cases from either side") {
                val parent = caseRepository.save(newCase("parent"))
                val refinementA = caseRepository.save(newCase("ref-a"))
                val refinementB = caseRepository.save(newCase("ref-b"))
                val unlinked = caseRepository.save(newCase("unlinked"))
                val linkA = caseLinkRepository.save(CaseLink.of(refinementA.id, parent.id, CaseLinkRelation.REFINED_CASE))
                caseLinkRepository.save(CaseLink.of(refinementB.id, parent.id, CaseLinkRelation.REFINED_CASE))

                caseLinkRepository.findLinksForCases(listOf(parent.id, refinementA.id, refinementB.id, unlinked.id))
                    .map { Triple(it.fromCaseCode, it.toCaseCode, it.linkType) }
                    .shouldContainExactlyInAnyOrder(
                        listOf(
                            Triple("ref-a", "parent", CaseLinkType.REFINEMENT),
                            Triple("ref-b", "parent", CaseLinkType.REFINEMENT),
                        )
                    )

                caseLinkRepository.findLinksForCases(listOf(parent.id)).map { it.fromCaseCode }
                    .shouldContainExactlyInAnyOrder(listOf("ref-a", "ref-b"))

                val refinementRow = caseLinkRepository.findLinksForCases(listOf(refinementA.id)).single()
                refinementRow.fromCaseId shouldBe refinementA.id
                refinementRow.toCaseCode shouldBe "parent"
                refinementRow.createdAt.toInstant().truncatedTo(ChronoUnit.MILLIS) shouldBe
                    linkA.createdAt.toInstant().truncatedTo(ChronoUnit.MILLIS)

                caseLinkRepository.findLinksForCases(listOf(unlinked.id)).shouldBeEmpty()
            }
        }
    }
}
