package io.smileinspector.cms.controller

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.extensions.testcontainers.perProject
import io.kotest.matchers.shouldBe
import io.micronaut.context.env.Environment
import io.micronaut.data.model.Pageable
import io.micronaut.http.HttpRequest
import io.micronaut.http.HttpStatus
import io.micronaut.http.client.HttpClient
import io.micronaut.http.client.annotation.Client
import io.micronaut.http.client.exceptions.HttpClientResponseException
import io.micronaut.security.authentication.Authentication
import io.micronaut.security.utils.SecurityService
import io.micronaut.test.annotation.MockBean
import io.micronaut.test.extensions.kotest5.annotation.MicronautTest
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkClass
import io.smileinspector.cms.auth.permission.Permission
import io.smileinspector.cms.client.PatientViewerApiClient
import io.smileinspector.cms.client.dto.DeleteRelocatedPatientViewerFilesRequestDto
import io.smileinspector.cms.client.dto.RelocatePatientViewerFilesRequestDto
import io.smileinspector.cms.config.PostgresTestContainer
import io.smileinspector.cms.dto.CaseDto
import io.smileinspector.cms.dto.CopyCaseFilesRequestDto
import io.smileinspector.cms.dto.LockStateDto
import io.smileinspector.cms.dto.MoveCaseFilesRequestDto
import io.smileinspector.cms.entity.Case
import io.smileinspector.cms.entity.CaseFile
import io.smileinspector.cms.entity.CaseFileStatus
import io.smileinspector.cms.entity.CaseTag
import io.smileinspector.cms.mock.MockPatientViewerApiClient
import io.smileinspector.cms.repository.CaseFileRepository
import io.smileinspector.cms.repository.CaseHistoryRepository
import io.smileinspector.cms.repository.CaseRepository
import io.smileinspector.cms.repository.CaseTagRepository
import io.smileinspector.cms.service.CaseService
import io.smileinspector.cms.service.StorageService
import kotlinx.coroutines.delay
import java.util.Optional
import java.util.UUID

