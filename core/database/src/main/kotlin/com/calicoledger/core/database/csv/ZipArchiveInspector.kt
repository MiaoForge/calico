package com.calicoledger.core.database.csv

import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

internal data class ZipCentralEntry(
    val name: String,
    val isDirectory: Boolean,
    val isEncrypted: Boolean,
    val uncompressedSize: Long,
)

internal sealed interface ZipCentralDirectoryResult {
    data class Parsed(
        val entries: List<ZipCentralEntry>,
        val totalDeclaredUncompressedBytes: Long,
        val hasSizeOverflow: Boolean,
    ) : ZipCentralDirectoryResult

    data object TooManyEntries : ZipCentralDirectoryResult
    data object Unavailable : ZipCentralDirectoryResult
}

/**
 * Parses ZIP Central Directory metadata without inflating entry payloads, and provides
 * bounded stream read/drain helpers so skipped entries never bypass decompression caps.
 */
internal object ZipArchiveInspector {
    private const val EOCD_MIN_SIZE = 22
    private const val MAX_EOCD_COMMENT_SIZE = 65_535
    private const val CEN_FIXED_HEADER_SIZE = 46
    private const val ZIP64_SIZE_SENTINEL = 0xFFFF_FFFFL
    private const val ZIP64_COUNT_SENTINEL = 0xFFFF
    private val GB18030: Charset = Charset.forName("GB18030")

    fun inspectCentralDirectory(bytes: ByteArray, maxEntries: Int): ZipCentralDirectoryResult {
        val eocdPos = findEocdOffset(bytes) ?: return ZipCentralDirectoryResult.Unavailable
        val entryCount = readUint16LE(bytes, eocdPos + 10)
        val cdSize = readUint32LE(bytes, eocdPos + 12)
        val cdOffset = readUint32LE(bytes, eocdPos + 16)

        if (entryCount == ZIP64_COUNT_SENTINEL ||
            cdSize == ZIP64_SIZE_SENTINEL ||
            cdOffset == ZIP64_SIZE_SENTINEL
        ) {
            return ZipCentralDirectoryResult.Unavailable
        }
        if (entryCount > maxEntries) {
            return ZipCentralDirectoryResult.TooManyEntries
        }
        val cdEnd = cdOffset + cdSize
        if (cdOffset < 0L || cdSize < 0L || cdEnd > eocdPos.toLong()) {
            return ZipCentralDirectoryResult.Unavailable
        }

        val entries = ArrayList<ZipCentralEntry>(entryCount)
        var pos = cdOffset.toInt()
        val end = cdEnd.toInt()
        var totalDeclared = 0L
        var hasOverflow = false

        for (i in 0 until entryCount) {
            if (pos + CEN_FIXED_HEADER_SIZE > end) return ZipCentralDirectoryResult.Unavailable
            if (bytes[pos] != 0x50.toByte() ||
                bytes[pos + 1] != 0x4B.toByte() ||
                bytes[pos + 2] != 0x01.toByte() ||
                bytes[pos + 3] != 0x02.toByte()
            ) {
                return ZipCentralDirectoryResult.Unavailable
            }

            val flags = readUint16LE(bytes, pos + 8)
            val uncompressedSize = readUint32LE(bytes, pos + 24)
            val nameLen = readUint16LE(bytes, pos + 28)
            val extraLen = readUint16LE(bytes, pos + 30)
            val commentLen = readUint16LE(bytes, pos + 32)

            val recordSize = CEN_FIXED_HEADER_SIZE + nameLen + extraLen + commentLen
            if (pos + recordSize > end) return ZipCentralDirectoryResult.Unavailable

            val nameBytes = bytes.copyOfRange(pos + CEN_FIXED_HEADER_SIZE, pos + CEN_FIXED_HEADER_SIZE + nameLen)
            val isUtf8Flag = (flags and 0x0800) != 0
            val name = decodeEntryName(nameBytes, isUtf8Flag)

            if (uncompressedSize == ZIP64_SIZE_SENTINEL) {
                hasOverflow = true
            } else {
                val nextTotal = totalDeclared + uncompressedSize
                if (nextTotal < totalDeclared) {
                    hasOverflow = true
                    totalDeclared = Long.MAX_VALUE
                } else {
                    totalDeclared = nextTotal
                }
            }

            entries.add(
                ZipCentralEntry(
                    name = name,
                    isDirectory = name.endsWith("/") || name.endsWith("\\"),
                    isEncrypted = (flags and 0x0001) != 0,
                    uncompressedSize = uncompressedSize,
                ),
            )
            pos += recordSize
        }

        return ZipCentralDirectoryResult.Parsed(
            entries = entries,
            totalDeclaredUncompressedBytes = totalDeclared,
            hasSizeOverflow = hasOverflow,
        )
    }

