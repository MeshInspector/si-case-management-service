package io.smileinspector.cms.entity

import io.micronaut.serde.annotation.Serdeable

@Serdeable
enum class CaseFileStatus(val status: String) {
    PENDING("PENDING"),
    UPLOADED("UPLOADED"),
    REUPLOAD("REUPLOAD"),
}
