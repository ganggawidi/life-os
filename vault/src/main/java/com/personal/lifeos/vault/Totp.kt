package com.personal.lifeos.vault

import java.nio.ByteBuffer
import java.util.Locale
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

private const val BASE32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
internal const val TOTP_PERIOD = 30

internal fun normalizeTotpSeed(value: String): String? {
    if (value.isBlank()) return ""
    if (value.any { it !in 'a'..'z' && it !in 'A'..'Z' &&
            it !in '2'..'7' && it != '=' && !it.isWhitespace() }) return null
    val compact = value.filterNot(Char::isWhitespace).uppercase(Locale.ROOT)
    val seed = compact.trimEnd('=')
    val padding = compact.length - seed.length
    if (padding > 0 && (compact.length % 8 != 0 || padding != (8 - seed.length % 8) % 8)) return null
    if (seed.length !in 16..128 || seed.length % 8 !in setOf(0, 2, 4, 5, 7)) return null
    if (seed.any { it !in BASE32 }) return null
    val unused = seed.length * 5 % 8
    if (BASE32.indexOf(seed.last()) and ((1 shl unused) - 1) != 0) return null
    return seed
}

internal fun totp(seed: String, unixSeconds: Long, digits: Int = 6): String {
    require(digits == 6 || digits == 8)
    require(unixSeconds >= 0)
    val normalized = requireNotNull(normalizeTotpSeed(seed))
    require(normalized.isNotEmpty())
    val key = ByteArray(normalized.length * 5 / 8)
    var accumulator = 0
    var bits = 0
    var index = 0
    for (character in normalized) {
        accumulator = (accumulator shl 5) or BASE32.indexOf(character)
        bits += 5
        if (bits >= 8) {
            bits -= 8
            key[index++] = (accumulator shr bits).toByte()
            accumulator = accumulator and ((1 shl bits) - 1)
        }
    }
    return try {
        val counter = ByteBuffer.allocate(8).putLong(unixSeconds / TOTP_PERIOD).array()
        val mac = Mac.getInstance("HmacSHA1")
        mac.init(SecretKeySpec(key, "HmacSHA1"))
        val digest = mac.doFinal(counter)
        try {
            val offset = digest.last().toInt() and 15
            val number = ByteBuffer.wrap(digest, offset, 4).int and Int.MAX_VALUE
            val modulo = if (digits == 8) 100_000_000 else 1_000_000
            (number % modulo).toString().padStart(digits, '0')
        } finally {
            digest.fill(0)
        }
    } finally {
        key.fill(0)
    }
}
