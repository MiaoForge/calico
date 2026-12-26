package com.calicoledger.core.database

import com.calicoledger.core.database.csv.ExternalBillCsvParser
import com.calicoledger.core.database.csv.ExternalBillType
import com.calicoledger.core.database.csv.XlsxTableReader
import com.calicoledger.core.model.CurrencyCode
import com.calicoledger.core.model.CurrencyConverter
import com.calicoledger.core.model.CurrencyRate
import com.calicoledger.core.model.TransactionCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class XlsxTableReaderTest {

    @Test
    fun readsMinimalWeChatXlsxWithSparseCellsAndSerialDates() {
        val sharedStrings = listOf(
            "微信支付账单明细",
            "交易时间",
            "交易类型",
            "交易对方",
            "商品",
            "收/支",
            "金额(元)",
            "支付方式",
            "当前状态",
            "交易单号",
            "商户消费",
            "示例咖啡店",
            "手冲美式",
            "支出",
            "¥28.50",
            "零钱",
            "支付成功",
            "TXN_SYNTH_001",
            "/",
            "已全额退款",
            "TXN_SYNTH_002",
        )

        val sharedStringsXml = buildString {
            append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
            append("""<sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
            sharedStrings.forEach { text ->
                append("<si><t>").append(text).append("</t></si>")
            }
            append("</sst>")
        }

        // Excel serial date 45945.5 -> 2025-10-15 12:00:00
        val sheet1Xml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <sheetData>
                <row r="1"><c r="A1" t="s"><v>0</v></c></row>
                <row r="2">
                  <c r="A2" t="s"><v>1</v></c>
                  <c r="B2" t="s"><v>2</v></c>
                  <c r="C2" t="s"><v>3</v></c>
                  <c r="D2" t="s"><v>4</v></c>
                  <c r="E2" t="s"><v>5</v></c>
                  <c r="F2" t="s"><v>6</v></c>
                  <c r="G2" t="s"><v>7</v></c>
                  <c r="H2" t="s"><v>8</v></c>
                  <c r="K2" t="s"><v>9</v></c>
                </row>
                <row r="3">
                  <c r="A3"><v>45945.5</v></c>
                  <c r="B3" t="s"><v>10</v></c>
                  <c r="C3" t="s"><v>11</v></c>
                  <c r="D3" t="s"><v>12</v></c>
                  <c r="E3" t="s"><v>13</v></c>
                  <c r="F3" t="s"><v>14</v></c>
                  <c r="G3" t="s"><v>15</v></c>
                  <c r="H3" t="s"><v>16</v></c>
                  <c r="K3" t="s"><v>17</v></c>
                </row>
                <row r="4">
                  <c r="A4"><v>45945.75</v></c>
                  <c r="B4" t="s"><v>10</v></c>
                  <c r="C4" t="s"><v>11</v></c>
                  <c r="D4" t="s"><v>18</v></c>
                  <c r="E4" t="s"><v>13</v></c>
                  <c r="F4" t="s"><v>14</v></c>
                  <c r="G4" t="s"><v>15</v></c>
                  <c r="H4" t="s"><v>19</v></c>
                  <c r="K4" t="s"><v>20</v></c>
                </row>
              </sheetData>
            </worksheet>
        """.trimIndent()

        val xlsxBytes = buildZip(
            mapOf(
                "xl/sharedStrings.xml" to sharedStringsXml.toByteArray(Charsets.UTF_8),
                "xl/worksheets/sheet1.xml" to sheet1Xml.toByteArray(Charsets.UTF_8),
            ),
        )

        assertTrue(XlsxTableReader.isXlsxZip(xlsxBytes))
        assertFalse(XlsxTableReader.isXlsxZip("plain,csv".toByteArray(Charsets.UTF_8)))

        val rows = XlsxTableReader.readFirstSheetRows(xlsxBytes)
        assertEquals(4, rows.size)
        // Verify sparse cells I/J stayed blank and K landed at index 10.
        assertEquals("交易单号", rows[1][10])
        assertEquals("", rows[1][8])
        assertEquals("", rows[1][9])

        val zone = ZoneId.of("Asia/Shanghai")
        val parser = ExternalBillCsvParser(
            primaryCurrency = CurrencyCode.CNY,
            currencyConverter = CurrencyConverter(
                listOf(CurrencyRate(CurrencyCode.CNY, CurrencyCode.CNY, "1", 0L)),
            ),
            zoneId = zone,
        )
        val result = parser.parseRows(rows)
        assertEquals(ExternalBillType.WECHAT_PAY, result.billType)
        assertEquals(1, result.transactions.size)
        assertEquals(1, result.skippedRows) // refunded row skipped
        assertTrue(result.errors.isEmpty())

        val txn = result.transactions.single()
        assertEquals("wx-TXN_SYNTH_001", txn.id)
        assertEquals("示例咖啡店", txn.merchant)
        assertEquals(2850L, txn.originalAmountMinor)
        assertEquals(CurrencyCode.CNY, txn.originalCurrency)
        assertEquals(TransactionCategory.FOOD, txn.category)
        assertEquals(
            LocalDateTime.of(2025, 10, 15, 12, 0, 0).atZone(zone).toInstant().toEpochMilli(),
            txn.timestampEpochMs,
        )
    }

    private fun buildZip(entries: Map<String, ByteArray>): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            entries.forEach { (name, content) ->
                zos.putNextEntry(ZipEntry(name))
                zos.write(content)
                zos.closeEntry()
            }
        }
        return baos.toByteArray()
    }
}
