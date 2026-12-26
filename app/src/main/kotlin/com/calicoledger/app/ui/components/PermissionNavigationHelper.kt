package com.calicoledger.app.ui.components

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import com.calicoledger.capture.base.CaptureChannelDescriptor
import com.calicoledger.capture.base.CaptureChannelType

object CaptureChannelStatusCalculator {
    fun countEffectiveEnabled(
        channels: List<CaptureChannelDescriptor>,
        enabledChannels: Set<CaptureChannelType>,
    ): Int = channels.count { it.type in enabledChannels && it.isPermissionGranted }

    fun isEffectivelyEnabled(
        descriptor: CaptureChannelDescriptor,
        enabledChannels: Set<CaptureChannelType>,
    ): Boolean = descriptor.type in enabledChannels && descriptor.isPermissionGranted
}

fun launchSettingsIntentWithFallback(
    context: Context,
    primaryIntent: Intent?,
    fallbackIntent: Intent? = null,
): Boolean {
    if (primaryIntent != null && tryStartActivity(context, primaryIntent)) {
        return true
    }
    if (fallbackIntent != null && tryStartActivity(context, fallbackIntent)) {
        return true
    }
    return false
}

private fun tryStartActivity(context: Context, intent: Intent): Boolean =
    try {
        if (context !is Activity) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }

tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
