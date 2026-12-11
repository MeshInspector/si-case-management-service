package io.smileinspector.cms.service

import io.smileinspector.cms.client.UsersApiClient
import io.smileinspector.cms.client.dto.AccountUidsRequestDto
import io.smileinspector.cms.dto.CaseLinkDto
import io.smileinspector.cms.dto.CaseLinkRelation
import io.smileinspector.cms.dto.CaseResponse
import io.smileinspector.cms.dto.CaseTagResponseDto
import io.smileinspector.cms.entity.Case
import io.smileinspector.cms.projection.CaseLinkProjection
import io.smileinspector.cms.repository.CaseLinkRepository
import io.smileinspector.cms.repository.CaseTagRepository
import jakarta.inject.Singleton
import java.util.UUID

@Singleton
open class CaseResponseEnricher(
    private val usersApiClient: UsersApiClient,
    private val userSecurityContext: UserSecurityContext,
    private val caseLinkRepository: CaseLinkRepository,
    private val caseTagRepository: CaseTagRepository,
) {
    suspend fun toResponse(case: Case): CaseResponse = toResponseList(listOf(case)).single()

    suspend fun toResponseList(cases: List<Case>): List<CaseResponse> {
        if (cases.isEmpty()) return emptyList()

        val nameMap = fetchAccountNames(cases.mapNotNull { it.accountUid }.distinct())
        val links = caseLinkRepository.findLinksForCases(cases.map { it.id })
        val tagsByCaseId = caseTagRepository.findByCaseIdIn(cases.map { it.id }).groupBy { it.caseId }

        return cases.map { case ->
            CaseResponse.from(
                case,
                case.accountUid?.let { nameMap[it] },
                links.mapNotNull { it.toLinkDto(case.id) },
                tagsByCaseId[case.id].orEmpty().map { CaseTagResponseDto.from(it) },
            )
        }
    }

    private fun CaseLinkProjection.toLinkDto(caseId: Long): CaseLinkDto? = when (caseId) {
        fromCaseId -> CaseLinkDto(CaseLinkRelation.REFINED_CASE, toCaseCode, createdAt)
        toCaseId -> CaseLinkDto(CaseLinkRelation.REFINEMENT, fromCaseCode, createdAt)
        else -> null
    }

    private suspend fun fetchAccountNames(uids: List<UUID>): Map<UUID, String> {
        if (uids.isEmpty()) return emptyMap()

        if (!userSecurityContext.hasRootPermission()) {
            return mapOf(userSecurityContext.getAccountUid() to userSecurityContext.getAccountName())
        }

        val response = usersApiClient.getAccountsByUids(AccountUidsRequestDto(uids = uids))
        return response.items.associate { UUID.fromString(it.uid) to it.accountName }
    }
}
