package com.calicoledger.app.di

import com.calicoledger.app.alert.FloatingConfirmPresenter
import com.calicoledger.app.alert.OverlayFloatingConfirmPresenter
import com.calicoledger.app.capture.AutoScreenshotWatcher
import com.calicoledger.app.capture.MediaStoreAutoScreenshotWatcher
import com.calicoledger.app.update.AppUpdateManager
import com.calicoledger.app.update.GitHubAppUpdateManager
import com.calicoledger.capture.base.CaptureCapabilitiesProvider
import com.calicoledger.capture.base.ScreenSnapshotCapturer
import com.calicoledger.capture.privileged.AccessibilityScreenSnapshotCapturer
import com.calicoledger.capture.privileged.PrivilegedCapabilitiesProvider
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
        impl: PrivilegedCapabilitiesProvider,
    ): CaptureCapabilitiesProvider

    @Binds
    @Singleton
    abstract fun bindFloatingConfirmPresenter(
        impl: OverlayFloatingConfirmPresenter,
    ): FloatingConfirmPresenter

    @Binds
    @Singleton
    abstract fun bindAutoScreenshotWatcher(
        impl: MediaStoreAutoScreenshotWatcher,
    ): AutoScreenshotWatcher

    @Binds
    @Singleton
    abstract fun bindAppUpdateManager(
        impl: GitHubAppUpdateManager,
    ): AppUpdateManager

    @Binds
    @Singleton
    abstract fun bindScreenSnapshotCapturer(
        impl: AccessibilityScreenSnapshotCapturer,
    ): ScreenSnapshotCapturer
}
