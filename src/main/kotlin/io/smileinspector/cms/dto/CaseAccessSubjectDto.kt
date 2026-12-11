package io.smileinspector.cms.dto

import com.fasterxml.jackson.annotation.JsonSubTypes
import com.fasterxml.jackson.annotation.JsonTypeInfo
import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import java.time.OffsetDateTime
import java.util.UUID

@Serdeable
enum class CaseAccessSubjectType {
    USER,
    GROUP,
}

@Serdeable
@JsonTypeInfo(
    use = JsonTypeInfo.Id.NAME,
    include = JsonTypeInfo.As.EXISTING_PROPERTY,
    property = "type",
)
@JsonSubTypes(
    JsonSubTypes.Type(value = CaseUserAccessDto::class, name = "USER"),
    JsonSubTypes.Type(value = CaseGroupAccessDto::class, name = "GROUP"),
)
sealed class CaseAccessSubjectDto {
    abstract val type: CaseAccessSubjectType
    abstract val createdByUserUid: UUID?
    abstract val createdAt: OffsetDateTime
}

@Serdeable
@Introspected
data class CaseUserAccessDto(
    val userUid: UUID,
    val firstName: String?,
    val lastName: String?,
    val email: String?,
    override val createdByUserUid: UUID?,
    override val createdAt: OffsetDateTime,
    override val type: CaseAccessSubjectType = CaseAccessSubjectType.USER,
) : CaseAccessSubjectDto()

@Serdeable
@Introspected
data class CaseGroupAccessDto(
    val groupUid: UUID,
    val groupName: String?,
    override val createdByUserUid: UUID?,
    override val createdAt: OffsetDateTime,
    override val type: CaseAccessSubjectType = CaseAccessSubjectType.GROUP,
) : CaseAccessSubjectDto()
