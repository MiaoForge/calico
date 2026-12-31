package com.calicoledger.core.pipeline

import com.calicoledger.core.model.CaptureSource
import com.calicoledger.core.model.CurrencyCode
import com.calicoledger.core.model.MoneyAmount
import com.calicoledger.core.model.ParsedExpense
import com.calicoledger.core.model.ParserSource
import com.calicoledger.core.model.TransactionCategory
import java.util.Locale

class RegexExpenseParser {

    fun parse(sanitizedText: String, source: CaptureSource): ParsedExpense? {
        val text = sanitizedText.trim()
        if (text.isEmpty()) return null
        if (isNonTransactionMessage(text)) return null
        if (!TRANSACTION_VERB_REGEX.containsMatchIn(text)) return null

        val extractedAmount = extractAmountAndCurrency(text) ?: return null
        if (extractedAmount.money.minorUnits <= 0L) return null

        val isRefund = REFUND_REGEX.containsMatchIn(text)
        val isIncome = !isRefund && INCOME_REGEX.containsMatchIn(text)
        val isExpense = !isRefund && !isIncome

        val merchant = extractMerchant(text, source)
        val account = extractAccount(text, source)
        val category = inferCategory(merchant = merchant, text = text, isExpense = isExpense, isRefund = isRefund)

        return ParsedExpense(
            merchant = merchant,
            originalAmountMinor = extractedAmount.money.minorUnits,
            originalCurrency = extractedAmount.money.currency,
            category = category,
            account = account,
            confidence = if (merchant in DEFAULT_MERCHANTS) 0.55f else 0.78f,
            isExpense = isExpense,
            parserSource = ParserSource.REGEX_FALLBACK,
        )
    }

    private fun isNonTransactionMessage(text: String): Boolean =
        NON_TRANSACTION_REGEX.containsMatchIn(text)

    private fun extractAmountAndCurrency(text: String): ExtractedAmount? {
        val verbPrefixCandidates = listOf(VERB_PREFIX_SYMBOL_REGEX, VERB_PREFIX_SUFFIX_CURRENCY_REGEX)
        for (regex in verbPrefixCandidates) {
            regex.find(text)?.let { match ->
                val rawCurrency = match.groupValues[1]
                val rawNumber = match.groupValues[2]
                val parsed = if (regex === VERB_PREFIX_SYMBOL_REGEX) {
                    toExtractedAmount(rawCurrency, rawNumber)
                } else {
                    toExtractedAmount(rawNumber, rawCurrency)
                }
                if (parsed != null) return parsed
            }
        }

        SYMBOL_AMOUNT_REGEX.find(text)?.let { match ->
            toExtractedAmount(match.groupValues[1], match.groupValues[2])?.let { return it }
        }
        AMOUNT_SUFFIX_CURRENCY_REGEX.find(text)?.let { match ->
            toExtractedAmount(match.groupValues[2], match.groupValues[1])?.let { return it }
        }
        // Fallback for bare decimal amounts directly following a transaction verb (e.g. "支出18.50").
        VERB_PREFIX_BARE_DECIMAL_REGEX.find(text)?.let { match ->
            toExtractedAmount("CNY", match.groupValues[1])?.let { return it }
        }
        return null
    }

    private fun toExtractedAmount(currencyToken: String, numberToken: String): ExtractedAmount? {
        val currency = resolveCurrency(currencyToken) ?: return null
        val money = MoneyAmount.parse(numberToken, currency) ?: return null
        return ExtractedAmount(money)
    }

    private fun resolveCurrency(rawToken: String): CurrencyCode? {
        val normalized = rawToken.trim().uppercase(Locale.ROOT)
        return when (normalized) {
            "HK$", "HKD", "港币", "港幣", "港元" -> CurrencyCode.HKD
            "US$", "USD", "$", "美元", "美金" -> CurrencyCode.USD
            "JP¥", "JPY", "日元", "日圆", "日圓" -> CurrencyCode.JPY
            "EUR", "€", "欧元", "歐元" -> CurrencyCode.EUR
            "RMB", "CNY", "¥", "￥", "人民币", "人民幣", "元" -> CurrencyCode.CNY
            else -> CurrencyCode.fromCodeOrNull(normalized)
        }
    }

