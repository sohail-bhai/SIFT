package com.sohail.sift.domain

import java.io.ByteArrayOutputStream
import java.util.Locale

/**
 * Pure, lossless metadata removers for image containers.
 * Each function returns null when the input is not a valid file for that format.
 */
object MetadataStripper {

    private const val JPEG_SOI = 0xD8
    private const val JPEG_EOI = 0xD9
    private const val JPEG_SOS = 0xDA
    private const val JPEG_APP0 = 0xE0
    private const val JPEG_APP1 = 0xE1
    private const val JPEG_APP2 = 0xE2
    private const val JPEG_APP13 = 0xED
    private const val JPEG_COM = 0xFE

    /**
     * Drops XMP, IPTC, MPF, comments and trailing appended data (like embedded motion-photo video).
     * Keeps the Exif block (already scrubbed by ExifInterface), JFIF/ICC, and all image scans.
     */
    fun stripJpeg(data: ByteArray): ByteArray? {
        if (data.size < 4 || u8(data[0]) != 0xFF || u8(data[1]) != JPEG_SOI) return null
        val out = ByteArrayOutputStream(data.size)
        out.write(0xFF)
        out.write(JPEG_SOI)
        var index = 2
        var sawScan = false
        var sawEoi = false

        while (index < data.size) {
            if (u8(data[index]) != 0xFF) return null
            while (index < data.size && u8(data[index]) == 0xFF) index++
            if (index >= data.size) return null
            val marker = u8(data[index])
            index++
            if (marker == JPEG_EOI) {
                out.write(0xFF)
                out.write(JPEG_EOI)
                sawEoi = true
                break
            }
            if (marker == 0x00 || marker == JPEG_SOI) return null
            if (marker == 0x01 || marker in 0xD0..0xD7) {
                out.write(0xFF)
                out.write(marker)
                continue
            }
            if (index + 2 > data.size) return null
            val segLen = (u8(data[index]) shl 8) or u8(data[index + 1])
            if (segLen < 2 || index + segLen > data.size) return null

            if (marker == JPEG_SOS) {
                out.write(0xFF)
                out.write(JPEG_SOS)
                out.write(data, index, segLen)
                index += segLen
                val scanStart = index
                while (index < data.size) {
                    if (u8(data[index]) == 0xFF) {
                        var next = index + 1
                        while (next < data.size && u8(data[next]) == 0xFF) next++
                        if (next >= data.size) {
                            index = data.size
                            break
                        }
                        val nextMarker = u8(data[next])
                        if (nextMarker == 0x00 || nextMarker in 0xD0..0xD7) {
                            index = next + 1
                            continue
                        }
                        break
                    }
                    index++
                }
                out.write(data, scanStart, index - scanStart)
                sawScan = true
                continue
            }

            val payloadStart = index + 2
            val payloadSize = segLen - 2
            val keep = when (marker) {
                JPEG_APP0 -> true
                JPEG_APP1 -> payloadSize >= 6 && asciiEquals(data, payloadStart, "Exif\u0000\u0000")
                JPEG_APP2 -> !(payloadSize >= 4 && asciiEquals(data, payloadStart, "MPF\u0000"))
                JPEG_APP13 -> false
                JPEG_COM -> false
                else -> true
            }
            if (keep) {
                out.write(0xFF)
                out.write(marker)
                out.write(data, index, segLen)
            }
            index += segLen
        }
        if (!sawScan) return null
        if (!sawEoi) {
            out.write(0xFF)
            out.write(JPEG_EOI)
        }
        return out.toByteArray()
    }

