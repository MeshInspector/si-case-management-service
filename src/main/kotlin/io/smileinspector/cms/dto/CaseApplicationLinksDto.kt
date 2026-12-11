package io.smileinspector.cms.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable

@Serdeable
@Introspected
data class CaseApplicationLinksDto(
    val appDomain: String,
    val viewerDomain: String,
    val patientViewerDomain: String,
    val embeddedViewerDomain: String,
    val appLink: String,
    val viewerLink: String,
    val embeddedViewerLink: String,
    val patientViewerLinks: List<PatientSharedLinkDto>,
)
