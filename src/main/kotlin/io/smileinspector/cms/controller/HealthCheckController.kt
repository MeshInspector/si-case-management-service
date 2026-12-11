package io.smileinspector.cms.controller

import io.micronaut.http.HttpResponse
import io.micronaut.http.HttpStatus
import io.micronaut.http.MediaType
import io.micronaut.http.annotation.Controller
import io.micronaut.http.annotation.Get
import io.micronaut.http.annotation.Produces
import io.micronaut.security.annotation.Secured
import io.micronaut.security.rules.SecurityRule
import io.smileinspector.cms.dto.HealthCheckResponseDto
import io.smileinspector.cms.repository.CaseRepository
import io.smileinspector.cms.service.StorageService
import io.swagger.v3.oas.annotations.Hidden
import kotlinx.coroutines.CancellationException
import org.slf4j.LoggerFactory

const val HEALTH_CHECK_PATH = "/v1/cases/health"

@Controller
@Secured(SecurityRule.IS_ANONYMOUS)
@Hidden
open class HealthCheckController(
    private val caseRepository: CaseRepository,
    private val storageService: StorageService,
) {

    private val logger = LoggerFactory.getLogger(this::class.java)

    @Hidden
    @Get("/status")
    @Produces(MediaType.APPLICATION_JSON)
    open suspend fun status(): HttpResponse<HealthCheckResponseDto> = HttpResponse.ok(HealthCheckResponseDto())

    @Get(HEALTH_CHECK_PATH)
    @Produces(MediaType.APPLICATION_JSON)
    open suspend fun health(): HttpResponse<HealthCheckResponseDto> =
        try {
            caseRepository.ping()
            storageService.ping()
            HttpResponse.ok(HealthCheckResponseDto())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.error("Health check failed", e)
            HttpResponse.status<HealthCheckResponseDto>(HttpStatus.SERVICE_UNAVAILABLE)
                .body(HealthCheckResponseDto(status = "DOWN", message = "Database or S3 is unavailable"))
        }
}
