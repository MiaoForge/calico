package com.calicoledger.core.model

import kotlinx.serialization.Serializable
import java.math.BigDecimal
import java.math.RoundingMode

@Serializable
data class ConversionSnapshot(
    val originalAmount: MoneyAmount,
    val primaryAmount: MoneyAmount,
    val fxRateSnapshot: String,
) {
    init {
        requireNotNull(CurrencyRate.parsePositiveRate(fxRateSnapshot)) {
            "fxRateSnapshot must be a positive decimal string: '$fxRateSnapshot'"
        }
    }
}

class CurrencyConverter(
    rates: List<CurrencyRate>,
    private val pivotCurrency: CurrencyCode = CurrencyCode.CNY,
) {
    private val latestRateByPair: Map<Pair<CurrencyCode, CurrencyCode>, CurrencyRate> =
        rates
            .groupBy { it.baseCurrency to it.quoteCurrency }
            .mapValues { (_, candidates) ->
                candidates.maxWith(
                    compareBy<CurrencyRate> { it.isManualOverride }
                        .thenBy { it.updatedAtEpochMs },
                )
            }

    fun resolveRate(from: CurrencyCode, to: CurrencyCode): BigDecimal? {
        if (from == to) return BigDecimal.ONE
        resolveDirectOrInverse(from, to)?.let { return it }
        if (from != pivotCurrency && to != pivotCurrency) {
            val fromToPivot = resolveDirectOrInverse(from, pivotCurrency) ?: return null
            val pivotToTarget = resolveDirectOrInverse(pivotCurrency, to) ?: return null
            return fromToPivot.multiply(pivotToTarget).setScale(RATE_SCALE, RoundingMode.HALF_UP)
        }
        return null
    }

    fun convert(
        amount: MoneyAmount,
        targetCurrency: CurrencyCode,
    ): ConversionSnapshot? {
        val rate = resolveRate(amount.currency, targetCurrency) ?: return null
        val primaryAmount = MoneyAmount.fromBigDecimal(
            amount = amount.toBigDecimal().multiply(rate),
            currency = targetCurrency,
            roundingMode = RoundingMode.HALF_UP,
        )
        return ConversionSnapshot(
            originalAmount = amount,
            primaryAmount = primaryAmount,
            fxRateSnapshot = normalizeRateString(rate),
        )
    }

    fun convertWithSnapshot(
        amount: MoneyAmount,
        targetCurrency: CurrencyCode,
        fxRateSnapshot: String,
    ): ConversionSnapshot {
        val rate = requireNotNull(CurrencyRate.parsePositiveRate(fxRateSnapshot)) {
            "fxRateSnapshot must be a positive decimal string: '$fxRateSnapshot'"
        }
        val primaryAmount = MoneyAmount.fromBigDecimal(
            amount = amount.toBigDecimal().multiply(rate),
            currency = targetCurrency,
            roundingMode = RoundingMode.HALF_UP,
        )
        return ConversionSnapshot(
            originalAmount = amount,
            primaryAmount = primaryAmount,
            fxRateSnapshot = normalizeRateString(rate),
        )
    }

    private fun resolveDirectOrInverse(from: CurrencyCode, to: CurrencyCode): BigDecimal? {
        latestRateByPair[from to to]?.let { return it.rate() }
        latestRateByPair[to to from]?.let { inverseRate ->
            return BigDecimal.ONE.divide(inverseRate.rate(), RATE_SCALE, RoundingMode.HALF_UP)
        }
        return null
    }

    companion object {
        const val RATE_SCALE: Int = 8

        private fun normalizeRateString(rate: BigDecimal): String =
            rate.stripTrailingZeros().toPlainString()
    }
}
