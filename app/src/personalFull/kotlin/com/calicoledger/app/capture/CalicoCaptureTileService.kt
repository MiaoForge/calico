package com.calicoledger.app.capture

import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import com.calicoledger.app.data.CaptureIngestionManager
import com.calicoledger.app.data.ScreenEnrichOutcome
import com.calicoledger.capture.base.ScreenSnapshotCapturer
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@EntryPoint
@InstallIn(SingletonComponent::class)
interface CalicoTileEntryPoint {
    fun screenSnapshotCapturer(): ScreenSnapshotCapturer
    fun captureIngestionManager(): CaptureIngestionManager
}

class CalicoCaptureTileService : TileService() {

    private val tileScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onStartListening() {
        super.onStartListening()
        updateTileState()
    }

    override fun onClick() {
        super.onClick()
        val entryPoint = lookupEntryPoint() ?: return
        val capturer = entryPoint.screenSnapshotCapturer()
        val ingestionManager = entryPoint.captureIngestionManager()

        if (!capturer.isReady()) {
            Toast.makeText(applicationContext, "请先在三花账本设置中开启无障碍服务", Toast.LENGTH_SHORT).show()
            updateTileState()
            return
        }

        capturer.dismissNotificationShade()
        tileScope.launch {
            delay(SHADE_DISMISS_DELAY_MS)
            when (
                val outcome = ingestionManager.captureScreenAndIngest(
                    targetTransactionId = null,
                    showAlertOnCapture = true,
                )
            ) {
                is ScreenEnrichOutcome.NoBillDetected -> {
                    Toast.makeText(applicationContext, outcome.messageZh, Toast.LENGTH_LONG).show()
                }

                is ScreenEnrichOutcome.Unavailable -> {
                    Toast.makeText(applicationContext, outcome.messageZh, Toast.LENGTH_LONG).show()
                }

                is ScreenEnrichOutcome.Enriched,
                is ScreenEnrichOutcome.CapturedNew,
                -> Unit
            }
        }
    }

    override fun onDestroy() {
        tileScope.cancel()
        super.onDestroy()
    }

    private fun updateTileState() {
        val tile = qsTile ?: return
        val ready = lookupEntryPoint()?.screenSnapshotCapturer()?.isReady() == true
        tile.state = if (ready) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (ready) "一键识屏记账" else "需开启无障碍"
        }
        tile.updateTile()
    }

    private fun lookupEntryPoint(): CalicoTileEntryPoint? = runCatching {
        EntryPointAccessors.fromApplication(applicationContext, CalicoTileEntryPoint::class.java)
    }.getOrNull()

    private companion object {
        const val SHADE_DISMISS_DELAY_MS = 450L
    }
}
