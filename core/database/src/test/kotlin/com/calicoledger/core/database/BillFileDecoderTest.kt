package com.calicoledger.core.database

import com.calicoledger.core.database.csv.BillFileDecoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.nio.charset.Charset

class BillFileDecoderTest {

    @Test
    fun decodesUtf8WithBomPlainUtf8AndGb18030AlipayCsv() {
        val sample = "交易时间,交易分类,交易对方,商品说明,收/支,金额,收/付款方式,交易状态\n2026-12-26 10:00:00,餐饮美食,瑞幸咖啡,拿铁,支出,19.90,花呗,交易成功"

        val utf8BomBytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + sample.toByteArray(Charsets.UTF_8)
        val decodedBom = BillFileDecoder.decodeTextAuto(utf8BomBytes)
        assertFalse(decodedBom.startsWith("\uFEFF"))
        assertEquals(sample, decodedBom)

        val plainUtf8 = sample.toByteArray(Charsets.UTF_8)
        assertEquals(sample, BillFileDecoder.decodeTextAuto(plainUtf8))

        val gb18030Bytes = sample.toByteArray(Charset.forName("GB18030"))
        assertEquals(sample, BillFileDecoder.decodeTextAuto(gb18030Bytes))
    }

    @Test
    fun returnsEmptyStringForEmptyBytes() {
        assertEquals("", BillFileDecoder.decodeTextAuto(ByteArray(0)))
    }
}
