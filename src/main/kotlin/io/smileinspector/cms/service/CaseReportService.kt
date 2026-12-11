package io.smileinspector.cms.service

import io.micronaut.json.tree.JsonNode
import io.micronaut.serde.ObjectMapper
import io.smileinspector.cms.dto.CaseReportAlignerSteps
import io.smileinspector.cms.dto.CaseReportAligners
import io.smileinspector.cms.dto.CaseReportAttachment
import io.smileinspector.cms.dto.CaseReportAttachmentType
import io.smileinspector.cms.dto.CaseReportFile
import io.smileinspector.cms.dto.CaseReportIpr
import io.smileinspector.cms.dto.CaseReportIprStage
import io.smileinspector.cms.dto.CaseReportPerson
import io.smileinspector.cms.dto.CaseReportPreview
import io.smileinspector.cms.dto.CaseReportResponse
import io.smileinspector.cms.dto.CaseReportRevision
import io.smileinspector.cms.dto.CaseReportStageRange
import io.smileinspector.cms.dto.CaseReportTooth
import io.smileinspector.cms.dto.CaseReportToothStatus
import io.smileinspector.cms.dto.CaseRevisionDto
import io.smileinspector.cms.entity.Case
import io.smileinspector.cms.entity.CaseFile
import io.smileinspector.cms.entity.CaseFileStatus
import io.smileinspector.cms.exceptions.ObjectNotFoundException
import io.smileinspector.cms.repository.CaseFileRepository
import io.smileinspector.cms.repository.CaseRepository
import jakarta.inject.Singleton
import org.slf4j.LoggerFactory
import kotlin.math.max
import kotlin.math.round

private const val PREVIEW_FOLDER = "Preview/"
private val NOT_PHOTO_FOLDERS = listOf(PREVIEW_FOLDER, "articulation/", "segmentation/", "cbct-segmentation/")
private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png")

