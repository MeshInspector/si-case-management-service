package io.smileinspector.cms.repository

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.extensions.testcontainers.perProject
import io.kotest.matchers.shouldBe
import io.micronaut.context.env.Environment
import io.micronaut.test.extensions.kotest5.annotation.MicronautTest
import io.smileinspector.cms.config.CaseTableCleaner
import io.smileinspector.cms.config.PostgresTestContainer
import io.smileinspector.cms.controller.external.FolderPath
import io.smileinspector.cms.entity.Case
import io.smileinspector.cms.entity.CaseFile

@MicronautTest(transactional = false, environments = [Environment.TEST])
class CaseFolderRepositoryTest(
    private val caseRepository: CaseRepository,
    private val caseTableCleaner: CaseTableCleaner,
    private val caseFileRepository: CaseFileRepository,
) : DescribeSpec() {

    companion object {
        private val postgres = PostgresTestContainer()
        init { postgres.start() }
    }

    init {
        register(postgres.instance.perProject())

        beforeTest { caseTableCleaner.deleteAllCasesIncludingDeleted() }

        suspend fun seedCase(): Case = caseRepository.save(
            Case(code = "CASE-1", patientFirstName = "John", patientLastName = "Doe")
        )

        suspend fun addFile(case: Case, key: String) =
            caseFileRepository.save(CaseFile.from(case, key))

        describe("findImmediateFiles / countImmediateFiles") {
            it("returns only files directly in the folder, not in subfolders or root") {
                val case = seedCase()
                addFile(case, "root.txt")
                addFile(case, "contracts/a.pdf")
                addFile(case, "contracts/b.pdf")
                addFile(case, "contracts/legal/c.pdf")

                val files = caseFileRepository.findImmediateFiles(case.id, "contracts/", 0, 50)
                files.map { it.key }.sorted() shouldBe listOf("contracts/a.pdf", "contracts/b.pdf")
                caseFileRepository.countImmediateFiles(case.id, "contracts/") shouldBe 2L
            }

            it("treats root files as parent_path = '' (empty string)") {
                val case = seedCase()
                addFile(case, "root1.txt")
                addFile(case, "root2.txt")
                addFile(case, "contracts/a.pdf")

                caseFileRepository.findImmediateFiles(case.id, "", 0, 50)
                    .map { it.key }.sorted() shouldBe listOf("root1.txt", "root2.txt")
                caseFileRepository.countImmediateFiles(case.id, "") shouldBe 2L
            }

            it("paginates by offset/limit ordered by key") {
                val case = seedCase()
                listOf("dir/a", "dir/b", "dir/c", "dir/d").forEach { addFile(case, it) }

                caseFileRepository.findImmediateFiles(case.id, "dir/", 1, 2)
                    .map { it.key } shouldBe listOf("dir/b", "dir/c")
            }
        }

        describe("findSubfoldersWithStatus") {
            it("lists immediate subfolders with status aggregated over their whole subtree") {
                val case = seedCase()
                addFile(case, "root.txt")
                addFile(case, "contracts/a.pdf")
                addFile(case, "contracts/legal/c.pdf")
                addFile(case, "photos/p1.jpg")

                val subs = caseFileRepository.findSubfoldersWithStatus(case.id, "", "%")
                subs.map { it.subfolder } shouldBe listOf("contracts", "photos")
                subs.all { it.status == "UPLOADED" } shouldBe false
            }

            it("is UPLOADED only when every file in the subtree is UPLOADED") {
                val case = seedCase()
                val f1 = addFile(case, "dir/a.pdf")
                val f2 = addFile(case, "dir/sub/b.pdf")
                caseFileRepository.update(f1.copy(status = io.smileinspector.cms.entity.CaseFileStatus.UPLOADED))
                caseFileRepository.update(f2.copy(status = io.smileinspector.cms.entity.CaseFileStatus.UPLOADED))

                caseFileRepository.findSubfoldersWithStatus(case.id, "", "%")
                    .single { it.subfolder == "dir" }.status shouldBe "UPLOADED"
            }

            it("is SYNCHRONIZING when any descendant is not UPLOADED") {
                val case = seedCase()
                val f1 = addFile(case, "dir/a.pdf")
                addFile(case, "dir/sub/b.pdf")
                caseFileRepository.update(f1.copy(status = io.smileinspector.cms.entity.CaseFileStatus.UPLOADED))

                caseFileRepository.findSubfoldersWithStatus(case.id, "", "%")
                    .single { it.subfolder == "dir" }.status shouldBe "SYNCHRONIZING"
            }

            it("enumerates immediate subfolders relative to a nested prefix") {
                val case = seedCase()
                addFile(case, "contracts/legal/a.pdf")
                addFile(case, "contracts/finance/b.pdf")
                addFile(case, "contracts/top.pdf")

                caseFileRepository.findSubfoldersWithStatus(case.id, "contracts/", "contracts/%")
                    .map { it.subfolder } shouldBe listOf("finance", "legal")
            }
        }

        describe("findSubfoldersWithStatus LIKE-wildcard safety") {
            it("does not treat '_' in the prefix as a wildcard (no sibling subfolders leak in)") {
                val case = seedCase()
                addFile(case, "a_b/sub/x.pdf")   // real subfolder "sub" under "a_b/"
                addFile(case, "axb/wrong/y.pdf") // sibling: '_' must not match 'x'

                caseFileRepository.findSubfoldersWithStatus(case.id, "a_b/", FolderPath.likePrefix("a_b/"))
                    .map { it.subfolder } shouldBe listOf("sub")
            }
        }

        describe("findSubtreeFiles / findKeysMatchingPaths") {
            it("findKeysMatchingPaths matches exact files and folder subtrees in one query, '_' is not a wildcard") {
                val case = seedCase()
                listOf("a_b/x.pdf", "a_b/deep/y.pdf", "axb/keep.pdf", "report.pdf", "root.txt").forEach { addFile(case, it) }

                caseFileRepository.findKeysMatchingPaths(
                    case.id,
                    arrayOf("report.pdf"),
                    arrayOf(FolderPath.likePrefix("a_b/")),
                ).sorted() shouldBe listOf("a_b/deep/y.pdf", "a_b/x.pdf", "report.pdf")
            }

            it("findSubtreeFiles returns the whole subtree under a prefix with status") {
                val case = seedCase()
                val f1 = addFile(case, "dir/a.pdf")
                addFile(case, "dir/sub/b.pdf")
                addFile(case, "other/c.pdf")
                caseFileRepository.update(f1.copy(status = io.smileinspector.cms.entity.CaseFileStatus.UPLOADED))

                val subtree = caseFileRepository.findSubtreeFiles(case.id, FolderPath.likePrefix("dir/"))
                subtree.map { it.key }.sorted() shouldBe listOf("dir/a.pdf", "dir/sub/b.pdf")
                subtree.single { it.key == "dir/a.pdf" }.status shouldBe "UPLOADED"
            }

            it("findSubtreeFiles does not treat '_' in the prefix as a wildcard") {
                val case = seedCase()
                addFile(case, "a_b/x.pdf")
                addFile(case, "axb/keep.pdf")

                caseFileRepository.findSubtreeFiles(case.id, FolderPath.likePrefix("a_b/"))
                    .map { it.key } shouldBe listOf("a_b/x.pdf")
            }
        }
    }
}
