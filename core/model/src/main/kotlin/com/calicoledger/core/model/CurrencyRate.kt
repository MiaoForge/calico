package com.calicoledger.core.model

import kotlinx.serialization.Serializable
import java.math.BigDecimal

@Serializable
data class CurrencyRate(
    val baseCurrency: CurrencyCode,
    val quoteCurrency: CurrencyCode,
    val rateDecimal: String,
    val updatedAtEpochMs: Long,
    val isManualOverride: Boolean = false,
) {
    init {
        val parsed = requireNotNull(parsePositiveRate(rateDecimal)) {
            "CurrencyRate rateDecimal must be a positive decimal string: '$rateDecimal'"
        }
        require(parsed.signum() > 0) {
            "CurrencyRate rateDecimal must be strictly positive: '$rateDecimal'"
        }
    }

    fun rate(): BigDecimal = BigDecimal(rateDecimal.trim())

    companion object {
        private val POSITIVE_DECIMAL_REGEX = Regex("^\\d+(?:\\.\\d+)?$")

        fun parsePositiveRate(raw: String): BigDecimal? {
            val trimmed = raw.trim()
            if (!POSITIVE_DECIMAL_REGEX.matches(trimmed)) return null
            return runCatching { BigDecimal(trimmed) }
                .getOrNull()
                ?.takeIf { it.signum() > 0 }
        }
    }
}
