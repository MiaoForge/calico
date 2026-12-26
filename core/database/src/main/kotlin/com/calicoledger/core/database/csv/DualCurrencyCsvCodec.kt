package com.calicoledger.core.database.csv

import com.calicoledger.core.model.CaptureSource
import com.calicoledger.core.model.CurrencyCode
import com.calicoledger.core.model.CurrencyRate
import com.calicoledger.core.model.MoneyAmount
import com.calicoledger.core.model.Transaction
import com.calicoledger.core.model.TransactionCategory
import java.math.RoundingMode

data class CsvRowError(
    val rowNumber: Int,
    val message: String,
)

data class CsvImportResult(
    val transactions: List<Transaction>,
    val skippedRows: Int,
    val errors: List<CsvRowError>,
)

class DualCurrencyCsvCodec {

    fun export(transactions: List<Transaction>): String = buildString {
        append(Rfc4180Csv.formatRow(HEADERS))
        for (txn in transactions) {
            append('\n')
            append(
                Rfc4180Csv.formatRow(
                    listOf(
                        txn.id,
                        txn.timestampEpochMs.toString(),
                        txn.originalAmount.toBigDecimal().toPlainString(),
                        txn.originalCurrency.code,
                        txn.fxRateSnapshot,
                        txn.primaryAmount.toBigDecimal().toPlainString(),
                        txn.primaryCurrency.code,
                        txn.merchant,
                        txn.category.name,
                        txn.account,
                        txn.mergedSources.joinToString(SOURCES_SEPARATOR) { it.name },
                        txn.isExpense.toString(),
                        txn.isConfirmed.toString(),
                        txn.note.orEmpty(),
                    ),
                ),
            )
        }
    }

    fun import(csvContent: String): CsvImportResult {
        val rows = Rfc4180Csv.parseRows(csvContent.trimStart('\uFEFF'))
        if (rows.isEmpty()) {
            return CsvImportResult(
                transactions = emptyList(),
                skippedRows = 0,
                errors = emptyList(),
            )
        }

        val headerIndexByName = rows.first()
            .mapIndexed { index, name -> name.trimStart('\uFEFF').trim().lowercase() to index }
            .toMap()

        val missingColumns = REQUIRED_HEADERS.filter { it !in headerIndexByName }
        if (missingColumns.isNotEmpty()) {
            return CsvImportResult(
                transactions = emptyList(),
                skippedRows = rows.size - 1,
                errors = listOf(
                    CsvRowError(
                        rowNumber = 1,
                        message = "Missing required columns: ${missingColumns.joinToString(", ")}",
                    ),
                ),
            )
        }

        val transactions = mutableListOf<Transaction>()
        val errors = mutableListOf<CsvRowError>()
        var skippedRows = 0

        for (i in 1 until rows.size) {
            val row = rows[i]
            val rowNumber = i + 1
            try {
                transactions.add(parseRow(row, headerIndexByName))
            } catch (ex: IllegalArgumentException) {
                skippedRows++
                errors.add(CsvRowError(rowNumber = rowNumber, message = ex.message ?: "Invalid CSV row"))
            }
        }

        return CsvImportResult(
            transactions = transactions,
            skippedRows = skippedRows,
            errors = errors,
        )
    }

