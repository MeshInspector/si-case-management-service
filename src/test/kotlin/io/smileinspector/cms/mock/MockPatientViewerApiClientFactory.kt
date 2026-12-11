package io.smileinspector.cms.mock

import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Replaces
import io.smileinspector.cms.client.PatientViewerApiClient
import io.smileinspector.cms.client.dto.DeleteRelocatedPatientViewerFilesRequestDto
import io.smileinspector.cms.client.dto.DeleteRelocatedPatientViewerFilesResponseDto
import io.smileinspector.cms.client.dto.RelocatePatientViewerFilesRequestDto
import io.smileinspector.cms.client.dto.RelocatePatientViewerFilesResponseDto
import jakarta.inject.Singleton
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

@Factory
class MockPatientViewerApiClientFactory {

    @Replaces(PatientViewerApiClient::class)
    @Singleton
    fun mockPatientViewerApiClient(): PatientViewerApiClient = MockPatientViewerApiClient()
}

class MockPatientViewerApiClient : PatientViewerApiClient {
    private val relocations: MutableList<Pair<String, RelocatePatientViewerFilesRequestDto>> = CopyOnWriteArrayList()
    private val deletions: MutableList<Pair<String, DeleteRelocatedPatientViewerFilesRequestDto>> = CopyOnWriteArrayList()
    val sharesByCaseCode: MutableMap<String, List<String>> = ConcurrentHashMap()
    val failingCaseCodes: MutableSet<String> = ConcurrentHashMap.newKeySet()

    override suspend fun relocateFiles(
        bearer: String?,
        code: String,
        request: RelocatePatientViewerFilesRequestDto,
    ): RelocatePatientViewerFilesResponseDto {
        relocations.add(code to request)
        if (code in failingCaseCodes) throw RuntimeException("patient viewer is unavailable")
        val tokenIds = sharesByCaseCode[code].orEmpty()
        return RelocatePatientViewerFilesResponseDto(tokenIds, tokenIds.size)
    }

    override suspend fun deleteRelocatedFiles(
        bearer: String?,
        code: String,
        request: DeleteRelocatedPatientViewerFilesRequestDto,
    ): DeleteRelocatedPatientViewerFilesResponseDto {
        deletions.add(code to request)
        return DeleteRelocatedPatientViewerFilesResponseDto(request.tokenIds, request.tokenIds.size)
    }

    fun relocationsOf(code: String): List<RelocatePatientViewerFilesRequestDto> =
        relocations.filter { it.first == code }.map { it.second }

    fun deletionsOf(code: String): List<DeleteRelocatedPatientViewerFilesRequestDto> =
        deletions.filter { it.first == code }.map { it.second }
}
