package io.smileinspector.cms.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import jakarta.validation.constraints.NotBlank

@Serdeable
@Introspected
data class CasePatientShareRequestDto(
    /** Public token the patient viewer link is built from. */
    @field:NotBlank
    val ref: String,
    val filePaths: List<String> = emptyList(),
    val revisionUid: String? = null,
    val revisionName: String? = null,
    val expireAt: Long? = null,
)
