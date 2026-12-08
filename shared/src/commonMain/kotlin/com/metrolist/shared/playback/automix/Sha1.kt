/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * SHA-1 as specified in FIPS 180-4. Used only to turn a track id into a file-system safe name; it is not
 * a security boundary. Written from the specification; no third-party code.
 */

package com.metrolist.shared.playback.automix

private const val SHA1_BLOCK_BYTES = 64
private val HEX = "0123456789abcdef".toCharArray()

/** Lower-case hex SHA-1 of the UTF-8 bytes of [text]. */
internal fun sha1Hex(text: String): String {
    val data = text.encodeToByteArray()
    val padded = padMessage(data)
    var h0 = 0x67452301
    var h1 = 0xEFCDAB89.toInt()
    var h2 = 0x98BADCFE.toInt()
    var h3 = 0x10325476
    var h4 = 0xC3D2E1F0.toInt()
    val w = IntArray(80)
    var block = 0
    while (block < padded.size) {
        for (i in 0 until 16) {
            val o = block + i * 4
            w[i] =
                ((padded[o].toInt() and 0xFF) shl 24) or
                ((padded[o + 1].toInt() and 0xFF) shl 16) or
                ((padded[o + 2].toInt() and 0xFF) shl 8) or
                (padded[o + 3].toInt() and 0xFF)
        }
        for (i in 16 until 80) w[i] = (w[i - 3] xor w[i - 8] xor w[i - 14] xor w[i - 16]).rotateLeft(1)
        var a = h0
        var b = h1
        var c = h2
        var d = h3
        var e = h4
        for (i in 0 until 80) {
            val f: Int
            val k: Int
            when {
                i < 20 -> {
                    f = (b and c) or (b.inv() and d)
                    k = 0x5A827999
                }

                i < 40 -> {
                    f = b xor c xor d
                    k = 0x6ED9EBA1
                }

                i < 60 -> {
                    f = (b and c) or (b and d) or (c and d)
                    k = 0x8F1BBCDC.toInt()
                }

                else -> {
                    f = b xor c xor d
                    k = 0xCA62C1D6.toInt()
                }
            }
            val temp = a.rotateLeft(5) + f + e + k + w[i]
            e = d
            d = c
            c = b.rotateLeft(30)
            b = a
            a = temp
        }
        h0 += a
        h1 += b
        h2 += c
        h3 += d
        h4 += e
        block += SHA1_BLOCK_BYTES
    }
    val out = CharArray(40)
    var pos = 0
    for (h in intArrayOf(h0, h1, h2, h3, h4)) {
        for (shift in 28 downTo 0 step 4) out[pos++] = HEX[(h ushr shift) and 0xF]
    }
    return out.concatToString()
}

private fun padMessage(data: ByteArray): ByteArray {
    val bitLength = data.size.toLong() * 8
    val total = ((data.size + 8) / SHA1_BLOCK_BYTES + 1) * SHA1_BLOCK_BYTES
    val padded = ByteArray(total)
    data.copyInto(padded)
    padded[data.size] = 0x80.toByte()
    for (i in 0 until 8) padded[total - 1 - i] = (bitLength ushr (8 * i)).toByte()
    return padded
}
