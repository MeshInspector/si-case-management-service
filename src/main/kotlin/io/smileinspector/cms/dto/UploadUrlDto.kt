package io.smileinspector.cms.dto

data class UploadUrlDto(
    val key: String,
    val url: String,
    val expiresIn: Int,
)
