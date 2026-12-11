package io.smileinspector.cms.service

import io.micronaut.transaction.annotation.Transactional
import io.smileinspector.cms.dto.CaseTagDto
import io.smileinspector.cms.dto.CaseTagListResponse
import io.smileinspector.cms.dto.CaseTagResponseDto
import io.smileinspector.cms.dto.ListResponse
import io.smileinspector.cms.entity.Case
import io.smileinspector.cms.entity.CaseTag
import io.smileinspector.cms.exceptions.ObjectNotFoundException
import io.smileinspector.cms.repository.CaseRepository
import io.smileinspector.cms.repository.CaseTagRepository
import jakarta.inject.Singleton
import kotlinx.coroutines.flow.toList
import org.slf4j.LoggerFactory
import java.time.OffsetDateTime

@Singleton
open class CaseTagService(
    private val caseRepository: CaseRepository,
    private val caseTagRepository: CaseTagRepository,
    private val userSecurityContext: UserSecurityContext,
    private val accessControlService: AccessControlService,
    private val historyService: CaseHistoryService
) {
    private val log = LoggerFactory.getLogger(this::class.java)

    @Transactional
    open suspend fun addList(caseCode: String, requestTagDtoList: List<CaseTagDto>): ListResponse<CaseTagResponseDto> {
        val case = findCase(caseCode)
        if (!accessControlService.canEditCase(case)) {
            throw IllegalAccessException("Insufficient permissions to modify tags for case $caseCode")
        }
        rejectSystemTags(requestTagDtoList)
        val savedTags = saveTags(case, requestTagDtoList.associateBy { it.name })
        if (savedTags.isNotEmpty()) {
            historyService.caseTagsModified(case, savedTags)
        }
        return list(caseCode)
    }

    @Transactional
    open suspend fun list(caseCode: String): ListResponse<CaseTagResponseDto> {
        val case = findCase(caseCode)
        if (!accessControlService.canViewCase(case)) {
            throw IllegalAccessException("Insufficient permissions to read tags for case $caseCode")
        }
        return CaseTagListResponse(caseTagRepository.findByCaseId(case.id).map { CaseTagResponseDto.from(it) })
    }

    @Transactional
    open suspend fun deleteAll(caseCode: String) {
        val case = findCase(caseCode)
        if (!accessControlService.canEditCase(case)) {
            throw IllegalAccessException("Insufficient permissions to delete tags for case $caseCode")
        }
        val tagsToDelete = caseTagRepository.findByCaseId(case.id).filter { it.nameText !in CaseTag.SYSTEM_TAGS }
        if (tagsToDelete.isEmpty()) return

        caseTagRepository.deleteAll(tagsToDelete)
        historyService.caseTagsRemoved(case, tagsToDelete.map { CaseTagResponseDto.from(it) })
    }

    // CASE_CREATED already covers the history of tags set at creation
    open suspend fun createTags(case: Case, tags: List<CaseTagDto>, region: String) {
        saveTags(case, tags.associateBy { it.name } - CaseTag.SYSTEM_TAGS + (CaseTag.REGION to CaseTagDto(CaseTag.REGION, region)))
    }

    open suspend fun copyTags(sourceCase: Case, targetCase: Case, region: String) {
        val sourceTags = caseTagRepository.findByCaseId(sourceCase.id).map { CaseTagDto(it.nameText, it.valueText, it.isHidden) }
        createTags(targetCase, sourceTags, region)
    }

    private suspend fun saveTags(case: Case, tags: Map<String, CaseTagDto>): List<CaseTagResponseDto> {
        if (tags.isEmpty()) return emptyList()
        val currentUserUid = userSecurityContext.getCurrentUserUid()
        val existingTags = caseTagRepository.findByCaseId(case.id).associateBy { it.nameText }

        val updateTags = existingTags.values.mapNotNull { tag ->
            val dto = tags[tag.nameText] ?: return@mapNotNull null
            if (tag.valueText == dto.value && tag.isHidden == dto.isHidden) return@mapNotNull null
            tag.apply {
                valueText = dto.value
                isHidden = dto.isHidden
                updatedAt = OffsetDateTime.now()
            }
        }

        val newTags = (tags - existingTags.keys).values.map { dto ->
            CaseTag(
                caseId = case.id,
                nameText = dto.name,
                valueText = dto.value,
                isHidden = dto.isHidden,
                createdByUid = currentUserUid
            )
        }

        val savedTags = mutableListOf<CaseTagResponseDto>()
        if (updateTags.isNotEmpty()) {
            savedTags += caseTagRepository.updateAll(updateTags).toList().map { CaseTagResponseDto.from(it) }
        }
        if (newTags.isNotEmpty()) {
            savedTags += caseTagRepository.saveAll(newTags).toList().map { CaseTagResponseDto.from(it) }
        }

        return savedTags
    }

    private fun rejectSystemTags(tags: List<CaseTagDto>) {
        if (tags.any { it.name in CaseTag.SYSTEM_TAGS }) {
            throw IllegalArgumentException("Tags ${CaseTag.SYSTEM_TAGS} are system tags and can be set only when the case is created")
        }
    }

    private suspend fun findCase(caseCode: String): Case =
        caseRepository.findOneByCode(caseCode).orElseThrow {
            log.info("Case $caseCode for tags not found")
            ObjectNotFoundException("Case $caseCode not found")
        }
}
