package io.smileinspector.cms.repository

import io.micronaut.data.annotation.Join
import io.micronaut.data.annotation.Query
import io.micronaut.data.annotation.TypeDef
import io.micronaut.data.jdbc.annotation.JdbcRepository
import io.micronaut.data.model.DataType
import io.micronaut.data.model.Page
import io.micronaut.data.model.Pageable
import io.micronaut.data.model.query.builder.sql.Dialect
import io.micronaut.data.repository.kotlin.CoroutinePageableCrudRepository
import io.smileinspector.cms.entity.CaseEventType
import io.smileinspector.cms.entity.CaseHistory
import io.smileinspector.cms.projection.CaseHistoryItem
import io.smileinspector.cms.projection.FileDeletionProjection
import java.util.UUID

@JdbcRepository(dialect = Dialect.POSTGRES)
interface CaseHistoryRepository : CoroutinePageableCrudRepository<CaseHistory, Long> {
    @Join(value = "case", type = Join.Type.LEFT_FETCH)
    suspend fun findAllByCaseCode(caseCode: String, pageable: Pageable): Page<CaseHistory>

    suspend fun countByCaseIdAndEventType(caseId: Long, eventType: CaseEventType): Long

    @Query(
        value = """
    SELECT EXISTS (
        SELECT 1
        FROM case_history ch
        WHERE ch.case_id = :caseId
          AND ch.event_type = :eventType
          AND ch.payload->>'idempotencyKey' = :idempotencyKey
    )
        """,
        nativeQuery = true
    )
    suspend fun existsByIdempotencyKey(caseId: Long, eventType: CaseEventType, idempotencyKey: String): Boolean

    @Query(
        value = """
    SELECT ch.*
    FROM case_history ch
    JOIN cases c ON ch.case_id = c.id
    WHERE c.code = :caseCode
      AND c.deleted = FALSE
      AND (:actorUid IS NULL OR ch.actor_uid = :actorUid)
      AND (:eventType IS NULL OR ch.event_type = :eventType)
      AND (
            :searchTerm IS NULL
            OR ch.payload::text ILIKE CONCAT('%', :searchTerm, '%')
          )
        """,
        countQuery = """
    SELECT COUNT(1)
    FROM case_history ch
    JOIN cases c ON ch.case_id = c.id
    WHERE c.code = :caseCode
      AND c.deleted = FALSE
      AND (:actorUid IS NULL OR ch.actor_uid = :actorUid)
      AND (:eventType IS NULL OR ch.event_type = :eventType)
      AND (
            :searchTerm IS NULL
            OR ch.payload::text ILIKE CONCAT('%', :searchTerm, '%')
          )
        """,
        nativeQuery = true
    )
    suspend fun searchCaseLogHistoryAll(
        caseCode: String,
        actorUid: UUID?,
        eventType: CaseEventType?,
        pageable: Pageable,
        searchTerm: String?
    ): Page<CaseHistoryItem>

    @Query(
        value = """
    SELECT ch.*
    FROM case_history ch
    JOIN cases c ON ch.case_id = c.id
    WHERE c.code = :caseCode
      AND c.deleted = FALSE
      AND ch.visibility = :visibility
      AND (:actorUid IS NULL OR ch.actor_uid = :actorUid)
      AND (:eventType IS NULL OR ch.event_type = :eventType)
      AND (
            :searchTerm IS NULL
            OR ch.payload::text ILIKE CONCAT('%', :searchTerm, '%')
          )
        """,
        countQuery = """
    SELECT COUNT(1)
    FROM case_history ch
    JOIN cases c ON ch.case_id = c.id
    WHERE c.code = :caseCode
      AND c.deleted = FALSE
      AND ch.visibility = :visibility
      AND (:actorUid IS NULL OR ch.actor_uid = :actorUid)
      AND (:eventType IS NULL OR ch.event_type = :eventType)
      AND (
            :searchTerm IS NULL
            OR ch.payload::text ILIKE CONCAT('%', :searchTerm, '%')
          )
        """,
        nativeQuery = true
    )
    suspend fun searchCaseLogHistoryVisibilityRestricted(
        caseCode: String,
        actorUid: UUID?,
        eventType: CaseEventType?,
        pageable: Pageable,
        visibility: String = "user",
        searchTerm: String?
    ): Page<CaseHistoryItem>

    @Query(
        value = """
    SELECT ch.*
    FROM case_history ch
    JOIN cases c ON ch.case_id = c.id
    WHERE c.code = :caseCode
      AND c.deleted = FALSE
      AND ch.event_type = 'PATIENT_LINK_SHARED'
    ORDER BY ch.created_at DESC
        """,
        nativeQuery = true
    )
    suspend fun findPatientSharedLinks(caseCode: String): List<CaseHistoryItem>

    @Query(
        value = """
    SELECT DISTINCT ch.payload->>'caseType' AS case_type
    FROM case_history ch
    JOIN cases c ON ch.case_id = c.id
    WHERE c.code = :caseCode
      AND c.deleted = FALSE
      AND ch.event_type = 'CASE_EXPORTED'
      AND ch.payload->>'caseType' IS NOT NULL
      AND (ch.payload->>'reset' IS NULL OR ch.payload->>'reset' = 'false')
        """,
        nativeQuery = true
    )
    suspend fun findAlreadyExportedCaseTypes(caseCode: String): Set<String>

    @Query(
        value = """
    UPDATE case_history ch
    SET payload = jsonb_set(ch.payload, '{reset}', 'true'::jsonb, true)
    FROM cases c
    WHERE ch.case_id = c.id
      AND c.code = :caseCode
      AND c.deleted = FALSE
      AND ch.event_type = 'CASE_EXPORTED'
        """,
        nativeQuery = true
    )
    suspend fun resetExportedCaseHistory(caseCode: String): Int

    @Query(
        value = """
    SELECT ch.payload->>'fileName' AS file_name, MAX(ch.created_at) AS deleted_at
    FROM case_history ch
    WHERE ch.case_id = :caseId
      AND ch.event_type = 'FILE_DELETED'
      AND ch.payload->>'fileName' = ANY(:fileKeys)
    GROUP BY ch.payload->>'fileName'
        """,
        nativeQuery = true
    )
    suspend fun findLatestFileDeletions(
        caseId: Long,
        @TypeDef(type = DataType.STRING_ARRAY) fileKeys: Array<String>,
    ): List<FileDeletionProjection>
}
