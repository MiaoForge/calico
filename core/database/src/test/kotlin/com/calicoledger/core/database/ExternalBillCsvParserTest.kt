package com.calicoledger.core.database

import com.calicoledger.core.database.csv.BillFileDecoder
import com.calicoledger.core.database.csv.ExternalBillCsvParser
import com.calicoledger.core.database.csv.ExternalBillType
import com.calicoledger.core.database.repository.DefaultCurrencyRates
import com.calicoledger.core.model.CaptureSource
import com.calicoledger.core.model.CurrencyCode
import com.calicoledger.core.model.CurrencyConverter
import com.calicoledger.core.model.TransactionCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.Charset
import java.time.LocalDateTime
import java.time.ZoneId

class ExternalBillCsvParserTest {

    private val converter = CurrencyConverter(DefaultCurrencyRates.seedRates(updatedAtEpochMs = 1_000L))
    private val parser = ExternalBillCsvParser(
        primaryCurrency = CurrencyCode.CNY,
        currencyConverter = converter,
    )

    @Test
    fun parsesWeChatPayBillAndFiltersNonCountedRows() {
        val wechatCsv = "\uFEFF" + """
            微信支付账单明细
            微信昵称：[示例用户]
            起始时间：[2026-12-01 00:00:00] 终止时间：[2026-12-31 23:59:59]
            ----------------------微信支付账单明细列表--------------------
            交易时间,交易类型,交易对方,商品,收/支,金额(元),支付方式,当前状态,交易单号,商户单号,备注
            2026-12-26 08:30:15,商户消费,星巴克咖啡,美式咖啡,支出,¥38.00,招商银行信用卡(8842),支付成功,4200001001,M001,/
            2026-12-26 12:00:00,零钱通转入,零钱通,转入,不计收支,¥500.00,零钱,已存入零钱,4200001002,/,/
            2026-12-26 15:20:00,转账,某客户,服务费,收入,"¥1,200.50",零钱,已存入零钱,4200001003,/,尾款
            2026-12-26 16:00:00,商户消费,淘宝,退款订单,支出,¥99.00,零钱,已全额退款,4200001004,M004,/
        """.trimIndent()

        val result = parser.parse(wechatCsv)
        assertEquals(ExternalBillType.WECHAT_PAY, result.billType)
        assertEquals(2, result.transactions.size)
        assertEquals(2, result.skippedRows)
        assertTrue(result.errors.isEmpty())

        val coffee = result.transactions[0]
        assertEquals("wx-4200001001", coffee.id)
        assertEquals(3800L, coffee.originalAmountMinor)
        assertEquals(3800L, coffee.primaryAmountMinor)
        assertEquals(CurrencyCode.CNY, coffee.originalCurrency)
        assertEquals("1", coffee.fxRateSnapshot)
        assertEquals("星巴克咖啡", coffee.merchant)
        assertEquals(TransactionCategory.FOOD, coffee.category)
        assertEquals(listOf(CaptureSource.CSV_IMPORT), coffee.mergedSources)
        assertTrue(coffee.isExpense)

        val income = result.transactions[1]
        assertEquals(120050L, income.originalAmountMinor)
        assertFalse(income.isExpense)
        assertEquals(TransactionCategory.INCOME, income.category)

        // Re-importing the exact same bill generates identical deterministic IDs.
        val reimported = parser.parse(wechatCsv)
        assertEquals(result.transactions.map { it.id }, reimported.transactions.map { it.id })
    }

    @Test
    fun parsesWeChatPayBillWithFullWidthParensSpacesBomAndTrailingCommas() {
        val wechatCsv = "\uFEFF" + """
            微信支付账单明细,,,,,,,,
            ----------------------微信支付账单明细列表--------------------,,,,,,,,
            "${'\uFEFF'}交易时间 ",交易类型, 交易对方${'\u3000'},商品, 收／支 , 金额（元） ,支付方式,当前状态,交易单号,商户单号,备注,
            2026/1/5 8:05,商户消费,瑞幸咖啡,24"杯生椰拿铁,支出,￥ 19.90,零钱,支付成功,'4200002001	,M002,/,
        """.trimIndent()

        val result = parser.parse(wechatCsv)
        assertEquals(ExternalBillType.WECHAT_PAY, result.billType)
        assertEquals(1, result.transactions.size)
        assertTrue(result.errors.isEmpty())

        val txn = result.transactions.single()
        assertEquals("wx-4200002001", txn.id)
        assertEquals(1990L, txn.originalAmountMinor)
        assertEquals("瑞幸咖啡", txn.merchant)
        assertEquals("24\"杯生椰拿铁", txn.note)
        assertEquals(TransactionCategory.FOOD, txn.category)
        assertEquals(
            LocalDateTime.of(2026, 1, 5, 8, 5, 0)
                .atZone(ZoneId.of("Asia/Shanghai"))
                .toInstant()
                .toEpochMilli(),
            txn.timestampEpochMs,
        )
    }

