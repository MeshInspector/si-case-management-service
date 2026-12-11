package io.smileinspector.cms.controller

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.extensions.testcontainers.perProject
import io.micronaut.context.env.Environment
import io.micronaut.core.type.Argument
import io.micronaut.data.model.Pageable
import io.micronaut.http.HttpRequest
import io.micronaut.http.HttpStatus
import io.micronaut.http.client.HttpClient
import io.micronaut.http.client.annotation.Client
import io.micronaut.http.client.exceptions.HttpClientResponseException
import io.micronaut.security.authentication.Authentication
import io.micronaut.security.utils.SecurityService
import io.micronaut.test.extensions.kotest5.annotation.MicronautTest
import io.mockk.every
import io.mockk.mockkClass
import io.smileinspector.cms.config.CaseTableCleaner
import io.smileinspector.cms.auth.permission.Permission
import io.smileinspector.cms.config.PostgresTestContainer
import io.smileinspector.cms.dto.CaseDto
import io.smileinspector.cms.dto.CaseFileListResponse
import io.smileinspector.cms.dto.UploadsCompleteDto
import io.smileinspector.cms.dto.FilePathsRequestDto
import io.smileinspector.cms.dto.PresignedUrlResponseDto
import io.smileinspector.cms.dto.ZipFilesBackgroundJobStatusResponse
import io.smileinspector.cms.entity.Case
import io.smileinspector.cms.entity.CaseEventType
import io.smileinspector.cms.entity.CaseFileStatus
import io.smileinspector.cms.dto.CaseFileResponse
import io.smileinspector.cms.repository.CaseFileRepository
import io.smileinspector.cms.repository.CaseHistoryRepository
import io.smileinspector.cms.service.CaseService
import java.util.UUID
import javax.lang.model.type.NullType
import io.smileinspector.cms.repository.CaseRepository
import java.time.OffsetDateTime
import java.util.Optional

