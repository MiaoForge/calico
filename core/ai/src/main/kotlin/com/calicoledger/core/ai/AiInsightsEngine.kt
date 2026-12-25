package com.calicoledger.core.ai

import com.calicoledger.core.model.AiInsight
import com.calicoledger.core.model.CurrencyCode
import com.calicoledger.core.model.CurrencyConverter
import com.calicoledger.core.model.MoneyAmount
import com.calicoledger.core.model.MonthlyReport
import com.calicoledger.core.model.Transaction
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

data class InsightGenerationResult(
    val report: MonthlyReport,
    val insight: AiInsight,
    val secondaryTotalExpense: MoneyAmount?,
    val usedAi: Boolean,
)

data class QuestionAnswerResult(
    val answer: String,
    val usedAi: Boolean,
)

@Serializable
private data class AiNarrativePayload(
    val summary: String? = null,
    @SerialName("saving_suggestions")
    val savingSuggestions: List<String> = emptyList(),
)

class AiInsightsEngine(
    private val configProvider: AiConfigProvider,
    private val credentialProvider: AiCredentialProvider,
    private val clientFactory: OpenAiClientFactory = OpenAiClientFactory(),
    private val localCalculator: LocalInsightsCalculator = LocalInsightsCalculator(),
    private val json: Json = OpenAiClientFactory.DefaultAiJson,
) {
    suspend fun generateMonthlyInsight(
        monthKey: String,
        currentMonthTxns: List<Transaction>,
        previousMonthTxns: List<Transaction>,
        primaryCurrency: CurrencyCode,
        secondaryCurrency: CurrencyCode? = null,
        converter: CurrencyConverter? = null,
        generatedAtEpochMs: Long,
    ): InsightGenerationResult {
        val local = localCalculator.calculateMonthlySummary(
            monthKey = monthKey,
            currentMonthTxns = currentMonthTxns,
            previousMonthTxns = previousMonthTxns,
            primaryCurrency = primaryCurrency,
            secondaryCurrency = secondaryCurrency,
            converter = converter,
            generatedAtEpochMs = generatedAtEpochMs,
        )

        val config = configProvider.getConfig()
        val apiKey = credentialProvider.getApiKey()
        if (!config.canCallRemote(apiKey)) {
            return InsightGenerationResult(
                report = local.report,
                insight = local.insight,
                secondaryTotalExpense = local.secondaryTotalExpense,
                usedAi = false,
            )
        }

        val api = clientFactory.createApi(
            config = config,
            apiKey = apiKey,
            timeoutMs = config.insightTimeoutMs,
        ) ?: return InsightGenerationResult(
            report = local.report,
            insight = local.insight,
            secondaryTotalExpense = local.secondaryTotalExpense,
            usedAi = false,
        )

        val aggregateContext = json.encodeToString(local.report)
        val request = ChatCompletionRequest(
            model = config.model,
            messages = listOf(
                ChatMessage(role = "system", content = INSIGHT_SYSTEM_PROMPT),
                ChatMessage(
                    role = "user",
                    content = "请基于以下已精确计算好的脱敏月度统计 JSON（禁止更改任何数字），生成三花猫口吻的简短暖心评语和 2-3 条省钱建议：\n$aggregateContext",
                ),
            ),
            temperature = 0.4,
            responseFormat = ResponseFormat(type = "json_object"),
        )

        val rawResponse = try {
            api.createChatCompletion(request)
                .choices
                .firstOrNull()
                ?.message
                ?.content
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            null
        }

        val narrative = rawResponse
            ?.let(LlmJsonCleaner::extractJsonObject)
            ?.let { cleaned ->
                runCatching { json.decodeFromString<AiNarrativePayload>(cleaned) }.getOrNull()
            }

        val polishedSummary = narrative?.summary?.trim()?.takeIf { it.isNotEmpty() }
        if (polishedSummary == null) {
            return InsightGenerationResult(
                report = local.report,
                insight = local.insight,
                secondaryTotalExpense = local.secondaryTotalExpense,
                usedAi = false,
            )
        }

        val polishedSuggestions = narrative.savingSuggestions
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .ifEmpty { local.report.savingSuggestions }

        // Only replace narrative copy; all financial figures remain strictly from LocalInsightsCalculator.
        return InsightGenerationResult(
            report = local.report.copy(
                summary = polishedSummary,
                savingSuggestions = polishedSuggestions,
            ),
            insight = local.insight.copy(
                summary = polishedSummary,
                isFallback = false,
            ),
            secondaryTotalExpense = local.secondaryTotalExpense,
            usedAi = true,
        )
    }

    suspend fun answerQuestion(
        question: String,
        transactions: List<Transaction>,
        primaryCurrency: CurrencyCode,
        secondaryCurrency: CurrencyCode? = null,
        converter: CurrencyConverter? = null,
        generatedAtEpochMs: Long = 0L,
    ): QuestionAnswerResult {
        val localAnswer = localCalculator.answerLocally(
            question = question,
            transactions = transactions,
            primaryCurrency = primaryCurrency,
            converter = converter,
        )

        val config = configProvider.getConfig()
        val apiKey = credentialProvider.getApiKey()
        if (!config.canCallRemote(apiKey)) {
            return QuestionAnswerResult(answer = localAnswer, usedAi = false)
        }

        val api = clientFactory.createApi(
            config = config,
            apiKey = apiKey,
            timeoutMs = config.insightTimeoutMs,
        ) ?: return QuestionAnswerResult(answer = localAnswer, usedAi = false)

        val stats = localCalculator.calculateMonthlySummary(
            monthKey = "current",
            currentMonthTxns = transactions,
            previousMonthTxns = emptyList(),
            primaryCurrency = primaryCurrency,
            secondaryCurrency = secondaryCurrency,
            converter = converter,
            generatedAtEpochMs = generatedAtEpochMs,
        )

        val request = ChatCompletionRequest(
            model = config.model,
            messages = listOf(
                ChatMessage(role = "system", content = QA_SYSTEM_PROMPT),
                ChatMessage(
                    role = "user",
                    content = buildString {
                        appendLine("精确本地统计参考：$localAnswer")
                        appendLine("聚合报表 JSON：${json.encodeToString(stats.report)}")
                        append("用户问题：${question.trim()}")
                    },
                ),
            ),
            temperature = 0.2,
        )

        val aiAnswer = try {
            api.createChatCompletion(request)
                .choices
                .firstOrNull()
                ?.message
                ?.content
                ?.let(LlmJsonCleaner::stripReasoningAndFences)
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            null
        }

        return if (aiAnswer != null) {
            QuestionAnswerResult(answer = aiAnswer, usedAi = true)
        } else {
            QuestionAnswerResult(answer = localAnswer, usedAi = false)
        }
    }

    companion object {
        private val INSIGHT_SYSTEM_PROMPT = """
            你是「三花账本」里的奶油三花猫财务小助手，语气温暖、克制、清晰。
            只根据给定的精确统计数据润色文字，绝不编造或修改金额数字。
            严格输出单个 JSON 对象：
            {"summary":"不超过60字的一句话评语","saving_suggestions":["建议1","建议2"]}
        """.trimIndent()

        private val QA_SYSTEM_PROMPT = """
            你是「三花账本」里的奶油三花猫财务小助手。
            必须严格依据提供的精确统计数字回答用户问题，简短友好（不超过100字），禁止编造数字。
        """.trimIndent()
    }
}
