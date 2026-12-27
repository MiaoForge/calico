package com.calicoledger.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.calicoledger.capture.base.CaptureChannelType
import com.calicoledger.core.ai.AiEndpointConfig
import com.calicoledger.core.model.CurrencyCode
import com.calicoledger.core.model.TransactionCategory
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

private val Context.userPrefsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "calico_user_prefs",
)

enum class ThemeMode(val displayNameZh: String) {
    SYSTEM("跟随系统"),
    LIGHT("暖白浅色"),
    DARK("深焙暗色"),
}

data class UserPreferences(
    val primaryCurrency: CurrencyCode = CurrencyCode.CNY,
    val secondaryCurrency: CurrencyCode = CurrencyCode.HKD,
    val monthlyBudgetMinor: Long = DEFAULT_MONTHLY_BUDGET_MINOR,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val aiConfig: AiEndpointConfig = AiEndpointConfig(
        baseUrl = DEFAULT_AI_BASE_URL,
        model = DEFAULT_AI_MODEL,
        enabled = false,
    ),
    val enabledChannels: Set<CaptureChannelType> = DEFAULT_ENABLED_CHANNELS,
    val hasCompletedOnboarding: Boolean = false,
    val captureBannerAlertEnabled: Boolean = true,
    val floatingConfirmEnabled: Boolean = true,
    val includeRcUpdates: Boolean = false,
    val diagLoggingEnabled: Boolean = true,
    val merchantCategoryRules: Map<String, TransactionCategory> = emptyMap(),
    val customAccounts: List<String> = emptyList(),
) {
    companion object {
        const val DEFAULT_MONTHLY_BUDGET_MINOR: Long = 800_000L
        const val DEFAULT_AI_BASE_URL: String = "http://127.0.0.1:8184"
        const val DEFAULT_AI_MODEL: String = "qwen4-35b-a3b-gsq-rco-iq3_xxs"
        // Never enable privileged or system-permission channels by default on fresh installs.
        val DEFAULT_ENABLED_CHANNELS: Set<CaptureChannelType> = setOf(
            CaptureChannelType.EMAIL_BILL,
            CaptureChannelType.CSV_IMPORT,
        )
    }
}

@Singleton
class UserPreferencesRepository @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {
    val preferences: Flow<UserPreferences> = context.userPrefsDataStore.data.map { prefs ->
        val primary = CurrencyCode.fromCodeOrNull(prefs[KEY_PRIMARY_CURRENCY]) ?: CurrencyCode.CNY
        val secondary = CurrencyCode.fromCodeOrNull(prefs[KEY_SECONDARY_CURRENCY]) ?: CurrencyCode.HKD
        val budget = (prefs[KEY_MONTHLY_BUDGET_MINOR] ?: UserPreferences.DEFAULT_MONTHLY_BUDGET_MINOR)
            .coerceAtLeast(100L)
        val theme = ThemeMode.entries.firstOrNull { it.name == prefs[KEY_THEME_MODE] } ?: ThemeMode.SYSTEM
        val aiBaseUrl = prefs[KEY_AI_BASE_URL] ?: UserPreferences.DEFAULT_AI_BASE_URL
        val aiModel = prefs[KEY_AI_MODEL] ?: UserPreferences.DEFAULT_AI_MODEL
        val aiEnabled = prefs[KEY_AI_ENABLED] ?: false
        val enabledChannelNames = prefs[KEY_ENABLED_CHANNELS]
        val enabledChannels = if (enabledChannelNames == null) {
            UserPreferences.DEFAULT_ENABLED_CHANNELS
        } else {
            enabledChannelNames
                .mapNotNull { name -> CaptureChannelType.entries.firstOrNull { it.name == name } }
                .toSet()
        }

        val hasCompletedOnboarding = prefs[KEY_HAS_COMPLETED_ONBOARDING] ?: false
        val captureBannerAlertEnabled = prefs[KEY_CAPTURE_BANNER_ALERT_ENABLED] ?: true
        val floatingConfirmEnabled = prefs[KEY_FLOATING_CONFIRM_ENABLED] ?: true
        val includeRcUpdates = prefs[KEY_INCLUDE_RC_UPDATES] ?: false
        val diagLoggingEnabled = prefs[KEY_DIAG_LOGGING_ENABLED] ?: true
        val merchantCategoryRules = decodeMerchantRules(prefs[KEY_MERCHANT_CATEGORY_RULES_JSON])
        val customAccounts = decodeCustomAccounts(prefs[KEY_CUSTOM_ACCOUNTS_JSON])

        UserPreferences(
            primaryCurrency = primary,
            secondaryCurrency = secondary,
            monthlyBudgetMinor = budget,
            themeMode = theme,
            aiConfig = AiEndpointConfig(
                baseUrl = aiBaseUrl,
                model = aiModel,
                enabled = aiEnabled,
            ),
            enabledChannels = enabledChannels,
            hasCompletedOnboarding = hasCompletedOnboarding,
            captureBannerAlertEnabled = captureBannerAlertEnabled,
            floatingConfirmEnabled = floatingConfirmEnabled,
            includeRcUpdates = includeRcUpdates,
            diagLoggingEnabled = diagLoggingEnabled,
            merchantCategoryRules = merchantCategoryRules,
            customAccounts = customAccounts,
        )
    }

