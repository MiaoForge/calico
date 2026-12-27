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
        importBillBytesInternal(bytes, allowZipExtraction = true).summary
    }

    private suspend fun importBillBytesInternal(
        bytes: ByteArray,
        allowZipExtraction: Boolean,
    ): ImportAttempt {
        return when (BillFileDecoder.detectKind(bytes)) {
            BillFileKind.EMPTY -> {
                diagRecorder.record("bill import format=EMPTY imported=0 skipped=0")
                ImportAttempt(
                    summary = CsvImportSummary(0, 0, "空文件", "文件内容为空，请选择有效的微信/支付宝/三花账单文件"),
                    recognized = false,
                )
            }

            BillFileKind.XLSX -> {
                val rows = runCatching { XlsxTableReader.readFirstSheetRows(bytes) }
                    .getOrElse {
                        diagRecorder.record("bill import format=XLSX_ERROR imported=0 skipped=0")
                        return ImportAttempt(
                            summary = CsvImportSummary(
                                0,
                                0,
                                "XLSX 账单",
                                "无法读取 XLSX 表格，请确认文件完整，或重新从微信支付导出账单",
                            ),
                            recognized = false,
                        )
                    }
                importExternalRows(rows)
            }

            BillFileKind.ZIP_ARCHIVE -> {
                if (!allowZipExtraction) {
                    diagRecorder.record("bill import format=NESTED_ZIP imported=0 skipped=0")
                    return ImportAttempt(
                        summary = CsvImportSummary(
                            0,
                            0,
                            "嵌套压缩包",
                            "暂不支持多层嵌套压缩包，请先解压出 .csv 或 .xlsx 后再导入",
                        ),
                        recognized = false,
                    )
                }
                importZipArchive(bytes)
            }

            BillFileKind.LEGACY_XLS_OR_ENCRYPTED_OFFICE -> {
                diagRecorder.record("bill import format=LEGACY_XLS imported=0 skipped=0")
                ImportAttempt(
                    summary = CsvImportSummary(
                        0,
                        0,
                        "旧版或加密 Excel",
                        "暂不支持旧版 .xls 或加密 Excel 文件，请另存为未加密 .xlsx/.csv 后导入",
                    ),
                    recognized = false,
                )
            }

            BillFileKind.PDF -> {
                diagRecorder.record("bill import format=PDF imported=0 skipped=0")
                ImportAttempt(
                    summary = CsvImportSummary(
                        0,
                        0,
                        "PDF 文件",
                        "暂不支持 PDF 账单，请导出微信支付(.xlsx/.csv)或支付宝(.csv)后导入",
                    ),
                    recognized = false,
                )
            }

            BillFileKind.UNSUPPORTED_ARCHIVE -> {
                diagRecorder.record("bill import format=UNSUPPORTED_ARCHIVE imported=0 skipped=0")
                ImportAttempt(
                    summary = CsvImportSummary(
                        0,
                        0,
                        "压缩包",
                        "暂不支持直接解析此类压缩包，请先解压出 .csv 或 .xlsx 后再导入",
                    ),
                    recognized = false,
                )
            }

            BillFileKind.IMAGE -> {
                diagRecorder.record("bill import format=IMAGE imported=0 skipped=0")
                ImportAttempt(
                    summary = CsvImportSummary(
                        0,
                        0,
                        "图片文件",
                        "检测到图片文件，请使用「截图记账」；此处仅支持微信/支付宝/三花账单文件",
                    ),
                    recognized = false,
                )
            }

            BillFileKind.OTHER_BINARY -> {
                diagRecorder.record("bill import format=BINARY imported=0 skipped=0")
                ImportAttempt(
                    summary = CsvImportSummary(
                        0,
                        0,
                        "不支持的文件",
                        "不支持的文件格式，请导入微信支付(.xlsx/.csv)、支付宝(.csv)或三花双币(.csv)",
                    ),
                    recognized = false,
                )
            }

            BillFileKind.TEXT -> importDecodedText(bytes)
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
                var recognizedCount = 0
                var totalImported = 0
                var totalMerged = 0
                var totalDuplicate = 0
                var totalSkipped = 0
                val contributingFormatLabels = linkedSetOf<String>()
                val recognizedFormatLabels = linkedSetOf<String>()
                var firstRecognizedError: String? = null
                var fallback: ImportAttempt? = null

                for (entry in extracted.entries) {
                    val attempt = importBillBytesInternal(entry.bytes, allowZipExtraction = false)
                    if (attempt.recognized) {
                        recognizedCount++
                        val s = attempt.summary
                        totalImported += s.importedCount
                        totalMerged += s.mergedCount
                        totalDuplicate += s.duplicateCount
                        totalSkipped += s.skippedCount
                        if (s.formatLabel.isNotBlank()) {
                            recognizedFormatLabels.add(s.formatLabel)
                            if (s.importedCount > 0 || s.mergedCount > 0 || s.duplicateCount > 0) {
                                contributingFormatLabels.add(s.formatLabel)
                            }
                        }
                        if (firstRecognizedError == null && s.errorSummary != null) {
                            firstRecognizedError = s.errorSummary
                        }
                    } else if (fallback == null) {
                        fallback = attempt
                    }
                }

                if (recognizedCount > 0) {
                    val labels = contributingFormatLabels.ifEmpty { recognizedFormatLabels }
                    val combinedFormatLabel = when {
                        labels.isEmpty() -> "压缩包账单"
                        labels.size == 1 -> labels.first()
                        else -> labels.joinToString(" / ")
                    }
                    val effectiveError = if (totalImported == 0 && totalMerged == 0 && totalDuplicate == 0) {
                        firstRecognizedError
                    } else {
                        null
                    }
                    return ImportAttempt(
                        summary = CsvImportSummary(
                            importedCount = totalImported,
                            skippedCount = totalSkipped,
                            formatLabel = combinedFormatLabel,
                            errorSummary = effectiveError,
                            duplicateCount = totalDuplicate,
                            mergedCount = totalMerged,
                        ),
                        recognized = true,
                    )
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

    private suspend fun importDecodedText(bytes: ByteArray): ImportAttempt {
        val decodedText = BillFileDecoder.decodeTextAuto(bytes)
        val trimmed = decodedText.trim()
        if (trimmed.isEmpty()) {
            diagRecorder.record("bill import format=EMPTY imported=0 skipped=0")
            return ImportAttempt(
                summary = CsvImportSummary(0, 0, "空文件", "文件内容为空，请选择有效的微信/支付宝/三花账单文件"),
                recognized = false,
            )
        }

        val firstLine = trimmed.trimStart('\uFEFF').lineSequence().firstOrNull().orEmpty().lowercase(Locale.ROOT)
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
            return ImportAttempt(
                summary = CsvImportSummary(
                    importedCount = dedup.toInsert.size,
                    skippedCount = result.skippedRows,
                    formatLabel = "三花标准双币 CSV",
                    errorSummary = result.errors.firstOrNull()?.message,
                    duplicateCount = dedup.duplicateCount,
                    mergedCount = dedup.mergedCount,
                ),
                recognized = true,
            )
        }

        val prefs = preferencesRepository.current()
        ledgerRepository.ensureDefaultRatesSeeded(System.currentTimeMillis())
        val rates = ledgerRepository.getCurrencyRates()
        val converter = CurrencyConverter(rates, pivotCurrency = prefs.primaryCurrency)
        val parser = externalBillCsvParserFactory.create(prefs.primaryCurrency, converter)
        val externalResult = parser.parse(decodedText)
        return finishExternalImport(externalResult, prefs.merchantCategoryRules)
    }

    private suspend fun importExternalRows(rows: List<List<String>>): ImportAttempt {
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
    ): ImportAttempt {
        val formatName = when (externalResult.billType) {
            ExternalBillType.WECHAT_PAY -> "微信支付账单"
            ExternalBillType.ALIPAY -> "支付宝账单"
            ExternalBillType.UNKNOWN -> "未识别账单格式"
        }

        val enrichedIncoming = externalResult.transactions.map { txn ->
            val matchedCategory = MerchantCategoryRuleMatcher.match(txn.merchant, categoryRules)
            if (matchedCategory != null) txn.copy(category = matchedCategory) else txn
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
        return ImportAttempt(
            summary = CsvImportSummary(
                importedCount = dedup.toInsert.size,
                skippedCount = externalResult.skippedRows,
                formatLabel = formatName,
                errorSummary = externalResult.errors.firstOrNull()?.message,
                duplicateCount = dedup.duplicateCount,
                mergedCount = dedup.mergedCount,
            ),
            recognized = externalResult.billType != ExternalBillType.UNKNOWN,
        )
    }

    private data class ImportAttempt(
        val summary: CsvImportSummary,
        val recognized: Boolean,
    )
}
