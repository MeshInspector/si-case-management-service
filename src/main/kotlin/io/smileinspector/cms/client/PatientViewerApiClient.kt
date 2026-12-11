package io.smileinspector.cms.client

import io.micronaut.http.HttpHeaders
import io.micronaut.http.annotation.Body
import io.micronaut.http.annotation.Header
import io.micronaut.http.annotation.PathVariable
import io.micronaut.http.annotation.Post
import io.micronaut.http.client.annotation.Client
import io.smileinspector.cms.client.dto.DeleteRelocatedPatientViewerFilesRequestDto
import io.smileinspector.cms.client.dto.DeleteRelocatedPatientViewerFilesResponseDto
import io.smileinspector.cms.client.dto.RelocatePatientViewerFilesRequestDto
import io.smileinspector.cms.client.dto.RelocatePatientViewerFilesResponseDto

@Client(id = "patient-viewer-api")
interface PatientViewerApiClient {
    @Post("/v1/viewer/cases/{code}/files/relocate")
    suspend fun relocateFiles(
        @Header(HttpHeaders.AUTHORIZATION) bearer: String?,
        @PathVariable code: String,
        @Body request: RelocatePatientViewerFilesRequestDto,
    ): RelocatePatientViewerFilesResponseDto

    @Post("/v1/viewer/cases/{code}/files/relocated/delete")
    suspend fun deleteRelocatedFiles(
        @Header(HttpHeaders.AUTHORIZATION) bearer: String?,
        @PathVariable code: String,
        @Body request: DeleteRelocatedPatientViewerFilesRequestDto,
    ): DeleteRelocatedPatientViewerFilesResponseDto
}
