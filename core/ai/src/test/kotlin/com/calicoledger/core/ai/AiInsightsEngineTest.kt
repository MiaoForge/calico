package com.calicoledger.core.ai

import com.calicoledger.core.model.CaptureSource
import com.calicoledger.core.model.CurrencyCode
import com.calicoledger.core.model.CurrencyConverter
import com.calicoledger.core.model.CurrencyRate
import com.calicoledger.core.model.Transaction
import com.calicoledger.core.model.TransactionCategory
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AiInsightsEngineTest {

    private lateinit var server: MockWebServer
    private val converter = CurrencyConverter(
        listOf(
            CurrencyRate(CurrencyCode.HKD, CurrencyCode.CNY, "0.9235", updatedAtEpochMs = 1_000L),
            CurrencyRate(CurrencyCode.USD, CurrencyCode.CNY, "7.2000", updatedAtEpochMs = 1_000L),
        ),
    )

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun sampleTx(
        id: String,
        primaryMinor: Long,
        originalMinor: Long = primaryMinor,
        originalCurrency: CurrencyCode = CurrencyCode.CNY,
        fxRate: String = "1",
        merchant: String = "星巴克",
        category: TransactionCategory = TransactionCategory.FOOD,
        isExpense: Boolean = true,
    ) = Transaction(
        id = id,
        originalAmountMinor = originalMinor,
        originalCurrency = originalCurrency,
        fxRateSnapshot = fxRate,
        primaryAmountMinor = primaryMinor,
        primaryCurrency = CurrencyCode.CNY,
        merchant = merchant,
        category = category,
        account = "招商银行信用卡 ****8842",
        mergedSources = listOf(CaptureSource.BANK_SMS),
        timestampEpochMs = 1_735_167_000_000L,
        isConfirmed = true,
        isExpense = isExpense,
    )

    private fun engine(enabled: Boolean, model: String = "qwen4-35b-a3b-gsq-rco-iq3_xxs"): AiInsightsEngine {
        val config = AiEndpointConfig(
            baseUrl = server.url("").toString().removeSuffix("/"),
            model = model,
            enabled = enabled,
            insightTimeoutMs = 2_000L,
        )
        return AiInsightsEngine(
            configProvider = object : AiConfigProvider {
                override suspend fun getConfig(): AiEndpointConfig = config
            },
            credentialProvider = object : AiCredentialProvider {
                override suspend fun getApiKey(): String? = null
            },
        )
    }

    @Test
    fun testsConnectionAndFetchesModelsFromLocalOpenAiEndpoint() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody(
                    """
                    {
                      "object": "list",
                      "data": [
                        {"id": "qwen4-35b-a3b-gsq-rco-iq3_xxs", "object": "model"},
                        {"id": "qwen4-35b-a3b-gsq-rco-iq3_xxs", "object": "model"}
                      ]
                    }
                    """.trimIndent(),
                ),
        )

        val factory = OpenAiClientFactory()
        val result = factory.testConnection(
            config = AiEndpointConfig(baseUrl = server.url("").toString().removeSuffix("/"), enabled = false),
            apiKey = null,
        )
        assertTrue(result is AiConnectionTestResult.Success)
        val success = result as AiConnectionTestResult.Success
        assertEquals(listOf("qwen4-35b-a3b-gsq-rco-iq3_xxs"), success.models)
        val request = server.takeRequest()
        assertEquals("/v1/models", request.path)
        assertEquals(null, request.getHeader("Authorization"))
    }

    @Test
    fun generatesDeterministicMonthlyReportAndPreservesNumbersWhenAiPolishesCopy() = runTest {
        val currentTxns = listOf(
            sampleTx("t1", primaryMinor = 4000L, merchant = "星巴克", category = TransactionCategory.FOOD),
            sampleTx(
                "t2",
                primaryMinor = 6280L,
                originalMinor = 6800L,
                originalCurrency = CurrencyCode.HKD,
                fxRate = "0.9235",
                merchant = "Pacific Coffee",
                category = TransactionCategory.FOOD,
            ),
            sampleTx("t3", primaryMinor = 90000L, merchant = "Apple Store", category = TransactionCategory.SHOPPING),
            sampleTx("t4", primaryMinor = 500000L, merchant = "公司发薪", category = TransactionCategory.INCOME, isExpense = false),
        )
        val previousTxns = listOf(
            sampleTx("p1", primaryMinor = 50000L, merchant = "房租水电", category = TransactionCategory.HOUSING),
        )

        // Offline path
        val offlineResult = engine(enabled = false).generateMonthlyInsight(
            monthKey = "2026-12",
            currentMonthTxns = currentTxns,
            previousMonthTxns = previousTxns,
            primaryCurrency = CurrencyCode.CNY,
            secondaryCurrency = CurrencyCode.HKD,
            converter = converter,
            generatedAtEpochMs = 1_735_167_000_000L,
        )
        assertFalse(offlineResult.usedAi)
        assertTrue(offlineResult.insight.isFallback)
        assertEquals(100280L, offlineResult.insight.totalExpenseMinor)
        assertEquals(500000L, offlineResult.insight.totalIncomeMinor)
        assertEquals(50280L, offlineResult.report.comparison.deltaMinor)
        assertEquals("100.6", offlineResult.report.comparison.deltaPercentDecimal)
        assertEquals(1, offlineResult.report.foreignCurrencySpends.size)
        assertEquals(6800L, offlineResult.report.foreignCurrencySpends.first().originalTotalMinor)
        assertEquals(6280L, offlineResult.report.foreignCurrencySpends.first().primaryTotalMinor)
        assertEquals("Apple Store", offlineResult.report.topMerchants.first().merchant)
        assertEquals(1, offlineResult.report.largeExpenseAlerts.size)
        assertEquals("t3", offlineResult.report.largeExpenseAlerts.first().transactionId)
        assertNotNull(offlineResult.secondaryTotalExpense)

        // AI-polished path: replaces only narrative text, keeps exact figures untouched.
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "choices": [{
                        "message": {
                          "role": "assistant",
                          "content": "<think>润色一下评语</think>{\"summary\":\"小三花提醒：本月购物大额拉高了支出，记得留意预算喵~\",\"saving_suggestions\":[\"大额数码消费前冷静24小时\"]}"
                        }
                      }]
                    }
                    """.trimIndent(),
                ),
        )
        val onlineResult = engine(enabled = true).generateMonthlyInsight(
            monthKey = "2026-12",
            currentMonthTxns = currentTxns,
            previousMonthTxns = previousTxns,
            primaryCurrency = CurrencyCode.CNY,
            secondaryCurrency = CurrencyCode.HKD,
            converter = converter,
            generatedAtEpochMs = 1_735_167_000_000L,
        )
        assertTrue(onlineResult.usedAi)
        assertFalse(onlineResult.insight.isFallback)
        assertEquals("小三花提醒：本月购物大额拉高了支出，记得留意预算喵~", onlineResult.report.summary)
        assertEquals(listOf("大额数码消费前冷静24小时"), onlineResult.report.savingSuggestions)
        assertEquals(100280L, onlineResult.insight.totalExpenseMinor)
        assertEquals(6800L, onlineResult.report.foreignCurrencySpends.first().originalTotalMinor)
    }

    @Test
    fun answersCurrencyCategoryAndLargestExpenseQuestionsOfflineAndOnline() = runTest {
        val txns = listOf(
            sampleTx(
                "h1",
                primaryMinor = 6280L,
                originalMinor = 6800L,
                originalCurrency = CurrencyCode.HKD,
                fxRate = "0.9235",
                merchant = "Pacific Coffee",
                category = TransactionCategory.FOOD,
            ),
            sampleTx("h2", primaryMinor = 4000L, merchant = "星巴克", category = TransactionCategory.FOOD),
            sampleTx("h3", primaryMinor = 80000L, merchant = "Apple Store", category = TransactionCategory.SHOPPING),
        )

        val offline = engine(enabled = false)
        val hkdAnswer = offline.answerQuestion("这个月港币一共花了多少？", txns, CurrencyCode.CNY, converter = converter)
        assertFalse(hkdAnswer.usedAi)
        assertTrue(hkdAnswer.answer.contains("HK$ 68.00"))
        assertTrue(hkdAnswer.answer.contains("¥62.80"))

        val foodAnswer = offline.answerQuestion("餐饮花了多少？", txns, CurrencyCode.CNY, converter = converter)
        assertTrue(foodAnswer.answer.contains("¥102.80"))

        val maxAnswer = offline.answerQuestion("最大一笔支出是什么？", txns, CurrencyCode.CNY, converter = converter)
        assertTrue(maxAnswer.answer.contains("Apple Store"))
        assertTrue(maxAnswer.answer.contains("¥800.00"))

        // Online path with AI failure falls back smoothly to local answer.
        server.enqueue(MockResponse().setResponseCode(502).setBody("bad gateway"))
        val fallbackQa = engine(enabled = true).answerQuestion("这个月港币一共花了多少？", txns, CurrencyCode.CNY, converter = converter)
        assertFalse(fallbackQa.usedAi)
        assertTrue(fallbackQa.answer.contains("HK$ 68.00"))

        // Online path success.
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"choices":[{"message":{"role":"assistant","content":"这个月港币共花了 1 笔，原币 HK$ 68.00（折合 ¥62.80）喵~"}}]}"""),
        )
        val aiQa = engine(enabled = true).answerQuestion("这个月港币一共花了多少？", txns, CurrencyCode.CNY, converter = converter)
        assertTrue(aiQa.usedAi)
        assertTrue(aiQa.answer.contains("HK$ 68.00"))

        val withIncomeTxns = txns + listOf(
            sampleTx("i0", primaryMinor = 1500000L, merchant = "某某科技发薪", category = TransactionCategory.SALARY, isExpense = false),
            sampleTx("i1", primaryMinor = 300000L, merchant = "公司年终奖", category = TransactionCategory.BONUS, isExpense = false),
            sampleTx("i2", primaryMinor = 100000L, merchant = "基金分红", category = TransactionCategory.INVESTMENT, isExpense = false),
            sampleTx("i3", primaryMinor = 50000L, merchant = "朋友转账", category = TransactionCategory.INCOME, isExpense = false),
        )
        val salaryAnswer = offline.answerQuestion("工资有多少？", withIncomeTxns, CurrencyCode.CNY, converter = converter)
        assertTrue(salaryAnswer.answer.contains("工资共收入 1 笔"))
        assertTrue(salaryAnswer.answer.contains("¥15,000.00"))

        val bonusAnswer = offline.answerQuestion("奖金收入有多少？", withIncomeTxns, CurrencyCode.CNY, converter = converter)
        assertTrue(bonusAnswer.answer.contains("奖金共收入 1 笔"))
        assertTrue(bonusAnswer.answer.contains("¥3,000.00"))

        val otherIncomeAnswer = offline.answerQuestion("其他收入有多少？", withIncomeTxns, CurrencyCode.CNY, converter = converter)
        assertTrue(otherIncomeAnswer.answer.contains("其他收入共收入 1 笔"))
        assertTrue(otherIncomeAnswer.answer.contains("¥500.00"))

        val totalIncomeAnswer = offline.answerQuestion("这个月总收入多少？", withIncomeTxns, CurrencyCode.CNY, converter = converter)
        assertTrue(totalIncomeAnswer.answer.contains("当前共记录 4 笔收入"))
        assertTrue(totalIncomeAnswer.answer.contains("¥19,500.00"))

        val broadIncomeAnswer = offline.answerQuestion("这个月收入多少？", withIncomeTxns, CurrencyCode.CNY, converter = converter)
        assertTrue(broadIncomeAnswer.answer.contains("当前共记录 4 笔收入"))
        assertTrue(broadIncomeAnswer.answer.contains("¥19,500.00"))
    }
}