@Singleton
open class CaseReportService(
    private val caseRepository: CaseRepository,
    private val caseFileRepository: CaseFileRepository,
    private val caseRevisionService: CaseRevisionService,
    private val storageService: StorageService,
    private val objectMapper: ObjectMapper,
) {
    private val logger = LoggerFactory.getLogger(this::class.java)

    open suspend fun findReport(caseCode: String, revisionUid: String?): CaseReportResponse {
        val revisions = caseRevisionService.findRevisions(caseCode).items
            .filter { revisionUid == null || it.revisionUid == revisionUid }
        if (revisionUid != null && revisions.isEmpty()) {
            throw ObjectNotFoundException("Revision $revisionUid of case $caseCode not found")
        }

        val case = caseRepository.findOneByCode(caseCode).orElseThrow {
            ObjectNotFoundException("Case with code $caseCode not found")
        }
        val images = caseFileRepository.findAllByCaseId(case.id)
            .filter { it.status != CaseFileStatus.PENDING && it.key.substringAfterLast('.').lowercase() in IMAGE_EXTENSIONS }
            .sortedBy { it.key }
        val setups = if (revisions.isEmpty()) emptyMap() else readSetups(case)

        return CaseReportResponse(
            caseCode = case.code,
            patient = CaseReportPerson(case.patientFirstName, case.patientLastName),
            doctor = CaseReportPerson(case.doctorFirstName, case.doctorLastName),
            doctorNotes = case.description,
            photos = images
                .filter { file -> NOT_PHOTO_FOLDERS.none { file.key.startsWith(it) } }
                .map { file ->
                    val link = storageService.makeDownloadUrl(case, CaseFile.getRemotePath(case, file.key))
                    CaseReportFile(file.uid, file.key, link.url, link.expiresIn)
                },
            revisions = revisions.map { revision ->
                toRevision(revision, setups[revision.revisionUid], previewsOf(case, revision, images))
            },
        )
    }

    private suspend fun readSetups(case: Case): Map<String, JsonNode> =
        storageService.readFileOrNull(case, CaseFile.getRemotePath(case, "case_summary_info_${case.code}.json"))
            ?.let { objectMapper.readValue(it, JsonNode::class.java) }
            ?.get("Setups").items()
            .mapNotNull { setup -> setup.text("Uid")?.let { it to setup } }
            .toMap()

    private suspend fun previewsOf(
        case: Case,
        revision: CaseRevisionDto,
        images: List<CaseFile>,
    ): List<CaseReportPreview> {
        // SI names a preview <Projection>_<caseCode>_<setup>_<Stage>.<ext>
        val setupNames = setOf(revision.revisionUid, revision.revisionName.replace(' ', '_'))
        return images.filter { it.key.startsWith(PREVIEW_FOLDER) }.mapNotNull { file ->
            val name = file.key.substringAfterLast('/').substringBeforeLast('.')
            val projection = name.substringBefore('_')
            val stage = name.substringAfterLast('_')
            val prefix = "${projection}_${case.code}_"
            if (!name.startsWith(prefix) || name.removePrefix(prefix).removeSuffix("_$stage") !in setupNames) {
                return@mapNotNull null
            }
            val link = storageService.makeDownloadUrl(case, CaseFile.getRemotePath(case, file.key))
            CaseReportPreview(projection, stage, file.uid, file.key, link.url, link.expiresIn)
        }
    }

    private fun toRevision(
        revision: CaseRevisionDto,
        setup: JsonNode?,
        previews: List<CaseReportPreview>,
    ): CaseReportRevision {
        val upper = setup.int("Maxillary aligners number") ?: 0
        val lower = setup.int("Mandibular aligners number") ?: 0
        val steps = max(upper, lower)
        val attachments = setup?.get("AttachmentsSection").items()
            .associate { it.int("FDI") to it.get("Attachments").items().map(::toAttachment) }

        return CaseReportRevision(
            revisionUid = revision.revisionUid,
            revisionName = revision.revisionName,
            revisionParentName = revision.revisionParentName,
            revisionParentUid = setup.text("ParentUid")?.takeIf { it.isNotBlank() },
            status = revision.status,
            isMain = revision.isMain,
            createdAt = setup.text("CreatedAt"),
            aligners = CaseReportAligners(
                upper = CaseReportAlignerSteps(upper, steps - upper),
                lower = CaseReportAlignerSteps(lower, steps - lower),
            ),
            teeth = setup?.get("AlignersSpecificationSection").items().mapNotNull { tooth ->
                val fdi = tooth.int("FDI") ?: return@mapNotNull null
                val start = tooth.int("Start Moving Stage")
                val end = tooth.int("Stop Moving Stage")
                CaseReportTooth(
                    fdi = fdi,
                    status = toToothStatus(tooth.text("status")),
                    extractedOnStage = tooth.int("extractedOnStage"),
                    movement = if (start != null && end != null) CaseReportStageRange(start, end) else null,
                    attachments = attachments[fdi].orEmpty(),
                )
            },
            ipr = setup?.get("IPRSection")?.get("ContactIPR").items().mapNotNull(::toIpr),
            previews = previews,
        )
    }

    private fun toAttachment(attachment: JsonNode) = CaseReportAttachment(
        type = when (val type = attachment.text("Volume Modification Type")) {
            "Additive" -> CaseReportAttachmentType.ADDITIVE
            "Subtractive" -> CaseReportAttachmentType.SUBTRACTIVE
            "No volume modification" -> CaseReportAttachmentType.NONE
            else -> CaseReportAttachmentType.UNKNOWN.also { logger.warn("Unknown attachment type in case summary: {}", type) }
        },
        startStage = attachment.int("Stage Start"),
        endStage = attachment.int("Stage End"),
        libraryName = attachment.text("Library Name"),
        shapeName = attachment.text("Shape Name"),
        connectionType = attachment.text("Connection type"),
    )

    private fun toToothStatus(status: String?) = when (status) {
        "Normal" -> CaseReportToothStatus.NORMAL
        "Locked" -> CaseReportToothStatus.LOCKED
        "NotExist" -> CaseReportToothStatus.MISSING
        "Extracted" -> CaseReportToothStatus.EXTRACTED
        else -> CaseReportToothStatus.UNKNOWN.also { logger.warn("Unknown tooth status in case summary: {}", status) }
    }

    private fun toIpr(contact: JsonNode): CaseReportIpr? {
        val fdi = contact.int("toothFDI") ?: return null
        val nextFdi = contact.int("nextToothFDI") ?: return null
        // SI writes each stage as its own object: [{ "5": 0.2 }, { "8": 0.1 }]
        val stages = contact.get("iprAtStages").items()
            .filter { it.isObject }
            .flatMap { it.entries() }
            .mapNotNull { (stage, value) ->
                if (value.isNumber) stage.toIntOrNull()?.let { CaseReportIprStage(it, roundIpr(value.doubleValue)) } else null
            }
        if (stages.isEmpty()) return null
        return CaseReportIpr(fdi, nextFdi, roundIpr(stages.sumOf { it.value }), stages)
    }

    // SI stores IPR as float, so 0.2 arrives as 0.20000000298
    private fun roundIpr(value: Double) = round(value * 1000) / 1000

    private fun JsonNode?.items(): List<JsonNode> = if (this != null && isArray) values().toList() else emptyList()

    private fun JsonNode?.text(field: String): String? = this?.get(field)?.takeIf { it.isString }?.stringValue

    private fun JsonNode?.int(field: String): Int? = this?.get(field)?.takeIf { it.isNumber }?.intValue
}
