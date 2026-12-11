package io.smileinspector.cms.service

import io.micronaut.context.annotation.Value
import io.smileinspector.cms.dto.CaseApplicationLinksDto
import io.smileinspector.cms.exceptions.ObjectNotFoundException
import io.smileinspector.cms.repository.CaseRepository
import io.smileinspector.cms.storage.region.AccountRegion
import io.smileinspector.cms.storage.region.AccountRegionRepository
import jakarta.inject.Singleton
import org.slf4j.LoggerFactory
import java.net.URI
import java.util.UUID

@Singleton
open class CaseApplicationLinksService(
    private val caseRepository: CaseRepository,
    private val accessControlService: AccessControlService,
    private val history: CaseHistoryService,
    private val accountRegionRepository: AccountRegionRepository,
    private val patientViewerLinkService: PatientViewerLinkService,
    @Value("\${web-app.url}") webAppUrl: String,
    @Value("\${doctor-viewer.url}") doctorViewerUrl: String,
    @Value("\${embedded-viewer.url}") embeddedViewerUrl: String,
) {
    private val logger = LoggerFactory.getLogger(this::class.java)
    private val webAppUri = URI(webAppUrl.trimEnd('/'))
    private val doctorViewerUri = URI(doctorViewerUrl.trimEnd('/'))
    private val embeddedViewerUri = URI(embeddedViewerUrl.trimEnd('/'))

    open suspend fun findLinks(caseCode: String): CaseApplicationLinksDto {
        val case = caseRepository.findOneByCode(caseCode).orElseThrow {
            ObjectNotFoundException("Case with code $caseCode not found")
        }
        if (!accessControlService.canViewCase(case)) {
            logger.warn("User attempted to read application links for a case they do not have permission to access. Case code: $caseCode")
            throw IllegalAccessException("Insufficient permissions to read application links for case $caseCode")
        }
        val accountRegion = case.accountUid?.let { findAccountRegionOrNull(it) }
        val appBaseUri = webAppUri.withHost(accountRegion?.appDomain)
        val doctorViewerBaseUri = doctorViewerUri.withHost(accountRegion?.viewerDomain)
        val patientViewerBaseUri = patientViewerLinkService.baseUriFor(case, accountRegion?.patientViewerDomain)
        val embeddedViewerBaseUri = embeddedViewerUri.withHost(accountRegion?.embeddedViewerDomain)
        return CaseApplicationLinksDto(
            appDomain = appBaseUri.host,
            viewerDomain = doctorViewerBaseUri.host,
            patientViewerDomain = patientViewerBaseUri.host,
            embeddedViewerDomain = embeddedViewerBaseUri.host,
            appLink = "$appBaseUri/?caseCode=${case.code}",
            viewerLink = "$doctorViewerBaseUri/?caseCode=${case.code}",
            embeddedViewerLink = "$embeddedViewerBaseUri/?caseCode=${case.code}",
            patientViewerLinks = history.findPatientSharedLinks(case.code) { ref ->
                "$patientViewerBaseUri/?caseCode=${case.code}&ref=$ref"
            },
        )
    }

    private suspend fun findAccountRegionOrNull(accountUid: UUID): AccountRegion? =
        try {
            accountRegionRepository.findAccountRegion(accountUid)
        } catch (e: Exception) {
            logger.error("Failed to load the domains of account $accountUid, using the default ones", e)
            null
        }
}
