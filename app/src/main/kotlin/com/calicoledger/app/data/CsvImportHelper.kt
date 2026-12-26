package com.calicoledger.app.data

import com.calicoledger.app.di.ExternalBillCsvParserFactory
import com.calicoledger.capture.base.CaptureDiagRecorder
import com.calicoledger.core.database.csv.BillFileDecoder
import com.calicoledger.core.database.csv.DualCurrencyCsvCodec
import com.calicoledger.core.database.csv.ExternalBillType
import com.calicoledger.core.database.csv.XlsxTableReader
import com.calicoledger.core.database.entity.CaptureLogEntity
import com.calicoledger.core.database.entity.CaptureLogStatus
import com.calicoledger.core.database.repository.LedgerRepository
import com.calicoledger.core.model.CaptureSource
import com.calicoledger.core.model.CurrencyConverter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
    private val diagRecorder: CaptureDiagRecorder,
) {
    suspend fun importCsvContent(rawCsv: String): CsvImportSummary =
        importBillBytes(rawCsv.toByteArray(Charsets.UTF_8))

    suspend fun importBillBytes(bytes: ByteArray): CsvImportSummary = withContext(Dispatchers.IO) {
        if (bytes.isEmpty()) {
            diagRecorder.record("bill import format=EMPTY imported=0 skipped=0")
            return@withContext CsvImportSummary(0, 0, "空文件", "文件内容为空")
        }

        // Branch 1: Official WeChat Pay `.xlsx` (OpenXML ZIP).
        if (XlsxTableReader.isXlsxZip(bytes)) {
            val rows = runCatching { XlsxTableReader.readFirstSheetRows(bytes) }
                .getOrElse {
                    diagRecorder.record("bill import format=XLSX_ERROR imported=0 skipped=0")
                    return@withContext CsvImportSummary(0, 0, "XLSX 账单", "无法读取 XLSX 表格，请确认文件完整")
                }
            return@withContext importExternalRows(rows)
        }

        // Branch 2: CSV text (UTF-8 with/without BOM, or GB18030/GBK fallback for Alipay exports).
        val decodedText = BillFileDecoder.decodeTextAuto(bytes)
        val trimmed = decodedText.trim()
        if (trimmed.isEmpty()) {
            diagRecorder.record("bill import format=EMPTY imported=0 skipped=0")
            return@withContext CsvImportSummary(0, 0, "空文件", "文件内容为空")
        }

        val firstLine = trimmed.trimStart('\uFEFF').lineSequence().firstOrNull().orEmpty()
        if (firstLine.contains("original_currency") && firstLine.contains("fx_rate") && firstLine.contains("primary_amount")) {
            val result = dualCurrencyCsvCodec.import(decodedText)
            if (result.transactions.isNotEmpty()) {
                ledgerRepository.importTransactions(
                    transactions = result.transactions,
                    log = CaptureLogEntity(
                        id = "log-csv-${UUID.randomUUID()}",
                        source = CaptureSource.CSV_IMPORT.name,
                        sanitizedPreview = "导入三花标准双币 CSV ${result.transactions.size} 笔",
                        status = CaptureLogStatus.CAPTURED.name,
                        linkedTransactionId = null,
                        timestampEpochMs = System.currentTimeMillis(),
                    ),
                )
            }
            diagRecorder.record(
                "bill import format=CALICO_CSV imported=${result.transactions.size} skipped=${result.skippedRows}",
            )
            return@withContext CsvImportSummary(
                importedCount = result.transactions.size,
                skippedCount = result.skippedRows,
                formatLabel = "三花标准双币 CSV",
                errorSummary = result.errors.firstOrNull()?.message,
            )
        }

        val prefs = preferencesRepository.current()
        ledgerRepository.ensureDefaultRatesSeeded(System.currentTimeMillis())
        val rates = ledgerRepository.getCurrencyRates()
        val converter = CurrencyConverter(rates, pivotCurrency = prefs.primaryCurrency)
        val parser = externalBillCsvParserFactory.create(prefs.primaryCurrency, converter)
        val externalResult = parser.parse(decodedText)
        return@withContext finishExternalImport(externalResult)
    }

    private suspend fun importExternalRows(rows: List<List<String>>): CsvImportSummary {
        val prefs = preferencesRepository.current()
        ledgerRepository.ensureDefaultRatesSeeded(System.currentTimeMillis())
        val rates = ledgerRepository.getCurrencyRates()
        val converter = CurrencyConverter(rates, pivotCurrency = prefs.primaryCurrency)
        val parser = externalBillCsvParserFactory.create(prefs.primaryCurrency, converter)
        val externalResult = parser.parseRows(rows)
        return finishExternalImport(externalResult)
    }

    private suspend fun finishExternalImport(
        externalResult: com.calicoledger.core.database.csv.ExternalBillImportResult,
    ): CsvImportSummary {
        val formatName = when (externalResult.billType) {
            ExternalBillType.WECHAT_PAY -> "微信支付账单"
            ExternalBillType.ALIPAY -> "支付宝账单"
            ExternalBillType.UNKNOWN -> "未识别账单格式"
        }

        if (externalResult.transactions.isNotEmpty()) {
            ledgerRepository.importTransactions(
                transactions = externalResult.transactions,
                log = CaptureLogEntity(
                    id = "log-csv-${UUID.randomUUID()}",
                    source = CaptureSource.CSV_IMPORT.name,
                    sanitizedPreview = "导入${formatName} ${externalResult.transactions.size} 笔",
                    status = CaptureLogStatus.CAPTURED.name,
                    linkedTransactionId = null,
                    timestampEpochMs = System.currentTimeMillis(),
                ),
            )
        }

        // Privacy-safe metadata only; never log merchant names, amounts, or file contents.
        diagRecorder.record(
            "bill import format=${externalResult.billType.name} imported=${externalResult.transactions.size} skipped=${externalResult.skippedRows}",
        )
        return CsvImportSummary(
            importedCount = externalResult.transactions.size,
            skippedCount = externalResult.skippedRows,
            formatLabel = formatName,
            errorSummary = externalResult.errors.firstOrNull()?.message,
        )
    }
}