    private fun extractMerchant(text: String, source: CaptureSource): String {
        for (regex in MERCHANT_PATTERNS) {
            val match = regex.find(text) ?: continue
            val cleaned = cleanMerchant(match.groupValues[1])
            if (cleaned.isNotEmpty() && cleaned.length >= 2) {
                return cleaned
            }
        }
        return when (source) {
            CaptureSource.WECHAT_NOTIFICATION, CaptureSource.WECHAT_ACCESSIBILITY -> "微信商户"
            CaptureSource.ALIPAY_NOTIFICATION, CaptureSource.ALIPAY_ACCESSIBILITY -> "支付宝商户"
            CaptureSource.BANK_NOTIFICATION, CaptureSource.BANK_SMS -> "银行卡消费"
            else -> "未知商户"
        }
    }

    private fun cleanMerchant(raw: String): String {
        var cleaned = raw
            .replace(PLACEHOLDER_REGEX, "")
            .trim()
            .trimStart(':', '：', ' ', '-', '在', '向')
            .trimEnd(' ', '，', ',', '。', '；', ';', '(', '（', ':', '：', '-', '处')
            .trim()
        // Drop unmatched trailing closing parentheses while preserving balanced branch names like "星巴克(静安寺店)".
        while (
            (cleaned.endsWith(')') && cleaned.count { it == ')' } > cleaned.count { it == '(' }) ||
            (cleaned.endsWith('）') && cleaned.count { it == '）' } > cleaned.count { it == '（' })
        ) {
            cleaned = cleaned.dropLast(1).trimEnd()
        }
        // Drop leading generic action words if captured lazily.
        cleaned = LEADING_NOISE_REGEX.replace(cleaned, "").trim()
        // Normalize masked WeChat Pay descriptors like "Wechat P** H* L****** (WeChat Pay...)".
        if (cleaned.contains('*') && cleaned.contains("WeChat Pay", ignoreCase = true)) {
            return "WeChat Pay"
        }
        if (cleaned in MERCHANT_NOISE_VALUES) return ""
        return cleaned.take(40)
    }

    private fun extractAccount(text: String, source: CaptureSource): String {
        val wallet = WALLET_PATTERNS.firstOrNull { text.contains(it, ignoreCase = true) }
        val bank = BANK_NAME_MAP.entries.firstOrNull { text.contains(it.key, ignoreCase = true) }?.value
        val cardType = CARD_TYPE_PATTERNS.firstOrNull { text.contains(it, ignoreCase = true) }
        val tail = CARD_TAIL_EXTRACT_REGEX.find(text)
            ?.let { match ->
                match.groupValues[1]
                    .ifEmpty { match.groupValues[2] }
                    .ifEmpty { match.groupValues[3] }
            }
            ?.takeIf { it.isNotEmpty() }

        if (bank != null) {
            val normalizedType = when {
                cardType == null -> ""
                cardType.equals("credit card", ignoreCase = true) -> "信用卡"
                cardType.equals("debit card", ignoreCase = true) -> "借记卡"
                else -> cardType
            }
            val tailPart = if (tail != null) " ****$tail" else ""
            return "$bank$normalizedType$tailPart".trim()
        }

        if (wallet != null) {
            return if (tail != null) "$wallet ****$tail" else wallet
        }

        if (tail != null) {
            return if (cardType != null) "$cardType ****$tail" else "银行卡 ****$tail"
        }

        return when (source) {
            CaptureSource.WECHAT_NOTIFICATION, CaptureSource.WECHAT_ACCESSIBILITY -> "微信支付"
            CaptureSource.ALIPAY_NOTIFICATION, CaptureSource.ALIPAY_ACCESSIBILITY -> "支付宝"
            CaptureSource.BANK_NOTIFICATION, CaptureSource.BANK_SMS -> "银行卡"
            CaptureSource.SCREENSHOT_OCR -> inferScreenshotPlatformAccount(text)
            else -> "未知账户"
        }
    }