    /**
     * Reads up to [maxBytes] from [input], returning `null` as soon as more than [maxBytes]
     * bytes are produced.
     */
    fun readBounded(input: InputStream, maxBytes: Int): ByteArray? {
        if (maxBytes < 0) return null
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var total = 0
        while (true) {
            val toRead = minOf(buffer.size, maxBytes - total + 1)
            val read = input.read(buffer, 0, toRead)
            if (read < 0) break
            total += read
            if (total > maxBytes) return null
            output.write(buffer, 0, read)
        }
        return output.toByteArray()
    }

    /**
     * Drains [input] up to [maxBytes] bytes and returns the exact number of bytes drained,
     * or `-1` if the stream produces more than [maxBytes] bytes.
     *
     * Callers MUST drain skipped ZIP entries via this method rather than relying on
     * `ZipInputStream.closeEntry()`, which otherwise inflates unread entries without limit.
     */
    fun drainBounded(input: InputStream, maxBytes: Int): Int {
        if (maxBytes < 0) return -1
        val buffer = ByteArray(8 * 1024)
        var total = 0
        while (true) {
            val toRead = minOf(buffer.size, maxBytes - total + 1)
            val read = input.read(buffer, 0, toRead)
            if (read < 0) return total
            total += read
            if (total > maxBytes) return -1
        }
    }

    private fun findEocdOffset(bytes: ByteArray): Int? {
        if (bytes.size < EOCD_MIN_SIZE) return null
        val minOffset = (bytes.size - EOCD_MIN_SIZE - MAX_EOCD_COMMENT_SIZE).coerceAtLeast(0)
        for (pos in (bytes.size - EOCD_MIN_SIZE) downTo minOffset) {
            if (bytes[pos] == 0x50.toByte() &&
                bytes[pos + 1] == 0x4B.toByte() &&
                bytes[pos + 2] == 0x05.toByte() &&
                bytes[pos + 3] == 0x06.toByte()
            ) {
                val commentLen = readUint16LE(bytes, pos + 20)
                if (pos + EOCD_MIN_SIZE + commentLen == bytes.size) {
                    return pos
                }
            }
        }
        return null
    }

    private fun decodeEntryName(nameBytes: ByteArray, preferUtf8: Boolean): String {
        if (preferUtf8) return String(nameBytes, Charsets.UTF_8)
        val strictUtf8 = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return try {
            strictUtf8.decode(ByteBuffer.wrap(nameBytes)).toString()
        } catch (_: CharacterCodingException) {
            String(nameBytes, GB18030)
        }
    }

    private fun readUint16LE(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8)

    private fun readUint32LE(bytes: ByteArray, offset: Int): Long =
        (bytes[offset].toLong() and 0xFFL) or
            ((bytes[offset + 1].toLong() and 0xFFL) shl 8) or
            ((bytes[offset + 2].toLong() and 0xFFL) shl 16) or
            ((bytes[offset + 3].toLong() and 0xFFL) shl 24)
}
