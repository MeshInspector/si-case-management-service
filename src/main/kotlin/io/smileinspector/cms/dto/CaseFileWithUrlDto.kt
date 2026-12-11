package io.smileinspector.cms.dto

import io.micronaut.core.annotation.Introspected
import io.smileinspector.cms.entity.CaseFile

@Introspected
data class CaseFileWithUrlDto(
    val caseFile: CaseFile,
    val url: String,
    val expiresIn: Int,
)