@MicronautTest(transactional = false, environments = [Environment.TEST])
class CaseFilesControllerTest(
    @Client("/") private val client: HttpClient,
    val caseRepository: CaseRepository,
    private val caseTableCleaner: CaseTableCleaner,
    val caseService: CaseService,
    val caseFileRepository: CaseFileRepository,
    val caseHistoryRepository: CaseHistoryRepository,
    val securityService: SecurityService,
) : DescribeSpec() {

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

        beforeTest {
            caseTableCleaner.deleteAllCasesIncludingDeleted()
        }

        describe("POST /v1/cases/{caseCode}/uploads/presigned-urls") {
            it("should create files and return upload URLs") {
                // Given
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "Smith",
                    patientFirstName = "John",
                    patientLastName = "Doe",
                    externalId = "REF123",
                    caseName = "Test Case 1"
                )
                val createdCase = caseService.create(caseDto)

                val startDto = FilePathsRequestDto(
                    filePaths = setOf("file1.pdf", "file2.jpg")
                )

                val request = HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/presigned-urls", startDto)
                val response = client.toBlocking().exchange(request, Argument.listOf(PresignedUrlResponseDto::class.java))

                // Then
                response.status shouldBe HttpStatus.CREATED
                response.body() shouldNotBe null
                response.body()!!.size shouldBe 2

                val files = response.body()!!
                files[0].filePath shouldBe "file1.pdf"
                files[1].filePath shouldBe "file2.jpg"
                files.forEach { file ->
                    file.uid shouldNotBe null
                    file.url shouldNotBe null
                    file.url shouldNotBe ""
                }

                // Verify files are created in database
                val dbFiles = caseFileRepository.findAllByCaseId(createdCase.id, Pageable.UNPAGED)
                dbFiles.content.size shouldBe 2
                dbFiles.content.forEach { file ->
                    file.status shouldBe CaseFileStatus.PENDING
                    file.case.code shouldBe createdCase.code
                }
            }

            it("[423] should fail to create upload URLs when case is locked by another user") {
                // Given
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "Locked",
                    patientFirstName = "John",
                    patientLastName = "Locked",
                    externalId = "REF-LOCKED",
                    caseName = "Locked Case"
                )
                val createdCase = caseService.create(caseDto)

                lockCaseByOtherUser(createdCase.code)

                val startDto = FilePathsRequestDto(
                    filePaths = setOf("locked-file.pdf")
                )

                // When & Then
                val exception = shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/presigned-urls", startDto)
                    client.toBlocking().exchange(request, Argument.listOf(PresignedUrlResponseDto::class.java))
                }

                exception.status shouldBe HttpStatus.LOCKED
            }

            it("[423] admin cannot create upload URLs when case is locked by another user") {
                // Given
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "AdminLocked",
                    patientFirstName = "John",
                    patientLastName = "AdminLocked",
                    externalId = "REF-ADMIN-LOCKED",
                    caseName = "Admin Locked Case"
                )
                val createdCase = caseService.create(caseDto)

                lockCaseByOtherUser(createdCase.code)

                // Switch to admin user
                val authMock = mockkClass(Authentication::class)
                every { authMock.name } returns "admin-user"
                every { authMock.roles } returns listOf(Permission.ROOT_ADMIN, Permission.VIEW_ALL_ACCOUNT_CASES)
                every { authMock.attributes } returns mapOf(
                    "userUid" to TEST_USER_UID,
                    "accountUid" to TEST_ACCOUNT_UID,
                )
                every { securityService.authentication } returns Optional.of(authMock)

                val startDto = FilePathsRequestDto(
                    filePaths = setOf("admin-locked-file.pdf")
                )

                // Admin should NOT be able to create upload URLs for locked case
                val exception = shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/presigned-urls", startDto)
                    client.toBlocking().exchange(request, Argument.listOf(PresignedUrlResponseDto::class.java))
                }

                exception.status shouldBe HttpStatus.LOCKED
            }

            it("should return existing file when key already exists") {
                // Given
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "Brown",
                    patientFirstName = "Alice",
                    patientLastName = "Johnson",
                    externalId = "REF789",
                    caseName = "Test Case 2"
                )
                val createdCase = caseService.create(caseDto)

                val startDto = FilePathsRequestDto(
                    filePaths = setOf("duplicate.pdf")
                )

                // Create first file
                val firstRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/presigned-urls", startDto)
                val firstResponse =
                    client.toBlocking().exchange(firstRequest, Argument.listOf(PresignedUrlResponseDto::class.java))

                val firstFileUid = firstResponse.body()!![0].uid

                // When - try to create the same file again
                val secondRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/presigned-urls", startDto)
                val secondResponse =
                    client.toBlocking().exchange(secondRequest, Argument.listOf(PresignedUrlResponseDto::class.java))

                // Then - should return the same file
                secondResponse.status shouldBe HttpStatus.CREATED
                secondResponse.body()!![0].uid shouldBe firstFileUid
                secondResponse.body()!![0].filePath shouldBe "duplicate.pdf"
            }

            it("should return 404 when case not found") {
                // Given
                val nonExistentCaseCode = "NONEXISTENT"
                val startDto = FilePathsRequestDto(
                    filePaths = setOf("file.pdf")
                )

                // When & Then
                val exception = shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.POST("/v1/cases/$nonExistentCaseCode/uploads/presigned-urls", startDto)
                    client.toBlocking().exchange(request, Argument.listOf(PresignedUrlResponseDto::class.java))
                }

                exception.status shouldBe HttpStatus.NOT_FOUND
            }
        }

        describe("POST /v1/cases/{caseCode}/uploads/complete") {
            it("should complete file uploads") {
                // Given
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "Johnson",
                    patientFirstName = "Jane",
                    patientLastName = "Smith",
                    externalId = "REF456",
                    caseName = "Test Case 3"
                )
                val createdCase = caseService.create(caseDto)

                val startDto = FilePathsRequestDto(
                    filePaths = setOf("file3.pdf")
                )

                val startRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/presigned-urls", startDto)
                val startResponse =
                    client.toBlocking().exchange(startRequest, Argument.listOf(PresignedUrlResponseDto::class.java))

                val fileUid = startResponse.body()[0].uid

                val completeDto = UploadsCompleteDto(
                    uids = listOf(fileUid)
                )
                val completeRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/complete", completeDto)
                val response = client.toBlocking().exchange(completeRequest, String::class.java)

                // Then
                response.status shouldBe HttpStatus.NO_CONTENT

                // Verify file status is updated
                val dbFile = caseFileRepository.findOneByCaseIdAndUid(createdCase.id, fileUid)
                dbFile.isPresent shouldBe true
                dbFile.get().status shouldBe CaseFileStatus.UPLOADED

                val historyPage = caseHistoryRepository.findAllByCaseCode(createdCase.code, Pageable.unpaged())
                val allEvents = historyPage.toList()
                val uploadedEvent = allEvents.find { ev -> ev.eventType == CaseEventType.FILE_UPLOADED }
                uploadedEvent?.let { ev ->
                    ev.actorUid shouldBe TEST_USER_UID
                    ev.payload["fileName"] shouldBe "file3.pdf"
                } ?: error("Expected FILE_UPLOADED event not found")
            }

            it("[423] should fail to complete uploads when case is locked by another user") {
                // Given
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "CompleteLocked",
                    patientFirstName = "Jane",
                    patientLastName = "CompleteLocked",
                    externalId = "REF-COMPLETE-LOCKED",
                    caseName = "Complete Locked Case"
                )
                val createdCase = caseService.create(caseDto)

                val startDto = FilePathsRequestDto(
                    filePaths = setOf("complete-locked-file.pdf")
                )

                val startRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/presigned-urls", startDto)
                val startResponse =
                    client.toBlocking().exchange(startRequest, Argument.listOf(PresignedUrlResponseDto::class.java))

                val fileUid = startResponse.body()[0].uid

                lockCaseByOtherUser(createdCase.code)

                val completeDto = UploadsCompleteDto(
                    uids = listOf(fileUid)
                )

                // When & Then
                val exception = shouldThrow<HttpClientResponseException> {
                    val completeRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/complete", completeDto)
                    client.toBlocking().exchange(completeRequest, String::class.java)
                }

                exception.status shouldBe HttpStatus.LOCKED
            }

            it("[423] admin cannot complete uploads when case is locked by another user") {
                // Given
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "AdminComplete",
                    patientFirstName = "Jane",
                    patientLastName = "AdminComplete",
                    externalId = "REF-ADMIN-COMPLETE",
                    caseName = "Admin Complete Case"
                )
                val createdCase = caseService.create(caseDto)

                val startDto = FilePathsRequestDto(
                    filePaths = setOf("admin-complete-file.pdf")
                )

                val startRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/presigned-urls", startDto)
                val startResponse =
                    client.toBlocking().exchange(startRequest, Argument.listOf(PresignedUrlResponseDto::class.java))

                val fileUid = startResponse.body()[0].uid

                lockCaseByOtherUser(createdCase.code)

                // Switch to admin user
                val authMock = mockkClass(Authentication::class)
                every { authMock.name } returns "admin-user"
                every { authMock.roles } returns listOf(Permission.ROOT_ADMIN, Permission.VIEW_ALL_ACCOUNT_CASES)
                every { authMock.attributes } returns mapOf(
                    "userUid" to TEST_USER_UID,
                    "accountUid" to TEST_ACCOUNT_UID,
                )
                every { securityService.authentication } returns Optional.of(authMock)

                val completeDto = UploadsCompleteDto(
                    uids = listOf(fileUid)
                )

                // Admin should NOT be able to complete uploads for locked case
                val exception = shouldThrow<HttpClientResponseException> {
                    val completeRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/complete", completeDto)
                    client.toBlocking().exchange(completeRequest, String::class.java)
                }

                exception.status shouldBe HttpStatus.LOCKED
            }
        }

        describe("POST /v1/cases/{caseCode}/uploads/presigned-urls with ignoreLock=true") {
            it("[201] should create files and return upload URLs when case is locked by another user") {
                // Given
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "LockFree",
                    patientFirstName = "John",
                    patientLastName = "LockFree",
                    externalId = "REF-LOCK-FREE",
                    caseName = "Lock Free Case"
                )
                val createdCase = caseService.create(caseDto)

                lockCaseByOtherUser(createdCase.code)

                val startDto = FilePathsRequestDto(
                    filePaths = setOf("lock-free-file1.pdf", "lock-free-file2.jpg")
                )

                // When - should work even though case is locked
                val request = HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/presigned-urls?ignoreLock=true", startDto)
                val response = client.toBlocking().exchange(request, Argument.listOf(PresignedUrlResponseDto::class.java))

                // Then
                response.status shouldBe HttpStatus.CREATED
                response.body() shouldNotBe null
                response.body()!!.size shouldBe 2

                val files = response.body()!!
                files[0].filePath shouldBe "lock-free-file1.pdf"
                files[1].filePath shouldBe "lock-free-file2.jpg"
                files.forEach { file ->
                    file.uid shouldNotBe null
                    file.url shouldNotBe null
                    file.url shouldNotBe ""
                    file.status shouldBe CaseFileStatus.PENDING
                }

                // Verify files are created in database
                val dbFiles = caseFileRepository.findAllByCaseId(createdCase.id, Pageable.UNPAGED)
                dbFiles.content.size shouldBe 2
                dbFiles.content.forEach { file ->
                    file.status shouldBe CaseFileStatus.PENDING
                    file.case.code shouldBe createdCase.code
                }
            }

            it("[201] lock-free re-upload of an existing file is idempotent when case is not locked") {
                // Given
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "LockFreeIdempotent",
                    patientFirstName = "John",
                    patientLastName = "LockFreeIdempotent",
                    externalId = "REF-LOCK-FREE-IDEMPOTENT",
                    caseName = "Lock Free Idempotent Case"
                )
                val createdCase = caseService.create(caseDto)

                val startDto = FilePathsRequestDto(
                    filePaths = setOf("file_da58b1b0_1upperJaw.stl")
                )

                // Create the file first (case is NOT locked)
                val firstRequest =
                    HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/presigned-urls?ignoreLock=true", startDto)
                val firstResponse =
                    client.toBlocking().exchange(firstRequest, Argument.listOf(PresignedUrlResponseDto::class.java))
                firstResponse.status shouldBe HttpStatus.CREATED
                val firstUid = firstResponse.body()!![0].uid

                // When - re-upload the same file via the lock-free path while the case is still NOT locked
                val secondRequest =
                    HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/presigned-urls?ignoreLock=true", startDto)
                val secondResponse =
                    client.toBlocking().exchange(secondRequest, Argument.listOf(PresignedUrlResponseDto::class.java))

                // Then - no duplicate-key error; the existing row is returned and no duplicate is created
                secondResponse.status shouldBe HttpStatus.CREATED
                secondResponse.body()!!.size shouldBe 1
                secondResponse.body()!![0].uid shouldBe firstUid
                secondResponse.body()!![0].filePath shouldBe "file_da58b1b0_1upperJaw.stl"

                val dbFiles = caseFileRepository.findAllByCaseId(createdCase.id, Pageable.UNPAGED)
                dbFiles.content.size shouldBe 1
            }

            it("[400] should fail when trying to upload existing files when case is locked") {
                // Given
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "Existing",
                    patientFirstName = "Jane",
                    patientLastName = "Existing",
                    externalId = "REF-EXISTING",
                    caseName = "Existing Files Case"
                )
                val createdCase = caseService.create(caseDto)

                val existingFilePath = "existing-file.pdf"
                val startDto = FilePathsRequestDto(
                    filePaths = setOf(existingFilePath)
                )

                // Create file first using regular endpoint
                val firstRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/presigned-urls", startDto)
                val firstResponse =
                    client.toBlocking().exchange(firstRequest, Argument.listOf(PresignedUrlResponseDto::class.java))
                firstResponse.status shouldBe HttpStatus.CREATED

                // Lock the case by a different user so the existing-file check is triggered
                lockCaseByOtherUser(createdCase.code)

                val exception = shouldThrow<HttpClientResponseException> {
                    val lockFreeRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/presigned-urls?ignoreLock=true", startDto)
                    client.toBlocking().exchange(lockFreeRequest, Argument.listOf(PresignedUrlResponseDto::class.java))
                }

                // Then
                exception.status shouldBe HttpStatus.BAD_REQUEST
                exception.message shouldNotBe null
                exception.message!!.contains("Cannot upload files that already exist") shouldBe true
                exception.message!!.contains(existingFilePath) shouldBe true
            }

            it("[400] should fail when trying to upload multiple files where some already exist when case is locked") {
                // Given
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "Partial",
                    patientFirstName = "Bob",
                    patientLastName = "Partial",
                    externalId = "REF-PARTIAL",
                    caseName = "Partial Existing Case"
                )
                val createdCase = caseService.create(caseDto)

                val existingFile = "existing-partial.pdf"
                val newFile = "new-partial.jpg"

                // Create one file first
                val firstDto = FilePathsRequestDto(filePaths = setOf(existingFile))
                val firstRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/presigned-urls", firstDto)
                val firstResponse =
                    client.toBlocking().exchange(firstRequest, Argument.listOf(PresignedUrlResponseDto::class.java))
                firstResponse.status shouldBe HttpStatus.CREATED

                // Lock the case by a different user so the existing-file check is triggered
                lockCaseByOtherUser(createdCase.code)

                // When - try to upload both existing and new file while case is locked
                val mixedDto = FilePathsRequestDto(filePaths = setOf(existingFile, newFile))
                val exception = shouldThrow<HttpClientResponseException> {
                    val lockFreeRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/presigned-urls?ignoreLock=true", mixedDto)
                    client.toBlocking().exchange(lockFreeRequest, Argument.listOf(PresignedUrlResponseDto::class.java))
                }

                // Then
                exception.status shouldBe HttpStatus.BAD_REQUEST
                exception.message shouldNotBe null
                exception.message!!.contains("Cannot upload files that already exist") shouldBe true
                exception.message!!.contains(existingFile) shouldBe true
            }

            it("[404] should return 404 when case not found") {
                // Given
                val nonExistentCaseCode = "NONEXISTENT-LOCK-FREE"
                val startDto = FilePathsRequestDto(
                    filePaths = setOf("file.pdf")
                )

                // When & Then
                val exception = shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.POST("/v1/cases/$nonExistentCaseCode/uploads/presigned-urls?ignoreLock=true", startDto)
                    client.toBlocking().exchange(request, Argument.listOf(PresignedUrlResponseDto::class.java))
                }

                exception.status shouldBe HttpStatus.NOT_FOUND
            }
        }

        describe("POST /v1/cases/{caseCode}/uploads/complete with ignoreLock=true") {
            it("[204] should complete file uploads when case is locked by another user") {
                // Given
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "CompleteLockFree",
                    patientFirstName = "Alice",
                    patientLastName = "CompleteLockFree",
                    externalId = "REF-COMPLETE-LOCK-FREE",
                    caseName = "Complete Lock Free Case"
                )
                val createdCase = caseService.create(caseDto)

                val startDto = FilePathsRequestDto(
                    filePaths = setOf("complete-lock-free-file.pdf")
                )

                // Start upload using ignoreLock=true
                val startRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/presigned-urls?ignoreLock=true", startDto)
                val startResponse =
                    client.toBlocking().exchange(startRequest, Argument.listOf(PresignedUrlResponseDto::class.java))
                startResponse.status shouldBe HttpStatus.CREATED

                val fileUid = startResponse.body()[0].uid

                lockCaseByOtherUser(createdCase.code)

                val completeDto = UploadsCompleteDto(
                    uids = listOf(fileUid)
                )

                // When - should work even though case is locked
                val completeRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/complete?ignoreLock=true", completeDto)
                val response = client.toBlocking().exchange(completeRequest, String::class.java)

                // Then
                response.status shouldBe HttpStatus.NO_CONTENT

                // Verify file status is updated
                val dbFile = caseFileRepository.findOneByCaseIdAndUid(createdCase.id, fileUid)
                dbFile.isPresent shouldBe true
                dbFile.get().status shouldBe CaseFileStatus.UPLOADED

                val historyPage = caseHistoryRepository.findAllByCaseCode(createdCase.code, Pageable.unpaged())
                val allEvents = historyPage.toList()
                val uploadedEvent = allEvents.find { ev -> ev.eventType == CaseEventType.FILE_UPLOADED }
                uploadedEvent?.let { ev ->
                    ev.actorUid shouldBe TEST_USER_UID
                    ev.payload["fileName"] shouldBe "complete-lock-free-file.pdf"
                } ?: error("Expected FILE_UPLOADED event not found")
            }

            it("[204] should complete multiple file uploads when case is locked") {
                // Given
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "MultiComplete",
                    patientFirstName = "Bob",
                    patientLastName = "MultiComplete",
                    externalId = "REF-MULTI-COMPLETE",
                    caseName = "Multi Complete Case"
                )
                val createdCase = caseService.create(caseDto)

                val startDto = FilePathsRequestDto(
                    filePaths = setOf("multi-file1.pdf", "multi-file2.jpg", "multi-file3.png")
                )

                // Start uploads using ignoreLock=true
                val startRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/presigned-urls?ignoreLock=true", startDto)
                val startResponse =
                    client.toBlocking().exchange(startRequest, Argument.listOf(PresignedUrlResponseDto::class.java))
                startResponse.status shouldBe HttpStatus.CREATED

                val fileUids = startResponse.body().map { it.uid }

                lockCaseByOtherUser(createdCase.code)

                val completeDto = UploadsCompleteDto(
                    uids = fileUids
                )

                // When
                val completeRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/complete?ignoreLock=true", completeDto)
                val response = client.toBlocking().exchange(completeRequest, String::class.java)

                // Then
                response.status shouldBe HttpStatus.NO_CONTENT

                // Verify all files are updated
                fileUids.forEach { uid ->
                    val dbFile = caseFileRepository.findOneByCaseIdAndUid(createdCase.id, uid)
                    dbFile.isPresent shouldBe true
                    dbFile.get().status shouldBe CaseFileStatus.UPLOADED
                }
            }

            it("[404] should return 404 when case not found") {
                // Given
                val nonExistentCaseCode = "NONEXISTENT-COMPLETE"
                val completeDto = UploadsCompleteDto(
                    uids = listOf(UUID.randomUUID())
                )

                // When & Then
                val exception = shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.POST("/v1/cases/$nonExistentCaseCode/uploads/complete?ignoreLock=true", completeDto)
                    client.toBlocking().exchange(request, String::class.java)
                }

                exception.status shouldBe HttpStatus.NOT_FOUND
            }
        }

        describe("DELETE /v1/cases/{caseCode}/files/{fileUid}") {
            it("should delete file successfully") {
                // Given
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "Wilson",
                    patientFirstName = "Bob",
                    patientLastName = "Johnson",
                    externalId = "REF999",
                    caseName = "Test Case 4"
                )
                val createdCase = caseService.create(caseDto)

                val startDto = FilePathsRequestDto(
                    filePaths = setOf("file-to-delete.pdf")
                )

                val startRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/presigned-urls", startDto)
                val startResponse =
                    client.toBlocking().exchange(startRequest, Argument.listOf(PresignedUrlResponseDto::class.java))

                val fileUid = startResponse.body()!![0].uid

                // When
                val deleteRequest = HttpRequest.DELETE<Any>("/v1/cases/${createdCase.code}/files/$fileUid")
                val deleteResponse = client.toBlocking().exchange(deleteRequest, NullType::class.java)

                // Then
                deleteResponse.status shouldBe HttpStatus.NO_CONTENT

                // Verify file is deleted from database
                val dbFile = caseFileRepository.findOneByCaseIdAndUid(createdCase.id, fileUid)
                dbFile.isPresent shouldBe false

                val historyPage = caseHistoryRepository.findAllByCaseCode(createdCase.code, Pageable.unpaged())
                val allEvents = historyPage.toList()
                val deletedEvent = allEvents.find { ev -> ev.eventType == CaseEventType.FILE_DELETED }
                deletedEvent?.let { ev ->
                    ev.actorUid shouldBe TEST_USER_UID
                    ev.payload["fileName"] shouldBe "file-to-delete.pdf"
                } ?: error("Expected FILE_DELETED event not found")
            }

            it("[423] should fail to delete file when case is locked by another user") {
                // Given
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "DeleteLocked",
                    patientFirstName = "Bob",
                    patientLastName = "DeleteLocked",
                    externalId = "REF-DELETE-LOCKED",
                    caseName = "Delete Locked Case"
                )
                val createdCase = caseService.create(caseDto)

                val startDto = FilePathsRequestDto(
                    filePaths = setOf("delete-locked-file.pdf")
                )

                val startRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/presigned-urls", startDto)
                val startResponse =
                    client.toBlocking().exchange(startRequest, Argument.listOf(PresignedUrlResponseDto::class.java))

                val fileUid = startResponse.body()!![0].uid

                lockCaseByOtherUser(createdCase.code)

                // When & Then
                val exception = shouldThrow<HttpClientResponseException> {
                    val deleteRequest = HttpRequest.DELETE<Any>("/v1/cases/${createdCase.code}/files/$fileUid")
                    client.toBlocking().exchange(deleteRequest, String::class.java)
                }

                exception.status shouldBe HttpStatus.LOCKED
            }

            it("[423] admin cannot delete file when case is locked by another user") {
                // Given
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "AdminDelete",
                    patientFirstName = "Bob",
                    patientLastName = "AdminDelete",
                    externalId = "REF-ADMIN-DELETE",
                    caseName = "Admin Delete Case"
                )
                val createdCase = caseService.create(caseDto)

                val startDto = FilePathsRequestDto(
                    filePaths = setOf("admin-delete-file.pdf")
                )

                val startRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/presigned-urls", startDto)
                val startResponse =
                    client.toBlocking().exchange(startRequest, Argument.listOf(PresignedUrlResponseDto::class.java))

                val fileUid = startResponse.body()!![0].uid

                lockCaseByOtherUser(createdCase.code)

                // Switch to admin user
                val authMock = mockkClass(Authentication::class)
                every { authMock.name } returns "admin-user"
                every { authMock.roles } returns listOf(Permission.ROOT_ADMIN, Permission.VIEW_ALL_ACCOUNT_CASES)
                every { authMock.attributes } returns mapOf(
                    "userUid" to TEST_USER_UID,
                    "accountUid" to TEST_ACCOUNT_UID,
                )
                every { securityService.authentication } returns Optional.of(authMock)

                // Admin should NOT be able to delete file from locked case
                val exception = shouldThrow<HttpClientResponseException> {
                    val deleteRequest = HttpRequest.DELETE<Any>("/v1/cases/${createdCase.code}/files/$fileUid")
                    client.toBlocking().exchange(deleteRequest, String::class.java)
                }

                exception.status shouldBe HttpStatus.LOCKED

                // Verify file is still in database
                val dbFile = caseFileRepository.findOneByCaseIdAndUid(createdCase.id, fileUid)
                dbFile.isPresent shouldBe true
            }

            it("should return 404 when deleting non-existent file") {
                // Given
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "Taylor",
                    patientFirstName = "Carol",
                    patientLastName = "Davis",
                    externalId = "REF888",
                    caseName = "Test Case 5"
                )
                val createdCase = caseService.create(caseDto)
                val nonExistentUid = UUID.randomUUID()

                // When & Then
                val exception = shouldThrow<HttpClientResponseException> {
                    val deleteRequest = HttpRequest.DELETE<Any>("/v1/cases/${createdCase.code}/files/$nonExistentUid")
                    client.toBlocking().exchange(deleteRequest, String::class.java)
                }

                exception.status shouldBe HttpStatus.NOT_FOUND
            }
        }

        describe("GET /v1/cases/{caseCode}/files/{fileUid}/download-url") {
            it("should create download URL for an uploaded file") {
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "Download",
                    patientFirstName = "Test",
                    patientLastName = "User",
                    externalId = "REF-DL-1",
                    caseName = "Test Case 6"
                )
                val createdCase = caseService.create(caseDto)

                val startDto = FilePathsRequestDto(
                    filePaths = setOf("download-test.pdf")
                )
                val startRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/presigned-urls", startDto)
                val startResponse = client.toBlocking().exchange(
                    startRequest, 
                    Argument.listOf(PresignedUrlResponseDto::class.java)
                )
                val fileUid = startResponse.body()!![0].uid

                val completeDto = UploadsCompleteDto(
                    uids = listOf(fileUid)
                )
                client.toBlocking().exchange(
                    HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/complete", completeDto),
                    String::class.java
                )

                val downloadRequest = HttpRequest.GET<Any>("/v1/cases/${createdCase.code}/files/$fileUid/download-url")
                val downloadResponse = client.toBlocking().exchange(
                    downloadRequest,
                    PresignedUrlResponseDto::class.java
                )

                downloadResponse.status shouldBe HttpStatus.OK
                downloadResponse.body() shouldNotBe null
                downloadResponse.body().uid shouldBe fileUid
                downloadResponse.body().filePath shouldBe "download-test.pdf"
                downloadResponse.body().url shouldNotBe null
                downloadResponse.body().url shouldNotBe ""
                downloadResponse.body().expiresIn shouldBe 15 * 60
            }

            it("[423] should fail to create download URL when case is locked by another user") {
                val nonAdminAuth = mockkClass(Authentication::class)
                val nonAdminUserUid = UUID.fromString("00000000-0000-0000-0000-000000000012")
                every { nonAdminAuth.name } returns "non-admin-user"
                every { nonAdminAuth.roles } returns listOf(Permission.CASES_READ, Permission.CASES_WRITE, Permission.VIEW_ALL_ACCOUNT_CASES)
                every { nonAdminAuth.attributes } returns mapOf(
                    "userUid" to nonAdminUserUid,
                    "accountUid" to TEST_ACCOUNT_UID,
                )
                every { securityService.authentication } returns Optional.of(nonAdminAuth)

                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "DownloadLocked",
                    patientFirstName = "Test",
                    patientLastName = "DownloadLocked",
                    externalId = "REF-DL-LOCKED",
                    caseName = "Download Locked Case"
                )
                val createdCase = caseService.create(caseDto)

                val startDto = FilePathsRequestDto(
                    filePaths = setOf("download-locked-test.pdf")
                )
                val startRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/presigned-urls", startDto)
                val startResponse = client.toBlocking().exchange(
                    startRequest, 
                    Argument.listOf(PresignedUrlResponseDto::class.java)
                )
                val fileUid = startResponse.body()!![0].uid

                val completeDto = UploadsCompleteDto(
                    uids = listOf(fileUid)
                )
                client.toBlocking().exchange(
                    HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/complete", completeDto),
                    String::class.java
                )

                lockCaseByOtherUser(createdCase.code)

                val exception = shouldThrow<HttpClientResponseException> {
                    val downloadRequest = HttpRequest.GET<Any>("/v1/cases/${createdCase.code}/files/$fileUid/download-url")
                    client.toBlocking().exchange(
                        downloadRequest,
                        PresignedUrlResponseDto::class.java
                    )
                }

                exception.status shouldBe HttpStatus.LOCKED
            }

            it("[200] account_admin can create download URL when case is locked by another user") {
                val uploaderAuth = mockkClass(Authentication::class)
                val uploaderUserUid = UUID.fromString("00000000-0000-0000-0000-000000000010")
                every { uploaderAuth.name } returns "uploader-user"
                every { uploaderAuth.roles } returns listOf(Permission.CASES_READ, Permission.CASES_WRITE, Permission.VIEW_ALL_ACCOUNT_CASES)
                every { uploaderAuth.attributes } returns mapOf(
                    "userUid" to uploaderUserUid,
                    "accountUid" to TEST_ACCOUNT_UID,
                )
                every { securityService.authentication } returns Optional.of(uploaderAuth)

                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "AccountAdminDownload",
                    patientFirstName = "Test",
                    patientLastName = "AccountAdmin",
                    externalId = "REF-ACC-ADMIN-DL",
                    caseName = "Account Admin Download Case"
                )
                val createdCase = caseService.create(caseDto)

                val startDto = FilePathsRequestDto(
                    filePaths = setOf("accadmin-download-test.pdf")
                )
                val startRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/presigned-urls", startDto)
                val startResponse = client.toBlocking().exchange(
                    startRequest,
                    Argument.listOf(PresignedUrlResponseDto::class.java)
                )
                val fileUid = startResponse.body()!![0].uid

                val completeDto = UploadsCompleteDto(
                    uids = listOf(fileUid)
                )
                client.toBlocking().exchange(
                    HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/complete", completeDto),
                    String::class.java
                )

                lockCaseByOtherUser(createdCase.code)

                // Switch to account_admin user of the SAME account to download via unsafe endpoint
                val adminAuth = mockkClass(Authentication::class)
                val adminUserUid = UUID.fromString("00000000-0000-0000-0000-000000000011")
                every { adminAuth.name } returns "account-admin-user"
                every { adminAuth.roles } returns listOf(Permission.CASES_READ, Permission.ACCOUNT_ADMIN, Permission.VIEW_ALL_ACCOUNT_CASES)
                every { adminAuth.attributes } returns mapOf(
                    "userUid" to adminUserUid,
                    "accountUid" to TEST_ACCOUNT_UID,
                )
                every { securityService.authentication } returns Optional.of(adminAuth)

                val downloadRequest = HttpRequest.GET<Any>("/v1/cases/${createdCase.code}/files/$fileUid/download-url/lock-free")
                val downloadResponse = client.toBlocking().exchange(
                    downloadRequest,
                    PresignedUrlResponseDto::class.java
                )

                downloadResponse.status shouldBe HttpStatus.OK
                downloadResponse.body() shouldNotBe null
                downloadResponse.body().uid shouldBe fileUid
            }

            it("[423] admin cannot create download URL when case is locked by another user") {
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "AdminDownload",
                    patientFirstName = "Test",
                    patientLastName = "AdminDownload",
                    externalId = "REF-ADMIN-DL",
                    caseName = "Admin Download Case"
                )
                val createdCase = caseService.create(caseDto)

                val startDto = FilePathsRequestDto(
                    filePaths = setOf("admin-download-test.pdf")
                )
                val startRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/presigned-urls", startDto)
                val startResponse = client.toBlocking().exchange(
                    startRequest, 
                    Argument.listOf(PresignedUrlResponseDto::class.java)
                )
                val fileUid = startResponse.body()!![0].uid

                val completeDto = UploadsCompleteDto(
                    uids = listOf(fileUid)
                )
                client.toBlocking().exchange(
                    HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/complete", completeDto),
                    String::class.java
                )

                lockCaseByOtherUser(createdCase.code)

                // Switch to admin user
                val authMock = mockkClass(Authentication::class)
                every { authMock.name } returns "admin-user"
                every { authMock.roles } returns listOf(Permission.ROOT_ADMIN, Permission.VIEW_ALL_ACCOUNT_CASES)
                every { authMock.attributes } returns mapOf(
                    "userUid" to TEST_USER_UID,
                    "accountUid" to TEST_ACCOUNT_UID,
                )
                every { securityService.authentication } returns Optional.of(authMock)

                // Admin should NOT be able to create download URL for locked case
                val exception = shouldThrow<HttpClientResponseException> {
                    val downloadRequest = HttpRequest.GET<Any>("/v1/cases/${createdCase.code}/files/$fileUid/download-url")
                    client.toBlocking().exchange(
                        downloadRequest,
                        PresignedUrlResponseDto::class.java
                    )
                }

                exception.status shouldBe HttpStatus.LOCKED
            }

            it("should return 404 when case not found") {
                val nonExistentCaseCode = "NONEXISTENT"
                val randomFileUid = UUID.randomUUID()

                val exception = shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.GET<Any>("/v1/cases/$nonExistentCaseCode/files/$randomFileUid/download-url")
                    client.toBlocking().exchange(request, PresignedUrlResponseDto::class.java)
                }

                exception.status shouldBe HttpStatus.NOT_FOUND
            }

            it("should return 404 when file not found") {
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "NotFound",
                    patientFirstName = "File",
                    patientLastName = "Missing",
                    externalId = "REF-NF-1",
                    caseName = "Test Case 7"
                )
                val createdCase = caseService.create(caseDto)
                val nonExistentFileUid = UUID.randomUUID()

                val exception = shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.GET<Any>("/v1/cases/${createdCase.code}/files/$nonExistentFileUid/download-url")
                    client.toBlocking().exchange(request, PresignedUrlResponseDto::class.java)
                }

                exception.status shouldBe HttpStatus.NOT_FOUND
            }

            it("should return OK when file is in UPLOADED status") {
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "Pending",
                    patientFirstName = "Not",
                    patientLastName = "Ready",
                    externalId = "REF-PEND-1",
                    caseName = "Test Case 8"
                )
                val createdCase = caseService.create(caseDto)

                val startDto = FilePathsRequestDto(
                    filePaths = setOf("pending-file.pdf")
                )
                val startRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/presigned-urls", startDto)
                val startResponse = client.toBlocking().exchange(
                    startRequest, 
                    Argument.listOf(PresignedUrlResponseDto::class.java)
                )
                val fileUid = startResponse.body()!![0].uid

                val request = HttpRequest.GET<Any>("/v1/cases/${createdCase.code}/files/$fileUid/download-url")
                val response = client.toBlocking().exchange(request, PresignedUrlResponseDto::class.java)

                response.status shouldBe HttpStatus.OK
            }
        }

        describe("GET /v1/cases/{caseCode}/files/{fileUid}/download-url?ignoreLock=true") {
            it("[200] user can create download URL when case is locked by another user if ignoreLock=true") {
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "IgnoreLockDownload",
                    patientFirstName = "Test",
                    patientLastName = "IgnoreLock",
                    externalId = "REF-IGN-DL",
                    caseName = "IgnoreLock Download Case"
                )
                val createdCase = caseService.create(caseDto)

                val startDto = FilePathsRequestDto(
                    filePaths = setOf("ignorelock-download.pdf")
                )
                val startRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/presigned-urls", startDto)
                val startResponse = client.toBlocking().exchange(
                    startRequest,
                    Argument.listOf(PresignedUrlResponseDto::class.java)
                )
                val fileUid = startResponse.body()!![0].uid

                val completeDto = UploadsCompleteDto(
                    uids = listOf(fileUid)
                )
                client.toBlocking().exchange(
                    HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/complete", completeDto),
                    String::class.java
                )

                lockCaseByOtherUser(createdCase.code)

                val adminAuth = mockkClass(Authentication::class)
                val adminUserUid = UUID.fromString("00000000-0000-0000-0000-000000000191")
                every { adminAuth.name } returns "account-admin-user"
                every { adminAuth.roles } returns listOf(Permission.CASES_READ, Permission.ACCOUNT_ADMIN, Permission.VIEW_ALL_ACCOUNT_CASES)
                every { adminAuth.attributes } returns mapOf(
                    "userUid" to adminUserUid,
                    "accountUid" to TEST_ACCOUNT_UID,
                )
                every { securityService.authentication } returns Optional.of(adminAuth)

                val downloadRequest = HttpRequest.GET<Any>("/v1/cases/${createdCase.code}/files/$fileUid/download-url?ignoreLock=true")
                val downloadResponse = client.toBlocking().exchange(
                    downloadRequest,
                    PresignedUrlResponseDto::class.java
                )

                downloadResponse.status shouldBe HttpStatus.OK
                downloadResponse.body() shouldNotBe null
                downloadResponse.body().uid shouldBe fileUid
                downloadResponse.body().filePath shouldBe "ignorelock-download.pdf"
            }
        }

        describe("POST /v1/cases/{caseCode}/files/download-url") {
            it("should create download URLs for uploaded files") {
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "Batch",
                    patientFirstName = "Download",
                    patientLastName = "Test",
                    externalId = "REF-BATCH-1",
                    caseName = "Test Case 9"
                )
                val createdCase = caseService.create(caseDto)
                val startDto = FilePathsRequestDto(
                    filePaths = setOf("batch-file1.pdf", "batch-file2.jpg")
                )
                val startRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/presigned-urls", startDto)
                val startResponse = client.toBlocking().exchange(
                    startRequest, 
                    Argument.listOf(PresignedUrlResponseDto::class.java)
                )
                val fileUids = startResponse.body()!!.map { it.uid }

                val completeDto = UploadsCompleteDto(
                    uids = fileUids
                )
                client.toBlocking().exchange(
                    HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/complete", completeDto),
                    String::class.java
                )

                val downloadDto = FilePathsRequestDto(
                    filePaths = setOf("batch-file1.pdf", "batch-file2.jpg")
                )
                val downloadRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/files/download-url", downloadDto)
                val downloadResponse = client.toBlocking().exchange(
                    downloadRequest,
                    Argument.listOf(PresignedUrlResponseDto::class.java)
                )

                downloadResponse.status shouldBe HttpStatus.OK
                downloadResponse.body() shouldNotBe null
                downloadResponse.body()!!.size shouldBe 2
                
                val files = downloadResponse.body()!!
                files[0].filePath shouldBe "batch-file1.pdf"
                files[1].filePath shouldBe "batch-file2.jpg"
                files.forEach { file ->
                    file.uid shouldNotBe null
                    file.url shouldNotBe null
                    file.url shouldNotBe ""
                    file.expiresIn shouldBe 15 * 60
                }
            }

            it("should return empty list when requesting download URLs for non-existent files") {
                // Given
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "NonExistent",
                    patientFirstName = "Test",
                    patientLastName = "User",
                    externalId = "REF-NON-EXISTENT",
                    caseName = "Non-Existent Files Test"
                )
                val createdCase = caseService.create(caseDto)

                // Count files before request
                val filesBefore = caseFileRepository.findAllByCaseId(createdCase.id, Pageable.UNPAGED)
                val filesCountBefore = filesBefore.content.size

                // When - request download URLs for files that don't exist
                val downloadDto = FilePathsRequestDto(
                    filePaths = setOf("non-existent-file1.pdf", "non-existent-file2.jpg")
                )
                val downloadRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/files/download-url", downloadDto)
                val downloadResponse = client.toBlocking().exchange(
                    downloadRequest,
                    Argument.listOf(PresignedUrlResponseDto::class.java)
                )

                // Then
                downloadResponse.status shouldBe HttpStatus.OK
                downloadResponse.body() shouldNotBe null
                downloadResponse.body()!!.size shouldBe 0 // No files should be returned

                // Verify no new files were created in database
                val filesAfter = caseFileRepository.findAllByCaseId(createdCase.id, Pageable.UNPAGED)
                val filesCountAfter = filesAfter.content.size
                filesCountAfter shouldBe filesCountBefore
            }

            it("should return download URLs only for existing uploaded files when mixing existing and non-existing files") {
                // Given
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "Mixed",
                    patientFirstName = "Test",
                    patientLastName = "Mixed",
                    externalId = "REF-MIXED",
                    caseName = "Mixed Files Test"
                )
                val createdCase = caseService.create(caseDto)

                // Create and upload one file
                val uploadDto = FilePathsRequestDto(
                    filePaths = setOf("existing-file.pdf")
                )
                val uploadRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/presigned-urls", uploadDto)
                val uploadResponse = client.toBlocking().exchange(
                    uploadRequest,
                    Argument.listOf(PresignedUrlResponseDto::class.java)
                )
                val fileUid = uploadResponse.body()!![0].uid

                // Complete the upload
                val completeDto = UploadsCompleteDto(uids = listOf(fileUid))
                client.toBlocking().exchange(
                    HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/complete", completeDto),
                    String::class.java
                )

                // Count files before download request
                val filesBefore = caseFileRepository.findAllByCaseId(createdCase.id, Pageable.UNPAGED)
                val filesCountBefore = filesBefore.content.size

                // When - request download URLs for both existing and non-existing files
                val downloadDto = FilePathsRequestDto(
                    filePaths = setOf("existing-file.pdf", "non-existing-file.jpg")
                )
                val downloadRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/files/download-url", downloadDto)
                val downloadResponse = client.toBlocking().exchange(
                    downloadRequest,
                    Argument.listOf(PresignedUrlResponseDto::class.java)
                )

                // Then
                downloadResponse.status shouldBe HttpStatus.OK
                downloadResponse.body() shouldNotBe null
                downloadResponse.body()!!.size shouldBe 1 // Only existing file should be returned

                val downloadFiles = downloadResponse.body()!!
                downloadFiles[0].filePath shouldBe "existing-file.pdf"
                downloadFiles[0].uid shouldBe fileUid
                downloadFiles[0].url shouldNotBe null
                downloadFiles[0].url shouldNotBe ""

                // Verify no new files were created in database
                val filesAfter = caseFileRepository.findAllByCaseId(createdCase.id, Pageable.UNPAGED)
                val filesCountAfter = filesAfter.content.size
                filesCountAfter shouldBe filesCountBefore
            }

            it("should return empty list when requesting download URLs for files with PENDING status") {
                // Given
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "Pending",
                    patientFirstName = "Test",
                    patientLastName = "Pending",
                    externalId = "REF-PENDING",
                    caseName = "Pending Files Test"
                )
                val createdCase = caseService.create(caseDto)

                // Create files but don't complete upload (they will have PENDING status)
                val uploadDto = FilePathsRequestDto(
                    filePaths = setOf("pending-file.pdf")
                )
                val uploadRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/presigned-urls", uploadDto)
                client.toBlocking().exchange(
                    uploadRequest,
                    Argument.listOf(PresignedUrlResponseDto::class.java)
                )

                // When - request download URLs for pending file
                val downloadDto = FilePathsRequestDto(
                    filePaths = setOf("pending-file.pdf")
                )
                val downloadRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/files/download-url", downloadDto)
                val downloadResponse = client.toBlocking().exchange(
                    downloadRequest,
                    Argument.listOf(PresignedUrlResponseDto::class.java)
                )

                // Then
                downloadResponse.status shouldBe HttpStatus.OK
                downloadResponse.body() shouldNotBe null
                downloadResponse.body()!!.size shouldBe 0 // No files should be returned for PENDING status
            }

            it("[423] should fail to create download URLs when case is locked by another user") {
                // Ensure non-admin authentication for this test (previous tests may have set admin auth)
                val nonAdminAuth = mockkClass(Authentication::class)
                val nonAdminUserUid = UUID.fromString("00000000-0000-0000-0000-000000000013")
                every { nonAdminAuth.name } returns "non-admin-user"
                every { nonAdminAuth.roles } returns listOf(Permission.CASES_READ, Permission.CASES_WRITE, Permission.VIEW_ALL_ACCOUNT_CASES)
                every { nonAdminAuth.attributes } returns mapOf(
                    "userUid" to nonAdminUserUid,
                    "accountUid" to TEST_ACCOUNT_UID,
                )
                every { securityService.authentication } returns Optional.of(nonAdminAuth)

                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "BatchLocked",
                    patientFirstName = "Download",
                    patientLastName = "BatchLocked",
                    externalId = "REF-BATCH-LOCKED",
                    caseName = "Batch Locked Case"
                )
                val createdCase = caseService.create(caseDto)
                val startDto = FilePathsRequestDto(
                    filePaths = setOf("batch-locked-file1.pdf", "batch-locked-file2.jpg")
                )
                val startRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/presigned-urls", startDto)
                val startResponse = client.toBlocking().exchange(
                    startRequest, 
                    Argument.listOf(PresignedUrlResponseDto::class.java)
                )
                val fileUids = startResponse.body()!!.map { it.uid }

                val completeDto = UploadsCompleteDto(
                    uids = fileUids
                )
                client.toBlocking().exchange(
                    HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/complete", completeDto),
                    String::class.java
                )

                lockCaseByOtherUser(createdCase.code)

                val downloadDto = FilePathsRequestDto(
                    filePaths = setOf("batch-locked-file1.pdf", "batch-locked-file2.jpg")
                )

                val exception = shouldThrow<HttpClientResponseException> {
                    val downloadRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/files/download-url", downloadDto)
                    client.toBlocking().exchange(
                        downloadRequest,
                        Argument.listOf(PresignedUrlResponseDto::class.java)
                    )
                }

                exception.status shouldBe HttpStatus.LOCKED
            }

            it("[423] admin cannot create download URLs when case is locked by another user") {
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "AdminBatch",
                    patientFirstName = "Download",
                    patientLastName = "AdminBatch",
                    externalId = "REF-ADMIN-BATCH",
                    caseName = "Admin Batch Case"
                )
                val createdCase = caseService.create(caseDto)
                val startDto = FilePathsRequestDto(
                    filePaths = setOf("admin-batch-file1.pdf", "admin-batch-file2.jpg")
                )
                val startRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/presigned-urls", startDto)
                val startResponse = client.toBlocking().exchange(
                    startRequest, 
                    Argument.listOf(PresignedUrlResponseDto::class.java)
                )
                val fileUids = startResponse.body()!!.map { it.uid }

                val completeDto = UploadsCompleteDto(
                    uids = fileUids
                )
                client.toBlocking().exchange(
                    HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/complete", completeDto),
                    String::class.java
                )

                lockCaseByOtherUser(createdCase.code)

                // Switch to admin user
                val authMock = mockkClass(Authentication::class)
                every { authMock.name } returns "admin-user"
                every { authMock.roles } returns listOf(Permission.ROOT_ADMIN, Permission.VIEW_ALL_ACCOUNT_CASES)
                every { authMock.attributes } returns mapOf(
                    "userUid" to TEST_USER_UID,
                    "accountUid" to TEST_ACCOUNT_UID,
                )
                every { securityService.authentication } returns Optional.of(authMock)

                val downloadDto = FilePathsRequestDto(
                    filePaths = setOf("admin-batch-file1.pdf", "admin-batch-file2.jpg")
                )

                val exception = shouldThrow<HttpClientResponseException> {
                    val downloadRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/files/download-url", downloadDto)
                    client.toBlocking().exchange(
                        downloadRequest,
                        Argument.listOf(PresignedUrlResponseDto::class.java)
                    )
                }

                exception.status shouldBe HttpStatus.LOCKED
            }

            it("should filter out files that are not in UPLOADED status") {
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "Filter",
                    patientFirstName = "Status",
                    patientLastName = "Test",
                    externalId = "REF-FILTER-1",
                    caseName = "Test Case 10"
                )
                val createdCase = caseService.create(caseDto)

                val startDto = FilePathsRequestDto(
                    filePaths = setOf("uploaded-file.pdf", "pending-file.jpg")
                )
                val startRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/presigned-urls", startDto)
                val startResponse = client.toBlocking().exchange(
                    startRequest, 
                    Argument.listOf(PresignedUrlResponseDto::class.java)
                )

                val completeDto = UploadsCompleteDto(
                    uids = listOf(startResponse.body()!![0].uid)
                )
                client.toBlocking().exchange(
                    HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/complete", completeDto),
                    String::class.java
                )

                val downloadDto = FilePathsRequestDto(
                    filePaths = setOf("uploaded-file.pdf", "pending-file.jpg")
                )
                val downloadRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/files/download-url", downloadDto)
                val downloadResponse = client.toBlocking().exchange(
                    downloadRequest,
                    Argument.listOf(PresignedUrlResponseDto::class.java)
                )

                downloadResponse.status shouldBe HttpStatus.OK
                downloadResponse.body() shouldNotBe null
                downloadResponse.body()!!.size shouldBe 1
                downloadResponse.body()!![0].filePath shouldBe "uploaded-file.pdf"
            }
        }

        describe("POST /v1/cases/{caseCode}/files/download-url/lock-free") {
            it("[200] user can create download URLs when case is locked by another user") {
                val uploaderAuth = mockkClass(Authentication::class)
                val uploaderUserUid = UUID.fromString("00000000-0000-0000-0000-000000000010")
                every { uploaderAuth.name } returns "uploader-user"
                every { uploaderAuth.roles } returns listOf(Permission.CASES_READ, Permission.CASES_WRITE, Permission.VIEW_ALL_ACCOUNT_CASES)
                every { uploaderAuth.attributes } returns mapOf(
                    "userUid" to uploaderUserUid,
                    "accountUid" to TEST_ACCOUNT_UID,
                )
                every { securityService.authentication } returns Optional.of(uploaderAuth)

                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "AccountAdminBatchDownload",
                    patientFirstName = "Test",
                    patientLastName = "AccountAdmin",
                    externalId = "REF-ACC-ADMIN-DL-BATCH",
                    caseName = "Account Admin Batch Download Case"
                )
                val createdCase = caseService.create(caseDto)

                val startDto = FilePathsRequestDto(
                    filePaths = setOf("reader-download-test.pdf")
                )
                val startRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/presigned-urls", startDto)
                val startResponse = client.toBlocking().exchange(
                    startRequest,
                    Argument.listOf(PresignedUrlResponseDto::class.java)
                )
                val fileUid = startResponse.body()!![0].uid

                val completeDto = UploadsCompleteDto(
                    uids = listOf(fileUid)
                )
                client.toBlocking().exchange(
                    HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/complete", completeDto),
                    String::class.java
                )

                lockCaseByOtherUser(createdCase.code)

                // Switch to reader user of the same account and call lock-free POST
                val adminAuth = mockkClass(Authentication::class)
                val adminUserUid = UUID.fromString("00000000-0000-0000-0000-000000000011")
                every { adminAuth.name } returns "account-admin-user"
                every { adminAuth.roles } returns listOf(Permission.CASES_READ, Permission.VIEW_ALL_ACCOUNT_CASES)
                every { adminAuth.attributes } returns mapOf(
                    "userUid" to adminUserUid,
                    "accountUid" to TEST_ACCOUNT_UID,
                )
                every { securityService.authentication } returns Optional.of(adminAuth)

                val downloadDto = FilePathsRequestDto(
                    filePaths = setOf("reader-download-test.pdf")
                )
                val downloadRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/files/download-url/lock-free", downloadDto)
                val downloadResponse = client.toBlocking().exchange(
                    downloadRequest,
                    Argument.listOf(PresignedUrlResponseDto::class.java)
                )

                downloadResponse.status shouldBe HttpStatus.OK
                downloadResponse.body() shouldNotBe null
                downloadResponse.body()!!.size shouldBe 1
                val item = downloadResponse.body()!![0]
                item.uid shouldBe fileUid
                item.filePath shouldBe "reader-download-test.pdf"
                item.url shouldNotBe null
                item.url shouldNotBe ""
                item.expiresIn shouldBe 15 * 60
            }
        }

        describe("POST /v1/cases/{caseCode}/files/download-url?ignoreLock=true") {
            it("[200] user can create download URLs when case is locked by another user if ignoreLock=true") {
                val uploaderAuth = mockkClass(Authentication::class)
                val uploaderUserUid = UUID.fromString("00000000-0000-0000-0000-000000000192")
                every { uploaderAuth.name } returns "uploader-user"
                every { uploaderAuth.roles } returns listOf(Permission.CASES_READ, Permission.CASES_WRITE, Permission.VIEW_ALL_ACCOUNT_CASES)
                every { uploaderAuth.attributes } returns mapOf(
                    "userUid" to uploaderUserUid,
                    "accountUid" to TEST_ACCOUNT_UID,
                )
                every { securityService.authentication } returns Optional.of(uploaderAuth)

                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "IgnoreLockBatch",
                    patientFirstName = "Test",
                    patientLastName = "IgnoreLock",
                    externalId = "REF-IGN-BATCH",
                    caseName = "IgnoreLock Batch Download Case"
                )
                val createdCase = caseService.create(caseDto)

                val startDto = FilePathsRequestDto(
                    filePaths = setOf("reader-ignorelock-download.pdf")
                )
                val startRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/presigned-urls", startDto)
                val startResponse = client.toBlocking().exchange(
                    startRequest,
                    Argument.listOf(PresignedUrlResponseDto::class.java)
                )
                val fileUid = startResponse.body()!![0].uid

                val completeDto = UploadsCompleteDto(
                    uids = listOf(fileUid)
                )
                client.toBlocking().exchange(
                    HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/complete", completeDto),
                    String::class.java
                )

                lockCaseByOtherUser(createdCase.code)

                val readerAuth = mockkClass(Authentication::class)
                val readerUserUid = UUID.fromString("00000000-0000-0000-0000-000000000194")
                every { readerAuth.name } returns "reader-user"
                every { readerAuth.roles } returns listOf(Permission.CASES_READ, Permission.VIEW_ALL_ACCOUNT_CASES)
                every { readerAuth.attributes } returns mapOf(
                    "userUid" to readerUserUid,
                    "accountUid" to TEST_ACCOUNT_UID,
                )
                every { securityService.authentication } returns Optional.of(readerAuth)

                val downloadDto = FilePathsRequestDto(
                    filePaths = setOf("reader-ignorelock-download.pdf")
                )
                val downloadRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/files/download-url?ignoreLock=true", downloadDto)
                val downloadResponse = client.toBlocking().exchange(
                    downloadRequest,
                    Argument.listOf(PresignedUrlResponseDto::class.java)
                )

                downloadResponse.status shouldBe HttpStatus.OK
                downloadResponse.body() shouldNotBe null
                downloadResponse.body()!!.size shouldBe 1
                val item = downloadResponse.body()!![0]
                item.uid shouldBe fileUid
                item.filePath shouldBe "reader-ignorelock-download.pdf"
                item.url shouldNotBe null
                item.url shouldNotBe ""
                item.expiresIn shouldBe 15 * 60
            }
        }

        describe("POST /v1/cases/{caseCode}/files/by-file-path") {
            it("[200] returns 1 file by file path") {
                // Given
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "SingleFile",
                    patientFirstName = "Test",
                    patientLastName = "Single",
                    externalId = "REF-SINGLE-1",
                    caseName = "Single File Test Case"
                )
                val createdCase = caseService.create(caseDto)

                val startDto = FilePathsRequestDto(
                    filePaths = setOf("single-file.pdf")
                )
                val startRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/presigned-urls", startDto)
                val startResponse = client.toBlocking().exchange(
                    startRequest, 
                    Argument.listOf(PresignedUrlResponseDto::class.java)
                )
                val fileUid = startResponse.body()!![0].uid

                val completeDto = UploadsCompleteDto(
                    uids = listOf(fileUid)
                )
                client.toBlocking().exchange(
                    HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/complete", completeDto),
                    String::class.java
                )

                // When
                val requestDto = FilePathsRequestDto(filePaths = setOf("single-file.pdf"))
                val request = HttpRequest.POST("/v1/cases/${createdCase.code}/files/by-file-path", requestDto)
                val response = client.toBlocking().exchange(
                    request,
                    Argument.listOf(CaseFileResponse::class.java)
                )

                // Then
                response.status shouldBe HttpStatus.OK
                response.body() shouldNotBe null
                response.body()!!.size shouldBe 1
                
                val file = response.body()!![0]
                file.uid shouldBe fileUid
                file.key shouldBe "single-file.pdf"
                file.caseCode shouldBe createdCase.code
                file.status shouldBe CaseFileStatus.UPLOADED
            }

            it("[200] returns 5 files by file paths") {
                // Given
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "MultiFile",
                    patientFirstName = "Test",
                    patientLastName = "Multi",
                    externalId = "REF-MULTI-5",
                    caseName = "Multi File Test Case"
                )
                val createdCase = caseService.create(caseDto)

                val filePaths = setOf("file1.pdf", "file2.jpg", "file3.png", "file4.docx", "file5.txt")
                val startDto = FilePathsRequestDto(filePaths = filePaths)
                val startRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/presigned-urls", startDto)
                val startResponse = client.toBlocking().exchange(
                    startRequest, 
                    Argument.listOf(PresignedUrlResponseDto::class.java)
                )
                val fileUids = startResponse.body()!!.map { it.uid }

                val completeDto = UploadsCompleteDto(uids = fileUids)
                client.toBlocking().exchange(
                    HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/complete", completeDto),
                    String::class.java
                )

                // When
                val requestDto = FilePathsRequestDto(filePaths = filePaths)
                val request = HttpRequest.POST("/v1/cases/${createdCase.code}/files/by-file-path", requestDto)
                val response = client.toBlocking().exchange(
                    request,
                    Argument.listOf(CaseFileResponse::class.java)
                )

                // Then
                response.status shouldBe HttpStatus.OK
                response.body() shouldNotBe null
                response.body()!!.size shouldBe 5
                
                val files = response.body()!!
                files.forEach { file ->
                    file.caseCode shouldBe createdCase.code
                    file.status shouldBe CaseFileStatus.UPLOADED
                    filePaths.contains(file.key) shouldBe true
                }
            }

            it("[200] return 10 files by file paths") {
                // Given
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "TenFile",
                    patientFirstName = "Test",
                    patientLastName = "Ten",
                    externalId = "REF-TEN-10",
                    caseName = "Ten File Test Case"
                )
                val createdCase = caseService.create(caseDto)

                val filePaths = (1..10).map { "file$it.pdf" }.toSet()
                val startDto = FilePathsRequestDto(filePaths = filePaths)
                val startRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/presigned-urls", startDto)
                val startResponse = client.toBlocking().exchange(
                    startRequest, 
                    Argument.listOf(PresignedUrlResponseDto::class.java)
                )
                val fileUids = startResponse.body()!!.map { it.uid }

                val completeDto = UploadsCompleteDto(uids = fileUids)
                client.toBlocking().exchange(
                    HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/complete", completeDto),
                    String::class.java
                )

                // When
                val requestDto = FilePathsRequestDto(filePaths = filePaths)
                val request = HttpRequest.POST("/v1/cases/${createdCase.code}/files/by-file-path", requestDto)
                val response = client.toBlocking().exchange(
                    request,
                    Argument.listOf(CaseFileResponse::class.java)
                )

                // Then
                response.status shouldBe HttpStatus.OK
                response.body() shouldNotBe null
                response.body()!!.size shouldBe 10
                
                val files = response.body()!!
                files.forEach { file ->
                    file.caseCode shouldBe createdCase.code
                    file.status shouldBe CaseFileStatus.UPLOADED
                    filePaths.contains(file.key) shouldBe true
                }
            }

            it("[200] return empty list when no files match the file paths") {
                // Given
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "NoMatch",
                    patientFirstName = "Test",
                    patientLastName = "NoMatch",
                    externalId = "REF-NO-MATCH",
                    caseName = "No Match Test Case"
                )
                val createdCase = caseService.create(caseDto)

                // When
                val requestDto = FilePathsRequestDto(filePaths = setOf("nonexistent.pdf"))
                val request = HttpRequest.POST("/v1/cases/${createdCase.code}/files/by-file-path", requestDto)
                val response = client.toBlocking().exchange(
                    request,
                    Argument.listOf(CaseFileResponse::class.java)
                )

                // Then
                response.status shouldBe HttpStatus.OK
                response.body() shouldNotBe null
                response.body()!!.size shouldBe 0
            }

            it("[200] returns only existing files when some file paths don't exist") {
                // Given
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "PartialMatch",
                    patientFirstName = "Test",
                    patientLastName = "Partial",
                    externalId = "REF-PARTIAL",
                    caseName = "Partial Match Test Case"
                )
                val createdCase = caseService.create(caseDto)

                val startDto = FilePathsRequestDto(
                    filePaths = setOf("existing1.pdf", "existing2.jpg")
                )
                val startRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/presigned-urls", startDto)
                val startResponse = client.toBlocking().exchange(
                    startRequest, 
                    Argument.listOf(PresignedUrlResponseDto::class.java)
                )
                val fileUids = startResponse.body()!!.map { it.uid }

                val completeDto = UploadsCompleteDto(uids = fileUids)
                client.toBlocking().exchange(
                    HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/complete", completeDto),
                    String::class.java
                )

                // When
                val requestDto = FilePathsRequestDto(filePaths = setOf("existing1.pdf", "nonexistent.pdf", "existing2.jpg"))
                val request = HttpRequest.POST("/v1/cases/${createdCase.code}/files/by-file-path", requestDto)
                val response = client.toBlocking().exchange(
                    request,
                    Argument.listOf(CaseFileResponse::class.java)
                )

                // Then
                response.status shouldBe HttpStatus.OK
                response.body() shouldNotBe null
                response.body()!!.size shouldBe 2
                
                val files = response.body()!!
                files.map { it.key }.sorted() shouldBe listOf("existing1.pdf", "existing2.jpg").sorted()
            }

            it("[404] returns 404 when case not found") {
                // Given
                val nonExistentCaseCode = "NONEXISTENT"

                // When & Then
                val exception = shouldThrow<HttpClientResponseException> {
                    val requestDto = FilePathsRequestDto(filePaths = setOf("test.pdf"))
                    val request = HttpRequest.POST("/v1/cases/$nonExistentCaseCode/files/by-file-path", requestDto)
                    client.toBlocking().exchange(request, Argument.listOf(CaseFileResponse::class.java))
                }

                exception.status shouldBe HttpStatus.NOT_FOUND
            }

            it("[200] works with empty filePaths parameter") {
                // Given
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "EmptyParam",
                    patientFirstName = "Test",
                    patientLastName = "Empty",
                    externalId = "REF-EMPTY",
                    caseName = "Empty Param Test Case"
                )
                val createdCase = caseService.create(caseDto)

                // When
                val requestDto = FilePathsRequestDto(filePaths = emptySet())
                val request = HttpRequest.POST("/v1/cases/${createdCase.code}/files/by-file-path", requestDto)
                val response = client.toBlocking().exchange(
                    request,
                    Argument.listOf(CaseFileResponse::class.java)
                )

                // Then
                response.status shouldBe HttpStatus.OK
                response.body() shouldNotBe null
                response.body()!!.size shouldBe 0
            }

            it("[200] root admin can access files from any account") {
                // Given
                val foreignAccountUid = UUID.fromString("10000000-0000-0000-0000-000000000000")
                val foreignCase = Case(
                    code = "foreign-case",
                    doctorFirstName = "Dr",
                    doctorLastName = "AlienAdmin",
                    patientFirstName = "X",
                    patientLastName = "Y",
                    externalId = "ref-foreign-admin",
                    accountUid = foreignAccountUid
                )
                caseRepository.save(foreignCase)

                // Switch to admin user
                val authMock = mockkClass(Authentication::class)
                every { authMock.name } returns "admin-user"
                every { authMock.roles } returns listOf(Permission.ROOT_ADMIN, Permission.VIEW_ALL_ACCOUNT_CASES)
                every { authMock.attributes } returns mapOf(
                    "userUid" to TEST_USER_UID,
                    "accountUid" to TEST_ACCOUNT_UID,
                )
                every { securityService.authentication } returns Optional.of(authMock)

                // When
                val requestDto = FilePathsRequestDto(filePaths = setOf("test.pdf"))
                val request = HttpRequest.POST("/v1/cases/${foreignCase.code}/files/by-file-path", requestDto)
                val response = client.toBlocking().exchange(
                    request,
                    Argument.listOf(CaseFileResponse::class.java)
                )

                // Then
                response.status shouldBe HttpStatus.OK
                response.body() shouldNotBe null
                response.body()!!.size shouldBe 0
            }

            it("[200] handles special characters in file paths") {
                // Given
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "SpecialChars",
                    patientFirstName = "Test",
                    patientLastName = "Special",
                    externalId = "REF-SPECIAL",
                    caseName = "Special Chars Test Case"
                )
                val createdCase = caseService.create(caseDto)

                val specialFilePaths = setOf("file with spaces.pdf", "file-with-dashes.pdf", "file_with_underscores.pdf", "file.with.dots.pdf")
                val startDto = FilePathsRequestDto(filePaths = specialFilePaths)
                val startRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/presigned-urls", startDto)
                val startResponse = client.toBlocking().exchange(
                    startRequest, 
                    Argument.listOf(PresignedUrlResponseDto::class.java)
                )
                val fileUids = startResponse.body()!!.map { it.uid }

                val completeDto = UploadsCompleteDto(uids = fileUids)
                client.toBlocking().exchange(
                    HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/complete", completeDto),
                    String::class.java
                )

                // When
                val requestDto = FilePathsRequestDto(filePaths = specialFilePaths)
                val request = HttpRequest.POST("/v1/cases/${createdCase.code}/files/by-file-path", requestDto)
                val response = client.toBlocking().exchange(
                    request,
                    Argument.listOf(CaseFileResponse::class.java)
                )

                // Then
                response.status shouldBe HttpStatus.OK
                response.body() shouldNotBe null
                response.body()!!.size shouldBe 4
                
                val files = response.body()!!
                files.forEach { file ->
                    file.caseCode shouldBe createdCase.code
                    file.status shouldBe CaseFileStatus.UPLOADED
                    specialFilePaths.contains(file.key) shouldBe true
                }
            }

            it("[200] handles very long file paths") {
                // Given
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "LongPath",
                    patientFirstName = "Test",
                    patientLastName = "Long",
                    externalId = "REF-LONG",
                    caseName = "Long Path Test Case"
                )
                val createdCase = caseService.create(caseDto)

                val longFilePath = "very/long/path/with/many/directories/and/a/very/long/filename-that-exceeds-normal-limits.pdf"
                val startDto = FilePathsRequestDto(filePaths = setOf(longFilePath))
                val startRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/presigned-urls", startDto)
                val startResponse = client.toBlocking().exchange(
                    startRequest, 
                    Argument.listOf(PresignedUrlResponseDto::class.java)
                )
                val fileUid = startResponse.body()!![0].uid

                val completeDto = UploadsCompleteDto(uids = listOf(fileUid))
                client.toBlocking().exchange(
                    HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/complete", completeDto),
                    String::class.java
                )

                // When
                val requestDto = FilePathsRequestDto(filePaths = setOf(longFilePath))
                val request = HttpRequest.POST<Any>("/v1/cases/${createdCase.code}/files/by-file-path", requestDto)
                val response = client.toBlocking().exchange(
                    request,
                    Argument.listOf(CaseFileResponse::class.java)
                )

                // Then
                response.status shouldBe HttpStatus.OK
                response.body() shouldNotBe null
                response.body()!!.size shouldBe 1
                
                val file = response.body()!![0]
                file.uid shouldBe fileUid
                file.key shouldBe longFilePath
                file.caseCode shouldBe createdCase.code
                file.status shouldBe CaseFileStatus.UPLOADED
            }

            it("[200] handles duplicate file paths in request") {
                // Given
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "Duplicate",
                    patientFirstName = "Test",
                    patientLastName = "Duplicate",
                    externalId = "REF-DUPLICATE",
                    caseName = "Duplicate Test Case"
                )
                val createdCase = caseService.create(caseDto)

                val filePaths = setOf("duplicate-test.pdf")
                val startDto = FilePathsRequestDto(filePaths = filePaths)
                val startRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/presigned-urls", startDto)
                val startResponse = client.toBlocking().exchange(
                    startRequest, 
                    Argument.listOf(PresignedUrlResponseDto::class.java)
                )
                val fileUid = startResponse.body()!![0].uid

                val completeDto = UploadsCompleteDto(uids = listOf(fileUid))
                client.toBlocking().exchange(
                    HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/complete", completeDto),
                    String::class.java
                )

                // When - request the same file path multiple times
                val requestDto = FilePathsRequestDto(filePaths = filePaths + filePaths)
                val request = HttpRequest.POST<Any>("/v1/cases/${createdCase.code}/files/by-file-path", requestDto)
                val response = client.toBlocking().exchange(
                    request,
                    Argument.listOf(CaseFileResponse::class.java)
                )

                // Then
                response.status shouldBe HttpStatus.OK
                response.body() shouldNotBe null
                response.body()!!.size shouldBe 1 // Should return only one file even if requested multiple times
                
                val file = response.body()!![0]
                file.uid shouldBe fileUid
                file.key shouldBe "duplicate-test.pdf"
                file.caseCode shouldBe createdCase.code
                file.status shouldBe CaseFileStatus.UPLOADED
            }

            it("[200] handles files with different statuses") {
                // Given
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "StatusTest",
                    patientFirstName = "Test",
                    patientLastName = "Status",
                    externalId = "REF-STATUS",
                    caseName = "Status Test Case"
                )
                val createdCase = caseService.create(caseDto)

                val filePaths = setOf("pending-file.pdf", "uploaded-file.pdf")
                val startDto = FilePathsRequestDto(filePaths = filePaths)
                val startRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/presigned-urls", startDto)
                val startResponse = client.toBlocking().exchange(
                    startRequest, 
                    Argument.listOf(PresignedUrlResponseDto::class.java)
                )
                val fileUids = startResponse.body()!!.map { it.uid }

                // Complete only one file
                val completeDto = UploadsCompleteDto(uids = listOf(fileUids[1])) // Complete only uploaded-file.pdf
                client.toBlocking().exchange(
                    HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/complete", completeDto),
                    String::class.java
                )

                // When
                val requestDto = FilePathsRequestDto(filePaths = filePaths)
                val request = HttpRequest.POST<Any>("/v1/cases/${createdCase.code}/files/by-file-path", requestDto)
                val response = client.toBlocking().exchange(
                    request,
                    Argument.listOf(CaseFileResponse::class.java)
                )

                // Then
                response.status shouldBe HttpStatus.OK
                response.body() shouldNotBe null
                response.body()!!.size shouldBe 2 // Should return both files regardless of status
                
                val files = response.body()!!
                files.forEach { file ->
                    file.caseCode shouldBe createdCase.code
                    filePaths.contains(file.key) shouldBe true
                }
                
                // Verify statuses
                val pendingFile = files.find { it.key == "pending-file.pdf" }
                val uploadedFile = files.find { it.key == "uploaded-file.pdf" }
                pendingFile?.status shouldBe CaseFileStatus.PENDING
                uploadedFile?.status shouldBe CaseFileStatus.UPLOADED
            }
        }

        describe("AccountUid access control") {
            val foreignAccountUid = UUID.fromString("10000000-0000-0000-0000-000000000000")
            val authMock = mockkClass(Authentication::class)

            beforeTest {
                every { authMock.name } returns "test-user"
                every { authMock.roles } returns listOf(Permission.CASES_READ, Permission.CASES_WRITE, Permission.VIEW_ALL_ACCOUNT_CASES)
                every { authMock.attributes } returns mapOf(
                    "userUid" to TEST_USER_UID,
                    "accountUid" to TEST_ACCOUNT_UID,
                )

                every { securityService.authentication } returns Optional.of(authMock)
            }

            it("[403] user cannot upload files to case of another account") {
                val foreignCase = Case(
                    code = "foreign-case",
                    doctorFirstName = "Dr",
                    doctorLastName = "Alien",
                    patientFirstName = "X",
                    patientLastName = "Y",
                    externalId = "ref-foreign",
                    accountUid = foreignAccountUid
                )
                caseRepository.save(foreignCase)
                val startDto = FilePathsRequestDto(filePaths = setOf("file.pdf"))
                val exception = shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.POST("/v1/cases/${foreignCase.code}/uploads/presigned-urls", startDto)
                    client.toBlocking().exchange(request, Argument.listOf(PresignedUrlResponseDto::class.java))
                }
                exception.status shouldBe HttpStatus.FORBIDDEN
            }

            it("[403] user cannot complete upload for case of another account") {
                val foreignCase = Case(
                    code = "foreign-case2",
                    doctorFirstName = "Dr",
                    doctorLastName = "Alien2",
                    patientFirstName = "X2",
                    patientLastName = "Y2",
                    externalId = "ref-foreign2",
                    accountUid = foreignAccountUid
                )
                caseRepository.save(foreignCase)
                every { authMock.attributes } returns mapOf(
                    "userUid" to TEST_USER_UID,
                    "accountUid" to foreignAccountUid,
                )
                val startDto = FilePathsRequestDto(filePaths = setOf("file2.pdf"))
                val startResponse = client.toBlocking().exchange(
                    HttpRequest.POST("/v1/cases/${foreignCase.code}/uploads/presigned-urls", startDto),
                    Argument.listOf(PresignedUrlResponseDto::class.java)
                )
                every { authMock.attributes } returns mapOf(
                    "userUid" to TEST_USER_UID,
                    "accountUid" to TEST_ACCOUNT_UID,
                )
                val fileUid = startResponse.body()!![0].uid
                val completeDto = UploadsCompleteDto(uids = listOf(fileUid))
                val exception = shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.POST("/v1/cases/${foreignCase.code}/uploads/complete", completeDto)
                    client.toBlocking().exchange(request, String::class.java)
                }
                exception.status shouldBe HttpStatus.FORBIDDEN
            }

            it("[403] user cannot delete file in case of another account") {
                val foreignCase = Case(
                    code = "foreign-case3",
                    doctorFirstName = "Dr",
                    doctorLastName = "Alien3",
                    patientFirstName = "X3",
                    patientLastName = "Y3",
                    externalId = "ref-foreign3",
                    accountUid = foreignAccountUid
                )
                caseRepository.save(foreignCase)
                every { authMock.attributes } returns mapOf(
                    "userUid" to TEST_USER_UID,
                    "accountUid" to foreignAccountUid,
                )
                val startDto = FilePathsRequestDto(filePaths = setOf("file3.pdf"))
                val startResponse = client.toBlocking().exchange(
                    HttpRequest.POST("/v1/cases/${foreignCase.code}/uploads/presigned-urls", startDto),
                    Argument.listOf(PresignedUrlResponseDto::class.java)
                )
                every { authMock.attributes } returns mapOf(
                    "userUid" to TEST_USER_UID,
                    "accountUid" to TEST_ACCOUNT_UID,
                )
                val fileUid = startResponse.body()!![0].uid
                val exception = shouldThrow<HttpClientResponseException> {
                    val deleteRequest = HttpRequest.DELETE<Any>("/v1/cases/${foreignCase.code}/files/$fileUid")
                    client.toBlocking().exchange(deleteRequest, String::class.java)
                }
                exception.status shouldBe HttpStatus.FORBIDDEN
            }

            it("[200/204] root user can upload, complete, download, delete files in any case") {
                every { authMock.roles } returns listOf(Permission.ROOT_ADMIN, Permission.VIEW_ALL_ACCOUNT_CASES)

                val foreignCase = Case(
                    code = "foreign-case4",
                    doctorFirstName = "Dr",
                    doctorLastName = "AlienRoot",
                    patientFirstName = "X",
                    patientLastName = "Y",
                    externalId = "ref-root",
                    accountUid = foreignAccountUid
                )
                caseRepository.save(foreignCase)
                val startDto = FilePathsRequestDto(filePaths = setOf("file-root.pdf"))
                val uploadResp = client.toBlocking().exchange(
                    HttpRequest.POST("/v1/cases/${foreignCase.code}/uploads/presigned-urls", startDto),
                    Argument.listOf(PresignedUrlResponseDto::class.java)
                )
                uploadResp.status shouldBe HttpStatus.CREATED
                val fileUid = uploadResp.body()!![0].uid
                val completeDto = UploadsCompleteDto(uids = listOf(fileUid))
                val completeResp = client.toBlocking().exchange(
                    HttpRequest.POST("/v1/cases/${foreignCase.code}/uploads/complete", completeDto),
                    String::class.java
                )
                completeResp.status shouldBe HttpStatus.NO_CONTENT
                val downloadRequest = HttpRequest.POST("/v1/cases/${foreignCase.code}/files/download-url", startDto)
                val downloadResponse = client.toBlocking().exchange(
                    downloadRequest,
                    Argument.listOf(PresignedUrlResponseDto::class.java)
                )
                downloadResponse.status shouldBe HttpStatus.OK
                downloadResponse.body() shouldNotBe null
                downloadResponse.body()!!.size shouldBe 1
                downloadResponse.body()!![0].filePath shouldBe "file-root.pdf"
                downloadResponse.body()!![0].uid shouldBe fileUid
                val deleteResp = client.toBlocking().exchange(
                    HttpRequest.DELETE<Any>("/v1/cases/${foreignCase.code}/files/$fileUid"),
                    String::class.java
                )
                deleteResp.status shouldBe HttpStatus.NO_CONTENT
            }

            it("[403] user cannot access files by paths of another account") {
                // Given
                val foreignCase = Case(
                    code = "foreign-case5",
                    doctorFirstName = "Dr",
                    doctorLastName = "AlienFiles",
                    patientFirstName = "X",
                    patientLastName = "Y",
                    externalId = "ref-foreign-files",
                    accountUid = foreignAccountUid
                )
                caseRepository.save(foreignCase)

                // When & Then
                val requestDto = FilePathsRequestDto(filePaths = setOf("test.pdf"))
                val exception = shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.POST<Any>("/v1/cases/${foreignCase.code}/files/by-file-path", requestDto)
                    client.toBlocking().exchange(request, Argument.listOf(CaseFileResponse::class.java))
                }

                exception.status shouldBe HttpStatus.FORBIDDEN
            }

            it("[403] user cannot download files from case of another account") {
                every { authMock.roles } returns listOf(Permission.ROOT_ADMIN, Permission.VIEW_ALL_ACCOUNT_CASES)
                // Given
                val foreignCase = Case(
                    code = "foreign-case6",
                    doctorFirstName = "Dr",
                    doctorLastName = "AlienFiles",
                    patientFirstName = "X",
                    patientLastName = "Y",
                    externalId = "ref-foreign-files",
                    accountUid = foreignAccountUid
                )
                caseRepository.save(foreignCase)

                // Create and upload file in foreign case
                val uploadDto = FilePathsRequestDto(filePaths = setOf("foreign-file.pdf"))
                val uploadRequest = HttpRequest.POST("/v1/cases/${foreignCase.code}/uploads/presigned-urls", uploadDto)
                val uploadResponse = client.toBlocking().exchange(
                    uploadRequest,
                    Argument.listOf(PresignedUrlResponseDto::class.java)
                )
                val fileUid = uploadResponse.body()!![0].uid

                // Complete the upload
                val completeDto = UploadsCompleteDto(uids = listOf(fileUid))
                client.toBlocking().exchange(
                    HttpRequest.POST("/v1/cases/${foreignCase.code}/uploads/complete", completeDto),
                    String::class.java
                )

                every { authMock.roles } returns listOf(Permission.CASES_READ, Permission.CASES_WRITE, Permission.VIEW_ALL_ACCOUNT_CASES)

                // When - try to download files from foreign case
                // Then - should get 403 Forbidden
                val exception = shouldThrow<HttpClientResponseException> {
                    val downloadDto = FilePathsRequestDto(filePaths = setOf("foreign-file.pdf"))
                    val downloadRequest = HttpRequest.POST("/v1/cases/${foreignCase.code}/files/download-url", downloadDto)
                    client.toBlocking().exchange(downloadRequest, Argument.listOf(PresignedUrlResponseDto::class.java))
                }
                exception.status shouldBe HttpStatus.FORBIDDEN
            }
        }

        describe("GET /v1/cases/{caseCode}/files") {
            val authMock = mockkClass(Authentication::class)
            beforeTest {
                every { authMock.name } returns "test-user"
                every { authMock.roles } returns listOf(Permission.CASES_READ, Permission.VIEW_ALL_ACCOUNT_CASES)
                every { authMock.attributes } returns mapOf(
                    "userUid" to TEST_USER_UID,
                    "accountUid" to TEST_ACCOUNT_UID,
                )
                every { securityService.authentication } returns Optional.of(authMock)
            }

            it("[200] partial search returns one file and correct caseCode") {
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "List",
                    patientFirstName = "Pat",
                    patientLastName = "Ient",
                    externalId = "REF-LIST",
                    caseName = "List Files Test"
                )
                val createdCase = caseService.create(caseDto)

                val startDto = FilePathsRequestDto(filePaths = setOf("invoice-2025.pdf", "photo.png"))
                val startRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/presigned-urls", startDto)
                val startResponse = client.toBlocking().exchange(
                    startRequest,
                    Argument.listOf(PresignedUrlResponseDto::class.java)
                )
                val fileUids = startResponse.body()!!.map { it.uid }

                val completeDto = UploadsCompleteDto(uids = fileUids)
                client.toBlocking().exchange(
                    HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/complete", completeDto),
                    String::class.java
                )

                val listRequest = HttpRequest.GET<Any>("/v1/cases/${createdCase.code}/files?searchTerm=invoice&page=0&size=10")
                val listResponse = client.toBlocking().exchange(
                    listRequest,
                    CaseFileListResponse::class.java
                )

                listResponse.status shouldBe HttpStatus.OK
                val body = listResponse.body()!!
                body.data.size shouldBe 1
                val file = body.data[0]
                file.key shouldBe "invoice-2025.pdf"
                file.caseCode shouldBe createdCase.code
            }
        }

        describe("POST /v1/cases/{caseCode}/files/download-zip and GET status") {
            it("[200] should start zip job for selected files and complete with presigned URL") {
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "Zip",
                    patientFirstName = "Alice",
                    patientLastName = "Zip",
                    externalId = "REF-ZIP-1",
                    caseName = "Zip Files Test"
                )
                val createdCase = caseService.create(caseDto)

                // Create and upload two files
                val startDto = FilePathsRequestDto(filePaths = setOf("zip-1.pdf", "zip-2.jpg"))
                val startRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/presigned-urls", startDto)
                val startResponse = client.toBlocking().exchange(
                    startRequest,
                    Argument.listOf(PresignedUrlResponseDto::class.java)
                )
                val fileUids = startResponse.body()!!.map { it.uid }

                val completeDto = UploadsCompleteDto(uids = fileUids)
                client.toBlocking().exchange(
                    HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/complete", completeDto),
                    String::class.java
                )

                // Start zip for specific files
                val zipDto = FilePathsRequestDto(filePaths = setOf("zip-1.pdf", "zip-2.jpg"))
                val zipStartRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/files/download-zip", zipDto)
                val zipStartResponse = client.toBlocking().exchange(
                    zipStartRequest,
                    ZipFilesBackgroundJobStatusResponse::class.java
                )

                zipStartResponse.status shouldBe HttpStatus.OK
                val job = zipStartResponse.body()!!
                job.status shouldBe "INPROGRESS"
                job.jobUid shouldNotBe null

                // Poll job status until COMPLETED
                var completed: ZipFilesBackgroundJobStatusResponse? = null
                repeat(40) {
                    val statusResp = client.toBlocking().exchange(
                        HttpRequest.GET<Any>("/v1/cases/${createdCase.code}/files/download-zip/${job.jobUid}"),
                        ZipFilesBackgroundJobStatusResponse::class.java
                    )
                    val statusBody = statusResp.body()!!
                    if (statusBody.status == "COMPLETED") {
                        completed = statusBody
                        return@repeat
                    }
                    Thread.sleep(50)
                }

                completed shouldNotBe null
                completed!!.zipPresignedUrl shouldNotBe null
                completed!!.zipPresignedUrl shouldNotBe ""
            }

            it("[200] should start zip job for all case files") {
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "ZipAll",
                    patientFirstName = "Bob",
                    patientLastName = "ZipAll",
                    externalId = "REF-ZIP-ALL",
                    caseName = "Zip All Files Test"
                )
                val createdCase = caseService.create(caseDto)

                val startDto = FilePathsRequestDto(filePaths = setOf("all-1.pdf", "all-2.png"))
                val startRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/presigned-urls", startDto)
                val startResponse = client.toBlocking().exchange(
                    startRequest,
                    Argument.listOf(PresignedUrlResponseDto::class.java)
                )
                val fileUids = startResponse.body()!!.map { it.uid }

                val completeDto = UploadsCompleteDto(uids = fileUids)
                client.toBlocking().exchange(
                    HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/complete", completeDto),
                    String::class.java
                )

                val zipStartRequest = HttpRequest.POST<Any>("/v1/cases/${createdCase.code}/files/download-zip/all", null)
                val zipStartResponse = client.toBlocking().exchange(
                    zipStartRequest,
                    ZipFilesBackgroundJobStatusResponse::class.java
                )

                zipStartResponse.status shouldBe HttpStatus.OK
                val job = zipStartResponse.body()!!
                job.status shouldBe "INPROGRESS"
                job.jobUid shouldNotBe null

                // Poll job status until COMPLETED
                var completed: ZipFilesBackgroundJobStatusResponse? = null
                repeat(40) {
                    val statusResp = client.toBlocking().exchange(
                        HttpRequest.GET<Any>("/v1/cases/${createdCase.code}/files/download-zip/${job.jobUid}"),
                        ZipFilesBackgroundJobStatusResponse::class.java
                    )
                    val statusBody = statusResp.body()!!
                    if (statusBody.status == "COMPLETED") {
                        completed = statusBody
                        return@repeat
                    }
                    Thread.sleep(50)
                }

                completed shouldNotBe null
                completed!!.zipPresignedUrl shouldNotBe null
                completed!!.zipPresignedUrl shouldNotBe ""
            }

            it("[200] should start zip when case is locked by another user") {
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "ZipLocked",
                    patientFirstName = "Eve",
                    patientLastName = "Locked",
                    externalId = "REF-ZIP-LOCKED",
                    caseName = "Zip Locked Case"
                )
                val createdCase = caseService.create(caseDto)

                val startDto = FilePathsRequestDto(filePaths = setOf("locked.pdf"))
                val startRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/presigned-urls", startDto)
                val startResponse = client.toBlocking().exchange(
                    startRequest,
                    Argument.listOf(PresignedUrlResponseDto::class.java)
                )
                val fileUids = startResponse.body()!!.map { it.uid }

                val completeDto = UploadsCompleteDto(uids = fileUids)
                client.toBlocking().exchange(
                    HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/complete", completeDto),
                    String::class.java
                )

                lockCaseByOtherUser(createdCase.code)

                val zipDto = FilePathsRequestDto(filePaths = setOf("locked.pdf"))

                val request = HttpRequest.POST("/v1/cases/${createdCase.code}/files/download-zip", zipDto)
                val response = client.toBlocking().exchange(request, ZipFilesBackgroundJobStatusResponse::class.java)

                response.status shouldBe HttpStatus.OK
                val body = response.body()
                body.status shouldBe "INPROGRESS"
                body.jobUid shouldNotBe null
            }
        }

        describe("POST /v1/cases/{caseCode}/uploads/complete-extended") {
            it("should complete file uploads with metadata and set checksum, fileSize, fileLastModified") {
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "Extended",
                    patientFirstName = "Jane",
                    patientLastName = "Extended",
                    externalId = "REF-EXT-001",
                    caseName = "Complete Extended Case"
                )
                val createdCase = caseService.create(caseDto)

                val startDto = FilePathsRequestDto(
                    filePaths = setOf("file.pdf")
                )

                val startRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/presigned-urls", startDto)
                val startResponse = client.toBlocking().exchange(startRequest, Argument.listOf(PresignedUrlResponseDto::class.java))
                val fileUid = startResponse.body()[0].uid

                val checksum = "47DEQpj8HBSa+/TImW+5JCeuQeRkm5NMpJWZG3hSuFU="
                val size = 12345L
                val completeDto = io.smileinspector.cms.dto.UploadsCompleteExtendedDto(
                    files = listOf(
                        io.smileinspector.cms.dto.UploadCompleteFileDto(
                            uid = fileUid,
                            fileSize = size,
                            checksum = checksum
                        )
                    )
                )

                val completeRequest = HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/complete-extended", completeDto)
                val response = client.toBlocking().exchange(completeRequest, String::class.java)

                response.status shouldBe HttpStatus.NO_CONTENT

                val dbFile = caseFileRepository.findOneByCaseIdAndUid(createdCase.id, fileUid)
                dbFile.isPresent shouldBe true
                val f = dbFile.get()
                f.status shouldBe CaseFileStatus.UPLOADED
                f.fileSize shouldBe size
                f.checksum shouldBe checksum
                f.fileUpdatedAt shouldNotBe null
            }

            it("[423] should fail to complete extended upload when case is locked by another user") {
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "ExtendedLocked",
                    patientFirstName = "Eve",
                    patientLastName = "Locked",
                    externalId = "REF-EXT-LOCKED",
                    caseName = "Complete Extended Locked Case"
                )
                val createdCase = caseService.create(caseDto)

                lockCaseByOtherUser(createdCase.code)

                val completeDto = io.smileinspector.cms.dto.UploadsCompleteExtendedDto(files = emptyList())

                val exception = shouldThrow<HttpClientResponseException> {
                    val request = HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/complete-extended", completeDto)
                    client.toBlocking().exchange(request, String::class.java)
                }
                exception.status shouldBe HttpStatus.LOCKED
            }

            it("[204] should succeed with empty files list (no operation)") {
                val caseDto = CaseDto(
                    doctorFirstName = "Dr",
                    doctorLastName = "ExtendedEmpty",
                    patientFirstName = "John",
                    patientLastName = "Empty",
                    externalId = "REF-EXT-EMPTY",
                    caseName = "Complete Extended Empty Files"
                )
                val createdCase = caseService.create(caseDto)

                val completeDto = io.smileinspector.cms.dto.UploadsCompleteExtendedDto(files = emptyList())
                val request = HttpRequest.POST("/v1/cases/${createdCase.code}/uploads/complete-extended", completeDto)
                val response = client.toBlocking().exchange(request, String::class.java)

                response.status shouldBe HttpStatus.NO_CONTENT
            }
        }

        describe("folder support in file paths (CP-466)") {
            it("DELETE /files with a folder path deletes the whole subtree literally (siblings survive)") {
                val created = caseService.create(
                    CaseDto(
                        doctorFirstName = "Dr", doctorLastName = "Fold",
                        patientFirstName = "John", patientLastName = "Doe",
                        externalId = "REF-FOLD-DEL", caseName = "Folder Delete"
                    )
                )
                val case = caseRepository.findOneByCode(created.code).get()
                listOf("a_b/x.pdf", "a_b/deep/y.pdf", "axb/keep.pdf", "root.txt")
                    .forEach { caseFileRepository.save(io.smileinspector.cms.entity.CaseFile.from(case, it)) }

                val resp = client.toBlocking().exchange(
                    HttpRequest.DELETE("/v1/cases/${created.code}/files", FilePathsRequestDto(filePaths = setOf("a_b/"))),
                    Void::class.java
                )
                resp.status shouldBe HttpStatus.NO_CONTENT

                caseFileRepository.findAllByCaseId(case.id).map { it.key }.sorted() shouldBe
                    listOf("axb/keep.pdf", "root.txt")
            }

            it("DELETE /files with an exact file path deletes only that file") {
                val created = caseService.create(
                    CaseDto(
                        doctorFirstName = "Dr", doctorLastName = "Exact",
                        patientFirstName = "John", patientLastName = "Doe",
                        externalId = "REF-FOLD-EXACT", caseName = "Exact Delete"
                    )
                )
                val case = caseRepository.findOneByCode(created.code).get()
                listOf("dir/a.pdf", "dir/b.pdf")
                    .forEach { caseFileRepository.save(io.smileinspector.cms.entity.CaseFile.from(case, it)) }

                client.toBlocking().exchange(
                    HttpRequest.DELETE("/v1/cases/${created.code}/files", FilePathsRequestDto(filePaths = setOf("dir/a.pdf"))),
                    Void::class.java
                ).status shouldBe HttpStatus.NO_CONTENT

                caseFileRepository.findAllByCaseId(case.id).map { it.key } shouldBe listOf("dir/b.pdf")
            }

            it("POST /files/download-url with a folder path returns URLs for every uploaded file in the subtree") {
                val created = caseService.create(
                    CaseDto(
                        doctorFirstName = "Dr", doctorLastName = "Dl",
                        patientFirstName = "John", patientLastName = "Doe",
                        externalId = "REF-FOLD-DL", caseName = "Folder Download"
                    )
                )
                val case = caseRepository.findOneByCode(created.code).get()
                listOf("imgs/p1.jpg", "imgs/sub/p2.jpg", "other/x.pdf").forEach {
                    val f = caseFileRepository.save(io.smileinspector.cms.entity.CaseFile.from(case, it))
                    caseFileRepository.update(f.copy(status = CaseFileStatus.UPLOADED))
                }

                val urls = client.toBlocking().retrieve(
                    HttpRequest.POST(
                        "/v1/cases/${created.code}/files/download-url",
                        FilePathsRequestDto(filePaths = setOf("imgs/"))
                    ),
                    Argument.listOf(PresignedUrlResponseDto::class.java)
                )

                urls.map { it.filePath }.toSet() shouldBe setOf("imgs/p1.jpg", "imgs/sub/p2.jpg")
            }

            it("DELETE /files accepts a mixed set of folder and file paths") {
                val created = caseService.create(
                    CaseDto(
                        doctorFirstName = "Dr", doctorLastName = "Mix",
                        patientFirstName = "John", patientLastName = "Doe",
                        externalId = "REF-FOLD-MIX", caseName = "Mixed Delete"
                    )
                )
                val case = caseRepository.findOneByCode(created.code).get()
                listOf("docs/a.pdf", "docs/b.pdf", "single.pdf", "keep/c.pdf")
                    .forEach { caseFileRepository.save(io.smileinspector.cms.entity.CaseFile.from(case, it)) }

                client.toBlocking().exchange(
                    HttpRequest.DELETE(
                        "/v1/cases/${created.code}/files",
                        FilePathsRequestDto(filePaths = setOf("docs/", "single.pdf"))
                    ),
                    Void::class.java
                ).status shouldBe HttpStatus.NO_CONTENT

                caseFileRepository.findAllByCaseId(case.id).map { it.key } shouldBe listOf("keep/c.pdf")
            }

            it("DELETE /files with a non-slash path deletes only the file, not a same-named folder") {
                val created = caseService.create(
                    CaseDto(
                        doctorFirstName = "Dr", doctorLastName = "SameName",
                        patientFirstName = "John", patientLastName = "Doe",
                        externalId = "REF-SAME-FILE", caseName = "Same Name File"
                    )
                )
                val case = caseRepository.findOneByCode(created.code).get()
                listOf("file-or-folder", "file-or-folder/a.pdf", "file-or-folder/b.pdf")
                    .forEach { caseFileRepository.save(io.smileinspector.cms.entity.CaseFile.from(case, it)) }

                client.toBlocking().exchange(
                    HttpRequest.DELETE("/v1/cases/${created.code}/files", FilePathsRequestDto(filePaths = setOf("file-or-folder"))),
                    Void::class.java
                ).status shouldBe HttpStatus.NO_CONTENT

                caseFileRepository.findAllByCaseId(case.id).map { it.key }.sorted() shouldBe
                    listOf("file-or-folder/a.pdf", "file-or-folder/b.pdf")
            }

            it("DELETE /files with a trailing-slash path deletes only the folder, not a same-named file") {
                val created = caseService.create(
                    CaseDto(
                        doctorFirstName = "Dr", doctorLastName = "SameName",
                        patientFirstName = "John", patientLastName = "Doe",
                        externalId = "REF-SAME-FOLD", caseName = "Same Name Folder"
                    )
                )
                val case = caseRepository.findOneByCode(created.code).get()
                listOf("file-or-folder", "file-or-folder/a.pdf", "file-or-folder/b.pdf")
                    .forEach { caseFileRepository.save(io.smileinspector.cms.entity.CaseFile.from(case, it)) }

                client.toBlocking().exchange(
                    HttpRequest.DELETE("/v1/cases/${created.code}/files", FilePathsRequestDto(filePaths = setOf("file-or-folder/"))),
                    Void::class.java
                ).status shouldBe HttpStatus.NO_CONTENT

                caseFileRepository.findAllByCaseId(case.id).map { it.key } shouldBe listOf("file-or-folder")
            }
        }

    }

    private suspend fun lockCaseByOtherUser(caseCode: String) {
        val dbCase = caseRepository.findOneByCode(caseCode).get()
        caseRepository.update(dbCase.copy(
            isLocked = true,
            lockedByUid = UUID.randomUUID(),
            lockedAt = OffsetDateTime.now()
        ))
    }
}