@MicronautTest(transactional = false, environments = [Environment.TEST])
class CaseFilesRelocationControllerTest(
    @param:Client("/") private val client: HttpClient,
    private val caseService: CaseService,
    private val caseRepository: CaseRepository,
    private val caseFileRepository: CaseFileRepository,
    private val caseTagRepository: CaseTagRepository,
    private val caseHistoryRepository: CaseHistoryRepository,
    private val securityService: SecurityService,
    private val storageService: StorageService,
    patientViewerApiClient: PatientViewerApiClient,
) : DescribeSpec() {

    private val patientViewer = patientViewerApiClient as MockPatientViewerApiClient

    companion object {
        private val postgres = PostgresTestContainer()
        private val TEST_USER_UID = UUID.fromString("00000000-0000-0000-0000-000000000001")
        private val TEST_ACCOUNT_UID = UUID.fromString("00000000-0000-0000-0000-000000000002")

        init {
            postgres.start()
        }
    }

    init {
        register(postgres.instance.perProject())

        describe("POST /v1/cases/{caseCode}/files/move-to-region") {
            it("[202] copies every file to the new region, switches the region, deletes the old files and unlocks") {
                mockAuth(Permission.ACCOUNT_ADMIN)
                val case = createCase("a.stl", "dir/b.stl")
                val keys = listOf("${case.code}/a.stl", "${case.code}/dir/b.stl")

                val lockState = move(case.code, "custom-region")

                lockState.isSyncing shouldBe true
                awaitUnlocked(case)
                regionOf(case) shouldBe "custom-region"
                relocationHistory(case) shouldBe listOf("MOVE" to "COMPLETED")
                keys.forEach { coVerify(exactly = 1) { storageService.copyFile("test-region", it, "custom-region", it) } }
                coVerify(exactly = 1) { storageService.deleteFiles("test-region", match { it.toSet() == keys.toSet() }) }
                caseFileRepository.findAllByCaseId(case.id).map { it.key }.toSet() shouldBe setOf("a.stl", "dir/b.stl")
            }

            it("[202] only switches the region when both regions share the same storage") {
                mockAuth(Permission.ACCOUNT_ADMIN)
                val case = createCase("a.stl")
                coEvery { storageService.isSameStore("test-region", "custom-region") } returns true

                move(case.code, "custom-region")

                awaitUnlocked(case)
                regionOf(case) shouldBe "custom-region"
                coVerify(exactly = 0) { storageService.copyFile(any<String>(), "${case.code}/a.stl", any<String>(), any()) }
                coVerify(exactly = 0) { storageService.deleteFiles(any(), listOf("${case.code}/a.stl")) }
            }

            it("[202] keeps the region and the old files and removes the partial copy when copying fails") {
                mockAuth(Permission.ACCOUNT_ADMIN)
                val case = createCase("a.stl", "b.stl")
                coEvery { storageService.copyFile(any<String>(), "${case.code}/b.stl", any<String>(), any()) } throws
                    RuntimeException("boom")

                move(case.code, "custom-region")

                awaitUnlocked(case)
                regionOf(case) shouldBe "test-region"
                relocationHistory(case) shouldBe listOf("MOVE" to "FAILED")
                coVerify(exactly = 1) { storageService.deleteFiles("custom-region", listOf("${case.code}/a.stl")) }
                coVerify(exactly = 0) { storageService.deleteFiles("test-region", any()) }
            }

            it("[202] relocates the patient viewer shares first and deletes their old files after the move") {
                mockAuth(Permission.ACCOUNT_ADMIN)
                val case = createCase("a.stl")
                patientViewer.sharesByCaseCode[case.code] = listOf("GR1", "GR2")

                move(case.code, "custom-region")

                awaitUnlocked(case)
                regionOf(case) shouldBe "custom-region"
                patientViewer.relocationsOf(case.code) shouldBe
                    listOf(RelocatePatientViewerFilesRequestDto("test-region", "custom-region"))
                patientViewer.deletionsOf(case.code) shouldBe
                    listOf(DeleteRelocatedPatientViewerFilesRequestDto("test-region", listOf("GR1", "GR2")))
            }

            it("[202] does not ask to delete patient viewer files when the case has no shares") {
                mockAuth(Permission.ACCOUNT_ADMIN)
                val case = createCase("a.stl")

                move(case.code, "custom-region")

                awaitUnlocked(case)
                patientViewer.relocationsOf(case.code).size shouldBe 1
                patientViewer.deletionsOf(case.code) shouldBe emptyList()
            }

            it("[202] fails before copying the case files when the patient viewer relocation fails") {
                mockAuth(Permission.ACCOUNT_ADMIN)
                val case = createCase("a.stl")
                patientViewer.failingCaseCodes += case.code

                move(case.code, "custom-region")

                awaitUnlocked(case)
                regionOf(case) shouldBe "test-region"
                relocationHistory(case) shouldBe listOf("MOVE" to "FAILED")
                coVerify(exactly = 0) { storageService.copyFile(any<String>(), "${case.code}/a.stl", any<String>(), any()) }
                coVerify(exactly = 0) { storageService.deleteFiles("test-region", any()) }
                patientViewer.deletionsOf(case.code) shouldBe emptyList()
            }

            it("[202] keeps the old patient viewer files when copying the case files fails") {
                mockAuth(Permission.ACCOUNT_ADMIN)
                val case = createCase("a.stl")
                patientViewer.sharesByCaseCode[case.code] = listOf("GR1")
                coEvery { storageService.copyFile(any<String>(), "${case.code}/a.stl", any<String>(), any()) } throws
                    RuntimeException("boom")

                move(case.code, "custom-region")

                awaitUnlocked(case)
                regionOf(case) shouldBe "test-region"
                relocationHistory(case) shouldBe listOf("MOVE" to "FAILED")
                patientViewer.deletionsOf(case.code) shouldBe emptyList()
            }

            it("[423] rejects a locked case") {
                mockAuth(Permission.ACCOUNT_ADMIN)
                val case = createCase("a.stl")
                caseRepository.update(case.copy(isLocked = true, lockedByUid = TEST_USER_UID))

                shouldFail(HttpStatus.LOCKED) { move(case.code, "custom-region") }
            }

            it("[423] rejects a case that is being synchronized") {
                mockAuth(Permission.ACCOUNT_ADMIN)
                val case = createCase("a.stl")
                caseRepository.update(case.copy(isSyncing = true, syncStartedByUid = TEST_USER_UID))

                shouldFail(HttpStatus.LOCKED) { move(case.code, "custom-region") }
            }

            it("[423] rejects a case with pending files and leaves it unlocked") {
                mockAuth(Permission.ACCOUNT_ADMIN)
                val case = createCase("a.stl")
                caseFileRepository.save(CaseFile.from(case, "pending.stl").copy(status = CaseFileStatus.PENDING))

                shouldFail(HttpStatus.LOCKED) { move(case.code, "custom-region") }

                caseRepository.findById(case.id)!!.isSyncing shouldBe false
            }

            it("[400] rejects the current region and a region not enabled for the account") {
                mockAuth(Permission.ACCOUNT_ADMIN)
                val case = createCase("a.stl")

                shouldFail(HttpStatus.BAD_REQUEST) { move(case.code, "test-region") }
                shouldFail(HttpStatus.BAD_REQUEST) { move(case.code, "hidden-region") }
            }

            it("[403] rejects a case of another account") {
                mockAuth(Permission.ROOT_ADMIN)
                val case = createCase("a.stl")
                caseRepository.update(case.copy(accountUid = UUID.randomUUID()))

                shouldFail(HttpStatus.FORBIDDEN) { move(case.code, "custom-region") }
            }
        }

        describe("POST /v1/cases/{caseCode}/files/copy-to-region") {
            it("[202] copies the files to the new region and keeps the old ones") {
                mockAuth(Permission.ROOT_ADMIN)
                val case = createCase("a.stl")

                copy(case.code, TEST_ACCOUNT_UID, "custom-region").isSyncing shouldBe true

                awaitUnlocked(case)
                regionOf(case) shouldBe "custom-region"
                coVerify(exactly = 1) {
                    storageService.copyFile("test-region", "${case.code}/a.stl", "custom-region", "${case.code}/a.stl")
                }
                coVerify(exactly = 0) { storageService.deleteFiles(any(), listOf("${case.code}/a.stl")) }
            }

            it("[202] relocates the patient viewer shares and keeps their old files") {
                mockAuth(Permission.ROOT_ADMIN)
                val case = createCase("a.stl")
                patientViewer.sharesByCaseCode[case.code] = listOf("GR1")

                copy(case.code, TEST_ACCOUNT_UID, "custom-region")

                awaitUnlocked(case)
                patientViewer.relocationsOf(case.code) shouldBe
                    listOf(RelocatePatientViewerFilesRequestDto("test-region", "custom-region"))
                patientViewer.deletionsOf(case.code) shouldBe emptyList()
            }

            it("[400] rejects an account the case does not belong to") {
                mockAuth(Permission.ROOT_ADMIN)
                val case = createCase("a.stl")

                shouldFail(HttpStatus.BAD_REQUEST) { copy(case.code, UUID.randomUUID(), "custom-region") }
            }

            it("[403] rejects a caller that is not a root admin") {
                mockAuth(Permission.ACCOUNT_ADMIN)
                val case = createCase("a.stl")

                shouldFail(HttpStatus.FORBIDDEN) { copy(case.code, TEST_ACCOUNT_UID, "custom-region") }
            }
        }
    }

    private suspend fun createCase(vararg fileKeys: String): Case {
        stubStorage()
        val created = caseService.create(CaseDto(patientFirstName = "Region", patientLastName = "Owner", caseName = "Region Case"))
        val case = caseRepository.findOneByCode(created.code).get()
        fileKeys.forEach { caseFileRepository.save(CaseFile.from(case, it).copy(status = CaseFileStatus.UPLOADED)) }
        return case
    }

    private fun stubStorage() {
        coEvery { storageService.regionOf(any()) } coAnswers {
            caseTagRepository.findByCaseIdAndNameText(firstArg<Case>().id, CaseTag.REGION)?.valueText
        }
        coEvery { storageService.isSameStore(any(), any()) } returns false
        coEvery { storageService.copyFile(any<String>(), any(), any<String>(), any()) } returns Unit
        coEvery { storageService.deleteFiles(any(), any()) } returns Unit
    }

    private suspend fun relocationHistory(case: Case): List<Pair<Any?, Any?>> =
        caseHistoryRepository.findAllByCaseCode(case.code, Pageable.UNPAGED).content
            .filter { it.payload.containsKey("filesRelocation") }
            .map { it.payload["filesRelocation"] to it.payload["filesRelocationStatus"] }

    private suspend fun regionOf(case: Case): String? =
        caseTagRepository.findByCaseIdAndNameText(case.id, CaseTag.REGION)?.valueText

    private suspend fun awaitUnlocked(case: Case) {
        repeat(100) {
            if (!caseRepository.findById(case.id)!!.isSyncing) return
            delay(50)
        }
        error("Case ${case.code} is still locked")
    }

    private fun move(caseCode: String, region: String): LockStateDto =
        client.toBlocking().retrieve(
            HttpRequest.POST("/v1/cases/$caseCode/files/move-to-region", MoveCaseFilesRequestDto(region)),
            LockStateDto::class.java,
        )

    private fun copy(caseCode: String, accountUid: UUID, region: String): LockStateDto =
        client.toBlocking().retrieve(
            HttpRequest.POST("/v1/cases/$caseCode/files/copy-to-region", CopyCaseFilesRequestDto(region, accountUid)),
            LockStateDto::class.java,
        )

    private fun shouldFail(status: HttpStatus, call: () -> Unit) {
        shouldThrow<HttpClientResponseException> { call() }.status shouldBe status
    }

    @MockBean(StorageService::class)
    fun storageService(): StorageService = mockk(relaxed = true)

    private fun mockAuth(vararg permissions: String) {
        val mockAuth = mockkClass(Authentication::class)
        every { mockAuth.name } returns "test-user"
        every { mockAuth.roles } returns permissions.toList() + Permission.VIEW_ALL_ACCOUNT_CASES
        every { mockAuth.attributes } returns mapOf(
            "userUid" to TEST_USER_UID,
            "accountUid" to TEST_ACCOUNT_UID,
        )
        every { securityService.authentication } returns Optional.of(mockAuth)
    }
}
