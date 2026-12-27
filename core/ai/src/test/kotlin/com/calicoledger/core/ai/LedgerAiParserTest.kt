package com.calicoledger.core.ai

import com.calicoledger.core.model.CaptureSource
import com.calicoledger.core.model.CurrencyCode
import com.calicoledger.core.model.CurrencyConverter
import com.calicoledger.core.model.CurrencyRate
import com.calicoledger.core.model.ParserSource
import com.calicoledger.core.model.RawCaptureEvent
import com.calicoledger.core.model.TransactionCategory
import com.calicoledger.core.pipeline.CapturePipeline
import com.calicoledger.core.pipeline.CapturePipelineResult
import com.calicoledger.core.pipeline.DeduplicationResult
import com.calicoledger.core.pipeline.PiiSanitizer
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class LedgerAiParserTest {

    private lateinit var server: MockWebServer
    private val sanitizer = PiiSanitizer()
    private val baseTime = 1_735_167_000_000L

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun parserForServer(apiKey: String? = null, timeoutMs: Long = 2_000L): LedgerAiParser {
        val baseUrl = server.url("").toString().removeSuffix("/")
        val config = AiEndpointConfig(
            baseUrl = baseUrl,
            model = "qwen4-35b-a3b-gsq-rco-iq3_xxs",
            enabled = true,
            captureTimeoutMs = timeoutMs,
        )
        return LedgerAiParser(
            configProvider = object : AiConfigProvider {
                override suspend fun getConfig(): AiEndpointConfig = config
            },
            credentialProvider = object : AiCredentialProvider {
                override suspend fun getApiKey(): String? = apiKey
            },
        )
    }

    @Test
    fun parsesStrictJsonAndOmitsAuthorizationHeaderForLocalServer() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody(
                    """
                    {
                      "id": "chatcmpl-1",
                      "choices": [{
                        "index": 0,
                        "message": {
                          "role": "assistant",
                          "content": "{\"merchant\":\"Pacific Coffee\",\"amount\":\"68.00\",\"currency\":\"HKD\",\"category\":\"FOOD\",\"account\":\"汇丰银行信用卡 ****3319\",\"confidence\":0.95,\"is_expense\":true}"
                        }
                      }]
                    }
                    """.trimIndent(),
                ),
        )

        val rawText = "【汇丰银行】尊敬的张三先生，卡号6222 0210 0112 3456 3319 消费HK$ 68.00，余额HK$ 18,500.00，电话13812345678。"
        val sanitized = sanitizer.sanitize(rawText)
        val event = RawCaptureEvent(
            id = "e1",
            source = CaptureSource.BANK_SMS,
            rawText = rawText,
            timestampEpochMs = baseTime,
        )

        val result = parserForServer(apiKey = null).parse(sanitized, event)
        assertNotNull(result)
        assertEquals("Pacific Coffee", result?.merchant)
        assertEquals(6800L, result?.originalAmountMinor)
        assertEquals(CurrencyCode.HKD, result?.originalCurrency)
        assertEquals(TransactionCategory.FOOD, result?.category)
        assertEquals(ParserSource.AI_BYOK, result?.parserSource)

        val recorded = server.takeRequest(1, TimeUnit.SECONDS)
        assertNotNull(recorded)
        assertEquals("/v1/chat/completions", recorded?.path)
        assertNull("Local keyless request must not send Authorization header", recorded?.getHeader("Authorization"))

        val body = recorded?.body?.readUtf8().orEmpty()
        assertFalse("Raw card number leaked into outbound AI request", body.contains("6222"))
        assertFalse("Balance leaked into outbound AI request", body.contains("18,500.00"))
        assertFalse("Phone number leaked into outbound AI request", body.contains("13812345678"))
        assertFalse("Personal name leaked into outbound AI request", body.contains("张三"))
        assertTrue(body.contains("****3319"))
    }

    @Test
    fun stripsThinkTagsAndMarkdownCodeFenceForJpyNumericAmount() = runTest {
        val modelOutput = """
            <think>用户在日本便利店消费了 1280 日元，属于日常开支。</think>
            ```json
            {"merchant":"Lawson","amount":1280,"currency":"JPY","category":"DAILY","account":"中国银行信用卡 ****5566","confidence":0.91,"is_expense":true}
            ```
        """.trimIndent()

        val payload = parserForServer().decodePayload(modelOutput)
        assertNotNull(payload)
        assertEquals("Lawson", payload?.merchant)
        assertEquals(1280L, payload?.originalAmountMinor)
        assertEquals(CurrencyCode.JPY, payload?.originalCurrency)
        assertEquals(TransactionCategory.DAILY, payload?.category)
    }

    @Test
    fun returnsNullOnMalformedJsonAndHttp500AndPipelineFallsBackToRegex() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"choices":[{"message":{"role":"assistant","content":"sorry not json"}}]}"""),
        )
        server.enqueue(MockResponse().setResponseCode(500).setBody("internal error"))

        val aiParser = parserForServer()
        val event = RawCaptureEvent(
            id = "e-fb",
            source = CaptureSource.WECHAT_NOTIFICATION,
            rawText = "微信支付：向星巴克付款¥42.50",
            timestampEpochMs = baseTime,
        )
        val sanitized = sanitizer.sanitize(event.rawText)
        assertNull(aiParser.parse(sanitized, event))

        val pipeline = CapturePipeline(
            primaryCurrency = CurrencyCode.CNY,
            currencyConverter = CurrencyConverter(
                listOf(CurrencyRate(CurrencyCode.HKD, CurrencyCode.CNY, "0.9235", updatedAtEpochMs = 1_000L)),
            ),
            expenseParser = aiParser,
        )
        val result = pipeline.process(event) as CapturePipelineResult.Captured
        assertTrue(result.usedFallbackParser)
        assertEquals(ParserSource.REGEX_FALLBACK, result.parsedExpense.parserSource)
        val txn = (result.deduplicationResult as DeduplicationResult.Unique).transaction
        assertEquals(4250L, txn.primaryAmountMinor)
        assertEquals("星巴克", txn.merchant)
    }

    @Test
    fun returnsNullOnTimeout() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeadersDelay(600, TimeUnit.MILLISECONDS)
                .setBody("""{"choices":[{"message":{"role":"assistant","content":"{}"}}]}"""),
        )

        val event = RawCaptureEvent(
            id = "e-timeout",
            source = CaptureSource.WECHAT_NOTIFICATION,
            rawText = "微信支付：向瑞幸咖啡付款¥19.90",
            timestampEpochMs = baseTime,
        )
        val sanitized = sanitizer.sanitize(event.rawText)
        assertNull(parserForServer(timeoutMs = 150L).parse(sanitized, event))
    }

    @Test
    fun resolvesIncomeCategoriesAndGuardsAgainstCrossDirectionMismatch() {
        val parser = parserForServer()

        val salary = parser.decodePayload(
            """{"merchant":"某科技公司","amount":"18000.00","currency":"CNY","category":"SALARY","account":"招行储蓄卡","is_expense":false}""",
        )
        assertEquals(TransactionCategory.SALARY, salary?.category)
        assertFalse(salary?.isExpense ?: true)

        val bonusZh = parser.decodePayload(
            """{"merchant":"某科技公司","amount":"5000.00","currency":"CNY","category":"奖金","account":"招行储蓄卡","is_expense":false}""",
        )
        assertEquals(TransactionCategory.BONUS, bonusZh?.category)

        val legacyIncome = parser.decodePayload(
            """{"merchant":"某客户","amount":"800.00","currency":"CNY","category":"INCOME","account":"微信零钱","is_expense":false}""",
        )
        assertEquals(TransactionCategory.OTHER_INCOME, legacyIncome?.category)

        val mismatchedExpenseOnIncome = parser.decodePayload(
            """{"merchant":"某客户","amount":"800.00","currency":"CNY","category":"FOOD","account":"微信零钱","is_expense":false}""",
        )
        assertEquals(TransactionCategory.OTHER_INCOME, mismatchedExpenseOnIncome?.category)

        val mismatchedIncomeOnExpense = parser.decodePayload(
            """{"merchant":"星巴克","amount":"42.50","currency":"CNY","category":"SALARY","account":"微信零钱","is_expense":true}""",
        )
        assertEquals(TransactionCategory.OTHER, mismatchedIncomeOnExpense?.category)
    }
}
