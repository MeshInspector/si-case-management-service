package io.smileinspector.cms.service

import io.micronaut.context.annotation.Value
import io.micronaut.http.client.exceptions.HttpClientException
import io.micronaut.http.client.exceptions.HttpClientResponseException
import io.micronaut.transaction.annotation.Transactional
import io.smileinspector.cms.client.BillingApiClient
import io.smileinspector.cms.client.MetricsApiClient
import io.smileinspector.cms.client.dto.MetricItemDto
import io.smileinspector.cms.client.dto.PerformOperationRequestDto
import io.smileinspector.cms.client.dto.PerformOperationResponseDto
import io.smileinspector.cms.client.dto.SaveMetricsRequestDto
import io.smileinspector.cms.dto.CaseMeteredAction
import io.smileinspector.cms.entity.Case
import io.smileinspector.cms.exceptions.BillingOperationException
import io.smileinspector.cms.exceptions.CaseLockedException
import io.smileinspector.cms.exceptions.ObjectNotFoundException
import io.smileinspector.cms.mapper.CaseMeteredActionMapper
import io.smileinspector.cms.repository.CaseRepository
import jakarta.inject.Singleton
import org.slf4j.LoggerFactory
import java.time.OffsetDateTime
import java.util.UUID

private const val ACTION_PERFORMED_METRIC_VALUE = 1.0

@Singleton
open class CaseMeteredActionService(
    private val caseRepository: CaseRepository,
    private val accessControlService: AccessControlService,
    private val billingApiClient: BillingApiClient,
    private val metricsApiClient: MetricsApiClient,
    private val userSecurityContext: UserSecurityContext,
    private val history: CaseHistoryService,
    @Value("\${app.metadata.service-name:unknown-service}") private val serviceName: String,
    @Value("\${app.metadata.service-version:1.0.0}") private val serviceVersion: String,
) {
    private val logger = LoggerFactory.getLogger(this::class.java)

    @Transactional
    open suspend fun perform(
        code: String,
        action: CaseMeteredAction,
        idempotencyKey: String?,
    ): Pair<Case, PerformOperationResponseDto?> {
        val mapping = CaseMeteredActionMapper.map(action)
        if (!userSecurityContext.hasPermission(mapping.permission) && !userSecurityContext.hasRootPermission()) {
            logger.warn("User attempted to perform $action without the ${mapping.permission} permission")
            throw IllegalAccessException("Insufficient permissions to perform $action")
        }

        val case = caseRepository.findOneByCode(code).orElseThrow {
            ObjectNotFoundException("Case with code $code not found")
        }

        if (!accessControlService.canEditCase(case)) {
            logger.warn("User attempted to perform $action on a case they do not have permission to access. Case code: ${case.code}")
            throw IllegalAccessException("Insufficient permissions to perform $action on case ${case.code}")
        }

        val lockState = accessControlService.getLockState(case)
        if (!lockState.canBeModified) {
            throw CaseLockedException(code, "Case ${case.code} is locked by another user")
        }

        val isRetry = idempotencyKey != null && history.isMeteredActionLogged(case, mapping.eventType, idempotencyKey)

        val response = if (!mapping.billable) null else try {
            billingApiClient.performOperation(
                userSecurityContext.getBearerToken(),
                PerformOperationRequestDto(
                    operationCode = mapping.operationCode,
                    idempotencyKey = idempotencyKey ?: "${mapping.operationCode}:${case.code}:${UUID.randomUUID()}",
                    sourceReference = case.code,
                )
            )
        } catch (e: HttpClientResponseException) {
            logger.error(
                "Billing API returned ${e.status.code} for case ${case.code} (action=$action): ${e.message}",
                e,
            )
            throw BillingOperationException(
                upstreamStatus = e.status,
                message = "Billing operation failed for case ${case.code}: ${e.message}",
                cause = e,
            )
        }

        if (!isRetry) {
            history.logCaseMeteredAction(case, mapping.eventType, idempotencyKey)
            reportMetric(case, action, mapping.metricName)
        }

        logger.info("Charged ${mapping.operationCode} for case ${case.code}: credits=${response?.chargedCredits ?: "not billable here"}")
        return case to response
    }

    private suspend fun reportMetric(case: Case, action: CaseMeteredAction, metricName: String) {
        try {
            metricsApiClient.saveMetrics(
                userSecurityContext.getBearerToken(),
                SaveMetricsRequestDto(
                    items = listOf(
                        MetricItemDto(
                            timestamp = OffsetDateTime.now(),
                            serviceName = serviceName,
                            serviceVersion = serviceVersion,
                            metricName = metricName,
                            metricValue = ACTION_PERFORMED_METRIC_VALUE,
                            customFields = mapOf("caseCode" to case.code),
                        )
                    )
                )
            )
        } catch (e: HttpClientException) {
            logger.warn("Failed to report the $action metric for case ${case.code}: ${e.message}", e)
        }
    }
}
