package io.smileinspector.cms.helper

import java.security.SecureRandom
import java.util.zip.CRC32
import kotlin.math.abs
import kotlin.math.pow
import kotlin.random.asKotlinRandom

private val DIGITS  = ('0'..'9').toList()
private val rng = SecureRandom().asKotlinRandom()

object CaseCodeGeneratorHelper {
    fun next(length: Int = 10, tailLength: Int = 2): String {
        val head = CharArray(length - tailLength) { DIGITS[rng.nextInt(DIGITS.size)] }.concatToString()
        val crc = abs(CRC32().apply { update(head.toByteArray()) }.value.toInt())
        val modulo = 10.0.pow(tailLength).toInt()
        val tail = "%0${tailLength}d".format(crc % modulo)

        return head + tail
    }
}
