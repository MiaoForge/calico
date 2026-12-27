package com.calicoledger.app.data

import com.calicoledger.app.di.ExternalBillCsvParserFactory
import com.calicoledger.capture.base.CaptureDiagRecorder
import com.calicoledger.core.database.csv.BillFileDecoder
import com.calicoledger.core.database.csv.BillImportDeduplicator
import com.calicoledger.core.database.csv.DualCurrencyCsvCodec
import com.calicoledger.core.database.csv.ExternalBillImportResult
import com.calicoledger.core.database.csv.ExternalBillType
import com.calicoledger.core.database.csv.XlsxTableReader
import com.calicoledger.core.database.entity.CaptureLogEntity
import com.calicoledger.core.database.entity.CaptureLogStatus
import com.calicoledger.core.database.repository.LedgerRepository
import com.calicoledger.core.model.CaptureSource
import com.calicoledger.core.model.CurrencyConverter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class CsvImportSummary(
    val importedCount: Int,
    val skippedCount: Int,
    val formatLabel: String,
    val errorSummary: String? = null,
    val duplicateCount: Int = 0,
    val mergedCount: Int = 0,
) {
    fun toUserMessage(): String = when {
        importedCount == 0 && mergedCount == 0 && duplicateCount > 0 ->
            "所有记录均已存在，已自动去重（跳过 ${duplicateCount} 笔）"

        importedCount > 0 || mergedCount > 0 -> buildList {
            if (importedCount > 0) {
                add("已从「${formatLabel}」导入 ${importedCount} 笔")
                if (mergedCount > 0) add("合并补全 ${mergedCount} 笔")
            } else {
                add("已从「${formatLabel}」合并补全 ${mergedCount} 笔")
            }
            if (duplicateCount > 0) add("去重跳过 ${duplicateCount} 笔")
        }.joinToString("，")

        else -> errorSummary ?: "未导入任何有效记录"
    }
}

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
            val existing = ledgerRepository.observeAllTransactions().first()
            val dedup = BillImportDeduplicator.deduplicate(existing = existing, incoming = result.transactions)
            val toPersist = dedup.toInsert + dedup.toUpdateMerged
            if (toPersist.isNotEmpty()) {
                ledgerRepository.importTransactions(
                    transactions = toPersist,
                    log = CaptureLogEntity(
                        id = "log-csv-${UUID.randomUUID()}",
                        source = CaptureSource.CSV_IMPORT.name,
                        sanitizedPreview = "导入三花标准双币 CSV ${dedup.toInsert.size} 笔，合并 ${dedup.mergedCount} 笔，跳过重复 ${dedup.duplicateCount} 笔",
                        status = CaptureLogStatus.CAPTURED.name,
                        linkedTransactionId = null,
                        timestampEpochMs = System.currentTimeMillis(),
                    ),
                )
            }
            diagRecorder.record(
                "bill import format=CALICO_CSV imported=${dedup.toInsert.size} merged=${dedup.mergedCount} " +
                    "dup=${dedup.duplicateCount} skipped=${result.skippedRows}",
            )
            return@withContext CsvImportSummary(
                importedCount = dedup.toInsert.size,
                skippedCount = result.skippedRows,
                formatLabel = "三花标准双币 CSV",
                errorSummary = result.errors.firstOrNull()?.message,
                duplicateCount = dedup.duplicateCount,
                mergedCount = dedup.mergedCount,
            )
        }

        val prefs = preferencesRepository.current()
        ledgerRepository.ensureDefaultRatesSeeded(System.currentTimeMillis())
        val rates = ledgerRepository.getCurrencyRates()
        val converter = CurrencyConverter(rates, pivotCurrency = prefs.primaryCurrency)
        val parser = externalBillCsvParserFactory.create(prefs.primaryCurrency, converter)
        val externalResult = parser.parse(decodedText)
        return@withContext finishExternalImport(externalResult, prefs.merchantCategoryRules)
    }

    private suspend fun importExternalRows(rows: List<List<String>>): CsvImportSummary {
        val prefs = preferencesRepository.current()
        ledgerRepository.ensureDefaultRatesSeeded(System.currentTimeMillis())
        val rates = ledgerRepository.getCurrencyRates()
        val converter = CurrencyConverter(rates, pivotCurrency = prefs.primaryCurrency)
        val parser = externalBillCsvParserFactory.create(prefs.primaryCurrency, converter)
        val externalResult = parser.parseRows(rows)
        return finishExternalImport(externalResult, prefs.merchantCategoryRules)
    }

    private suspend fun finishExternalImport(
        externalResult: ExternalBillImportResult,
        categoryRules: Map<String, com.calicoledger.core.model.TransactionCategory>,
    ): CsvImportSummary {
        val formatName = when (externalResult.billType) {
            ExternalBillType.WECHAT_PAY -> "微信支付账单"
            ExternalBillType.ALIPAY -> "支付宝账单"
            ExternalBillType.UNKNOWN -> "未识别账单格式"
        }

        val enrichedIncoming = externalResult.transactions.map { txn ->
            val matchedCategory = MerchantCategoryRuleMatcher.match(txn.merchant, categoryRules)
            if (matchedCategory != null && matchedCategory.isIncomeCategory == !txn.isExpense) {
                txn.copy(category = matchedCategory)
            } else {
                txn
            }
        }
        val existing = ledgerRepository.observeAllTransactions().first()
        val dedup = BillImportDeduplicator.deduplicate(existing = existing, incoming = enrichedIncoming)
        val toPersist = dedup.toInsert + dedup.toUpdateMerged

        if (toPersist.isNotEmpty()) {
            ledgerRepository.importTransactions(
                transactions = toPersist,
                log = CaptureLogEntity(
                    id = "log-csv-${UUID.randomUUID()}",
                    source = CaptureSource.CSV_IMPORT.name,
                    sanitizedPreview = "导入${formatName} ${dedup.toInsert.size} 笔，合并 ${dedup.mergedCount} 笔，跳过重复 ${dedup.duplicateCount} 笔",
                    status = CaptureLogStatus.CAPTURED.name,
                    linkedTransactionId = null,
                    timestampEpochMs = System.currentTimeMillis(),
                ),
            )
        }

        // Privacy-safe metadata only; never log merchant names, amounts, or file contents.
        diagRecorder.record(
            "bill import format=${externalResult.billType.name} imported=${dedup.toInsert.size} " +
                "merged=${dedup.mergedCount} dup=${dedup.duplicateCount} skipped=${externalResult.skippedRows}",
        )
        return CsvImportSummary(
            importedCount = dedup.toInsert.size,
            skippedCount = externalResult.skippedRows,
            formatLabel = formatName,
            errorSummary = externalResult.errors.firstOrNull()?.message,
            duplicateCount = dedup.duplicateCount,
            mergedCount = dedup.mergedCount,
        )
    }
}