    private fun inferScreenshotPlatformAccount(text: String): String {
        val body = SCREENSHOT_TITLE_PREFIX_REGEX.replaceFirst(text, "")
        return when {
            SCREENSHOT_ALIPAY_PREFIX_REGEX.containsMatchIn(body) -> "支付宝"
            SCREENSHOT_WECHAT_PREFIX_REGEX.containsMatchIn(body) -> "微信支付"
            else -> "未知账户"
        }
    }

    private fun inferCategory(
        merchant: String,
        text: String,
        isExpense: Boolean,
        isRefund: Boolean,
    ): TransactionCategory {
        val combined = "$merchant $text".lowercase(Locale.ROOT)
        if (!isExpense && !isRefund) {
            return INCOME_CATEGORY_KEYWORDS.firstOrNull { (_, keywords) ->
                keywords.any { keyword -> combined.contains(keyword) }
            }?.first ?: TransactionCategory.INCOME
        }
        return CATEGORY_KEYWORDS.firstOrNull { (_, keywords) ->
            keywords.any { keyword -> combined.contains(keyword) }
        }?.first ?: TransactionCategory.OTHER
    }

    private data class ExtractedAmount(val money: MoneyAmount)

    companion object {
        private val DEFAULT_MERCHANTS = setOf("微信商户", "支付宝商户", "银行卡消费", "未知商户")
        private val MERCHANT_NOISE_VALUES = setOf(
            "当前",
            "可用",
            "实时",
            "账户",
            "交易成功",
            "已入账",
            "请核对",
            "如非本人",
            "详询",
            "如有疑问",
            "感谢使用",
            "订单号",
            "单号",
            "交易单号",
            "商户单号",
            "流水号",
            "交易流水号",
            "参考号",
            "凭证号",
            "回单号",
            "余额",
            "当前余额",
            "可用余额",
            "账户余额",
            "可用额度",
            "付款方式",
            "支付方式",
            "收款方式",
            "扣款方式",
            "商户",
            "商家",
        )

        private const val CURRENCY_SYMBOL_GROUP =
            "(HK\\$|US\\$|JP¥|HKD|USD|JPY|EUR|RMB|CNY|港幣|港币|港元|美元|美金|日元|日圓|日圆|歐元|欧元|人民幣|人民币|¥|￥|\\$|€)"
        private const val NUMBER_GROUP =
            "(\\d{1,3}(?:,\\d{3})+(?:\\.\\d{1,2})?|\\d+(?:\\.\\d{1,2})?)"
        private const val CURRENCY_SUFFIX_GROUP =
            "(元|人民幣|人民币|港幣|港币|港元|美元|美金|日元|日圓|日圆|歐元|欧元|RMB|CNY|HKD|USD|JPY|EUR)"

        private val NON_TRANSACTION_REGEX = Regex(
            pattern = "验证码|驗證碼|动态密码|動態密碼|动态码|校验码|verification\\s+code|(?<![A-Za-z])OTP(?![A-Za-z])|" +
                "优惠券|優惠券|立减金|满减活动|立即领取|点击领取|抽奖|抽獎|" +
                "登录成功|登入成功|异地登录|密码已修改|快递已到达|还款提醒|账单已出|" +
                "支付失败|支付失敗|付款失败|付款失敗|扣款失败|扣款失敗|扣费失败|扣費失敗|代扣失败|代扣失敗|" +
                "交易失败|交易失敗|交易关闭|交易關閉|订单已取消|訂單已取消|支付已取消|付款已取消|" +
                "payment\\s+(?:failed|declined|cancell?ed|unsuccessful)|" +
                "transaction\\s+(?:failed|declined|cancell?ed|closed)|" +
                "charge\\s+(?:failed|declined)|deduction\\s+failed|autopay\\s+failed|" +
                "insufficient\\s+(?:funds|balance)",
            option = RegexOption.IGNORE_CASE,
        )

        private val TRANSACTION_VERB_REGEX = Regex(
            pattern = "自動轉賬|自動轉帳|轉賬|轉帳|消費|扣賬|扣帳|車費|支取|提款|交易|存入|入賬|入帳|" +
                "消费|支出|支付|付款|扣款|扣费|代扣|扣账|车费|乘车|转出|转账|刷卡|收款|退款|退回|退至|到账|入账|收入|转入|工资|发薪|返现|" +
                "spent|charged|paid|purchase|debited|deducted|deduction|credited|refunded|received|transfer|payment|autopay|transaction|withdrawal",
            option = RegexOption.IGNORE_CASE,
        )

        private val REFUND_REGEX = Regex(
            pattern = "退款|退回|退至|退還|退还|refund(?:ed)?",
            option = RegexOption.IGNORE_CASE,
        )

        private val INCOME_REGEX = Regex(
            pattern = "收款|到账|到賬|入账|入賬|入帳|存入|收入|转入|轉入|工资|發薪|发薪|返现|credited|received|deposit",
            option = RegexOption.IGNORE_CASE,
        )

        private val VERB_PREFIX_SYMBOL_REGEX = Regex(
            pattern = "(?:實付|实付|自動轉賬|自動轉帳|轉賬|轉帳|消費|扣賬|扣帳|車費|支取|提款|交易|存入|入賬|入帳|" +
                "消费|支出|支付|付款|扣款|扣费|代扣|扣账|车费|退款|退回|收款|入账|到账|转账|转出|交易金额|" +
                "spent|charged|paid|purchase(?:\\s+of)?|deducted|deduction|refunded|credited|transfer|payment|autopay|transaction|withdrawal)" +
                "\\s*(?:金额|金額)?[:：为是為]?\\s*$CURRENCY_SYMBOL_GROUP\\s*$NUMBER_GROUP",
            option = RegexOption.IGNORE_CASE,
        )

        private val VERB_PREFIX_SUFFIX_CURRENCY_REGEX = Regex(
            pattern = "(?:實付|实付|自動轉賬|自動轉帳|轉賬|轉帳|消費|扣賬|扣帳|車費|支取|提款|交易|存入|入賬|入帳|" +
                "消费|支出|支付|付款|扣款|扣费|代扣|扣账|车费|退款|退回|收款|入账|到账|转账|转出|交易金额)\\s*" +
                "(?:金额|金額)?[:：为是為]?\\s*$NUMBER_GROUP\\s*$CURRENCY_SUFFIX_GROUP",
            option = RegexOption.IGNORE_CASE,
        )

        private val SYMBOL_AMOUNT_REGEX = Regex(
            pattern = "$CURRENCY_SYMBOL_GROUP\\s*$NUMBER_GROUP",
            option = RegexOption.IGNORE_CASE,
        )

        private val AMOUNT_SUFFIX_CURRENCY_REGEX = Regex(
            pattern = "$NUMBER_GROUP\\s*$CURRENCY_SUFFIX_GROUP",
            option = RegexOption.IGNORE_CASE,
        )

        private val VERB_PREFIX_BARE_DECIMAL_REGEX = Regex(
            pattern = "(?:实付|消费|支出|支付|付款|扣款|扣费|代扣|扣账|车费|退款|退回|收款|入账|到账|转账|转出|交易金额)\\s*" +
                "(?:金额)?[:：为是]?\\s*(\\d{1,3}(?:,\\d{3})+\\.\\d{1,2}|\\d+\\.\\d{1,2})(?![\\d.])",
        )

        private val MERCHANT_PATTERNS = listOf(
            Regex("(?:交易商户|商户名称|收款方|商户|商家|门店|交易对象)\\s*[:：]\\s*([^，,。；;\\n\\[]+)"),
            Regex("向\\s*([^，,。；;\\n\\[]+?)\\s*(?:付款|支付|转账|轉賬|轉帳)"),
            Regex("至\\s*([^，,。；;\\n\\[]+)"),
            Regex("在\\s*([^，,。；;\\n\\[]+?)\\s*(?:消费|消費|支付|付款|购买|購買|刷卡|下单)"),
            Regex("来自\\s*([^，,。；;\\n\\[]+?)\\s*的(?:转账|红包|收款|退款)"),
            Regex("商户[:：]?\\s*([^，,。；;\\n\\[]+)"),
            Regex(
                pattern = "\\bat\\s+([A-Za-z0-9][A-Za-z0-9\\s&.'\\-/()]{1,36}?)(?=\\s+on\\b|\\s+via\\b|[.,;\\n]|$)",
                option = RegexOption.IGNORE_CASE,
            ),
            Regex(
                pattern = "(?:消费|支出|付款|扣款)[^，,。；;\\n]*?[，,]\\s*([^，,。；;\\n\\[]+?)(?=\\[|，|,|。|；|;|\\n|$)",
            ),
        )

        private val PLACEHOLDER_REGEX = Regex("\\[[^\\]]{1,12}\\]")
        private val LEADING_NOISE_REGEX = Regex("^(?:消费|支付|付款|扣款|交易金额|金额|商户)[:：\\s]*")
        private val SCREENSHOT_TITLE_PREFIX_REGEX = Regex("^截图识别账单\\s*[:：]\\s*")
        private val SCREENSHOT_ALIPAY_PREFIX_REGEX = Regex("^(?:支付宝|Alipay)(?=\\s*[:：])", RegexOption.IGNORE_CASE)
        private val SCREENSHOT_WECHAT_PREFIX_REGEX = Regex("^(?:微信支付|微信|WeChat(?:\\s+Pay)?)(?=\\s*[:：])", RegexOption.IGNORE_CASE)

        private val CARD_TAIL_EXTRACT_REGEX = Regex(
            pattern = "\\*{4}(\\d{3,4})|尾[号號]\\s*(\\d{3,4})|" +
                "(?:BOCHK|HSBC|储蓄卡|儲蓄卡|信用卡|借记卡|借記卡|银行卡|銀行卡|白金卡|银行|銀行)\\s*[(\uff08](\\d{3,4})[)\uff09]",
            option = RegexOption.IGNORE_CASE,
        )

        private val WALLET_PATTERNS = listOf(
            "微信零钱通",
            "零钱通",
            "微信零钱",
            "支付宝余额",
            "账户余额",
            "余额宝",
            "花呗",
            "亲情卡",
            "八达通",
            "Apple Pay",
        )

        private val CARD_TYPE_PATTERNS = listOf("信用卡", "储蓄卡", "借记卡", "白金卡", "credit card", "debit card")

        private val BANK_NAME_MAP = linkedMapOf(
            "招商銀行" to "招商银行",
            "招商银行" to "招商银行",
            "招行" to "招商银行",
            "工商銀行" to "工商银行",
            "工商银行" to "工商银行",
            "工行" to "工商银行",
            "建設銀行" to "建设银行",
            "建设银行" to "建设银行",
            "建行" to "建设银行",
            "中銀香港" to "中银香港",
            "中银香港" to "中银香港",
            "中銀" to "中银香港",
            "BOCHK" to "中银香港",
            "中國銀行" to "中国银行",
            "中国银行" to "中国银行",
            "中行" to "中国银行",
            "交通银行" to "交通银行",
            "交行" to "交通银行",
            "农业银行" to "农业银行",
            "农行" to "农业银行",
            "滙豐" to "汇丰银行",
            "匯豐" to "汇丰银行",
            "汇丰银行" to "汇丰银行",
            "汇丰" to "汇丰银行",
            "HSBC" to "汇丰银行",
            "恒生银行" to "恒生银行",
            "恆生" to "恒生银行",
            "恒生" to "恒生银行",
            "渣打" to "渣打银行",
            "東亞銀行" to "东亚银行",
            "星展" to "星展银行",
            "眾安" to "众安银行",
            "ZA Bank" to "众安银行",
            "平安银行" to "平安银行",
            "浦发银行" to "浦发银行",
            "兴业银行" to "兴业银行",
            "民生银行" to "民生银行",
            "光大银行" to "光大银行",
            "广发银行" to "广发银行",
        )

        private val CATEGORY_KEYWORDS: List<Pair<TransactionCategory, List<String>>> = listOf(
            TransactionCategory.FOOD to listOf(
                "星巴克", "瑞幸", "喜茶", "奈雪", "麦当劳", "肯德基", "美团", "饿了么",
                "海底捞", "咖啡", "奶茶", "茶饮", "餐饮", "餐厅", "食堂", "拉面",
                "寿司", "火锅", "烧烤", "面包", "烘焙", "外卖", "大家乐", "美心",
                "太兴", "starbucks", "mcdonald", "kfc", "cafe", "coffee", "restaurant",
            ),
            TransactionCategory.TRANSPORT to listOf(
                "滴滴", "高德", "uber", "地铁", "公交", "乘车", "车费", "深圳通", "羊城通", "岭南通",
                "铁路", "12306", "高铁", "火车", "机票", "航空", "国航", "东航", "南航", "国泰", "打车",
                "出租车", "顺风车", "高速", "etc", "停车", "加油", "中石化", "中石油",
                "港铁", "mtr", "八达通", "octopus",
            ),
            TransactionCategory.SHOPPING to listOf(
                "淘宝", "天猫", "京东", "拼多多", "亚马逊", "amazon", "apple store",
                "苹果", "优衣库", "uniqlo", "zara", "无印良品", "muji", "迪卡侬",
                "屈臣氏", "万宁", "莎莎", "百货", "商场", "服饰", "鞋帽", "数码",
            ),
            TransactionCategory.DAILY to listOf(
                "超市", "便利店", "7-11", "7-eleven", "全家", "familymart", "罗森",
                "lawson", "盒马", "山姆", "沃尔玛", "永辉", "大润发", "惠康", "百佳",
                "美宜佳", "水电", "燃气", "话费", "宽带", "物业", "充值",
            ),
            TransactionCategory.ENTERTAINMENT to listOf(
                "steam", "playstation", "psn", "nintendo", "switch", "xbox", "app store",
                "google play", "netflix", "spotify", "youtube", "b站", "bilibili",
                "爱奇艺", "腾讯视频", "优酷", "网易云", "qq音乐", "电影", "影城",
                "猫眼", "大麦", "演出", "游戏", "openai", "chatgpt", "claude",
                "icloud", "订阅", "subscription",
            ),
            TransactionCategory.HOUSING to listOf(
                "房租", "租金", "公寓", "酒店", "民宿", "携程", "去哪儿", "飞猪",
                "airbnb", "agoda", "booking", "装修", "家具", "宜家", "ikea",
            ),
            TransactionCategory.MEDICAL to listOf(
                "医院", "诊所", "药店", "药房", "医保", "体检", "牙科", "口腔",
                "医疗", "挂号", "pharmacy", "clinic", "hospital",
            ),
            TransactionCategory.EDUCATION to listOf(
                "学校", "学费", "课程", "培训", "书店", "图书", "得到", "慕课",
                "coursera", "udemy", "教育", "考试",
            ),
        )

        private val INCOME_CATEGORY_KEYWORDS: List<Pair<TransactionCategory, List<String>>> = listOf(
            TransactionCategory.SALARY to listOf("工资", "发薪", "薪资", "薪水", "salary", "payroll"),
            TransactionCategory.BONUS to listOf("奖金", "年终奖", "绩效奖", "分红奖", "bonus"),
            TransactionCategory.ALLOWANCE to listOf("补贴", "津贴", "补助", "餐补", "房补", "交通补", "allowance"),
            TransactionCategory.SIDE_HUSTLE to listOf("兼职", "副业", "外快", "稿费", "劳务费", "freelance"),
            TransactionCategory.INVESTMENT to listOf("投资收益", "理财收益", "股息", "分红", "利息", "基金收益", "dividend"),
            TransactionCategory.GIFT_INCOME to listOf("礼金", "红包", "压岁钱", "份子钱"),
        )
    }
}
