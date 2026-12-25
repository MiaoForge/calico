package com.calicoledger.core.model

import kotlinx.serialization.Serializable
import java.util.Locale

@Serializable
enum class CurrencyCode(
    val code: String,
    val symbol: String,
    val displayNameZh: String,
    val minorUnitDigits: Int,
) {
    CNY(code = "CNY", symbol = "¥", displayNameZh = "人民币", minorUnitDigits = 2),
    HKD(code = "HKD", symbol = "HK$", displayNameZh = "港币", minorUnitDigits = 2),
    USD(code = "USD", symbol = "$", displayNameZh = "美元", minorUnitDigits = 2),
    JPY(code = "JPY", symbol = "JP¥", displayNameZh = "日元", minorUnitDigits = 0),
    EUR(code = "EUR", symbol = "€", displayNameZh = "欧元", minorUnitDigits = 2),
    ;

    companion object {
        private val byCode: Map<String, CurrencyCode> = entries.associateBy { it.code }

        fun fromCodeOrNull(raw: String?): CurrencyCode? {
            val normalized = raw?.trim()?.uppercase(Locale.ROOT) ?: return null
            if (normalized.isEmpty()) return null
            return byCode[normalized]
        }
    }
}
