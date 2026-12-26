package com.calicoledger.capture.base

import com.calicoledger.core.model.CaptureSource
import com.calicoledger.core.model.RawCaptureEvent
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

enum class CheckoutSourceGroup {
    WECHAT,
    ALIPAY,
    ;

    companion object {
        fun fromSource(source: CaptureSource): CheckoutSourceGroup? = when (source) {
            CaptureSource.WECHAT_NOTIFICATION, CaptureSource.WECHAT_ACCESSIBILITY -> WECHAT
            CaptureSource.ALIPAY_NOTIFICATION, CaptureSource.ALIPAY_ACCESSIBILITY -> ALIPAY
            else -> null
        }

        fun fromPackage(packageName: String?): CheckoutSourceGroup? = when (packageName) {
            PaymentNotificationFilter.WECHAT_PACKAGE -> WECHAT
            PaymentNotificationFilter.ALIPAY_PACKAGE -> ALIPAY
            else -> null
        }
    }
}

data class PendingCheckoutDraft(
    val source: CaptureSource,
    val merchant: String?,
    val normalizedAmount: String,
    val accountHint: String?,
    val timestampEpochMs: Long,
) {
    fun toCanonicalSummary(): String {
        val channelPrefix = when (source) {
            CaptureSource.ALIPAY_NOTIFICATION, CaptureSource.ALIPAY_ACCESSIBILITY -> "支付宝：付款成功"
            else -> "微信支付：支付成功"
        }
        return buildString {
            append(channelPrefix)
            if (!merchant.isNullOrBlank()) {
                append("，商户：")
                append(merchant)
            }
            append("，实付")
            append(normalizedAmount)
            if (!accountHint.isNullOrBlank()) {
                append("，付款方式：")
                append(accountHint)
            }
        }
    }

    fun toRawCaptureEvent(
        packageName: String,
        title: String? = null,
        timestampEpochMs: Long = this.timestampEpochMs,
        id: String = "draft-${UUID.randomUUID()}",
    ): RawCaptureEvent = RawCaptureEvent(
        id = id,
        source = source,
        packageName = packageName,
        title = title ?: if (CheckoutSourceGroup.fromSource(source) == CheckoutSourceGroup.ALIPAY) {
            "支付宝支付完成"
        } else {
            "微信支付完成"
        },
        rawText = toCanonicalSummary(),
        timestampEpochMs = timestampEpochMs,
    )
}

/**
 * In-memory, thread-safe short-lived store bridging two-phase SDK checkout popups
 * (where the app returns immediately after fingerprint/PIN) with brief amount-less
 * payment confirmation notifications. Never persisted to disk.
 */
@Singleton
class PendingCheckoutDraftStore internal constructor(
    private val clockMs: () -> Long,
) {
    @Inject
    constructor() : this(clockMs = { System.currentTimeMillis() })

    private val drafts: MutableMap<CheckoutSourceGroup, PendingCheckoutDraft> = mutableMapOf()

    @Synchronized
    fun recordDraft(draft: PendingCheckoutDraft) {
        val group = CheckoutSourceGroup.fromSource(draft.source) ?: return
        drafts[group] = draft
    }

    @Synchronized
    fun consumeMatchingDraft(
        sourceGroup: CheckoutSourceGroup,
        nowEpochMs: Long = clockMs(),
        ttlMs: Long = DEFAULT_TTL_MS,
    ): PendingCheckoutDraft? {
        val draft = drafts.remove(sourceGroup) ?: return null
        val ageMs = nowEpochMs - draft.timestampEpochMs
        return if (ageMs in 0L..ttlMs) draft else null
    }

    @Synchronized
    fun clearGroup(sourceGroup: CheckoutSourceGroup) {
        drafts.remove(sourceGroup)
    }

    companion object {
        const val DEFAULT_TTL_MS: Long = 30_000L
    }
}
