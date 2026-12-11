package io.smileinspector.cms.service

import io.micronaut.context.annotation.Value
import io.smileinspector.cms.entity.Case
import io.smileinspector.cms.storage.region.AccountMirrors
import jakarta.inject.Singleton
import java.net.URI

@Singleton
open class PatientViewerLinkService(
    private val storageService: StorageService,
    private val accountMirrors: AccountMirrors,
    @Value("\${patient-viewer.url}") patientViewerUrl: String,
    @Value("\${regional-storage.default-region:us-east-1}") private val defaultRegion: String,
) {
    private val patientViewerUri = URI(patientViewerUrl.trimEnd('/'))

    open suspend fun linkBuilderFor(case: Case, accountDomain: String? = null): (String) -> String {
        val base = baseUriFor(case, accountDomain)
        return { ref -> "$base/?caseCode=${case.code}&ref=$ref" }
    }

    open suspend fun baseUriFor(case: Case, accountDomain: String? = null): URI {
        if (accountDomain != null) return patientViewerUri.withHost(accountDomain)
        val region = storageService.regionOf(case) ?: defaultRegion
        val mirrorDomain = accountMirrors.mirrorDomain(case.accountUid, region) ?: return patientViewerUri
        return patientViewerUri.withHost("${patientViewerUri.host.substringBefore('.')}.$mirrorDomain")
    }
}

internal fun URI.withHost(domain: String?): URI =
    if (domain == null) this else URI(scheme, domain.trim().substringAfter("://").trimEnd('/'), path, null)
