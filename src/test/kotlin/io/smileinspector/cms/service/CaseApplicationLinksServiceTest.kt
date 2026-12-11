package io.smileinspector.cms.service

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.smileinspector.cms.dto.CaseApplicationLinksDto
import io.smileinspector.cms.dto.PatientSharedLinkDto
import io.smileinspector.cms.entity.Case
import io.smileinspector.cms.repository.CaseRepository
import io.smileinspector.cms.storage.region.AccountMirrors
import io.smileinspector.cms.storage.region.AccountRegion
import io.smileinspector.cms.storage.region.AccountRegionRepository
import kotlinx.coroutines.runBlocking
import java.time.OffsetDateTime
import java.util.Optional
import java.util.UUID

class CaseApplicationLinksServiceTest : StringSpec({

    val caseAccountUid = UUID.randomUUID()

    fun case(accountUid: UUID?) = mockk<Case> {
        every { code } returns "1726214890"
        every { this@mockk.accountUid } returns accountUid
    }

    fun linksFor(
        case: Case,
        accountRegion: AccountRegion?,
        doctorViewerUrl: String = "https://viewer.smileinspector.io",
        accountRegionError: Exception? = null,
        caseRegion: String? = null,
        mirrors: Map<String, String> = emptyMap(),
    ): CaseApplicationLinksDto {
        val caseRepository = mockk<CaseRepository> {
            coEvery { findOneByCode("1726214890") } returns Optional.of(case)
        }
        val accessControlService = mockk<AccessControlService> {
            coEvery { canViewCase(case) } returns true
        }
        val history = mockk<CaseHistoryService>()
        coEvery { history.findPatientSharedLinks("1726214890", any()) } answers {
            val viewerLinkUrl = secondArg<(String) -> String>()
            listOf(
                PatientSharedLinkDto(
                    ref = "pt-A3EF",
                    revisionName = "Setup 1",
                    revisionUid = null,
                    filePaths = emptyList(),
                    sharedBy = "doctor@example.com",
                    createdAt = OffsetDateTime.now(),
                    expiresAt = null,
                    viewerLinkUrl = viewerLinkUrl("pt-A3EF"),
                )
            )
        }
        val accountRegionRepository = mockk<AccountRegionRepository> {
            if (accountRegionError == null) {
                coEvery { findAccountRegion(caseAccountUid) } returns accountRegion
            } else {
                coEvery { findAccountRegion(caseAccountUid) } throws accountRegionError
            }
        }
        val storageService = mockk<StorageService> {
            coEvery { regionOf(case) } returns caseRegion
        }
        val accountMirrors = mockk<AccountMirrors> {
            every { mirrorDomain(any(), any()) } answers { if (firstArg<UUID?>() == caseAccountUid) mirrors[secondArg()] else null }
        }
        val patientViewerLinkService = PatientViewerLinkService(
            storageService,
            accountMirrors,
            "https://patient.smileinspector.io/",
            "us-east-1",
        )
        val service = CaseApplicationLinksService(
            caseRepository,
            accessControlService,
            history,
            accountRegionRepository,
            patientViewerLinkService,
            "https://app.smileinspector.io",
            doctorViewerUrl,
            "https://embedded-viewer.smileinspector.io",
        )
        return runBlocking { service.findLinks("1726214890") }
    }

    "uses the default viewers when the account overrides no domain" {
        val links = linksFor(case(caseAccountUid), AccountRegion(caseAccountUid, "selectel"))

        links.appLink shouldBe "https://app.smileinspector.io/?caseCode=1726214890"
        links.viewerLink shouldBe "https://viewer.smileinspector.io/?caseCode=1726214890"
        links.patientViewerLinks.single().viewerLinkUrl shouldBe
            "https://patient.smileinspector.io/?caseCode=1726214890&ref=pt-A3EF"
    }

    "replaces the domains with those of the account" {
        val links = linksFor(
            case(caseAccountUid),
            AccountRegion(
                caseAccountUid,
                "selectel",
                appDomain = "app.clinic.example.com",
                viewerDomain = "viewer.clinic.example.com",
                patientViewerDomain = "https://patient.clinic.example.com/",
            ),
        )

        links.appLink shouldBe "https://app.clinic.example.com/?caseCode=1726214890"
        links.viewerLink shouldBe "https://viewer.clinic.example.com/?caseCode=1726214890"
        links.patientViewerLinks.single().viewerLinkUrl shouldBe
            "https://patient.clinic.example.com/?caseCode=1726214890&ref=pt-A3EF"
    }

    "keeps the path of the default viewer when replacing its domain" {
        val links = linksFor(
            case(caseAccountUid),
            AccountRegion(caseAccountUid, null, viewerDomain = "viewer.clinic.example.com"),
            doctorViewerUrl = "https://viewer.dev.example.com/app/",
        )

        links.viewerLink shouldBe "https://viewer.clinic.example.com/app/?caseCode=1726214890"
    }

    "uses the default viewers when the account has no region row" {
        val links = linksFor(case(caseAccountUid), null)

        links.appLink shouldBe "https://app.smileinspector.io/?caseCode=1726214890"
        links.viewerLink shouldBe "https://viewer.smileinspector.io/?caseCode=1726214890"
        links.patientViewerLinks.single().viewerLinkUrl shouldBe
            "https://patient.smileinspector.io/?caseCode=1726214890&ref=pt-A3EF"
    }

    "replaces only the domain that the account overrides" {
        val links = linksFor(
            case(caseAccountUid),
            AccountRegion(caseAccountUid, null, patientViewerDomain = "patient.clinic.example.com"),
        )

        links.appLink shouldBe "https://app.smileinspector.io/?caseCode=1726214890"
        links.viewerLink shouldBe "https://viewer.smileinspector.io/?caseCode=1726214890"
        links.patientViewerLinks.single().viewerLinkUrl shouldBe
            "https://patient.clinic.example.com/?caseCode=1726214890&ref=pt-A3EF"
    }

    "uses the default domains when the account domains cannot be loaded" {
        val links = linksFor(case(caseAccountUid), null, accountRegionError = RuntimeException("throttled"))

        links.appLink shouldBe "https://app.smileinspector.io/?caseCode=1726214890"
        links.viewerLink shouldBe "https://viewer.smileinspector.io/?caseCode=1726214890"
    }

    "uses the default viewers for a case without an account" {
        val links = linksFor(case(null), null)

        links.viewerLink shouldBe "https://viewer.smileinspector.io/?caseCode=1726214890"
        links.patientViewerLinks.single().viewerLinkUrl shouldBe
            "https://patient.smileinspector.io/?caseCode=1726214890&ref=pt-A3EF"
    }

    "returns the domains of the applications" {
        val links = linksFor(
            case(caseAccountUid),
            AccountRegion(caseAccountUid, null, viewerDomain = "viewer.clinic.example.com"),
        )

        links.appDomain shouldBe "app.smileinspector.io"
        links.viewerDomain shouldBe "viewer.clinic.example.com"
        links.patientViewerDomain shouldBe "patient.smileinspector.io"
    }

    "uses the mirror domain of the case region for the patient viewer" {
        val links = linksFor(
            case(caseAccountUid),
            AccountRegion(caseAccountUid, "selectel"),
            caseRegion = "selectel",
            mirrors = mapOf("selectel" to "clinic.example.com"),
        )

        links.patientViewerDomain shouldBe "patient.clinic.example.com"
        links.patientViewerLinks.single().viewerLinkUrl shouldBe
            "https://patient.clinic.example.com/?caseCode=1726214890&ref=pt-A3EF"
    }

    "uses the default embedded viewer when the account overrides no embedded viewer" {
        val links = linksFor(
            case(caseAccountUid),
            AccountRegion(caseAccountUid, null, viewerDomain = "viewer.clinic.example.com"),
        )

        links.embeddedViewerDomain shouldBe "embedded-viewer.smileinspector.io"
        links.embeddedViewerLink shouldBe "https://embedded-viewer.smileinspector.io/?caseCode=1726214890"
    }

    "uses the embedded viewer domain of the account" {
        val links = linksFor(
            case(caseAccountUid),
            AccountRegion(
                caseAccountUid,
                null,
                viewerDomain = "viewer-next.smileinspector.io",
                embeddedViewerDomain = "embedded-viewer-next.smileinspector.io",
            ),
        )

        links.embeddedViewerDomain shouldBe "embedded-viewer-next.smileinspector.io"
        links.embeddedViewerLink shouldBe "https://embedded-viewer-next.smileinspector.io/?caseCode=1726214890"
    }

    "prefers the patient viewer domain of the account over the region mirror" {
        val links = linksFor(
            case(caseAccountUid),
            AccountRegion(caseAccountUid, "selectel", patientViewerDomain = "patient.acme-dental.com"),
            caseRegion = "selectel",
            mirrors = mapOf("selectel" to "clinic.example.com"),
        )

        links.patientViewerDomain shouldBe "patient.acme-dental.com"
    }
})
