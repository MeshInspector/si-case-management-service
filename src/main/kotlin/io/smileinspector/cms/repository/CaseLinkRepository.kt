package io.smileinspector.cms.repository

import io.micronaut.data.annotation.Query
import io.micronaut.data.jdbc.annotation.JdbcRepository
import io.micronaut.data.model.query.builder.sql.Dialect
import io.micronaut.data.repository.kotlin.CoroutineCrudRepository
import io.smileinspector.cms.entity.CaseLink
import io.smileinspector.cms.entity.CaseLinkType
import io.smileinspector.cms.projection.CaseLinkProjection

@JdbcRepository(dialect = Dialect.POSTGRES)
interface CaseLinkRepository : CoroutineCrudRepository<CaseLink, Long> {

    @Query(
        """
        SELECT link.from_case_id AS from_case_id, from_case.code AS from_case_code,
               link.to_case_id AS to_case_id, to_case.code AS to_case_code,
               link.link_type AS link_type, link.created_at AS created_at
        FROM case_links link
            JOIN cases from_case ON from_case.id = link.from_case_id
            JOIN cases to_case ON to_case.id = link.to_case_id
        WHERE (link.from_case_id IN (:caseIds) OR link.to_case_id IN (:caseIds))
            AND from_case.deleted = FALSE
            AND to_case.deleted = FALSE
        ORDER BY link.created_at DESC, link.id DESC
    """
    )
    suspend fun findLinksForCases(caseIds: List<Long>): List<CaseLinkProjection>

    @Query(
        """
        SELECT COUNT(DISTINCT sibling.from_case_id)
        FROM case_links sibling
            JOIN case_history history ON history.case_id = sibling.from_case_id
        WHERE sibling.to_case_id = :parentCaseId
            AND sibling.link_type = :linkType
            AND sibling.from_case_id <> :excludedCaseId
            AND history.event_type = 'CASE_EXPORTED'
            AND (history.payload->>'reset' IS NULL OR history.payload->>'reset' = 'false')
    """
    )
    suspend fun countExportedSiblings(parentCaseId: Long, excludedCaseId: Long, linkType: CaseLinkType): Long

    suspend fun findByFromCaseIdAndLinkType(fromCaseId: Long, linkType: CaseLinkType): List<CaseLink>

    suspend fun findByFromCaseIdInAndLinkType(fromCaseIds: Collection<Long>, linkType: CaseLinkType): List<CaseLink>

    suspend fun saveAll(links: List<CaseLink>): List<CaseLink>
}