    suspend fun current(): UserPreferences = preferences.first()

    suspend fun setPrimaryCurrency(currency: CurrencyCode) {
        context.userPrefsDataStore.edit { it[KEY_PRIMARY_CURRENCY] = currency.code }
    }

    suspend fun setSecondaryCurrency(currency: CurrencyCode) {
        context.userPrefsDataStore.edit { it[KEY_SECONDARY_CURRENCY] = currency.code }
    }

    suspend fun setMonthlyBudgetMinor(budgetMinor: Long) {
        context.userPrefsDataStore.edit { it[KEY_MONTHLY_BUDGET_MINOR] = budgetMinor.coerceAtLeast(100L) }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.userPrefsDataStore.edit { it[KEY_THEME_MODE] = mode.name }
    }

    suspend fun setAiConfig(config: AiEndpointConfig) {
        context.userPrefsDataStore.edit {
            it[KEY_AI_BASE_URL] = config.baseUrl.trim()
            it[KEY_AI_MODEL] = config.model.trim()
            it[KEY_AI_ENABLED] = config.enabled
        }
    }

    suspend fun setChannelEnabled(channel: CaptureChannelType, enabled: Boolean) {
        context.userPrefsDataStore.edit { prefs ->
            val currentSet = prefs[KEY_ENABLED_CHANNELS]?.toMutableSet()
                ?: UserPreferences.DEFAULT_ENABLED_CHANNELS.map { it.name }.toMutableSet()
            if (enabled) currentSet.add(channel.name) else currentSet.remove(channel.name)
            prefs[KEY_ENABLED_CHANNELS] = currentSet
        }
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        context.userPrefsDataStore.edit { it[KEY_HAS_COMPLETED_ONBOARDING] = completed }
    }

    suspend fun setCaptureBannerAlertEnabled(enabled: Boolean) {
        context.userPrefsDataStore.edit { it[KEY_CAPTURE_BANNER_ALERT_ENABLED] = enabled }
    }

    suspend fun setFloatingConfirmEnabled(enabled: Boolean) {
        context.userPrefsDataStore.edit { it[KEY_FLOATING_CONFIRM_ENABLED] = enabled }
    }

    suspend fun setIncludeRcUpdates(enabled: Boolean) {
        context.userPrefsDataStore.edit { it[KEY_INCLUDE_RC_UPDATES] = enabled }
    }

    suspend fun setDiagLoggingEnabled(enabled: Boolean) {
        context.userPrefsDataStore.edit { it[KEY_DIAG_LOGGING_ENABLED] = enabled }
    }

    suspend fun setMerchantCategoryRule(merchant: String, category: TransactionCategory) {
        if (MerchantCategoryRuleMatcher.normalizeKey(merchant) == null) return
        context.userPrefsDataStore.edit { prefs ->
            val current = decodeMerchantRules(prefs[KEY_MERCHANT_CATEGORY_RULES_JSON])
            val updated = MerchantCategoryRuleMatcher.remember(current, merchant, category)
            prefs[KEY_MERCHANT_CATEGORY_RULES_JSON] = encodeMerchantRules(updated)
        }
    }

