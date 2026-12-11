package io.smileinspector.cms.service

import java.time.OffsetDateTime

data class CaseListFilter(
    val searchTerm: String? = null,
    val caseType: String? = null,
    val caseName: String? = null,
    val externalId: String? = null,
    val createdFrom: OffsetDateTime? = null,
    val createdTo: OffsetDateTime? = null,
)
