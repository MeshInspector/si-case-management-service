package io.smileinspector.cms.entity

import io.micronaut.core.annotation.Introspected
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
@MappedEntity(value = "pending_s3_deletion")
@Introspected
data class PendingS3Deletion(
    @field:Id
    @field:GeneratedValue(GeneratedValue.Type.AUTO)
    val id: Long = 0,

    @MappedProperty(value = "s3_key")
    val s3Key: String,

    @MappedProperty(value = "account_uid")
    val accountUid: UUID? = null,

    @MappedProperty(value = "region")
    val region: String? = null,

    @field:TypeDef(type = DataType.TIMESTAMP)
    @MappedProperty(value = "created_at")
    val createdAt: OffsetDateTime = OffsetDateTime.now(),
)