    suspend fun removeMerchantCategoryRule(normalizedKey: String) {
        context.userPrefsDataStore.edit { prefs ->
            val current = decodeMerchantRules(prefs[KEY_MERCHANT_CATEGORY_RULES_JSON])
            if (normalizedKey !in current) return@edit
            val updated = LinkedHashMap(current).apply { remove(normalizedKey) }
            prefs[KEY_MERCHANT_CATEGORY_RULES_JSON] = encodeMerchantRules(updated)
        }
    }

    suspend fun clearMerchantCategoryRules() {
        context.userPrefsDataStore.edit { prefs ->
            prefs.remove(KEY_MERCHANT_CATEGORY_RULES_JSON)
        }
    }

    suspend fun addCustomAccount(account: String) {
        if (ManualAccountOptions.normalize(account) == null) return
        context.userPrefsDataStore.edit { prefs ->
            val current = decodeCustomAccounts(prefs[KEY_CUSTOM_ACCOUNTS_JSON])
            val updated = ManualAccountOptions.addCustomAccount(current, account)
            prefs[KEY_CUSTOM_ACCOUNTS_JSON] = encodeCustomAccounts(updated)
        }
    }

    private fun decodeMerchantRules(rawJson: String?): Map<String, TransactionCategory> {
        if (rawJson.isNullOrBlank()) return emptyMap()
        return runCatching {
            val rawMap = rulesJson.decodeFromString<Map<String, String>>(rawJson)
            val result = LinkedHashMap<String, TransactionCategory>(rawMap.size)
            rawMap.forEach { (key, catName) ->
                val cleanKey = key.trim().lowercase()
                val category = TransactionCategory.entries.firstOrNull { it.name == catName }
                if (cleanKey.isNotEmpty() && category != null) {
                    result[cleanKey] = category
                }
            }
            result
        }.getOrDefault(emptyMap())
    }

    private fun encodeMerchantRules(rules: Map<String, TransactionCategory>): String {
        val rawMap = LinkedHashMap<String, String>(rules.size)
        rules.forEach { (key, category) -> rawMap[key] = category.name }
        return rulesJson.encodeToString(rawMap)
    }

    companion object {
        private val rulesJson = Json { ignoreUnknownKeys = true }

        internal fun decodeCustomAccounts(rawJson: String?): List<String> {
            if (rawJson.isNullOrBlank()) return emptyList()
            return runCatching {
                val rawList = rulesJson.decodeFromString<List<String>>(rawJson)
                var accounts = emptyList<String>()
                for (entry in rawList) {
                    accounts = ManualAccountOptions.addCustomAccount(accounts, entry)
                }
                accounts
            }.getOrDefault(emptyList())
        }

        internal fun encodeCustomAccounts(accounts: List<String>): String =
            rulesJson.encodeToString(accounts)

        private val KEY_PRIMARY_CURRENCY = stringPreferencesKey("primary_currency")
        private val KEY_SECONDARY_CURRENCY = stringPreferencesKey("secondary_currency")
        private val KEY_MONTHLY_BUDGET_MINOR = longPreferencesKey("monthly_budget_minor")
        private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        private val KEY_AI_BASE_URL = stringPreferencesKey("ai_base_url")
        private val KEY_AI_MODEL = stringPreferencesKey("ai_model")
        private val KEY_AI_ENABLED = booleanPreferencesKey("ai_enabled")
        private val KEY_ENABLED_CHANNELS = stringSetPreferencesKey("enabled_channels")
        private val KEY_HAS_COMPLETED_ONBOARDING = booleanPreferencesKey("has_completed_onboarding")
        private val KEY_CAPTURE_BANNER_ALERT_ENABLED = booleanPreferencesKey("capture_banner_alert_enabled")
        private val KEY_FLOATING_CONFIRM_ENABLED = booleanPreferencesKey("floating_confirm_enabled")
        private val KEY_INCLUDE_RC_UPDATES = booleanPreferencesKey("include_rc_updates")
        private val KEY_DIAG_LOGGING_ENABLED = booleanPreferencesKey("diag_logging_enabled")
        private val KEY_MERCHANT_CATEGORY_RULES_JSON = stringPreferencesKey("merchant_category_rules_json")
        private val KEY_CUSTOM_ACCOUNTS_JSON = stringPreferencesKey("custom_accounts_json")
    }
}
