package io.smileinspector.cms.repository

import io.micronaut.data.annotation.Query
import io.micronaut.data.jdbc.annotation.JdbcRepository
import io.micronaut.data.model.query.builder.sql.Dialect
import io.micronaut.data.repository.kotlin.CoroutineCrudRepository
import io.smileinspector.cms.entity.CaseAccess
import java.util.UUID

@JdbcRepository(dialect = Dialect.POSTGRES)
interface CaseAccessRepository : CoroutineCrudRepository<CaseAccess, Long> {
    suspend fun existsByCaseIdAndUserUid(caseId: Long, userUid: UUID): Boolean

    suspend fun existsByCaseIdAndGroupUid(caseId: Long, groupUid: UUID): Boolean

    @Query(
        """
        SELECT access.case_id
        FROM case_access access
        WHERE access.case_id IN (:caseIds)
            AND access.user_uid = :userUid
    """
    )
    suspend fun findGrantedCaseIdsForUser(caseIds: Collection<Long>, userUid: UUID): List<Long>

    @Query(
        """
        SELECT DISTINCT access.case_id
        FROM case_access access
        WHERE access.case_id IN (:caseIds)
            AND access.group_uid IN (:groupUids)
    """
    )
    suspend fun findGrantedCaseIdsForGroups(caseIds: Collection<Long>, groupUids: Collection<UUID>): List<Long>

    suspend fun deleteByCaseIdAndUserUid(caseId: Long, userUid: UUID): Long

    suspend fun deleteByCaseIdAndGroupUidIn(caseId: Long, groupUids: Collection<UUID>): Long

    suspend fun findByCaseIdOrderByCreatedAt(caseId: Long): List<CaseAccess>

    suspend fun saveAll(grants: List<CaseAccess>): List<CaseAccess>
}