    @Test
    fun parsesAlipayBillWithForeignCurrencyAndFiltersClosedOrders() {
        val alipayCsv = """
            支付宝交易记录明细查询
            账号：[anonymized]
            ------------------------支付宝（中国）网络技术有限公司  电子客户回单------------------------
            交易时间,交易分类,交易对方,对方账号,商品说明,收/支,金额,收/付款方式,交易状态,交易订单号,商家订单号,备注
            2026-12-25 19:15:00,餐饮美食,海底捞火锅,***,晚餐,支出,268.00,花呗,交易成功,202612250001,S001,
            2026-12-25 20:00:00,日用百货,盒马鲜生,***,生鲜,支出,55.00,余额宝,交易关闭,202612250002,S002,
            2026-12-25 21:00:00,其他,余额宝,***,转入,不计收支,1000.00,招商银行,交易成功,202612250003,/,
            2026-12-25 22:30:00,文化休闲,Pacific Coffee,***,HKD coffee,支出,HK$ 68.00,招商银行信用卡,交易成功,202612250004,S004,香港出差
        """.trimIndent()

        val result = parser.parse(alipayCsv)
        assertEquals(ExternalBillType.ALIPAY, result.billType)
        assertEquals(2, result.transactions.size)
        assertEquals(2, result.skippedRows)
        assertTrue(result.errors.isEmpty())

        val hotpot = result.transactions[0]
        assertEquals("ali-202612250001", hotpot.id)
        assertEquals(26800L, hotpot.primaryAmountMinor)
        assertEquals(TransactionCategory.FOOD, hotpot.category)

        val hkdCoffee = result.transactions[1]
        assertEquals("ali-202612250004", hkdCoffee.id)
        assertEquals(CurrencyCode.HKD, hkdCoffee.originalCurrency)
        assertEquals(6800L, hkdCoffee.originalAmountMinor)
        assertEquals("0.9235", hkdCoffee.fxRateSnapshot)
        assertEquals(6280L, hkdCoffee.primaryAmountMinor)
        assertEquals(CurrencyCode.CNY, hkdCoffee.primaryCurrency)
    }

    @Test
    fun parsesClassicGb18030AlipayCsvWithPaddedHeadersFullWidthAmountAndCreateTime() {
        val classicAlipayCsv = """
            支付宝交易记录明细查询
            账号:[anonymized]
            起始日期:[2026-12-01 00:00:00]    终止日期:[2026-12-31 23:59:59]
            ---------------------------------交易记录明细列表------------------------------------
            交易号                  ,商家订单号               ,交易创建时间              ,付款时间                ,最近修改时间              ,交易来源地     ,类型              ,交易对方            ,商品名称                ,金额（元）   ,收/支     ,交易状态    ,服务费（元）   ,成功退款（元）  ,备注                  ,资金状态     ,
            2026122000001001	    ,M2026122001	         ,2026-12-20 11:20:00     ,2026-12-20 11:20:05   ,2026-12-20 11:20:05     ,支付宝网站    ,即时到账交易      ,美团外卖            ,午餐套餐                ,36.50       ,支出      ,交易成功    ,0.00         ,0.00          ,工作日午餐            ,已支出       ,
            2026122000001002	    ,M2026122002	         ,2026-12-20 14:00:00     ,                      ,2026-12-20 14:00:00     ,手机客户端    ,即时到账交易      ,示例公司            ,兼职报酬                ,500.00      ,收入      ,交易成功    ,0.00         ,0.00          ,                      ,已收入       ,
            2026122000001003	    ,M2026122003	         ,2026-12-20 16:00:00     ,2026-12-20 16:00:01   ,2026-12-20 16:00:01     ,手机客户端    ,即时到账交易      ,余额宝              ,余额宝转入              ,1000.00     ,          ,交易成功    ,0.00         ,0.00          ,                      ,资金转移     ,
            2026122000001004	    ,M2026122004	         ,2026-12-20 18:00:00     ,                      ,2026-12-20 18:05:00     ,手机客户端    ,担保交易          ,示例商户            ,取消订单                ,88.00       ,支出      ,交易关闭    ,0.00         ,0.00          ,                      ,已关闭       ,
            ------------------------------------------------------------------------------------
            共4笔记录
            已收入:1笔 500.00元
            已支出:1笔 36.50元
        """.trimIndent()

        val gb18030Bytes = classicAlipayCsv.toByteArray(Charset.forName("GB18030"))
        val decoded = BillFileDecoder.decodeTextAuto(gb18030Bytes)
        val result = parser.parse(decoded)

        assertEquals(ExternalBillType.ALIPAY, result.billType)
        assertEquals(2, result.transactions.size)
        assertTrue(result.errors.isEmpty())

        val lunch = result.transactions[0]
        assertEquals("ali-2026122000001001", lunch.id)
        assertEquals(3650L, lunch.originalAmountMinor)
        assertEquals("美团外卖", lunch.merchant)
        assertEquals("支付宝", lunch.account)
        assertEquals(TransactionCategory.FOOD, lunch.category)
        assertEquals("午餐套餐，工作日午餐", lunch.note)
        assertTrue(lunch.isExpense)
        // Uses 付款时间 when present.
        assertEquals(
            LocalDateTime.of(2026, 12, 20, 11, 20, 5)
                .atZone(ZoneId.of("Asia/Shanghai"))
                .toInstant()
                .toEpochMilli(),
            lunch.timestampEpochMs,
        )

        val income = result.transactions[1]
        assertEquals("ali-2026122000001002", income.id)
        assertEquals(50000L, income.originalAmountMinor)
        assertFalse(income.isExpense)
        assertEquals(TransactionCategory.SIDE_HUSTLE, income.category)
        // Falls back to 交易创建时间 when 付款时间 is blank.
        assertEquals(
            LocalDateTime.of(2026, 12, 20, 14, 0, 0)
                .atZone(ZoneId.of("Asia/Shanghai"))
                .toInstant()
                .toEpochMilli(),
            income.timestampEpochMs,
        )
    }