    private fun parseRow(
        row: List<String>,
        headerIndexByName: Map<String, Int>,
    ): Transaction {
        fun cell(column: String): String {
            val idx = headerIndexByName[column] ?: return ""
            return row.getOrNull(idx).orEmpty()
        }

        val id = cell(COL_ID).trim()
        require(id.isNotEmpty()) { "Missing '$COL_ID'" }

        val timestampMs = cell(COL_TIMESTAMP_MS).trim().toLongOrNull()
            ?: throw IllegalArgumentException("Invalid '$COL_TIMESTAMP_MS'")

        val originalCurrency = CurrencyCode.fromCodeOrNull(cell(COL_ORIGINAL_CURRENCY))
            ?: throw IllegalArgumentException("Unknown '$COL_ORIGINAL_CURRENCY': '${cell(COL_ORIGINAL_CURRENCY)}'")
        val primaryCurrency = CurrencyCode.fromCodeOrNull(cell(COL_PRIMARY_CURRENCY))
            ?: throw IllegalArgumentException("Unknown '$COL_PRIMARY_CURRENCY': '${cell(COL_PRIMARY_CURRENCY)}'")

        val originalAmount = MoneyAmount.parse(
            decimalText = cell(COL_ORIGINAL_AMOUNT),
            currency = originalCurrency,
            roundingMode = RoundingMode.HALF_UP,
        ) ?: throw IllegalArgumentException("Invalid '$COL_ORIGINAL_AMOUNT': '${cell(COL_ORIGINAL_AMOUNT)}'")

        val primaryAmount = MoneyAmount.parse(
            decimalText = cell(COL_PRIMARY_AMOUNT),
            currency = primaryCurrency,
            roundingMode = RoundingMode.HALF_UP,
        ) ?: throw IllegalArgumentException("Invalid '$COL_PRIMARY_AMOUNT': '${cell(COL_PRIMARY_AMOUNT)}'")

        val fxRate = cell(COL_FX_RATE).trim()
        requireNotNull(CurrencyRate.parsePositiveRate(fxRate)) {
            "Invalid '$COL_FX_RATE': '$fxRate'"
        }

        val merchant = cell(COL_MERCHANT).trim()
        require(merchant.isNotEmpty()) { "Missing '$COL_MERCHANT'" }

        val category = TransactionCategory.entries
            .firstOrNull { it.name.equals(cell(COL_CATEGORY).trim(), ignoreCase = true) }
            ?: TransactionCategory.OTHER

        val account = cell(COL_ACCOUNT).trim().ifEmpty { "未知账户" }

        val parsedSources = cell(COL_MERGED_SOURCES)
            .split(SOURCES_SEPARATOR)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .mapNotNull { token -> CaptureSource.entries.firstOrNull { it.name == token } }
            .ifEmpty { listOf(CaptureSource.CSV_IMPORT) }

        val isExpense = parseBoolean(cell(COL_IS_EXPENSE), defaultValue = true)
        val isConfirmed = parseBoolean(cell(COL_IS_CONFIRMED), defaultValue = true)
        val note = cell(COL_NOTE).takeIf { it.isNotEmpty() }

        return Transaction(
            id = id,
            originalAmountMinor = originalAmount.minorUnits,
            originalCurrency = originalCurrency,
            fxRateSnapshot = fxRate,
            primaryAmountMinor = primaryAmount.minorUnits,
            primaryCurrency = primaryCurrency,
            merchant = merchant,
            category = category,
            account = account,
            mergedSources = parsedSources,
            timestampEpochMs = timestampMs,
            note = note,
            isConfirmed = isConfirmed,
            isExpense = isExpense,
        )
    }

    private fun parseBoolean(raw: String, defaultValue: Boolean): Boolean =
        when (raw.trim().lowercase()) {
            "true", "1", "yes" -> true
            "false", "0", "no" -> false
            "" -> defaultValue
            else -> throw IllegalArgumentException("Invalid boolean value: '$raw'")
        }

    companion object {
        const val COL_ID = "id"
        const val COL_TIMESTAMP_MS = "timestamp_ms"
        const val COL_ORIGINAL_AMOUNT = "original_amount"
        const val COL_ORIGINAL_CURRENCY = "original_currency"
        const val COL_FX_RATE = "fx_rate"
        const val COL_PRIMARY_AMOUNT = "primary_amount"
        const val COL_PRIMARY_CURRENCY = "primary_currency"
        const val COL_MERCHANT = "merchant"
        const val COL_CATEGORY = "category"
        const val COL_ACCOUNT = "account"
        const val COL_MERGED_SOURCES = "merged_sources"
        const val COL_IS_EXPENSE = "is_expense"
        const val COL_IS_CONFIRMED = "is_confirmed"
        const val COL_NOTE = "note"

        private const val SOURCES_SEPARATOR = ";"

        val HEADERS: List<String> = listOf(
            COL_ID,
            COL_TIMESTAMP_MS,
            COL_ORIGINAL_AMOUNT,
            COL_ORIGINAL_CURRENCY,
            COL_FX_RATE,
            COL_PRIMARY_AMOUNT,
            COL_PRIMARY_CURRENCY,
            COL_MERCHANT,
            COL_CATEGORY,
            COL_ACCOUNT,
            COL_MERGED_SOURCES,
            COL_IS_EXPENSE,
            COL_IS_CONFIRMED,
            COL_NOTE,
        )

        private val REQUIRED_HEADERS: List<String> = listOf(
            COL_ID,
            COL_TIMESTAMP_MS,
            COL_ORIGINAL_AMOUNT,
            COL_ORIGINAL_CURRENCY,
            COL_FX_RATE,
            COL_PRIMARY_AMOUNT,
            COL_PRIMARY_CURRENCY,
            COL_MERCHANT,
        )
    }
}
