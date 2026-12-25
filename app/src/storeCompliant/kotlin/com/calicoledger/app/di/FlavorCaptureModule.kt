package com.calicoledger.app.di

import com.calicoledger.capture.base.CaptureCapabilitiesProvider
import com.calicoledger.capture.base.StoreCompliantCapabilitiesProvider
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class FlavorCaptureModule {

    @Binds
    @Singleton
    abstract fun bindCaptureCapabilitiesProvider(
        impl: StoreCompliantCapabilitiesProvider,
    ): CaptureCapabilitiesProvider
}
