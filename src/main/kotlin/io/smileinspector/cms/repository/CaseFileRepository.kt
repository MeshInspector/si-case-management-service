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
import io.smileinspector.cms.entity.CaseFile
import io.smileinspector.cms.projection.CaseFileVersionProjection
import io.smileinspector.cms.projection.FolderFileProjection
import io.smileinspector.cms.projection.SubfolderStatusProjection
import io.smileinspector.cms.projection.SubtreeFileProjection
import java.util.Optional
import java.util.UUID

@JdbcRepository(dialect = Dialect.POSTGRES)
interface CaseFileRepository : CoroutinePageableCrudRepository<CaseFile, Long> {
    @Join(value = "case", type = Join.Type.LEFT_FETCH)
    suspend fun findOneByCaseIdAndUid(caseId: Long, uid: UUID): Optional<CaseFile>

    @Join(value = "case", type = Join.Type.LEFT_FETCH)
    suspend fun findAllByCaseId(caseId: Long): List<CaseFile>

    @Join(value = "case", type = Join.Type.LEFT_FETCH)
    suspend fun findAllByCaseId(caseId: Long, pageable: Pageable): Page<CaseFile>

    @Join(value = "case", type = Join.Type.LEFT_FETCH)
    suspend fun findByCaseIdAndKeyContainsIgnoreCase(
        caseId: Long,
        key: String,
        pageable: Pageable
    ): Page<CaseFile>

    @Join(value = "case", type = Join.Type.LEFT_FETCH)
    suspend fun findByCaseIdAndKey(caseId: Long, key: String): Optional<CaseFile>

    @Query(
        """
        INSERT INTO case_files (key, case_id)
        VALUES (:key, :caseId)
        ON CONFLICT (case_id, key) DO NOTHING
        """
    )
    suspend fun insertIfAbsent(caseId: Long, key: String)

    @Join(value = "case", type = Join.Type.LEFT_FETCH)
    suspend fun findAllByCaseIdAndUidIn(caseId: Long, uids: Collection<UUID>): List<CaseFile>

    @Join(value = "case", type = Join.Type.LEFT_FETCH)
    suspend fun updateAll(files: List<CaseFile>): List<CaseFile>

    @Join(value = "case", type = Join.Type.LEFT_FETCH)
    suspend fun findAllByCaseIdAndKeyIn(caseId: Long, keys: Collection<String>): List<CaseFile>

    @Query("DELETE FROM case_files WHERE case_id = :caseId AND key IN (:keys)")
    suspend fun deleteAllByCaseIdAndKeyIn(caseId: Long, keys: Collection<String>)

    @Query(
        """
        SELECT uid, key, status, file_size, created_at, updated_at
        FROM case_files
        WHERE case_id = :caseId AND parent_path = :parentPath
        ORDER BY key
        LIMIT :limit OFFSET :offset
        """
    )
    suspend fun findImmediateFiles(
        caseId: Long,
        parentPath: String,
        offset: Int,
        limit: Int
    ): List<FolderFileProjection>

    @Query("SELECT count(1) FROM case_files WHERE case_id = :caseId AND parent_path = :parentPath")
    suspend fun countImmediateFiles(caseId: Long, parentPath: String): Long

    @Query(
        """
        SELECT
            split_part(substring(key FROM char_length(:path) + 1), '/', 1) AS subfolder,
            CASE WHEN bool_and(status = 'UPLOADED') THEN 'UPLOADED' ELSE 'SYNCHRONIZING' END AS status
        FROM case_files
        WHERE case_id = :caseId
          AND key LIKE :prefix ESCAPE '\'
          AND position('/' IN substring(key FROM char_length(:path) + 1)) > 0
        GROUP BY 1
        ORDER BY 1
        """
    )
    suspend fun findSubfoldersWithStatus(
        caseId: Long,
        path: String,
        prefix: String
    ): List<SubfolderStatusProjection>

    @Query(
        """
        SELECT key FROM case_files
        WHERE case_id = :caseId
          AND (key = ANY(:filePaths)
               OR EXISTS (SELECT 1 FROM unnest(:folderPaths) AS pre WHERE key LIKE pre ESCAPE '\'))
        """
    )
    suspend fun findKeysMatchingPaths(
        caseId: Long,
        @TypeDef(type = DataType.STRING_ARRAY) filePaths: Array<String>,
        @TypeDef(type = DataType.STRING_ARRAY) folderPaths: Array<String>,
    ): List<String>

    @Query(
        """
        SELECT key, status FROM case_files
        WHERE case_id = :caseId AND key LIKE :prefix ESCAPE '\'
        """
    )
    suspend fun findSubtreeFiles(caseId: Long, prefix: String): List<SubtreeFileProjection>

    @Query(
        """
        SELECT key, updated_at FROM case_files
        WHERE case_id = :caseId
          AND status IN ('UPLOADED', 'REUPLOAD')
          AND (key = :summaryKey OR key LIKE '%\_revisions\_summary\_%' ESCAPE '\')
        ORDER BY updated_at DESC
        """
    )
    suspend fun findUploadedRevisionSummaries(caseId: Long, summaryKey: String): List<CaseFileVersionProjection>
}
