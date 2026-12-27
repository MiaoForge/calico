package com.calicoledger.app.di

import com.calicoledger.app.alert.FloatingConfirmPresenter
import com.calicoledger.app.alert.NoOpFloatingConfirmPresenter
import com.calicoledger.app.capture.AutoScreenshotWatcher
import com.calicoledger.app.capture.NoOpAutoScreenshotWatcher
import com.calicoledger.app.capture.NoOpScreenSnapshotCapturer
import com.calicoledger.app.update.AppUpdateManager
import com.calicoledger.app.update.StoreCompliantUpdateManager
import com.calicoledger.capture.base.CaptureCapabilitiesProvider
import com.calicoledger.capture.base.ScreenSnapshotCapturer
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

    @Binds
    @Singleton
    abstract fun bindFloatingConfirmPresenter(
        impl: NoOpFloatingConfirmPresenter,
    ): FloatingConfirmPresenter

    @Binds
    @Singleton
    abstract fun bindAutoScreenshotWatcher(
        impl: NoOpAutoScreenshotWatcher,
    ): AutoScreenshotWatcher

    @Binds
    @Singleton
    abstract fun bindAppUpdateManager(
        impl: StoreCompliantUpdateManager,
    ): AppUpdateManager

    @Binds
    @Singleton
    abstract fun bindScreenSnapshotCapturer(
        impl: NoOpScreenSnapshotCapturer,
    ): ScreenSnapshotCapturer
}
