package io.smileinspector.cms.helper

import io.kotest.core.spec.style.StringSpec
import io.kotest.property.forAll
import java.util.zip.CRC32
import kotlin.math.abs
import kotlin.math.pow

class CaseCodeGeneratorHelperTest : StringSpec({
    "generates unique code" {
        forAll<Int>(100_000) {
            val res1 = CaseCodeGeneratorHelper.next()
            val res2 = CaseCodeGeneratorHelper.next()
            val res3 = CaseCodeGeneratorHelper.next()

            return@forAll res1 != res2 && res1 != res3 && res1.length == 10 && res2.length == 10 && res3.length == 10
        }
    }

    "generates 10 (8 + 2) len code" {
        forAll<Int>(100_000) {
            val res = CaseCodeGeneratorHelper.next(10, 2)
            val head = res.slice(0 until 8)
            val tail = res.slice(8 until res.length)
            val checksum = abs(CRC32().apply { update(head.toByteArray()) }.value.toInt())
            val modulo = 10.0.pow(2).toInt()
            val checksumTail = "%02d".format(checksum % modulo)

            return@forAll res.length == 10 && tail == checksumTail
        }
    }

    "generates 16 (10 + 6) len code" {
        forAll<Int>(100_000) {
            val res = CaseCodeGeneratorHelper.next(16, 6)
            val head = res.slice(0 until 10)
            val tail = res.slice(10 until res.length)
            val checksum = abs(CRC32().apply { update(head.toByteArray()) }.value.toInt())
            val modulo = 10.0.pow(6).toInt()
            val checksumTail = "%06d".format(checksum % modulo)

            return@forAll res.length == 16 && tail == checksumTail
        }
    }
})
