package com.calicoledger.core.ai

import com.calicoledger.core.model.CurrencyCode
import com.calicoledger.core.model.MoneyAmount
import com.calicoledger.core.model.ParsedExpense
import com.calicoledger.core.model.ParserSource
import com.calicoledger.core.model.RawCaptureEvent
import com.calicoledger.core.model.SanitizedCaptureText
import com.calicoledger.core.model.TransactionCategory
import com.calicoledger.core.pipeline.ExpenseParser
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import java.time.Instant

@Serializable
internal data class AiExpensePayload(
    val merchant: String? = null,
    val amount: JsonPrimitive? = null,
    val currency: String? = null,
    val category: String? = null,
    val account: String? = null,
    val confidence: Float? = null,
    @SerialName("is_expense")
    val isExpense: Boolean? = null,
)

class LedgerAiParser(
    private val configProvider: AiConfigProvider,
    private val credentialProvider: AiCredentialProvider,
    private val clientFactory: OpenAiClientFactory = OpenAiClientFactory(),
    private val json: Json = OpenAiClientFactory.DefaultAiJson,
) : ExpenseParser {

    override suspend fun parse(
        sanitizedText: SanitizedCaptureText,
        event: RawCaptureEvent,
    ): ParsedExpense? {
        if (sanitizedText.text.isBlank()) return null

        val config = configProvider.getConfig()
        val apiKey = credentialProvider.getApiKey()
        if (!config.canCallRemote(apiKey)) return null

        val api = clientFactory.createApi(
            config = config,
            apiKey = apiKey,
            timeoutMs = config.captureTimeoutMs,
        ) ?: return null

        // Strictly send only PiiSanitizer output (`sanitizedText.text`), never `event.rawText`.
        val request = ChatCompletionRequest(
            model = config.model,
            messages = listOf(
                ChatMessage(role = "system", content = SYSTEM_PROMPT),
                ChatMessage(
                    role = "user",
                    content = buildUserPrompt(
                        sanitizedText = sanitizedText.text,
                        sourceLabel = event.source.displayNameZh,
                        timestampIso = Instant.ofEpochMilli(event.timestampEpochMs).toString(),
                    ),
                ),
            ),
            temperature = 0.0,
            responseFormat = ResponseFormat(type = "json_object"),
        )

        val rawContent = try {
            api.createChatCompletion(request)
                .choices
                .firstOrNull()
                ?.message
                ?.content
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            return null
        } ?: return null

        return decodePayload(rawContent)
    }

    internal fun decodePayload(rawContent: String): ParsedExpense? {
        val jsonObjectText = LlmJsonCleaner.extractJsonObject(rawContent) ?: return null
        val payload = runCatching {
            json.decodeFromString<AiExpensePayload>(jsonObjectText)
        }.getOrNull() ?: return null

        val merchant = payload.merchant?.trim().takeUnless { it.isNullOrEmpty() } ?: return null
        val currency = CurrencyCode.fromCodeOrNull(payload.currency) ?: return null
        val rawAmountText = payload.amount?.content?.trim() ?: return null
        val money = MoneyAmount.parse(rawAmountText, currency) ?: return null
        if (money.minorUnits <= 0L) return null

        val isExpense = payload.isExpense ?: true
        val category = resolveCategory(payload.category, isExpense = isExpense)
        val account = payload.account?.trim().takeUnless { it.isNullOrEmpty() } ?: "未知账户"
        val confidence = (payload.confidence ?: DEFAULT_CONFIDENCE).coerceIn(0f, 1f)

        return ParsedExpense(
            merchant = merchant,
            originalAmountMinor = money.minorUnits,
            originalCurrency = money.currency,
            category = category,
            account = account,
            confidence = confidence,
            isExpense = isExpense,
            parserSource = ParserSource.AI_BYOK,
        )
    }

    private fun resolveCategory(rawCategory: String?, isExpense: Boolean): TransactionCategory {
        val fallback = if (isExpense) TransactionCategory.OTHER else TransactionCategory.OTHER_INCOME
        val trimmed = rawCategory?.trim().orEmpty()
        if (trimmed.isEmpty()) return fallback
        val matched = TransactionCategory.entries.firstOrNull {
            it.name.equals(trimmed, ignoreCase = true) || it.displayNameZh == trimmed
        } ?: return fallback
        return when {
            matched in TransactionCategory.categoriesFor(isExpense) -> matched
            !isExpense && matched == TransactionCategory.INCOME -> TransactionCategory.OTHER_INCOME
            else -> fallback
        }
    }

    private fun buildUserPrompt(
        sanitizedText: String,
        sourceLabel: String,
        timestampIso: String,
    ): String = buildString {
        appendLine("渠道：$sourceLabel")
        appendLine("时间：$timestampIso")
        appendLine("脱敏文本：$sanitizedText")
        append("请判断是否为真实资金动账（非验证码/广告/余额提醒）。如不是请返回 {}。")
    }

    companion object {
        private const val DEFAULT_CONFIDENCE = 0.85f

        private val SUPPORTED_CURRENCIES = CurrencyCode.entries.joinToString(",") { it.code }
        private val SUPPORTED_EXPENSE_CATEGORIES =
            TransactionCategory.expenseCategories.joinToString(",") { it.name }
        private val SUPPORTED_INCOME_CATEGORIES =
            TransactionCategory.incomeCategories.joinToString(",") { it.name }

        private val SYSTEM_PROMPT = """
            你是三花账本的消费解析器。仅从给定的已脱敏交易摘要提取结构化 JSON。
            支持币种：$SUPPORTED_CURRENCIES
            支出分类（is_expense=true）：$SUPPORTED_EXPENSE_CATEGORIES
            收入分类（is_expense=false）：$SUPPORTED_INCOME_CATEGORIES
            严格输出单个 JSON 对象，字段：
            {"merchant":"商户名","amount":"42.50","currency":"CNY","category":"FOOD","account":"支付账户","confidence":0.92,"is_expense":true}
            注意：amount 使用十进制字符串，禁止输出解释文字；非真实交易返回 {}。
        """.trimIndent()
    }
}
