package io.smileinspector.cms.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import jakarta.validation.Valid
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import java.util.UUID

@Serdeable
@Introspected
data class CaseDto(
    val doctorFirstName: String? = null,

    val doctorLastName: String? = null,

    @field:NotBlank(message = "Patient first name is required and cannot be blank")
    val patientFirstName: String,

    @field:NotBlank(message = "Patient last name is required and cannot be blank")
    val patientLastName: String,

    val externalId: String? = null,

    val description: String? = null,

    @field:NotBlank(message = "Case name is required and cannot be blank")
    val caseName: String,

    val accountUid: UUID? = null,

    val caseType: String? = null,

    @field:Size(max = MAX_LINKED_CASES, message = "No more than $MAX_LINKED_CASES linked cases can be provided")
    val linkedCases: List<CaseLinkDto>? = null,

    @field:Valid
    val tags: List<CaseTagDto> = emptyList(),
) {
    companion object {
        const val MAX_LINKED_CASES = 50
    }
}
