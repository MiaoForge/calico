package com.calicoledger.app.data

import com.calicoledger.app.di.ExternalBillCsvParserFactory
import com.calicoledger.core.database.csv.DualCurrencyCsvCodec
import com.calicoledger.core.database.entity.CaptureLogEntity
import com.calicoledger.core.database.entity.CaptureLogStatus
import com.calicoledger.core.database.repository.LedgerRepository
import com.calicoledger.core.model.CaptureSource
import com.calicoledger.core.model.CurrencyConverter
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class CsvImportSummary(
    val importedCount: Int,
    val skippedCount: Int,
    val formatLabel: String,
    val errorSummary: String? = null,
)

@Singleton
class CsvImportHelper @Inject constructor(
    private val ledgerRepository: LedgerRepository,
    private val preferencesRepository: UserPreferencesRepository,
    private val dualCurrencyCsvCodec: DualCurrencyCsvCodec,
    private val externalBillCsvParserFactory: ExternalBillCsvParserFactory,
) {
    suspend fun importCsvContent(rawCsv: String): CsvImportSummary {
        val trimmed = rawCsv.trim()
        if (trimmed.isEmpty()) {
            return CsvImportSummary(0, 0, "空文件", "CSV 内容为空")
        }

        // First attempt Calico standard dual-currency CSV when header matches.
        val firstLine = trimmed.removePrefix("\uFEFF").lineSequence().firstOrNull().orEmpty()
        if (firstLine.contains("original_currency") && firstLine.contains("fx_rate") && firstLine.contains("primary_amount")) {
            val result = dualCurrencyCsvCodec.import(rawCsv)
            if (result.transactions.isNotEmpty()) {
                ledgerRepository.importTransactions(
                    transactions = result.transactions,
                    log = CaptureLogEntity(
                        id = "log-csv-${UUID.randomUUID()}",
                        source = CaptureSource.CSV_IMPORT.name,
                        sanitizedPreview = "导入标准双币 CSV ${result.transactions.size} 笔",
                        status = CaptureLogStatus.CAPTURED.name,
                        linkedTransactionId = null,
                        timestampEpochMs = System.currentTimeMillis(),
                    ),
                )
            }
            return CsvImportSummary(
                importedCount = result.transactions.size,
                skippedCount = result.skippedRows,
                formatLabel = "三花标准双币 CSV",
                errorSummary = result.errors.firstOrNull()?.message,
            )
        }

        // Otherwise parse WeChat Pay or Alipay bill CSV.
        val prefs = preferencesRepository.current()
        ledgerRepository.ensureDefaultRatesSeeded(System.currentTimeMillis())
        val rates = ledgerRepository.getCurrencyRates()
        val converter = CurrencyConverter(rates, pivotCurrency = prefs.primaryCurrency)
        val parser = externalBillCsvParserFactory.create(prefs.primaryCurrency, converter)
        val externalResult = parser.parse(rawCsv)

        if (externalResult.transactions.isNotEmpty()) {
            ledgerRepository.importTransactions(
                transactions = externalResult.transactions,
                log = CaptureLogEntity(
                    id = "log-csv-${UUID.randomUUID()}",
                    source = CaptureSource.CSV_IMPORT.name,
                    sanitizedPreview = "导入 ${externalResult.billType.name} CSV ${externalResult.transactions.size} 笔",
                    status = CaptureLogStatus.CAPTURED.name,
                    linkedTransactionId = null,
                    timestampEpochMs = System.currentTimeMillis(),
                ),
            )
        }

        val formatName = when (externalResult.billType.name) {
            "WECHAT_PAY" -> "微信支付账单"
            "ALIPAY" -> "支付宝账单"
            else -> "未识别 CSV 格式"
        }
        return CsvImportSummary(
            importedCount = externalResult.transactions.size,
            skippedCount = externalResult.skippedRows,
            formatLabel = formatName,
            errorSummary = externalResult.errors.firstOrNull()?.message,
        )
    }
}
