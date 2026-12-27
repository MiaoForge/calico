package com.calicoledger.app

import com.calicoledger.app.data.CsvImportHelper
import com.calicoledger.app.data.UserPreferences
import com.calicoledger.app.data.UserPreferencesRepository
import com.calicoledger.app.di.ExternalBillCsvParserFactory
import com.calicoledger.capture.base.CaptureDiagRecorder
import com.calicoledger.core.database.csv.DualCurrencyCsvCodec
import com.calicoledger.core.database.csv.ExternalBillCsvParser
import com.calicoledger.core.database.repository.DefaultCurrencyRates
import com.calicoledger.core.database.repository.LedgerRepository
import com.calicoledger.core.model.CurrencyCode
import com.calicoledger.core.model.Transaction
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.charset.Charset
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class CsvImportHelperTest {

    private lateinit var ledgerRepository: LedgerRepository
    private lateinit var preferencesRepository: UserPreferencesRepository
    private lateinit var diagRecorder: CaptureDiagRecorder
    private lateinit var recordedDiagLines: MutableList<String>
    private lateinit var helper: CsvImportHelper

    @Before
    fun setUp() {
        ledgerRepository = mockk(relaxed = true)
        preferencesRepository = mockk()
        diagRecorder = mockk()
        recordedDiagLines = mutableListOf()

        every { diagRecorder.record(any()) } answers {
            recordedDiagLines.add(firstArg())
        }
        coEvery { preferencesRepository.current() } returns UserPreferences(primaryCurrency = CurrencyCode.CNY)
        coEvery { ledgerRepository.observeAllTransactions() } returns flowOf(emptyList())
        coEvery { ledgerRepository.getCurrencyRates() } returns DefaultCurrencyRates.seedRates(1_000L)

        helper = CsvImportHelper(
            ledgerRepository = ledgerRepository,
            preferencesRepository = preferencesRepository,
            dualCurrencyCsvCodec = DualCurrencyCsvCodec(),
            externalBillCsvParserFactory = ExternalBillCsvParserFactory { primaryCurrency, converter ->
                ExternalBillCsvParser(primaryCurrency = primaryCurrency, currencyConverter = converter)
            },
            diagRecorder = diagRecorder,
        )
    }

    @Test
    fun importsUnencryptedZipContainingGb18030ClassicAlipayCsvWithoutLoggingPii() = runTest {
        val classicAlipayCsv = """
            支付宝交易记录明细查询
            ---------------------------------交易记录明细列表------------------------------------
            交易号,商家订单号,交易创建时间,付款时间,交易对方,商品名称,金额（元）,收/支,交易状态,备注,
            202612260001,M001,2026-12-26 12:00:00,2026-12-26 12:00:05,隐私商户名称,秘密商品,42.50,支出,交易成功,备注,
        """.trimIndent()
        val zipBytes = buildZip(
            mapOf("支付宝账单.csv" to classicAlipayCsv.toByteArray(Charset.forName("GB18030"))),
            charset = Charset.forName("GB18030"),
        )

        val persisted = slot<List<Transaction>>()
        coEvery { ledgerRepository.importTransactions(capture(persisted), any()) } returns Unit

        val summary = helper.importBillBytes(zipBytes)
        assertEquals(1, summary.importedCount)
        assertEquals("支付宝账单", summary.formatLabel)
        assertTrue(summary.toUserMessage().contains("已从「支付宝账单」导入 1 笔"))

        coVerify(exactly = 1) { ledgerRepository.importTransactions(any(), any()) }
        assertEquals("隐私商户名称", persisted.captured.single().merchant)
        assertEquals(4250L, persisted.captured.single().originalAmountMinor)

        // Privacy invariant: diag logs must never leak merchant names, amounts, or file contents.
        assertTrue(recordedDiagLines.isNotEmpty())
        recordedDiagLines.forEach { line ->
            assertFalse(line.contains("隐私商户名称"))
            assertFalse(line.contains("秘密商品"))
            assertFalse(line.contains("42.50"))
            assertFalse(line.contains("支付宝账单.csv"))
        }
    }

    @Test
    fun returnsActionableChineseErrorsForEncryptedZipEmptyZipBinaryAndUnknownCsvHeader() = runTest {
        // Encrypted ZIP (standard WeChat/Alipay export archive)
        val plainZip = buildZip(mapOf("wechat.csv" to "placeholder".toByteArray()))
        val encryptedZip = plainZip.copyOf().apply { this[6] = (this[6].toInt() or 0x01).toByte() }
        val encryptedMsg = helper.importBillBytes(encryptedZip).toUserMessage()
        assertTrue(encryptedMsg.contains("加密压缩包"))
        assertTrue(encryptedMsg.contains("密码"))

        // Empty/non-bill ZIP
        val emptyZip = buildZip(mapOf("readme.txt" to "hello".toByteArray()))
        val emptyZipMsg = helper.importBillBytes(emptyZip).toUserMessage()
        assertTrue(emptyZipMsg.contains("未找到账单文件"))

        // Legacy .xls (OLE2)
        val xlsBytes = byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(), 0xA1.toByte(), 0xB1.toByte(), 0x1A, 0xE1.toByte())
        val xlsMsg = helper.importBillBytes(xlsBytes).toUserMessage()
        assertTrue(xlsMsg.contains(".xls"))
        assertTrue(xlsMsg.contains(".xlsx"))

        // PDF
        val pdfMsg = helper.importBillBytes("%PDF-1.7\nbody".toByteArray()).toUserMessage()
        assertTrue(pdfMsg.contains("PDF"))

        // Image (PNG)
        val pngBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00)
        val pngMsg = helper.importBillBytes(pngBytes).toUserMessage()
        assertTrue(pngMsg.contains("截图记账"))

        // Unrecognized CSV header
        val unknownCsv = "Date,Item,Price\n2026-12-26,Latte,28.00".toByteArray(Charsets.UTF_8)
        val unknownMsg = helper.importBillBytes(unknownCsv).toUserMessage()
        assertFalse(unknownMsg.contains("Unrecognized WeChat Pay or Alipay bill header"))
        assertTrue(unknownMsg.contains("无法识别账单表头"))
        assertTrue(unknownMsg.contains("微信支付"))
        assertTrue(unknownMsg.contains("支付宝"))
    }

    @Test
    fun importsUnencryptedZipContainingWeChatXlsxAndSkipsUnrecognizedSiblingCsv() = runTest {
        val sharedStringsXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <si><t>交易时间</t></si>
              <si><t>交易对方</t></si>
              <si><t>收/支</t></si>
              <si><t>金额（元）</t></si>
              <si><t>支付方式</t></si>
              <si><t>当前状态</t></si>
              <si><t>交易单号</t></si>
              <si><t>2026-12-26 09:30:00</t></si>
              <si><t>示例书店</t></si>
              <si><t>支出</t></si>
              <si><t>¥56.00</t></si>
              <si><t>零钱</t></si>
              <si><t>支付成功</t></si>
              <si><t>WX_ZIP_001</t></si>
            </sst>
        """.trimIndent()
        val sheetXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <sheetData>
                <row r="1">
                  <c r="A1" t="s"><v>0</v></c>
                  <c r="B1" t="s"><v>1</v></c>
                  <c r="C1" t="s"><v>2</v></c>
                  <c r="D1" t="s"><v>3</v></c>
                  <c r="E1" t="s"><v>4</v></c>
                  <c r="F1" t="s"><v>5</v></c>
                  <c r="G1" t="s"><v>6</v></c>
                </row>
                <row r="2">
                  <c r="A2" t="s"><v>7</v></c>
                  <c r="B2" t="s"><v>8</v></c>
                  <c r="C2" t="s"><v>9</v></c>
                  <c r="D2" t="s"><v>10</v></c>
                  <c r="E2" t="s"><v>11</v></c>
                  <c r="F2" t="s"><v>12</v></c>
                  <c r="G2" t="s"><v>13</v></c>
                </row>
              </sheetData>
            </worksheet>
        """.trimIndent()
        val xlsxBytes = buildZip(
            mapOf(
                "[Content_Types].xml" to "<Types/>".toByteArray(Charsets.UTF_8),
                "xl/workbook.xml" to "<workbook/>".toByteArray(Charsets.UTF_8),
                "xl/sharedStrings.xml" to sharedStringsXml.toByteArray(Charsets.UTF_8),
                "xl/worksheets/sheet1.xml" to sheetXml.toByteArray(Charsets.UTF_8),
            ),
        )
        val outerZip = buildZip(
            linkedMapOf(
                "summary.csv" to "Note,Count\nTotal,1".toByteArray(Charsets.UTF_8),
                "微信支付账单.xlsx" to xlsxBytes,
            ),
        )

        val persisted = slot<List<Transaction>>()
        coEvery { ledgerRepository.importTransactions(capture(persisted), any()) } returns Unit

        val summary = helper.importBillBytes(outerZip)
        assertEquals(1, summary.importedCount)
        assertEquals("微信支付账单", summary.formatLabel)
        assertEquals("wx-WX_ZIP_001", persisted.captured.single().id)
        assertEquals(5600L, persisted.captured.single().originalAmountMinor)
    }

    @Test
    fun importsCalicoStandardDualCurrencyCsvCaseInsensitively() = runTest {
        val calicoCsv = """
            ID,TIMESTAMP_MS,ORIGINAL_AMOUNT,ORIGINAL_CURRENCY,FX_RATE,PRIMARY_AMOUNT,PRIMARY_CURRENCY,MERCHANT,CATEGORY,ACCOUNT,MERGED_SOURCES,IS_EXPENSE,IS_CONFIRMED,NOTE
            calico-1,1735167000000,68.00,HKD,0.9235,62.80,CNY,Pacific Coffee,FOOD,信用卡,CSV_IMPORT,true,true,香港
        """.trimIndent()

        val persisted = slot<List<Transaction>>()
        coEvery { ledgerRepository.importTransactions(capture(persisted), any()) } returns Unit

        val summary = helper.importBillBytes(calicoCsv.toByteArray(Charsets.UTF_8))
        assertEquals(1, summary.importedCount)
        assertEquals("三花标准双币 CSV", summary.formatLabel)
        assertEquals("calico-1", persisted.captured.single().id)
        assertEquals(CurrencyCode.HKD, persisted.captured.single().originalCurrency)
        assertEquals(6280L, persisted.captured.single().primaryAmountMinor)
    }

    @Test
    fun importsAllRecognizedBillEntriesInMultiCsvZipAndAggregatesSummaries() = runTest {
        val storedTransactions = mutableListOf<Transaction>()
        every { ledgerRepository.observeAllTransactions() } answers { flowOf(storedTransactions.toList()) }
        coEvery { ledgerRepository.importTransactions(any(), any()) } answers {
            val batch = firstArg<List<Transaction>>()
            storedTransactions.addAll(batch)
        }

        val novCsv = """
            交易时间,交易分类,交易对方,商品说明,收/支,金额,收/付款方式,交易状态,交易订单号,商家订单号,备注
            2026-11-15 12:00:00,餐饮美食,星巴克,美式,支出,32.00,花呗,交易成功,202611150001,S1,
        """.trimIndent()
        val decCsv = """
            交易时间,交易分类,交易对方,商品说明,收/支,金额,收/付款方式,交易状态,交易订单号,商家订单号,备注
            2026-11-15 12:00:00,餐饮美食,星巴克,美式,支出,32.00,花呗,交易成功,202611150001,S1,
            2026-12-10 18:30:00,交通出行,深圳地铁,乘车,支出,6.00,花呗,交易成功,202612100002,S2,
        """.trimIndent()
        val multiZip = buildZip(
            linkedMapOf(
                "alipay_2026_11.csv" to novCsv.toByteArray(Charsets.UTF_8),
                "alipay_2026_12.csv" to decCsv.toByteArray(Charsets.UTF_8),
            ),
        )

        val summary = helper.importBillBytes(multiZip)
        assertEquals(2, summary.importedCount)
        assertEquals(1, summary.duplicateCount)
        assertEquals("支付宝账单", summary.formatLabel)
        assertEquals(listOf("ali-202611150001", "ali-202612100002"), storedTransactions.map { it.id })
        assertTrue(summary.toUserMessage().contains("导入 2 笔"))
        assertTrue(summary.toUserMessage().contains("去重跳过 1 笔"))
    }

    @Test
    fun continuesImportingLaterBillEntriesWhenEarlierRecognizedCsvInZipHasOnlyHeaders() = runTest {
        val storedTransactions = mutableListOf<Transaction>()
        every { ledgerRepository.observeAllTransactions() } answers { flowOf(storedTransactions.toList()) }
        coEvery { ledgerRepository.importTransactions(any(), any()) } answers {
            storedTransactions.addAll(firstArg<List<Transaction>>())
        }

        val headerOnlyAlipayCsv =
            "交易时间,交易分类,交易对方,商品说明,收/支,金额,收/付款方式,交易状态,交易订单号,商家订单号,备注"
        val populatedWeChatCsv = """
            交易时间,交易类型,交易对方,商品,收/支,金额(元),支付方式,当前状态,交易单号,商户单号,备注
            2026-12-26 09:00:00,商户消费,瑞幸咖啡,拿铁,支出,¥19.90,零钱,支付成功,4200009001,M9,/
        """.trimIndent()
        val mixedZip = buildZip(
            linkedMapOf(
                "01_alipay_empty.csv" to headerOnlyAlipayCsv.toByteArray(Charsets.UTF_8),
                "02_wechat_dec.csv" to populatedWeChatCsv.toByteArray(Charsets.UTF_8),
            ),
        )

        val summary = helper.importBillBytes(mixedZip)
        assertEquals(1, summary.importedCount)
        assertEquals("微信支付账单", summary.formatLabel)
        assertEquals(listOf("wx-4200009001"), storedTransactions.map { it.id })
    }

    @Test
    fun keepsDistinctSameAmountTransactionsWithinWindowAcrossSeparateZipCsvs() = runTest {
        val storedTransactions = mutableListOf<Transaction>()
        every { ledgerRepository.observeAllTransactions() } answers { flowOf(storedTransactions.toList()) }
        coEvery { ledgerRepository.importTransactions(any(), any()) } answers {
            storedTransactions.addAll(firstArg<List<Transaction>>())
        }

        val firstCsv = """
            交易时间,交易分类,交易对方,商品说明,收/支,金额,收/付款方式,交易状态,交易订单号,商家订单号,备注
            2026-12-26 10:00:00,餐饮美食,商户甲,早餐,支出,10.00,花呗,交易成功,1001,S1,
        """.trimIndent()
        val secondCsv = """
            交易时间,交易分类,交易对方,商品说明,收/支,金额,收/付款方式,交易状态,交易订单号,商家订单号,备注
            2026-12-26 10:01:00,餐饮美食,商户乙,饮品,支出,10.00,花呗,交易成功,1002,S2,
        """.trimIndent()
        val multiZip = buildZip(
            linkedMapOf(
                "part_1.csv" to firstCsv.toByteArray(Charsets.UTF_8),
                "part_2.csv" to secondCsv.toByteArray(Charsets.UTF_8),
            ),
        )

        val summary = helper.importBillBytes(multiZip)
        assertEquals(2, summary.importedCount)
        assertEquals(0, summary.duplicateCount)
        assertEquals(0, summary.mergedCount)
        assertEquals(listOf("ali-1001", "ali-1002"), storedTransactions.map { it.id })
        coVerify(exactly = 1) { ledgerRepository.importTransactions(any(), any()) }
    }

    @Test
    fun rejectsZipWithOversizedSkippedNonBillEntryCleanlyInChinese() = runTest {
        val validCsv = """
            交易时间,交易分类,交易对方,商品说明,收/支,金额,收/付款方式,交易状态,交易订单号
            2026-12-26 10:00:00,餐饮美食,瑞幸咖啡,拿铁,支出,19.90,花呗,交易成功,202612260099
        """.trimIndent()
        val zipWithHugeSkippedFile = buildZip(
            linkedMapOf(
                "readme.txt" to ByteArray(26 * 1024 * 1024),
                "alipay.csv" to validCsv.toByteArray(Charsets.UTF_8),
            ),
        )

        val summary = helper.importBillBytes(zipWithHugeSkippedFile)
        assertEquals(0, summary.importedCount)
        assertTrue(summary.toUserMessage().contains("过大或格式异常"))
        coVerify(exactly = 0) { ledgerRepository.importTransactions(any(), any()) }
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