    @Test
    fun parsesModernAlipayWithFullWidthAmountHeaderAndInvisibleChars() {
        val modernAlipayVariant = """
            ${'\u200B'}交易时间 ,交易分类,交易对方,对方账号,商品说明,收/支,金额（元）,收/付款方式,交易状态,交易订单号,商家订单号,备注,
            2026-12-26 09:00:00,交通出行,深圳地铁,***,地铁乘车,支出,5.00,花呗,交易成功,202612260001	,S100,,
        """.trimIndent()

        val result = parser.parse(modernAlipayVariant)
        assertEquals(ExternalBillType.ALIPAY, result.billType)
        assertEquals(1, result.transactions.size)
        assertTrue(result.errors.isEmpty())
        assertEquals("ali-202612260001", result.transactions.single().id)
        assertEquals(TransactionCategory.TRANSPORT, result.transactions.single().category)
    }

    @Test
    fun unrecognizedHeaderReturnsActionableChineseMessageInsteadOfEnglish() {
        val unknownCsv = """
            Date,Description,Amount
            2026-12-26,Coffee,30.00
        """.trimIndent()

        val result = parser.parse(unknownCsv)
        assertEquals(ExternalBillType.UNKNOWN, result.billType)
        assertTrue(result.transactions.isEmpty())
        assertEquals(1, result.errors.size)
        val message = result.errors.single().message
        assertFalse(message.contains("Unrecognized WeChat Pay or Alipay bill header"))
        assertTrue(message.contains("微信支付"))
        assertTrue(message.contains("支付宝"))
        assertTrue(message.contains("三花"))
    }

    @Test
    fun classifiesSpecificIncomeCategoriesWhileKeepingGenericIncomeFallback() {
        val wechatCsv = """
            微信支付账单明细
            ----------------------微信支付账单明细列表--------------------
            交易时间,交易类型,交易对方,商品,收/支,金额(元),支付方式,当前状态,交易单号,商户单号,备注
            2026-12-26 09:00:00,转账,某某科技,12月工资,收入,¥18000.00,银行卡,已存入,4200002001,/,/
            2026-12-26 10:00:00,微信红包,好友,新年红包,收入,¥200.00,零钱,已存入零钱,4200002002,/,/
            2026-12-26 11:00:00,转账,朋友,AA收款,收入,¥50.00,零钱,已存入零钱,4200002003,/,/
        """.trimIndent()

        val result = parser.parse(wechatCsv)
        assertEquals(3, result.transactions.size)
        assertEquals(TransactionCategory.SALARY, result.transactions[0].category)
        assertEquals(TransactionCategory.GIFT_INCOME, result.transactions[1].category)
        assertEquals(TransactionCategory.INCOME, result.transactions[2].category)
    }
}
