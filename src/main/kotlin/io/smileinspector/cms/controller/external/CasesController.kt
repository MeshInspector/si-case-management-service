package io.smileinspector.cms.controller.external

import io.micronaut.data.model.Pageable
import io.micronaut.data.model.Sort
import io.micronaut.http.HttpStatus
import io.micronaut.http.MediaType
import io.micronaut.http.annotation.Body
import io.micronaut.http.annotation.Consumes
import io.micronaut.http.annotation.Controller
import io.micronaut.http.annotation.Delete
import io.micronaut.http.annotation.Get
import io.micronaut.http.annotation.PathVariable
import io.micronaut.http.annotation.Post
import io.micronaut.http.annotation.Produces
import io.micronaut.http.annotation.Put
import io.micronaut.http.annotation.QueryValue
import io.micronaut.http.annotation.Status
import io.micronaut.http.exceptions.HttpStatusException
import io.micronaut.openapi.annotation.OpenAPIGroup
import io.smileinspector.cms.annotation.PermissionsAllowed
import io.smileinspector.cms.auth.permission.Permission
import io.smileinspector.cms.dto.CaseAccessRequestDto
import io.smileinspector.cms.dto.CaseAccessSubjectDto
import io.smileinspector.cms.dto.CaseDto
import io.smileinspector.cms.dto.LockStateDto
import io.smileinspector.cms.dto.PaginatedCasesListResponse
import io.smileinspector.cms.dto.CaseResponse
import io.smileinspector.cms.dto.ListResponse
import io.smileinspector.cms.service.AccessControlService
import io.smileinspector.cms.service.CaseListFilter
import io.smileinspector.cms.service.CaseResponseEnricher
import io.smileinspector.cms.service.CaseService
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.annotation.Nullable
import jakarta.validation.Valid
import java.time.OffsetDateTime
import java.util.UUID

