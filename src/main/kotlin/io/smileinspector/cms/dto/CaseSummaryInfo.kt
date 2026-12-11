package io.smileinspector.cms.dto

import com.fasterxml.jackson.annotation.JsonProperty
import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable

@Serdeable
@Introspected
data class CaseSummaryInfo(
    @JsonProperty("Setups") val revisions: List<CaseSummaryRevision> = emptyList(),
)

@Serdeable
@Introspected
data class CaseSummaryRevision(
    @JsonProperty("Uid") val uid: String? = null,
    @JsonProperty("Name") val name: String,
    @JsonProperty("Parent") val parent: String? = null,
    @JsonProperty("Status") val status: String,
    @JsonProperty("Main") val main: Boolean = false,
)
