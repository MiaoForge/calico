package com.calicoledger.core.database.csv

import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.Locale
import java.util.zip.ZipException
import java.util.zip.ZipInputStream

enum class BillFileKind {
    EMPTY,
    XLSX,
    ZIP_ARCHIVE,
    LEGACY_XLS_OR_ENCRYPTED_OFFICE,
    PDF,
    UNSUPPORTED_ARCHIVE,
    IMAGE,
    OTHER_BINARY,
    TEXT,
}

class ExtractedBillEntry(
    val fileName: String,
    val bytes: ByteArray,
)

sealed interface BillZipExtractResult {
    data class Extracted(val entries: List<ExtractedBillEntry>) : BillZipExtractResult
    data object Encrypted : BillZipExtractResult
    data object NoBillEntryFound : BillZipExtractResult
    data object TooLargeOrUnsafe : BillZipExtractResult
    data object Corrupted : BillZipExtractResult
}

/**
 * Inspects and decodes exported bill files automatically:
 * - Classifies `.xlsx`, `.zip` archives, legacy `.xls`/encrypted Office OLE2, `.pdf`,
 *   other archives (`.rar`/`.7z`/`.gz`), images, binary blobs, and text CSV files.
 * - Safely extracts `.csv` / `.xlsx` bill files from unencrypted `.zip` archives while
 *   detecting password-protected ZIPs and enforcing zip-slip and total decompression limits
 *   across all entries (including skipped entries).
 * - Decodes text bytes automatically: UTF-8 BOM, UTF-16LE/BE BOM, strict UTF-8,
 *   and `GB18030` (superset of GBK/GB2312) fallback for official Alipay CSV exports.
 */
object BillFileDecoder {
    private val GB18030: Charset = Charset.forName("GB18030")
    private const val BINARY_INSPECT_LIMIT = 4096
    private const val MAX_ZIP_ENTRIES = 100
    private const val MAX_SINGLE_ENTRY_BYTES = 20 * 1024 * 1024
    private const val MAX_TOTAL_INFLATED_BYTES = 25 * 1024 * 1024

    fun detectKind(bytes: ByteArray): BillFileKind {
        if (bytes.isEmpty()) return BillFileKind.EMPTY
        if (XlsxTableReader.isXlsxZip(bytes)) return BillFileKind.XLSX
        if (XlsxTableReader.isZipArchive(bytes)) return BillFileKind.ZIP_ARCHIVE
        if (startsWith(bytes, 0xD0, 0xCF, 0x11, 0xE0)) return BillFileKind.LEGACY_XLS_OR_ENCRYPTED_OFFICE
        if (startsWith(bytes, 0x25, 0x50, 0x44, 0x46, 0x2D)) return BillFileKind.PDF // %PDF-
        if (isUnsupportedArchive(bytes)) return BillFileKind.UNSUPPORTED_ARCHIVE
        if (isImageFile(bytes)) return BillFileKind.IMAGE
        if (hasTextBom(bytes)) return BillFileKind.TEXT
        if (looksBinary(bytes)) return BillFileKind.OTHER_BINARY
        return BillFileKind.TEXT
    }