@Controller("/v1/cases")
@Tag(name = "Cases")
@OpenAPIGroup("public", "private")
open class CasesController(
    private val caseService: CaseService,
    private val caseResponseEnricher: CaseResponseEnricher,
    private val accessControlService: AccessControlService,
) {
    @PermissionsAllowed(Permission.CASES_WRITE, Permission.ROOT_ADMIN)
    @Post
    @Produces(MediaType.APPLICATION_JSON)
    @Status(HttpStatus.CREATED)
    open suspend fun create(@Valid @Body caseDto: CaseDto): CaseResponse {
        accessControlService.checkNotCaseRestricted()
        return caseResponseEnricher.toResponse(caseService.create(caseDto))
    }

    @PermissionsAllowed(Permission.CASES_READ, Permission.ROOT_ADMIN)
    @Get
    @Produces(MediaType.APPLICATION_JSON)
    open suspend fun list(
        pageable: Pageable,
        @Nullable @QueryValue("q") searchText: String?,
        @Nullable @QueryValue("accountUids") accountUids: List<UUID>?,
        @Nullable @QueryValue("caseType") caseType: String?,
        @Nullable @QueryValue("caseName") caseName: String?,
        @Nullable @QueryValue("externalId") externalId: String?,
        @Nullable @QueryValue("createdFrom") createdFrom: OffsetDateTime?,
        @Nullable @QueryValue("createdTo") createdTo: OffsetDateTime?,
        @Nullable @QueryValue("sort") sort: String?,
    ): PaginatedCasesListResponse {
        accessControlService.checkNotCaseRestricted()
        val pageableWithDefaultSort = if (sort.isNullOrEmpty()) {
            Pageable.from(pageable.number, pageable.size, Sort.of(Sort.Order.desc("updatedAt")))
        } else {
            pageable
        }

        val page = caseService.findAll(
            pageable = pageableWithDefaultSort,
            accountUids = accountUids,
            filter = CaseListFilter(
                searchTerm = searchText,
                caseType = caseType,
                caseName = caseName,
                externalId = externalId,
                createdFrom = createdFrom,
                createdTo = createdTo,
            ),
        )
        val items = caseResponseEnricher.toResponseList(page.content)
        return PaginatedCasesListResponse.from(page, items)
    }

    @PermissionsAllowed(Permission.CASES_READ, Permission.ROOT_ADMIN)
    @Get("/{code}")
    @Produces(MediaType.APPLICATION_JSON)
    open suspend fun getOne(code: String): CaseResponse? {
        accessControlService.checkCaseRestriction(code)
        val case = caseService.findOneByCode(code).orElse(null)
            ?: throw HttpStatusException(HttpStatus.NOT_FOUND, "Case with code $code not found")
        return caseResponseEnricher.toResponse(case)
    }

    @PermissionsAllowed(Permission.CASES_WRITE, Permission.ROOT_ADMIN)
    @Put("/{code}")
    @Produces(MediaType.APPLICATION_JSON)
    open suspend fun update(@PathVariable code: String, @Valid @Body caseDto: CaseDto): CaseResponse? {
        accessControlService.checkCaseRestriction(code)
        val case = caseService.update(code, caseDto).orElse(null)
            ?: throw HttpStatusException(HttpStatus.NOT_FOUND, "Case with code $code not found")
        return caseResponseEnricher.toResponse(case)
    }

    @PermissionsAllowed(Permission.CASES_WRITE, Permission.ROOT_ADMIN)
    @Delete("/{code}")
    @Produces(MediaType.APPLICATION_JSON)
    @Consumes(MediaType.ALL)
    @Status(HttpStatus.NO_CONTENT)
    open suspend fun delete(@PathVariable code: String) {
        accessControlService.checkCaseRestriction(code)
        caseService.delete(code).orElseThrow {
            HttpStatusException(HttpStatus.NOT_FOUND, "Case with code $code not found")
        }
    }

    @PermissionsAllowed(Permission.CASES_WRITE, Permission.ROOT_ADMIN)
    @Post("/{code}/lock")
    @Produces(MediaType.APPLICATION_JSON)
    @Consumes(MediaType.ALL)
    open suspend fun lockCase(@PathVariable code: String): LockStateDto {
        accessControlService.checkCaseRestriction(code)
        return caseService.lockCase(code).orElseThrow {
            HttpStatusException(HttpStatus.NOT_FOUND, "Case with code $code not found")
        }
    }

    @PermissionsAllowed(Permission.CASES_WRITE, Permission.ROOT_ADMIN)
    @Delete("/{code}/lock")
    @Produces(MediaType.APPLICATION_JSON)
    @Consumes(MediaType.ALL)
    @Status(HttpStatus.NO_CONTENT)
    open suspend fun unlockCase(@PathVariable code: String): HttpStatus {
        accessControlService.checkCaseRestriction(code)
        caseService.unlockCase(code).orElseThrow {
            HttpStatusException(HttpStatus.NOT_FOUND, "Case with code $code not found")
        }
        return HttpStatus.NO_CONTENT
    }

    @PermissionsAllowed(Permission.CASES_READ, Permission.ROOT_ADMIN)
    @Get("/{code}/lock")
    @Produces(MediaType.APPLICATION_JSON)
    open suspend fun getLockState(@PathVariable code: String): LockStateDto {
        accessControlService.checkCaseRestriction(code)
        return caseService.getLockState(code).orElseThrow {
            HttpStatusException(HttpStatus.NOT_FOUND, "Case with code $code not found")
        }
    }

    @PermissionsAllowed(Permission.CASES_WRITE, Permission.VIEW_ALL_ACCOUNT_CASES, Permission.ROOT_ADMIN)
    @Post("/{code}/access")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Status(HttpStatus.NO_CONTENT)
    open suspend fun grantAccess(@PathVariable code: String, @Valid @Body request: CaseAccessRequestDto) {
        accessControlService.checkCaseRestriction(code)
        if (request.isEmpty()) {
            throw IllegalArgumentException("At least one of userUid or groupUids must be provided")
        }
        caseService.grantAccess(code, request.userUid, request.groupUids)
    }

    @PermissionsAllowed(Permission.CASES_READ, Permission.ROOT_ADMIN)
    @Get("/{code}/access")
    @Produces(MediaType.APPLICATION_JSON)
    open suspend fun listAccess(@PathVariable code: String): ListResponse<CaseAccessSubjectDto> {
        accessControlService.checkCaseRestriction(code)
        return ListResponse(caseService.listAccess(code))
    }

    @PermissionsAllowed(Permission.CASES_WRITE, Permission.VIEW_ALL_ACCOUNT_CASES, Permission.ROOT_ADMIN)
    @Delete("/{code}/access")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Status(HttpStatus.NO_CONTENT)
    open suspend fun revokeAccess(@PathVariable code: String, @Valid @Body request: CaseAccessRequestDto) {
        accessControlService.checkCaseRestriction(code)
        if (request.isEmpty()) {
            throw IllegalArgumentException("At least one of userUid or groupUids must be provided")
        }
        caseService.revokeAccess(code, request.userUid, request.groupUids)
    }
}
