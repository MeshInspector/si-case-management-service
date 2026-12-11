package io.smileinspector.cms.repository

import io.micronaut.data.annotation.Query
import io.micronaut.data.jdbc.annotation.JdbcRepository
import io.micronaut.data.model.Page
import io.micronaut.data.model.Pageable
import io.micronaut.data.model.query.builder.sql.Dialect
import io.micronaut.data.repository.kotlin.CoroutinePageableCrudRepository
import io.smileinspector.cms.entity.Case
import io.smileinspector.cms.projection.SyncingCaseProjection
import java.time.OffsetDateTime
import java.util.Optional
import java.util.UUID

@JdbcRepository(dialect = Dialect.POSTGRES)
interface CaseRepository : CoroutinePageableCrudRepository<Case, Long> {
    @Query("SELECT 1")
    suspend fun ping(): Int

    suspend fun findOneByCode(code: String): Optional<Case>

    suspend fun findByCodeIn(codes: Collection<String>): List<Case>

    suspend fun findAccountUidByCode(code: String): UUID?

    @Query(
        """
        SELECT *
        FROM cases c
        WHERE
            c.deleted = FALSE
            AND account_uid IN (:accountUids)
            AND (
                :searchText IS NULL
                OR code ILIKE '%' || :searchText || '%'
                OR external_id ILIKE '%' || :searchText || '%'
                OR doctor_first_name ILIKE '%' || :searchText || '%'
                OR doctor_last_name ILIKE '%' || :searchText || '%'
                OR patient_first_name ILIKE '%' || :searchText || '%'
                OR patient_last_name ILIKE '%' || :searchText || '%'
                OR case_name ILIKE '%' || :searchText || '%'
                OR status ILIKE '%' || :searchText || '%'
                OR approval_status ILIKE '%' || :searchText || '%'
            )
            AND (
                :caseType IS NULL
                OR LOWER(case_type) = LOWER(:caseType)
                OR (LOWER(:caseType) = 'orthodontic' AND LOWER(case_type) = 'orthodontical')
            )
            AND (:caseName IS NULL OR case_name = :caseName)
            AND (:externalId IS NULL OR external_id = :externalId)
            AND (CAST(:createdFrom AS TIMESTAMPTZ) IS NULL OR c.created_at >= :createdFrom)
            AND (CAST(:createdTo AS TIMESTAMPTZ) IS NULL OR c.created_at <= :createdTo)
    """, countQuery = """
        SELECT COUNT(1)
        FROM cases c
        WHERE
            c.deleted = FALSE
            AND account_uid IN (:accountUids)
            AND (
                :searchText IS NULL
                OR code ILIKE '%' || :searchText || '%'
                OR external_id ILIKE '%' || :searchText || '%'
                OR doctor_first_name ILIKE '%' || :searchText || '%'
                OR doctor_last_name ILIKE '%' || :searchText || '%'
                OR patient_first_name ILIKE '%' || :searchText || '%'
                OR patient_last_name ILIKE '%' || :searchText || '%'
                OR case_name ILIKE '%' || :searchText || '%'
                OR status ILIKE '%' || :searchText || '%'
                OR approval_status ILIKE '%' || :searchText || '%'
            )
            AND (
                :caseType IS NULL
                OR LOWER(case_type) = LOWER(:caseType)
                OR (LOWER(:caseType) = 'orthodontic' AND LOWER(case_type) = 'orthodontical')
            )
            AND (:caseName IS NULL OR case_name = :caseName)
            AND (:externalId IS NULL OR external_id = :externalId)
            AND (CAST(:createdFrom AS TIMESTAMPTZ) IS NULL OR c.created_at >= :createdFrom)
            AND (CAST(:createdTo AS TIMESTAMPTZ) IS NULL OR c.created_at <= :createdTo)
    """
    )
    suspend fun searchByAccountUids(accountUids: List<UUID>, searchText: String?, caseType: String?, caseName: String?, externalId: String?, createdFrom: OffsetDateTime?, createdTo: OffsetDateTime?, pageable: Pageable): Page<Case>

