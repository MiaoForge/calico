package com.calicoledger.app.di

import com.calicoledger.app.data.KeystoreSecretStore
import com.calicoledger.app.data.SecretStore
import com.calicoledger.app.data.UserPreferencesRepository
import com.calicoledger.capture.base.EmailBillParser
import com.calicoledger.capture.base.ScreenshotBillParser
import com.calicoledger.core.ai.AiConfigProvider
import com.calicoledger.core.ai.AiCredentialProvider
import com.calicoledger.core.ai.AiEndpointConfig
import com.calicoledger.core.ai.AiInsightsEngine
import com.calicoledger.core.ai.LedgerAiParser
import com.calicoledger.core.ai.LocalInsightsCalculator
import com.calicoledger.core.ai.OpenAiClientFactory
import com.calicoledger.core.database.csv.DualCurrencyCsvCodec
import com.calicoledger.core.database.csv.ExternalBillCsvParser
import com.calicoledger.core.model.CurrencyCode
import com.calicoledger.core.model.CurrencyConverter
import com.calicoledger.core.pipeline.DeduplicationEngine
import com.calicoledger.core.pipeline.PiiSanitizer
import com.calicoledger.core.pipeline.RegexExpenseParser
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class SecretStoreModule {
    @Binds
    @Singleton
    abstract fun bindSecretStore(impl: KeystoreSecretStore): SecretStore
}

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideAiConfigProvider(
        preferencesRepository: UserPreferencesRepository,
    ): AiConfigProvider = object : AiConfigProvider {
        override suspend fun getConfig(): AiEndpointConfig =
            preferencesRepository.current().aiConfig
    }

    @Provides
    @Singleton
    fun provideAiCredentialProvider(
        secretStore: SecretStore,
    ): AiCredentialProvider = object : AiCredentialProvider {
        override suspend fun getApiKey(): String? = secretStore.getApiKey()
    }

    @Provides
    @Singleton
    fun provideOpenAiClientFactory(): OpenAiClientFactory = OpenAiClientFactory()

    @Provides
    @Singleton
    fun providePiiSanitizer(): PiiSanitizer = PiiSanitizer()

    @Provides
    @Singleton
    fun provideDeduplicationEngine(): DeduplicationEngine = DeduplicationEngine()

    @Provides
    @Singleton
    fun provideRegexExpenseParser(): RegexExpenseParser = RegexExpenseParser()

    @Provides
    @Singleton
    fun provideLedgerAiParser(
        configProvider: AiConfigProvider,
        credentialProvider: AiCredentialProvider,
        clientFactory: OpenAiClientFactory,
    ): LedgerAiParser = LedgerAiParser(
        configProvider = configProvider,
        credentialProvider = credentialProvider,
        clientFactory = clientFactory,
    )

    @Provides
    @Singleton
    fun provideLocalInsightsCalculator(): LocalInsightsCalculator = LocalInsightsCalculator()

    @Provides
    @Singleton
    fun provideAiInsightsEngine(
        configProvider: AiConfigProvider,
        credentialProvider: AiCredentialProvider,
        clientFactory: OpenAiClientFactory,
        localCalculator: LocalInsightsCalculator,
    ): AiInsightsEngine = AiInsightsEngine(
        configProvider = configProvider,
        credentialProvider = credentialProvider,
        clientFactory = clientFactory,
        localCalculator = localCalculator,
    )

    @Provides
    @Singleton
    fun provideDualCurrencyCsvCodec(): DualCurrencyCsvCodec = DualCurrencyCsvCodec()

    @Provides
    @Singleton
    fun provideExternalBillCsvParserFactory(): ExternalBillCsvParserFactory =
        ExternalBillCsvParserFactory { primaryCurrency, converter ->
            ExternalBillCsvParser(
                primaryCurrency = primaryCurrency,
                currencyConverter = converter,
            )
        }

    @Provides
    @Singleton
    fun provideEmailBillParser(): EmailBillParser = EmailBillParser()

    @Provides
    @Singleton
    fun provideScreenshotBillParser(): ScreenshotBillParser = ScreenshotBillParser()
}

fun interface ExternalBillCsvParserFactory {
    fun create(primaryCurrency: CurrencyCode, converter: CurrencyConverter): ExternalBillCsvParser
}
