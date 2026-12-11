package io.smileinspector.cms.entity

import io.micronaut.core.annotation.Introspected
import io.micronaut.core.annotation.Nullable
import io.micronaut.data.annotation.MappedEntity
import io.micronaut.data.annotation.Id
import io.micronaut.data.annotation.GeneratedValue
import io.micronaut.data.annotation.MappedProperty
import io.micronaut.data.annotation.Relation
import io.micronaut.data.annotation.TypeDef
import io.micronaut.data.annotation.Where
import io.micronaut.data.model.DataType
import io.micronaut.serde.annotation.Serdeable
import java.time.OffsetDateTime
import java.util.UUID

@Serdeable
@MappedEntity(value = "cases", alias = "c")
@Where("@.deleted = FALSE")
@Introspected
data class Case(
    @field:Id
    @field:GeneratedValue(GeneratedValue.Type.AUTO)
    val id: Long = 0,

    val code: String,

    @MappedProperty(value = "doctor_first_name")
    var doctorFirstName: String? = null,

    @MappedProperty(value = "doctor_last_name")
    var doctorLastName: String? = null,

    @MappedProperty(value = "patient_first_name")
    var patientFirstName: String,

    @MappedProperty(value = "patient_last_name")
    var patientLastName: String,

    @MappedProperty(value = "external_id")
    var externalId: String? = null,

    @MappedProperty(value = "description")
    var description: String? = null,

    @MappedProperty(value = "case_name")
    var caseName: String? = null,

    var status: String? = null,

    var approvalStatus: String? = null,

    @MappedProperty(value = "case_type")
    var caseType: String? = null,

    @MappedProperty(value = "is_locked")
    val isLocked: Boolean = false,

    @MappedProperty(value = "locked_by_uid")
    val lockedByUid: UUID? = null,

    @MappedProperty(value = "locked_at")
    val lockedAt: OffsetDateTime? = null,

    @MappedProperty(value = "is_syncing")
    val isSyncing: Boolean = false,

    @MappedProperty(value = "sync_initiated_by_uid")
    val syncStartedByUid: UUID? = null,

    @field:TypeDef(type = DataType.TIMESTAMP)
    @MappedProperty(value = "sync_started_at")
    val syncStartedAt: OffsetDateTime? = null,

    @MappedProperty(value = "account_uid")
    val accountUid: UUID? = UUID.randomUUID(),

    @MappedProperty(value = "created_by_uid")
    val createdByUid: UUID? = null,

    @MappedProperty(value = "is_chargeable")
    val isChargeable: Boolean = true,

    @MappedProperty(value = "deleted")
    val deleted: Boolean = false,

    @Nullable
    @Relation(Relation.Kind.ONE_TO_MANY)
    var files: List<CaseFile> = emptyList(),

    @Nullable
    @Relation(Relation.Kind.ONE_TO_MANY)
    var comments: List<CaseComment> = emptyList(),

    @field:TypeDef(type = DataType.TIMESTAMP)
    @MappedProperty(value = "created_at")
    val createdAt: OffsetDateTime = OffsetDateTime.now(),

    @field:TypeDef(type = DataType.TIMESTAMP)
    @MappedProperty(value = "updated_at")
    val updatedAt: OffsetDateTime = OffsetDateTime.now(),
)
