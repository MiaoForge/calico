package com.calicoledger.capture.base

import com.calicoledger.core.model.CaptureSource
import com.calicoledger.core.model.RawCaptureEvent
import java.util.UUID

class PaymentNotificationFilter(
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
) {
    fun filter(
        packageName: String?,
        title: String?,
        body: String?,
        timestampEpochMs: Long,
        isOngoing: Boolean = false,
        isGroupSummary: Boolean = false,
    ): RawCaptureEvent? {
        if (isOngoing || isGroupSummary) return null
        val pkg = packageName?.trim().takeUnless { it.isNullOrEmpty() } ?: return null
        val source = PACKAGE_SOURCE_MAP[pkg] ?: return null

        val cleanTitle = title?.trim().orEmpty()
        val cleanBody = body?.trim().orEmpty()
        val combined = buildString {
            if (cleanTitle.isNotEmpty()) append(cleanTitle)
            if (cleanTitle.isNotEmpty() && cleanBody.isNotEmpty()) append("：")
            if (cleanBody.isNotEmpty()) append(cleanBody)
        }.trim()

        if (combined.isEmpty()) return null
        if (NON_TRANSACTION_REGEX.containsMatchIn(combined)) return null
        if (!TRANSACTION_VERB_REGEX.containsMatchIn(combined)) return null
        if (!AMOUNT_REGEX.containsMatchIn(combined)) return null

        if (source == CaptureSource.WECHAT_NOTIFICATION && !WECHAT_PAYMENT_MARKER_REGEX.containsMatchIn(combined)) {
            return null
        }

        return RawCaptureEvent(
            id = "notif-${idGenerator()}",
            source = source,
            packageName = pkg,
            title = cleanTitle.takeIf { it.isNotEmpty() },
            rawText = cleanBody.ifEmpty { cleanTitle },
            timestampEpochMs = timestampEpochMs,
        )
    }

    companion object {
        const val WECHAT_PACKAGE = "com.tencent.mm"
        const val ALIPAY_PACKAGE = "com.eg.android.AlipayGphone"

        val PACKAGE_SOURCE_MAP: Map<String, CaptureSource> = mapOf(
            WECHAT_PACKAGE to CaptureSource.WECHAT_NOTIFICATION,
            ALIPAY_PACKAGE to CaptureSource.ALIPAY_NOTIFICATION,
            "cmb.pb" to CaptureSource.BANK_NOTIFICATION,
            "com.cmbchina.ccd.pluto.cmbActivity" to CaptureSource.BANK_NOTIFICATION,
            "com.icbc" to CaptureSource.BANK_NOTIFICATION,
            "com.chinamworld.main" to CaptureSource.BANK_NOTIFICATION,
            "com.chinamworld.bocmbci" to CaptureSource.BANK_NOTIFICATION,
            "com.bankcomm.Bankcomm" to CaptureSource.BANK_NOTIFICATION,
            "com.android.bankabc" to CaptureSource.BANK_NOTIFICATION,
            "com.yitong.mbank.psbc" to CaptureSource.BANK_NOTIFICATION,
            "com.ecitic.bank.mobile" to CaptureSource.BANK_NOTIFICATION,
            "com.cgbchina.xpt" to CaptureSource.BANK_NOTIFICATION,
            "com.pingan.paces.ccms" to CaptureSource.BANK_NOTIFICATION,
            "cn.com.spdb.mobilebank.per" to CaptureSource.BANK_NOTIFICATION,
            "com.cib.cibmb" to CaptureSource.BANK_NOTIFICATION,
            "com.hsbc.hsbcchina" to CaptureSource.BANK_NOTIFICATION,
            "hk.com.hsbc.hsbchk" to CaptureSource.BANK_NOTIFICATION,
            "com.bochk.app.bop" to CaptureSource.BANK_NOTIFICATION,
            "com.hangseng.rbmobile" to CaptureSource.BANK_NOTIFICATION,
        )

        private val NON_TRANSACTION_REGEX = Regex(
            pattern = "验证码|动态密码|动态码|校验码|(?<![A-Za-z])OTP(?![A-Za-z])|优惠券|立减金|立即领取|抽奖|" +
                "登录成功|异地登录|密码已修改|正在运行|正在同步|未读消息|拍了拍|语音通话|视频通话|撤回了一条消息",
            option = RegexOption.IGNORE_CASE,
        )

        private val TRANSACTION_VERB_REGEX = Regex(
            pattern = "消费|支出|支付|付款|扣款|扣费|转出|转账|收款|退款|退回|到账|入账|收入|刷卡|" +
                "spent|charged|paid|purchase|debited|credited|refunded|received",
            option = RegexOption.IGNORE_CASE,
        )

        private val WECHAT_PAYMENT_MARKER_REGEX = Regex(
            pattern = "微信支付|支付成功|已支付|付款|收款|转账|退款|扣费|零钱|赞赏|微信红包",
        )

        private val AMOUNT_REGEX = Regex(
            pattern = "(?:HK\\$|US\\$|JP¥|HKD|USD|JPY|EUR|RMB|CNY|¥|￥|\\$|€)\\s*\\d+(?:,\\d{3})*(?:\\.\\d{1,2})?|" +
                "\\d+(?:,\\d{3})*(?:\\.\\d{1,2})?\\s*(?:元|人民币|港币|港元|美元|美金|日元|欧元|RMB|CNY|HKD|USD|JPY|EUR)",
            option = RegexOption.IGNORE_CASE,
        )
    }
}
