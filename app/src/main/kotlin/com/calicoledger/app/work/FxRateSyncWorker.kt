package com.calicoledger.app.work

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.calicoledger.core.database.repository.LedgerRepository
import com.calicoledger.core.model.CurrencyCode
import com.calicoledger.core.model.CurrencyRate
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import java.math.BigDecimal
import java.math.RoundingMode
import java.net.HttpURLConnection
import java.net.URL

@Serializable
private data class FrankfurterRatesResponse(
    val base: String = "CNY",
    val rates: Map<String, JsonPrimitive> = emptyMap(),
)

@HiltWorker
class FxRateSyncWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val ledgerRepository: LedgerRepository,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val now = System.currentTimeMillis()
        ledgerRepository.ensureDefaultRatesSeeded(now)

        val existingOverrides = ledgerRepository.getCurrencyRates()
            .filter { it.isManualOverride }
            .map { it.baseCurrency to it.quoteCurrency }
            .toSet()

        val fetchedRates = runCatching {
            val connection = (URL(RATES_ENDPOINT).openConnection() as HttpURLConnection).apply {
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                requestMethod = "GET"
            }
            try {
                if (connection.responseCode !in 200..299) return@runCatching emptyList()
                val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val parsed = RatesJson.decodeFromString<FrankfurterRatesResponse>(body)
                parsed.rates.mapNotNull { (code, rawValue) ->
                    val base = CurrencyCode.fromCodeOrNull(code) ?: return@mapNotNull null
                    if ((base to CurrencyCode.CNY) in existingOverrides) return@mapNotNull null
                    val cnyToQuote = CurrencyRate.parsePositiveRate(rawValue.content) ?: return@mapNotNull null
                    val inverse = BigDecimal.ONE.divide(cnyToQuote, 6, RoundingMode.HALF_UP)
                        .stripTrailingZeros()
                        .toPlainString()
                    CurrencyRate(
                        baseCurrency = base,
                        quoteCurrency = CurrencyCode.CNY,
                        rateDecimal = inverse,
                        updatedAtEpochMs = now,
                        isManualOverride = false,
                    )
                }
            } finally {
                connection.disconnect()
            }
        }.getOrDefault(emptyList())

        // Preserve local cache silently when offline; never mutate historical transactions.
        if (fetchedRates.isNotEmpty()) {
            ledgerRepository.upsertCurrencyRates(fetchedRates)
        }
        return Result.success()
    }

    companion object {
        private const val RATES_ENDPOINT = "https://api.frankfurter.app/latest?from=CNY&to=HKD,USD,JPY,EUR"
        private const val TIMEOUT_MS = 10_000
        private val RatesJson = Json { ignoreUnknownKeys = true }
    }
}
