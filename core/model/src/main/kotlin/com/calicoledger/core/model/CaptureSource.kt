package com.calicoledger.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class CaptureSource(
    val displayNameZh: String,
) {
    WECHAT_NOTIFICATION(displayNameZh = "微信支付通知"),
    WECHAT_ACCESSIBILITY(displayNameZh = "微信支付完成页"),
    ALIPAY_NOTIFICATION(displayNameZh = "支付宝通知"),
    ALIPAY_ACCESSIBILITY(displayNameZh = "支付宝支付完成页"),
    BANK_NOTIFICATION(displayNameZh = "银行App通知"),
    BANK_SMS(displayNameZh = "银行短信"),
    EMAIL_BILL(displayNameZh = "邮件账单"),
    CSV_IMPORT(displayNameZh = "CSV导入"),
    SCREENSHOT_OCR(displayNameZh = "截图识别"),
    MANUAL(displayNameZh = "手动记账"),
}
