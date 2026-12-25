package com.calicoledger.core.model

import kotlinx.serialization.Serializable
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

@Serializable
data class MoneyAmount(
    val minorUnits: Long,
    val currency: CurrencyCode,
) {
    fun toBigDecimal(): BigDecimal = BigDecimal.valueOf(minorUnits, currency.minorUnitDigits)

    fun abs(): MoneyAmount = copy(minorUnits = kotlin.math.abs(minorUnits))

    fun negate(): MoneyAmount = copy(minorUnits = Math.negateExact(minorUnits))

    operator fun plus(other: MoneyAmount): MoneyAmount {
        require(currency == other.currency) {
            "Cannot add amounts with different currencies: ${currency.code} and ${other.currency.code}"
        }
        return MoneyAmount(
            minorUnits = Math.addExact(minorUnits, other.minorUnits),
            currency = currency,
        )
    }

    operator fun minus(other: MoneyAmount): MoneyAmount {
        require(currency == other.currency) {
            "Cannot subtract amounts with different currencies: ${currency.code} and ${other.currency.code}"
        }
        return MoneyAmount(
            minorUnits = Math.subtractExact(minorUnits, other.minorUnits),
            currency = currency,
        )
    }

    fun toDisplayString(
        includeCode: Boolean = false,
        includePlusSign: Boolean = false,
    ): String {
        val sign = when {
            minorUnits < 0L -> "-"
            minorUnits > 0L && includePlusSign -> "+"
            else -> ""
        }
        val pattern = if (currency.minorUnitDigits == 0) {
            "#,##0"
        } else {
            "#,##0." + "0".repeat(currency.minorUnitDigits)
        }
        val formatter = DecimalFormat(pattern, DecimalFormatSymbols(Locale.US))
        val formattedNumber = formatter.format(toBigDecimal().abs())
        // Multi-character symbols such as HK$ and JP¥ match the PRD spacing ("HK$ 68.00").
        val symbolSeparator = if (currency.symbol.length > 1) " " else ""
        val codeSuffix = if (includeCode) " ${currency.code}" else ""
        return "$sign${currency.symbol}$symbolSeparator$formattedNumber$codeSuffix"
    }

    companion object {
        private val DECIMAL_REGEX = Regex("^[+-]?\\d+(?:\\.\\d+)?$")

        fun zero(currency: CurrencyCode): MoneyAmount = MoneyAmount(0L, currency)

        fun fromBigDecimal(
            amount: BigDecimal,
            currency: CurrencyCode,
            roundingMode: RoundingMode = RoundingMode.HALF_UP,
        ): MoneyAmount {
            val scaled = amount
                .movePointRight(currency.minorUnitDigits)
                .setScale(0, roundingMode)
            return MoneyAmount(
                minorUnits = scaled.longValueExact(),
                currency = currency,
            )
        }

        fun fromBigDecimalExact(
            amount: BigDecimal,
            currency: CurrencyCode,
        ): MoneyAmount = fromBigDecimal(amount, currency, RoundingMode.UNNECESSARY)

        fun parse(
            decimalText: String,
            currency: CurrencyCode,
            roundingMode: RoundingMode = RoundingMode.HALF_UP,
        ): MoneyAmount? {
            val cleaned = decimalText.trim().replace(",", "")
            if (!DECIMAL_REGEX.matches(cleaned)) return null
            return runCatching {
                fromBigDecimal(BigDecimal(cleaned), currency, roundingMode)
            }.getOrNull()
        }
    }
}
