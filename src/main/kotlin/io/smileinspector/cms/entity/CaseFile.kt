package io.smileinspector.cms.entity

import io.micronaut.core.annotation.Introspected
import io.micronaut.data.annotation.MappedEntity
import io.micronaut.data.annotation.Id
import io.micronaut.data.annotation.GeneratedValue
import io.micronaut.data.annotation.MappedProperty
import io.micronaut.data.annotation.Relation
import io.micronaut.data.annotation.Transient
import io.micronaut.data.annotation.TypeDef
import io.micronaut.data.model.DataType
import io.micronaut.serde.annotation.Serdeable
import io.smileinspector.cms.service.CaseFileStatusConverterService
import java.time.OffsetDateTime
import java.util.UUID

@Serdeable
@MappedEntity(value = "case_files")
@Introspected
data class CaseFile(
    @field:Id
    @field:GeneratedValue(GeneratedValue.Type.AUTO)
    val id: Long = 0,

    val uid: UUID,

    val key: String,

    @MappedProperty(converter = CaseFileStatusConverterService::class)
    var status: CaseFileStatus,

    @Relation(value = Relation.Kind.MANY_TO_ONE)
    val case: Case,

    @field:TypeDef(type = DataType.TIMESTAMP)
    @MappedProperty(value = "created_at")
    val createdAt: OffsetDateTime = OffsetDateTime.now(),

    @MappedProperty(value = "checksum")
    val checksum: String? = null,

    @MappedProperty(value = "file_size")
    val fileSize: Long? = null,

    @field:TypeDef(type = DataType.TIMESTAMP)
    @MappedProperty(value = "file_modified_date")
    val fileUpdatedAt: OffsetDateTime? = null,

    @field:TypeDef(type = DataType.TIMESTAMP)
    @MappedProperty(value = "updated_at")
    val updatedAt: OffsetDateTime = OffsetDateTime.now(),
) {
    @Transient
    fun getRemotePath(): String = getRemotePath(this.case, this.key)

    companion object {
        fun getRemotePath(case: Case, key: String): String = "${case.code}/${key}"
        fun from(case: Case, key: String): CaseFile {
            return CaseFile(
                uid = UUID.randomUUID(),
                key = key,
                case = case,
                status = CaseFileStatus.PENDING,
            )
        }
    }
}