    @Query(
        """
        SELECT *
        FROM cases c
        WHERE
            c.deleted = FALSE
            AND account_uid IN (:accountUids)
            AND c.id IN (
                SELECT ca.case_id FROM case_access ca WHERE ca.user_uid = :userUid
                UNION
                SELECT ca.case_id FROM case_access ca WHERE ca.group_uid IN (:groupUids)
            )
            AND (
                :searchText IS NULL
                OR code ILIKE '%' || :searchText || '%'
                OR external_id ILIKE '%' || :searchText || '%'
                OR doctor_first_name ILIKE '%' || :searchText || '%'
                OR doctor_last_name ILIKE '%' || :searchText || '%'
                OR patient_first_name ILIKE '%' || :searchText || '%'
                OR patient_last_name ILIKE '%' || :searchText || '%'
                OR case_name ILIKE '%' || :searchText || '%'
                OR status ILIKE '%' || :searchText || '%'
                OR approval_status ILIKE '%' || :searchText || '%'
            )
            AND (
                :caseType IS NULL
                OR LOWER(case_type) = LOWER(:caseType)
                OR (LOWER(:caseType) = 'orthodontic' AND LOWER(case_type) = 'orthodontical')
            )
            AND (:caseName IS NULL OR case_name = :caseName)
            AND (:externalId IS NULL OR external_id = :externalId)
            AND (CAST(:createdFrom AS TIMESTAMPTZ) IS NULL OR c.created_at >= :createdFrom)
            AND (CAST(:createdTo AS TIMESTAMPTZ) IS NULL OR c.created_at <= :createdTo)
    """, countQuery = """
        SELECT COUNT(1)
        FROM cases c
        WHERE
            c.deleted = FALSE
            AND account_uid IN (:accountUids)
            AND c.id IN (
                SELECT ca.case_id FROM case_access ca WHERE ca.user_uid = :userUid
                UNION
                SELECT ca.case_id FROM case_access ca WHERE ca.group_uid IN (:groupUids)
            )
            AND (
                :searchText IS NULL
                OR code ILIKE '%' || :searchText || '%'
                OR external_id ILIKE '%' || :searchText || '%'
                OR doctor_first_name ILIKE '%' || :searchText || '%'
                OR doctor_last_name ILIKE '%' || :searchText || '%'
                OR patient_first_name ILIKE '%' || :searchText || '%'
                OR patient_last_name ILIKE '%' || :searchText || '%'
                OR case_name ILIKE '%' || :searchText || '%'
                OR status ILIKE '%' || :searchText || '%'
                OR approval_status ILIKE '%' || :searchText || '%'
            )
            AND (
                :caseType IS NULL
                OR LOWER(case_type) = LOWER(:caseType)
                OR (LOWER(:caseType) = 'orthodontic' AND LOWER(case_type) = 'orthodontical')
            )
            AND (:caseName IS NULL OR case_name = :caseName)
            AND (:externalId IS NULL OR external_id = :externalId)
            AND (CAST(:createdFrom AS TIMESTAMPTZ) IS NULL OR c.created_at >= :createdFrom)
            AND (CAST(:createdTo AS TIMESTAMPTZ) IS NULL OR c.created_at <= :createdTo)
    """
    )
    suspend fun searchAccessibleCases(accountUids: List<UUID>, groupUids: List<UUID>, userUid: UUID, searchText: String?, caseType: String?, caseName: String?, externalId: String?, createdFrom: OffsetDateTime?, createdTo: OffsetDateTime?, pageable: Pageable): Page<Case>


