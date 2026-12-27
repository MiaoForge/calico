package com.calicoledger.app.data

import com.calicoledger.app.di.ExternalBillCsvParserFactory
import com.calicoledger.capture.base.CaptureDiagRecorder
import com.calicoledger.core.database.csv.BillFileDecoder
import com.calicoledger.core.database.csv.BillFileKind
import com.calicoledger.core.database.csv.BillImportDeduplicator
import com.calicoledger.core.database.csv.BillZipExtractResult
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
import java.util.Locale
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

        errorSummary != null -> errorSummary

        skippedCount > 0 ->
            "已识别「${formatLabel}」，但未找到可记账的收支记录（跳过 ${skippedCount} 行）"

        else -> "未导入任何有效记录"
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
        when (val result = parseBillBytesInternal(bytes, allowZipExtraction = true)) {
            is ParseOutcome.Terminal -> result.attempt.summary
            is ParseOutcome.Parsed -> persistParsedBatch(result.batch).summary
        }
    }

    private suspend fun parseBillBytesInternal(
        bytes: ByteArray,
        allowZipExtraction: Boolean,
    ): ParseOutcome {
        return when (BillFileDecoder.detectKind(bytes)) {
            BillFileKind.EMPTY -> {
                diagRecorder.record("bill import format=EMPTY imported=0 skipped=0")
                ParseOutcome.Terminal(
                    ImportAttempt(
                        summary = CsvImportSummary(0, 0, "空文件", "文件内容为空，请选择有效的微信/支付宝/三花账单文件"),
                        recognized = false,
                    ),
                )
            }

            BillFileKind.XLSX -> {
                val rows = runCatching { XlsxTableReader.readFirstSheetRows(bytes) }
                    .getOrElse {
                        diagRecorder.record("bill import format=XLSX_ERROR imported=0 skipped=0")
                        return ParseOutcome.Terminal(
                            ImportAttempt(
                                summary = CsvImportSummary(
                                    0,
                                    0,
                                    "XLSX 账单",
                                    "无法读取 XLSX 表格，请确认文件完整，或重新从微信支付导出账单",
                                ),
                                recognized = false,
                            ),
                        )
                    }
                ParseOutcome.Parsed(parseExternalRows(rows))
            }

            BillFileKind.ZIP_ARCHIVE -> {
                if (!allowZipExtraction) {
                    diagRecorder.record("bill import format=NESTED_ZIP imported=0 skipped=0")
                    return ParseOutcome.Terminal(
                        ImportAttempt(
                            summary = CsvImportSummary(
                                0,
                                0,
                                "嵌套压缩包",
                                "暂不支持多层嵌套压缩包，请先解压出 .csv 或 .xlsx 后再导入",
                            ),
                            recognized = false,
                        ),
                    )
                }
                ParseOutcome.Terminal(importZipArchive(bytes))
            }

            BillFileKind.LEGACY_XLS_OR_ENCRYPTED_OFFICE -> {
                diagRecorder.record("bill import format=LEGACY_XLS imported=0 skipped=0")
                ParseOutcome.Terminal(
                    ImportAttempt(
                        summary = CsvImportSummary(
                            0,
                            0,
                            "旧版或加密 Excel",
                            "暂不支持旧版 .xls 或加密 Excel 文件，请另存为未加密 .xlsx/.csv 后导入",
                        ),
                        recognized = false,
                    ),
                )
            }

            BillFileKind.PDF -> {
                diagRecorder.record("bill import format=PDF imported=0 skipped=0")
                ParseOutcome.Terminal(
                    ImportAttempt(
                        summary = CsvImportSummary(
                            0,
                            0,
                            "PDF 文件",
                            "暂不支持 PDF 账单，请导出微信支付(.xlsx/.csv)或支付宝(.csv)后导入",
                        ),
                        recognized = false,
                    ),
                )
            }

            BillFileKind.UNSUPPORTED_ARCHIVE -> {
                diagRecorder.record("bill import format=UNSUPPORTED_ARCHIVE imported=0 skipped=0")
                ParseOutcome.Terminal(
                    ImportAttempt(
                        summary = CsvImportSummary(
                            0,
                            0,
                            "压缩包",
                            "暂不支持直接解析此类压缩包，请先解压出 .csv 或 .xlsx 后再导入",
                        ),
                        recognized = false,
                    ),
                )
            }

            BillFileKind.IMAGE -> {
                diagRecorder.record("bill import format=IMAGE imported=0 skipped=0")
                ParseOutcome.Terminal(
                    ImportAttempt(
                        summary = CsvImportSummary(
                            0,
                            0,
                            "图片文件",
                            "检测到图片文件，请使用「截图记账」；此处仅支持微信/支付宝/三花账单文件",
                        ),
                        recognized = false,
                    ),
                )
            }

            BillFileKind.OTHER_BINARY -> {
                diagRecorder.record("bill import format=BINARY imported=0 skipped=0")
                ParseOutcome.Terminal(
                    ImportAttempt(
                        summary = CsvImportSummary(
                            0,
                            0,
                            "不支持的文件",
                            "不支持的文件格式，请导入微信支付(.xlsx/.csv)、支付宝(.csv)或三花双币(.csv)",
                        ),
                        recognized = false,
                    ),
                )
            }

            BillFileKind.TEXT -> parseDecodedText(bytes)
        }
    }

    private suspend fun importZipArchive(bytes: ByteArray): ImportAttempt {
        return when (val extracted = BillFileDecoder.extractBillEntriesFromZip(bytes)) {
            BillZipExtractResult.Encrypted -> {
                diagRecorder.record("bill import format=ZIP_ENCRYPTED imported=0 skipped=0")
                ImportAttempt(
                    summary = CsvImportSummary(
                        0,
                        0,
                        "加密压缩包",
                        "检测到加密压缩包，请先用微信/支付宝提供的密码解压出 CSV 或 XLSX 后再导入",
                    ),
                    recognized = false,
                )
            }

            BillZipExtractResult.NoBillEntryFound -> {
                diagRecorder.record("bill import format=ZIP_EMPTY imported=0 skipped=0")
                ImportAttempt(
                    summary = CsvImportSummary(
                        0,
                        0,
                        "压缩包",
                        "压缩包内未找到账单文件，请导入微信支付(.xlsx/.csv)、支付宝(.csv)或三花双币(.csv)",
                    ),
                    recognized = false,
                )
            }

            BillZipExtractResult.TooLargeOrUnsafe -> {
                diagRecorder.record("bill import format=ZIP_UNSAFE imported=0 skipped=0")
                ImportAttempt(
                    summary = CsvImportSummary(
                        0,
                        0,
                        "压缩包",
                        "压缩包内账单文件过大或格式异常，请手动解压后再导入",
                    ),
                    recognized = false,
                )
            }

            BillZipExtractResult.Corrupted -> {
                diagRecorder.record("bill import format=ZIP_ERROR imported=0 skipped=0")
                ImportAttempt(
                    summary = CsvImportSummary(
                        0,
                        0,
                        "压缩包",
                        "无法读取压缩包，请先解压出微信支付(.xlsx/.csv)或支付宝(.csv)后再导入",
                    ),
                    recognized = false,
                )
            }

            is BillZipExtractResult.Extracted -> {
                val recognizedBatches = mutableListOf<ParsedBillBatch>()
                var fallback: ImportAttempt? = null

                for (entry in extracted.entries) {
                    when (val outcome = parseBillBytesInternal(entry.bytes, allowZipExtraction = false)) {
                        is ParseOutcome.Parsed -> {
                            if (outcome.batch.recognized) {
                                recognizedBatches.add(outcome.batch)
                            } else if (fallback == null) {
                                fallback = ImportAttempt(
                                    summary = CsvImportSummary(
                                        importedCount = 0,
                                        skippedCount = outcome.batch.skippedRows,
                                        formatLabel = outcome.batch.formatLabel,
                                        errorSummary = outcome.batch.errorSummary,
                                    ),
                                    recognized = false,
                                )
                            }
                        }

                        is ParseOutcome.Terminal -> {
                            if (fallback == null) {
                                fallback = outcome.attempt
                            }
                        }
                    }
                }

                if (recognizedBatches.isNotEmpty()) {
                    val contributingFormatLabels = recognizedBatches
                        .filter { it.transactions.isNotEmpty() }
                        .map { it.formatLabel }
                        .filter { it.isNotBlank() }
                        .distinct()
                    val recognizedFormatLabels = recognizedBatches
                        .map { it.formatLabel }
                        .filter { it.isNotBlank() }
                        .distinct()
                    val labels = contributingFormatLabels.ifEmpty { recognizedFormatLabels }
                    val combinedFormatLabel = when {
                        labels.isEmpty() -> "压缩包账单"
                        labels.size == 1 -> labels.first()
                        else -> labels.joinToString(" / ")
                    }
                    val combinedLogCode = recognizedBatches
                        .map { it.logFormatCode }
                        .distinct()
                        .joinToString("+")
                        .ifEmpty { "ZIP" }
                    val combinedBatch = ParsedBillBatch(
                        formatLabel = combinedFormatLabel,
                        logFormatCode = combinedLogCode,
                        logDescription = "导入$combinedFormatLabel",
                        transactions = recognizedBatches.flatMap { it.transactions },
                        skippedRows = recognizedBatches.sumOf { it.skippedRows },
                        errorSummary = recognizedBatches.firstNotNullOfOrNull { it.errorSummary },
                        recognized = true,
                    )
                    // Deduplicate all entries together against the pre-import snapshot so distinct
                    // transactions within 120s across separate archive files are never fuzzy-merged.
                    return persistParsedBatch(combinedBatch)
                }

                fallback ?: ImportAttempt(
                    summary = CsvImportSummary(
                        0,
                        0,
                        "压缩包",
                        "压缩包内未找到账单文件，请导入微信支付(.xlsx/.csv)、支付宝(.csv)或三花双币(.csv)",
                    ),
                    recognized = false,
                )
            }
        }
    }

    private suspend fun parseDecodedText(bytes: ByteArray): ParseOutcome {
        val decodedText = BillFileDecoder.decodeTextAuto(bytes)
        val trimmed = decodedText.trim()
        if (trimmed.isEmpty()) {
            diagRecorder.record("bill import format=EMPTY imported=0 skipped=0")
            return ParseOutcome.Terminal(
                ImportAttempt(
                    summary = CsvImportSummary(0, 0, "空文件", "文件内容为空，请选择有效的微信/支付宝/三花账单文件"),
                    recognized = false,
                ),
            )
        }

        val firstLine = trimmed.trimStart('\uFEFF').lineSequence().firstOrNull().orEmpty().lowercase(Locale.ROOT)
        if (firstLine.contains("original_currency") && firstLine.contains("fx_rate") && firstLine.contains("primary_amount")) {
            val result = dualCurrencyCsvCodec.import(decodedText)
            return ParseOutcome.Parsed(
                ParsedBillBatch(
                    formatLabel = "三花标准双币 CSV",
                    logFormatCode = "CALICO_CSV",
                    logDescription = "导入三花标准双币 CSV",
                    transactions = result.transactions,
                    skippedRows = result.skippedRows,
                    errorSummary = result.errors.firstOrNull()?.message,
                    recognized = true,
                ),
            )
        }

        val prefs = preferencesRepository.current()
        ledgerRepository.ensureDefaultRatesSeeded(System.currentTimeMillis())
        val rates = ledgerRepository.getCurrencyRates()
        val converter = CurrencyConverter(rates, pivotCurrency = prefs.primaryCurrency)
        val parser = externalBillCsvParserFactory.create(prefs.primaryCurrency, converter)
        val externalResult = parser.parse(decodedText)
        return ParseOutcome.Parsed(toExternalBatch(externalResult, prefs.merchantCategoryRules))
    }

    private suspend fun parseExternalRows(rows: List<List<String>>): ParsedBillBatch {
        val prefs = preferencesRepository.current()
        ledgerRepository.ensureDefaultRatesSeeded(System.currentTimeMillis())
        val rates = ledgerRepository.getCurrencyRates()
        val converter = CurrencyConverter(rates, pivotCurrency = prefs.primaryCurrency)
        val parser = externalBillCsvParserFactory.create(prefs.primaryCurrency, converter)
        val externalResult = parser.parseRows(rows)
        return toExternalBatch(externalResult, prefs.merchantCategoryRules)
    }

    private fun toExternalBatch(
        externalResult: ExternalBillImportResult,
        categoryRules: Map<String, com.calicoledger.core.model.TransactionCategory>,
    ): ParsedBillBatch {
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
        return ParsedBillBatch(
            formatLabel = formatName,
            logFormatCode = externalResult.billType.name,
            logDescription = "导入$formatName",
            transactions = enrichedIncoming,
            skippedRows = externalResult.skippedRows,
            errorSummary = externalResult.errors.firstOrNull()?.message,
            recognized = externalResult.billType != ExternalBillType.UNKNOWN,
        )
    }

    private suspend fun persistParsedBatch(batch: ParsedBillBatch): ImportAttempt {
        val existing = ledgerRepository.observeAllTransactions().first()
        val dedup = BillImportDeduplicator.deduplicate(existing = existing, incoming = batch.transactions)
        val toPersist = dedup.toInsert + dedup.toUpdateMerged

        if (toPersist.isNotEmpty()) {
            ledgerRepository.importTransactions(
                transactions = toPersist,
                log = CaptureLogEntity(
                    id = "log-csv-${UUID.randomUUID()}",
                    source = CaptureSource.CSV_IMPORT.name,
                    sanitizedPreview = "${batch.logDescription} ${dedup.toInsert.size} 笔，合并 ${dedup.mergedCount} 笔，跳过重复 ${dedup.duplicateCount} 笔",
                    status = CaptureLogStatus.CAPTURED.name,
                    linkedTransactionId = null,
                    timestampEpochMs = System.currentTimeMillis(),
                ),
            )
        }

        // Privacy-safe metadata only; never log merchant names, amounts, or file contents.
        diagRecorder.record(
            "bill import format=${batch.logFormatCode} imported=${dedup.toInsert.size} " +
                "merged=${dedup.mergedCount} dup=${dedup.duplicateCount} skipped=${batch.skippedRows}",
        )
        val effectiveError = if (dedup.toInsert.isEmpty() && dedup.mergedCount == 0 && dedup.duplicateCount == 0) {
            batch.errorSummary
        } else {
            null
        }
        return ImportAttempt(
            summary = CsvImportSummary(
                importedCount = dedup.toInsert.size,
                skippedCount = batch.skippedRows,
                formatLabel = batch.formatLabel,
                errorSummary = effectiveError,
                duplicateCount = dedup.duplicateCount,
                mergedCount = dedup.mergedCount,
            ),
            recognized = batch.recognized,
        )
    }

    private sealed interface ParseOutcome {
        data class Parsed(val batch: ParsedBillBatch) : ParseOutcome
        data class Terminal(val attempt: ImportAttempt) : ParseOutcome
    }

    private data class ParsedBillBatch(
        val formatLabel: String,
        val logFormatCode: String,
        val logDescription: String,
        val transactions: List<com.calicoledger.core.model.Transaction>,
        val skippedRows: Int,
        val errorSummary: String?,
        val recognized: Boolean,
    )

    private data class ImportAttempt(
        val summary: CsvImportSummary,
        val recognized: Boolean,
    )
}