    fun decodeTextAuto(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        if (startsWith(bytes, 0xEF, 0xBB, 0xBF)) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        if (isUtf16LeBom(bytes)) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        }
        if (startsWith(bytes, 0xFE, 0xFF)) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        }

        val strictUtf8 = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return try {
            strictUtf8.decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: CharacterCodingException) {
            String(bytes, GB18030)
        }
    }

    fun extractBillEntriesFromZip(bytes: ByteArray): BillZipExtractResult {
        if (!XlsxTableReader.isZipArchive(bytes)) return BillZipExtractResult.Corrupted
        if (XlsxTableReader.hasEncryptedFirstLocalHeader(bytes)) return BillZipExtractResult.Encrypted

        // Pre-flight Central Directory check: rejects encrypted, unsafe, oversized, or bill-less
        // archives without inflating a single byte.
        when (val central = ZipArchiveInspector.inspectCentralDirectory(bytes, MAX_ZIP_ENTRIES)) {
            ZipCentralDirectoryResult.TooManyEntries -> return BillZipExtractResult.TooLargeOrUnsafe
            is ZipCentralDirectoryResult.Parsed -> {
                if (central.entries.any { it.isEncrypted }) return BillZipExtractResult.Encrypted
                if (central.entries.any { !isSafeEntryName(it.name) }) return BillZipExtractResult.TooLargeOrUnsafe
                if (central.hasSizeOverflow || central.totalDeclaredUncompressedBytes > MAX_TOTAL_INFLATED_BYTES) {
                    return BillZipExtractResult.TooLargeOrUnsafe
                }
                val hasCandidate = central.entries.any { entry ->
                    !entry.isDirectory && isSupportedBillEntryName(entry.name)
                }
                if (!hasCandidate) return BillZipExtractResult.NoBillEntryFound
            }

            ZipCentralDirectoryResult.Unavailable -> Unit
        }

        // Streaming pass also enforces MAX_TOTAL_INFLATED_BYTES across ALL entries (including
        // skipped ones) so forged central-directory sizes cannot bypass decompression limits.
        return extractBillEntriesWithCharset(bytes, Charsets.UTF_8)
            ?: extractBillEntriesWithCharset(bytes, GB18030)
            ?: BillZipExtractResult.Corrupted
    }

    private fun extractBillEntriesWithCharset(bytes: ByteArray, charset: Charset): BillZipExtractResult? {
        val candidates = mutableListOf<Pair<Int, ExtractedBillEntry>>()
        var entryCount = 0
        var totalInflatedBytes = 0

        try {
            ZipInputStream(ByteArrayInputStream(bytes), charset).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    entryCount++
                    if (entryCount > MAX_ZIP_ENTRIES) {
                        return BillZipExtractResult.TooLargeOrUnsafe
                    }
                    val rawName = entry.name
                    if (!isSafeEntryName(rawName)) {
                        return BillZipExtractResult.TooLargeOrUnsafe
                    }

                    val remaining = MAX_TOTAL_INFLATED_BYTES - totalInflatedBytes
                    if (!entry.isDirectory && isSupportedBillEntryName(rawName)) {
                        val normalizedName = rawName.replace('\\', '/')
                        val entryCap = remaining.coerceAtMost(MAX_SINGLE_ENTRY_BYTES)
                        val entryBytes = ZipArchiveInspector.readBounded(zis, entryCap)
                            ?: return BillZipExtractResult.TooLargeOrUnsafe
                        totalInflatedBytes += entryBytes.size
                        val depth = normalizedName.count { it == '/' }
                        val fileName = normalizedName.substringAfterLast('/')
                        candidates.add(depth to ExtractedBillEntry(fileName = fileName, bytes = entryBytes))
                    } else {
                        // Drain skipped entries with the shared decompression budget so closeEntry()
                        // never inflates an unbounded non-bill entry.
                        val drained = ZipArchiveInspector.drainBounded(zis, remaining)
                        if (drained < 0) {
                            return BillZipExtractResult.TooLargeOrUnsafe
                        }
                        totalInflatedBytes += drained
                    }
                    zis.closeEntry()
                }
            }
        } catch (ex: ZipException) {
            val msg = ex.message.orEmpty()
            return if (msg.contains("encrypt", ignoreCase = true)) {
                BillZipExtractResult.Encrypted
            } else {
                BillZipExtractResult.Corrupted
            }
        } catch (_: IllegalArgumentException) {
            // Non-UTF-8 (e.g. GBK) entry filename in ZIP; allow retry with GB18030.
            return null
        } catch (_: Exception) {
            return BillZipExtractResult.Corrupted
        }

        if (candidates.isEmpty()) {
            return BillZipExtractResult.NoBillEntryFound
        }

        val sorted = candidates.sortedBy { it.first }.map { it.second }
        return BillZipExtractResult.Extracted(sorted)
    }

    private fun isSupportedBillEntryName(rawName: String): Boolean {
        if (isIgnoredMetadataEntry(rawName)) return false
        val lower = rawName.replace('\\', '/').lowercase(Locale.ROOT)
        return lower.endsWith(".csv") || lower.endsWith(".xlsx")
    }

    private fun isSafeEntryName(rawName: String): Boolean {
        if (rawName.isEmpty() || rawName.indexOf('\u0000') >= 0) return false
        val normalized = rawName.replace('\\', '/')
        if (normalized.startsWith('/')) return false
        return normalized.split('/').none { it == ".." }
    }

    private fun isIgnoredMetadataEntry(rawName: String): Boolean {
        val normalized = rawName.replace('\\', '/')
        val segments = normalized.split('/')
        if (segments.any { it.equals("__MACOSX", ignoreCase = true) }) return true
        val baseName = segments.lastOrNull().orEmpty()
        return baseName.startsWith("._") || baseName.startsWith(".")
    }

    private fun isUnsupportedArchive(bytes: ByteArray): Boolean =
        startsWith(bytes, 0x52, 0x61, 0x72, 0x21, 0x1A, 0x07) || // RAR
            startsWith(bytes, 0x37, 0x7A, 0xBC, 0xAF, 0x27, 0x1C) || // 7z
            startsWith(bytes, 0x1F, 0x8B, 0x08) // GZIP

    private fun isImageFile(bytes: ByteArray): Boolean =
        startsWith(bytes, 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) || // PNG
            startsWith(bytes, 0xFF, 0xD8, 0xFF) || // JPEG
            startsWith(bytes, 0x47, 0x49, 0x46, 0x38, 0x37, 0x61) || // GIF87a
            startsWith(bytes, 0x47, 0x49, 0x46, 0x38, 0x39, 0x61) || // GIF89a
            (bytes.size >= 12 &&
                startsWith(bytes, 0x52, 0x49, 0x46, 0x46) && // RIFF
                bytes[8] == 0x57.toByte() &&
                bytes[9] == 0x45.toByte() &&
                bytes[10] == 0x42.toByte() &&
                bytes[11] == 0x50.toByte()) // WEBP

    private fun hasTextBom(bytes: ByteArray): Boolean =
        startsWith(bytes, 0xEF, 0xBB, 0xBF) ||
            isUtf16LeBom(bytes) ||
            startsWith(bytes, 0xFE, 0xFF)

    private fun isUtf16LeBom(bytes: ByteArray): Boolean =
        startsWith(bytes, 0xFF, 0xFE) && !startsWith(bytes, 0xFF, 0xFE, 0x00, 0x00)

    private fun looksBinary(bytes: ByteArray): Boolean {
        val sampleSize = bytes.size.coerceAtMost(BINARY_INSPECT_LIMIT)
        if (sampleSize == 0) return false
        var controlCount = 0
        for (i in 0 until sampleSize) {
            val unsigned = bytes[i].toInt() and 0xFF
            if (unsigned == 0x00) return true
            if (unsigned in 0x01..0x08 ||
                unsigned == 0x0B ||
                unsigned == 0x0C ||
                unsigned in 0x0E..0x1F ||
                unsigned == 0x7F
            ) {
                controlCount++
            }
        }
        return controlCount * 10 > sampleSize
    }

    private fun startsWith(bytes: ByteArray, vararg magic: Int): Boolean {
        if (bytes.size < magic.size) return false
        for (i in magic.indices) {
            if ((bytes[i].toInt() and 0xFF) != magic[i]) return false
        }
        return true
    }
}
