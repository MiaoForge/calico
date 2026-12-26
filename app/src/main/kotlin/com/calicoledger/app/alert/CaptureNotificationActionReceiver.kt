package com.calicoledger.app.alert

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.calicoledger.app.data.CaptureIngestionManager
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class CaptureNotificationActionReceiver : BroadcastReceiver() {

    @Inject
    lateinit var captureIngestionManager: CaptureIngestionManager

    @Inject
    lateinit var notificationManager: CaptureAlertNotificationManager

    @Inject
    lateinit var floatingConfirmPresenter: FloatingConfirmPresenter

    override fun onReceive(context: Context?, intent: Intent?) {
        val receivedIntent = intent ?: return
        val action = receivedIntent.action ?: return
        val txnId = receivedIntent.getStringExtra(EXTRA_TXN_ID)?.takeIf { it.isNotEmpty() } ?: return

        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                when (action) {
                    ACTION_CONFIRM -> {
                        captureIngestionManager.confirmFromBackground(txnId, category = null)
                    }

                    ACTION_DISMISS -> {
                        captureIngestionManager.dismissFromBackground(txnId)
                    }
                }
                notificationManager.cancel(txnId)
                floatingConfirmPresenter.dismiss(txnId)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_CONFIRM = "com.calicoledger.app.action.CAPTURE_CONFIRM"
        const val ACTION_DISMISS = "com.calicoledger.app.action.CAPTURE_DISMISS"
        const val EXTRA_TXN_ID = "com.calicoledger.app.EXTRA_TXN_ID"
        const val EXTRA_NOTIF_ID = "com.calicoledger.app.EXTRA_NOTIF_ID"
    }
}