    @Query(
        """
        SELECT *
        FROM cases c
        WHERE
            c.deleted = FALSE
            AND (c.account_uid IS NULL OR c.account_uid NOT IN (:excludedAccountUids))
            AND (
                :searchText IS NULL
                OR code ILIKE '%' || :searchText || '%'
                OR external_id ILIKE '%' || :searchText || '%'
                OR doctor_first_name ILIKE '%' || :searchText || '%'
                OR doctor_last_name ILIKE '%' || :searchText || '%'
                OR patient_first_name ILIKE '%' || :searchText || '%'
                OR patient_last_name ILIKE '%' || :searchText || '%'
                OR case_name ILIKE '%' || :searchText || '%'
                OR status ILIKE '%' || :searchText || '%'
                OR approval_status ILIKE '%' || :searchText || '%'
            )
            AND (
                :caseType IS NULL
                OR LOWER(case_type) = LOWER(:caseType)
                OR (LOWER(:caseType) = 'orthodontic' AND LOWER(case_type) = 'orthodontical')
            )
            AND (:caseName IS NULL OR case_name = :caseName)
            AND (:externalId IS NULL OR external_id = :externalId)
            AND (CAST(:createdFrom AS TIMESTAMPTZ) IS NULL OR c.created_at >= :createdFrom)
            AND (CAST(:createdTo AS TIMESTAMPTZ) IS NULL OR c.created_at <= :createdTo)
    """, countQuery = """
        SELECT COUNT(1)
        FROM cases c
        WHERE
            c.deleted = FALSE
            AND (c.account_uid IS NULL OR c.account_uid NOT IN (:excludedAccountUids))
            AND (
                :searchText IS NULL
                OR code ILIKE '%' || :searchText || '%'
                OR external_id ILIKE '%' || :searchText || '%'
                OR doctor_first_name ILIKE '%' || :searchText || '%'
                OR doctor_last_name ILIKE '%' || :searchText || '%'
                OR patient_first_name ILIKE '%' || :searchText || '%'
                OR patient_last_name ILIKE '%' || :searchText || '%'
                OR case_name ILIKE '%' || :searchText || '%'
                OR status ILIKE '%' || :searchText || '%'
                OR approval_status ILIKE '%' || :searchText || '%'
            )
            AND (
                :caseType IS NULL
                OR LOWER(case_type) = LOWER(:caseType)
                OR (LOWER(:caseType) = 'orthodontic' AND LOWER(case_type) = 'orthodontical') -- Some cases could be orthodontical in the DB but caller's filter always receives orthodontic 
            )
            AND (:caseName IS NULL OR case_name = :caseName)
            AND (:externalId IS NULL OR external_id = :externalId)
            AND (CAST(:createdFrom AS TIMESTAMPTZ) IS NULL OR c.created_at >= :createdFrom)
            AND (CAST(:createdTo AS TIMESTAMPTZ) IS NULL OR c.created_at <= :createdTo)
    """
    )
    suspend fun searchAll(excludedAccountUids: List<UUID>, searchText: String?, caseType: String?, caseName: String?, externalId: String?, createdFrom: OffsetDateTime?, createdTo: OffsetDateTime?, pageable: Pageable): Page<Case>

    suspend fun saveAll(cases: List<Case>): List<Case>

    @Query("SELECT COUNT(*) FROM cases WHERE account_uid = :accountUid AND created_at >= :since")
    suspend fun countCreatedSinceIncludingDeleted(accountUid: UUID, since: OffsetDateTime): Long

    @Query("SELECT EXISTS (SELECT 1 FROM cases WHERE code = :code)")
    suspend fun existsByCodeIncludingDeleted(code: String): Boolean

    @Query("UPDATE cases SET deleted = TRUE, updated_at = :deletedAt WHERE id = :id")
    suspend fun markDeleted(id: Long, deletedAt: OffsetDateTime)

    @Query(
        """
        UPDATE cases SET is_syncing = TRUE, sync_initiated_by_uid = :userUid, sync_started_at = :startedAt
         WHERE id = :id AND deleted = FALSE AND is_syncing = FALSE AND is_locked = FALSE
        """
    )
    suspend fun startSyncIfUnlocked(id: Long, userUid: UUID, startedAt: OffsetDateTime): Long

    @Query(
        """
        UPDATE cases SET is_syncing = FALSE, sync_initiated_by_uid = NULL, sync_started_at = NULL
         WHERE id = :id AND is_syncing = TRUE AND sync_initiated_by_uid = :userUid
        """
    )
    suspend fun stopSyncStartedBy(id: Long, userUid: UUID): Long

    @Query(
        """
        SELECT code, sync_started_at FROM cases
         WHERE is_syncing = TRUE AND sync_initiated_by_uid = :userUid AND deleted = FALSE
         ORDER BY sync_started_at
        """
    )
    suspend fun findSyncingStartedBy(userUid: UUID): List<SyncingCaseProjection>
}
