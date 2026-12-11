package io.smileinspector.cms.service

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.smileinspector.cms.entity.Case
import io.smileinspector.cms.storage.region.AccountMirrors
import java.util.UUID

class PatientViewerLinkServiceTest : StringSpec({

    val caseAccountUid = UUID.randomUUID()
    val case = mockk<Case> {
        every { code } returns "6380888606"
        every { accountUid } returns caseAccountUid
    }

    fun service(caseRegion: String?, mirrors: Map<String, String>, patientViewerUrl: String = "https://patient.smileinspector.io"): PatientViewerLinkService {
        val storageService = mockk<StorageService>()
        coEvery { storageService.regionOf(case) } returns caseRegion
        val accountMirrors = mockk<AccountMirrors>()
        every { accountMirrors.mirrorDomain(any(), any()) } answers { if (firstArg<UUID?>() == caseAccountUid) mirrors[secondArg()] else null }
        return PatientViewerLinkService(storageService, accountMirrors, patientViewerUrl, "us-east-1")
    }

    "links to the patient viewer when the case region has no mirror" {
        service("selectel", mapOf("us-east-1" to "clinic.example.com")).linkBuilderFor(case)("pt-A3EF") shouldBe
            "https://patient.smileinspector.io/?caseCode=6380888606&ref=pt-A3EF"
    }

    "replaces the parent domain with the mirror domain of the case region" {
        service("selectel", mapOf("selectel" to "clinic.example.com")).linkBuilderFor(case)("pt-A3EF") shouldBe
            "https://patient.clinic.example.com/?caseCode=6380888606&ref=pt-A3EF"
    }

    "uses the default region for a case without a region" {
        service(null, mapOf("us-east-1" to "clinic.example.com")).linkBuilderFor(case)("pt-A3EF") shouldBe
            "https://patient.clinic.example.com/?caseCode=6380888606&ref=pt-A3EF"
    }

    "keeps the subdomain of a non-prod viewer and ignores a trailing slash" {
        service("selectel", mapOf("selectel" to "clinic.example.com"), "https://patient.dev.example.com/")
            .linkBuilderFor(case)("pt-A3EF") shouldBe "https://patient.clinic.example.com/?caseCode=6380888606&ref=pt-A3EF"
    }

    "prefers the domain of the account over the mirror of the case region" {
        service("selectel", mapOf("selectel" to "clinic.example.com")).baseUriFor(case, "https://patient.acme-dental.com/").toString() shouldBe
            "https://patient.acme-dental.com"
    }
})