    private val PNG_SIGNATURE = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
    )
    private val PNG_DROPPED_CHUNKS = setOf("tEXt", "zTXt", "iTXt", "eXIf", "tIME")

    /** Drops PNG text/time/Exif chunks. Keeps APNG animation chunks (acTL/fcTL/fdAT). */
    fun stripPng(data: ByteArray): ByteArray? {
        if (data.size < 8) return null
        for (i in PNG_SIGNATURE.indices) {
            if (data[i] != PNG_SIGNATURE[i]) return null
        }
        val out = ByteArrayOutputStream(data.size)
        out.write(data, 0, 8)
        var index = 8
        while (index + 12 <= data.size) {
            val length = readIntBe(data, index)
            if (length < 0 || index + 12L + length > data.size) return null
            val type = String(data, index + 4, 4, Charsets.US_ASCII)
            if (type !in PNG_DROPPED_CHUNKS) {
                out.write(data, index, 12 + length)
            }
            index += 12 + length
            if (type == "IEND") break
        }
        return out.toByteArray()
    }

    /** Drops GIF comment blocks and XMP application extensions. Keeps frame and loop data. */
    fun stripGif(data: ByteArray): ByteArray? {
        if (data.size < 13) return null
        val header = String(data, 0, 6, Charsets.US_ASCII)
        if (header != "GIF87a" && header != "GIF89a") return null
        val out = ByteArrayOutputStream(data.size)
        out.write(data, 0, 13)
        val packed = u8(data[10])
        var index = 13
        if (packed and 0x80 != 0) {
            val tableSize = 3 * (1 shl ((packed and 0x07) + 1))
            if (index + tableSize > data.size) return null
            out.write(data, index, tableSize)
            index += tableSize
        }
        while (index < data.size) {
            val block = u8(data[index])
            when (block) {
                0x3B -> {
                    out.write(0x3B)
                    return out.toByteArray()
                }
                0x21 -> {
                    if (index + 2 > data.size) return null
                    val label = u8(data[index + 1])
                    val start = index
                    index += 2
                    var drop = label == 0xFE
                    if (label == 0xFF) {
                        if (index >= data.size) return null
                        val firstSize = u8(data[index])
                        if (firstSize == 11 && index + 12 <= data.size) {
                            val id = String(data, index + 1, 11, Charsets.US_ASCII)
                            if (id.startsWith("XMP DataXMP")) drop = true
                        }
                    }
                    while (index < data.size) {
                        val size = u8(data[index])
                        index += 1
                        if (index + size > data.size) return null
                        index += size
                        if (size == 0) break
                    }
                    if (!drop) out.write(data, start, index - start)
                }
                0x2C -> {
                    if (index + 10 > data.size) return null
                    val start = index
                    val imgPacked = u8(data[index + 9])
                    index += 10
                    if (imgPacked and 0x80 != 0) {
                        val tableSize = 3 * (1 shl ((imgPacked and 0x07) + 1))
                        if (index + tableSize > data.size) return null
                        index += tableSize
                    }
                    if (index >= data.size) return null
                    index++ // LZW minimum code size
                    while (index < data.size) {
                        val size = u8(data[index])
                        index += 1
                        if (index + size > data.size) return null
                        index += size
                        if (size == 0) break
                    }
                    out.write(data, start, index - start)
                }
                else -> return null
            }
        }
        return null
    }

    /** Drops EXIF and XMP chunks from WebP. Keeps animation (ANIM/ANMF) and image data. */
    fun stripWebp(data: ByteArray): ByteArray? {
        if (data.size < 12) return null
        if (String(data, 0, 4, Charsets.US_ASCII) != "RIFF") return null
        if (String(data, 8, 4, Charsets.US_ASCII) != "WEBP") return null
        val body = ByteArrayOutputStream(data.size)
        var index = 12
        while (index + 8 <= data.size) {
            val fourcc = String(data, index, 4, Charsets.US_ASCII)
            val size = readIntLe(data, index + 4)
            if (size < 0 || index + 8L + size > data.size) return null
            val padded = size + (size and 1)
            if (fourcc != "EXIF" && fourcc != "XMP ") {
                body.write(data, index, 8 + padded)
            }
            index += 8 + padded
        }
        val payload = body.toByteArray()
        val out = ByteArrayOutputStream(12 + payload.size)
        out.write(data, 0, 4)
        writeIntLe(out, 4 + payload.size)
        out.write(data, 8, 4)
        out.write(payload)
        return out.toByteArray()
    }

    fun extensionOf(displayName: String, mimeType: String): String {
        val raw = displayName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (raw.length in 1..5 && raw.all { it.isLetterOrDigit() }) return raw
        return when (mimeType.lowercase(Locale.ROOT)) {
            "image/png" -> "png"
            "image/gif" -> "gif"
            "image/webp" -> "webp"
            "image/heic", "image/heif" -> "heic"
            else -> "jpg"
        }
    }

    private fun asciiEquals(data: ByteArray, offset: Int, expected: String): Boolean {
        if (offset + expected.length > data.size) return false
        for (i in expected.indices) {
            if (data[offset + i].toInt() and 0xFF != expected[i].code) return false
        }
        return true
    }

    private fun u8(value: Byte): Int = value.toInt() and 0xFF

    private fun readIntBe(data: ByteArray, offset: Int): Int =
        ((u8(data[offset]) shl 24) or (u8(data[offset + 1]) shl 16) or
            (u8(data[offset + 2]) shl 8) or u8(data[offset + 3]))

    private fun readIntLe(data: ByteArray, offset: Int): Int =
        (u8(data[offset]) or (u8(data[offset + 1]) shl 8) or
            (u8(data[offset + 2]) shl 16) or (u8(data[offset + 3]) shl 24))

    private fun writeIntLe(out: ByteArrayOutputStream, value: Int) {
        out.write(value and 0xFF)
        out.write((value shr 8) and 0xFF)
        out.write((value shr 16) and 0xFF)
        out.write((value shr 24) and 0xFF)
    }
}
