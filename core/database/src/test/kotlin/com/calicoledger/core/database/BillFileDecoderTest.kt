package com.calicoledger.core.database

import com.calicoledger.core.database.csv.BillFileDecoder
import com.calicoledger.core.database.csv.BillFileKind
import com.calicoledger.core.database.csv.BillZipExtractResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.charset.Charset
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BillFileDecoderTest {

    @Test
    fun decodesUtf8WithBomPlainUtf8Utf16BomAndGb18030AlipayCsv() {
        val sample = "交易时间,交易分类,交易对方,商品说明,收/支,金额,收/付款方式,交易状态\n2026-12-26 10:00:00,餐饮美食,瑞幸咖啡,拿铁,支出,19.90,花呗,交易成功"

        val utf8BomBytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + sample.toByteArray(Charsets.UTF_8)
        val decodedBom = BillFileDecoder.decodeTextAuto(utf8BomBytes)
        assertFalse(decodedBom.startsWith("\uFEFF"))
        assertEquals(sample, decodedBom)

        val utf16LeBytes = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + sample.toByteArray(Charsets.UTF_16LE)
        assertEquals(BillFileKind.TEXT, BillFileDecoder.detectKind(utf16LeBytes))
        assertEquals(sample, BillFileDecoder.decodeTextAuto(utf16LeBytes))

        val utf16BeBytes = byteArrayOf(0xFE.toByte(), 0xFF.toByte()) + sample.toByteArray(Charsets.UTF_16BE)
        assertEquals(BillFileKind.TEXT, BillFileDecoder.detectKind(utf16BeBytes))
        assertEquals(sample, BillFileDecoder.decodeTextAuto(utf16BeBytes))

        val plainUtf8 = sample.toByteArray(Charsets.UTF_8)
        assertEquals(sample, BillFileDecoder.decodeTextAuto(plainUtf8))

        val gb18030Bytes = sample.toByteArray(Charset.forName("GB18030"))
        assertEquals(BillFileKind.TEXT, BillFileDecoder.detectKind(gb18030Bytes))
        assertEquals(sample, BillFileDecoder.decodeTextAuto(gb18030Bytes))
    }

    @Test
    fun returnsEmptyStringForEmptyBytes() {
        assertEquals(BillFileKind.EMPTY, BillFileDecoder.detectKind(ByteArray(0)))
        assertEquals("", BillFileDecoder.decodeTextAuto(ByteArray(0)))
    }

    @Test
    fun detectsUnsupportedBinaryAndArchiveFormats() {
        val legacyXls = byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(), 0xA1.toByte(), 0xB1.toByte(), 0x1A, 0xE1.toByte())
        assertEquals(BillFileKind.LEGACY_XLS_OR_ENCRYPTED_OFFICE, BillFileDecoder.detectKind(legacyXls))

        val pdf = "%PDF-1.7\n%binary".toByteArray(Charsets.US_ASCII)
        assertEquals(BillFileKind.PDF, BillFileDecoder.detectKind(pdf))

        val rar = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x01, 0x00)
        assertEquals(BillFileKind.UNSUPPORTED_ARCHIVE, BillFileDecoder.detectKind(rar))

        val sevenZ = byteArrayOf(0x37, 0x7A, 0xBC.toByte(), 0xAF.toByte(), 0x27, 0x1C, 0x00, 0x04)
        assertEquals(BillFileKind.UNSUPPORTED_ARCHIVE, BillFileDecoder.detectKind(sevenZ))

        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00)
        assertEquals(BillFileKind.IMAGE, BillFileDecoder.detectKind(png))

        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
        assertEquals(BillFileKind.IMAGE, BillFileDecoder.detectKind(jpeg))

        val genericBinary = byteArrayOf(0x7F, 0x45, 0x4C, 0x46, 0x00, 0x01, 0x02, 0x03)
        assertEquals(BillFileKind.OTHER_BINARY, BillFileDecoder.detectKind(genericBinary))
    }

    @Test
    fun extractsBillCsvFromUnencryptedZipIncludingGbkChineseFileNamesAndIgnoresMacOsMetadata() {
        val csvPayload = "交易时间,交易对方,金额\n2026-12-26 10:00:00,星巴克,38.00".toByteArray(Charset.forName("GB18030"))
        val zipBytes = buildZip(
            entries = linkedMapOf(
                "__MACOSX/._alipay.csv" to "junk".toByteArray(),
                "支付宝账单明细.csv" to csvPayload,
            ),
            charset = Charset.forName("GB18030"),
        )

        assertEquals(BillFileKind.ZIP_ARCHIVE, BillFileDecoder.detectKind(zipBytes))
        val extracted = BillFileDecoder.extractBillEntriesFromZip(zipBytes)
        assertTrue(extracted is BillZipExtractResult.Extracted)
        val entries = (extracted as BillZipExtractResult.Extracted).entries
        assertEquals(1, entries.size)
        assertEquals("支付宝账单明细.csv", entries.single().fileName)
        assertEquals(
            BillFileDecoder.decodeTextAuto(csvPayload),
            BillFileDecoder.decodeTextAuto(entries.single().bytes),
        )
    }

    @Test
    fun detectsEncryptedZipEmptyZipAndZipSlipTraversal() {
        // Set bit 0 (encrypted flag) in the ZIP local file header.
        val plainZip = buildZip(mapOf("alipay.csv" to "test".toByteArray()))
        val encryptedZip = plainZip.copyOf()
        encryptedZip[6] = (encryptedZip[6].toInt() or 0x01).toByte()
        assertEquals(BillFileKind.ZIP_ARCHIVE, BillFileDecoder.detectKind(encryptedZip))
        assertEquals(BillZipExtractResult.Encrypted, BillFileDecoder.extractBillEntriesFromZip(encryptedZip))

        val noBillZip = buildZip(mapOf("readme.txt" to "hello".toByteArray()))
        assertEquals(BillFileKind.ZIP_ARCHIVE, BillFileDecoder.detectKind(noBillZip))
        assertEquals(BillZipExtractResult.NoBillEntryFound, BillFileDecoder.extractBillEntriesFromZip(noBillZip))

        val traversalZip = buildZip(mapOf("../evil.csv" to "x".toByteArray()))
        assertEquals(BillZipExtractResult.TooLargeOrUnsafe, BillFileDecoder.extractBillEntriesFromZip(traversalZip))
    }

    @Test
    fun rejectsZipWithHighlyCompressedOversizedSkippedNonBillEntryBothViaCentralDirAndStreaming() {
        // 26 MiB of zeros compresses to ~26 KiB inside a tiny ZIP, exceeding the 25 MiB cap.
        val oversizedEntryBytes = ByteArray(26 * 1024 * 1024)
        val validCsv = "交易时间,交易对方,收/支,金额,交易状态\n2026-12-26 10:00:00,星巴克,支出,38.00,交易成功"
            .toByteArray(Charsets.UTF_8)
        val zipWithOversizedSkippedEntry = buildZip(
            linkedMapOf(
                "readme.txt" to oversizedEntryBytes,
                "alipay.csv" to validCsv,
            ),
        )
        assertTrue(
            "Expected highly compressed ZIP (<256 KiB), actual=${zipWithOversizedSkippedEntry.size}",
            zipWithOversizedSkippedEntry.size < 256 * 1024,
        )

        // Central-directory fast path rejects without inflating.
        assertEquals(BillFileKind.ZIP_ARCHIVE, BillFileDecoder.detectKind(zipWithOversizedSkippedEntry))
        assertEquals(
            BillZipExtractResult.TooLargeOrUnsafe,
            BillFileDecoder.extractBillEntriesFromZip(zipWithOversizedSkippedEntry),
        )

        // Even when EOCD is corrupted/forged so central-directory pre-check is unavailable,
        // the streaming pass must still cap inflation on skipped entries via drainBounded.
        val forgedNoEocdZip = invalidateEocd(zipWithOversizedSkippedEntry)
        assertEquals(BillFileKind.ZIP_ARCHIVE, BillFileDecoder.detectKind(forgedNoEocdZip))
        assertEquals(
            BillZipExtractResult.TooLargeOrUnsafe,
            BillFileDecoder.extractBillEntriesFromZip(forgedNoEocdZip),
        )
    }

    private fun invalidateEocd(zipBytes: ByteArray): ByteArray {
        val copy = zipBytes.copyOf()
        for (i in (copy.size - 22) downTo 0) {
            if (copy[i] == 0x50.toByte() &&
                copy[i + 1] == 0x4B.toByte() &&
                copy[i + 2] == 0x05.toByte() &&
                copy[i + 3] == 0x06.toByte()
            ) {
                copy[i] = 0x00
                break
            }
        }
        return copy
    }

    private fun buildZip(
        entries: Map<String, ByteArray>,
        charset: Charset = Charsets.UTF_8,
    ): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos, charset).use { zos ->
            entries.forEach { (name, content) ->
                zos.putNextEntry(ZipEntry(name))
                zos.write(content)
                zos.closeEntry()
            }
        }
        return baos.toByteArray()
    }
}
