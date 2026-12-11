package io.smileinspector.cms.entity

import io.micronaut.core.annotation.Introspected
import io.micronaut.core.annotation.Nullable
import io.micronaut.data.annotation.GeneratedValue
import io.micronaut.data.annotation.Id
import io.micronaut.data.annotation.MappedEntity
import io.micronaut.data.annotation.MappedProperty
import io.micronaut.data.annotation.TypeDef
import io.micronaut.data.model.DataType
import io.micronaut.serde.annotation.Serdeable
import java.time.OffsetDateTime
import java.util.UUID

@Serdeable
@MappedEntity(value = "case_access")
@Introspected
data class CaseAccess(
    @field:Id
    @field:GeneratedValue(GeneratedValue.Type.AUTO)
    val id: Long = 0,

    @MappedProperty(value = "case_id")
    val caseId: Long,

    @Nullable
    @MappedProperty(value = "user_uid")
    val userUid: UUID? = null,

    @Nullable
    @MappedProperty(value = "group_uid")
    val groupUid: UUID? = null,

    @Nullable
    @MappedProperty(value = "created_by_user_uid")
    val createdByUserUid: UUID? = null,

    @field:TypeDef(type = DataType.TIMESTAMP)
    @MappedProperty(value = "created_at")
    val createdAt: OffsetDateTime = OffsetDateTime.now(),
)
