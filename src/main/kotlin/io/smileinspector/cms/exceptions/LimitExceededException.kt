package io.smileinspector.cms.exceptions

class LimitExceededException(
    val limit: String,
    val max: Int,
    val current: Long,
) : RuntimeException("Limit $limit of $max reached")
