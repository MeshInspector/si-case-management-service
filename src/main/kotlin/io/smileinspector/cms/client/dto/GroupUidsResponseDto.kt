package io.smileinspector.cms.client.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import io.smileinspector.cms.dto.ListResponse

@Serdeable
@Introspected
open class GroupUidsResponseDto(
    items: List<GroupDto> = emptyList(),
) : ListResponse<GroupDto>(items)
