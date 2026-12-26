package com.calicoledger.core.pipeline

import com.calicoledger.core.model.RedactionRule
import com.calicoledger.core.model.SanitizedCaptureText
import com.calicoledger.core.model.SanitizedTextConstructor

class PiiSanitizer {

    @OptIn(SanitizedTextConstructor::class)
    fun sanitize(rawText: String): SanitizedCaptureText {
        if (rawText.isBlank()) {
            return SanitizedCaptureText(
                text = "",
                redactionCount = 0,
                appliedRules = emptySet(),
            )
        }

        var working = rawText
        var redactionCount = 0
        val appliedRules = linkedSetOf<RedactionRule>()

        // 1. Strip balance & available-limit amounts before any numeric pattern runs.
        working = replaceAll(working, BALANCE_REGEX) {
            redactionCount++
            appliedRules.add(RedactionRule.BALANCE_AMOUNT)
            BALANCE_PLACEHOLDER
        }

        // 2. Irreversibly strip ID card numbers before card-number masking (18 digits overlap).
        working = replaceAll(working, LABELED_ID_CARD_REGEX) { match ->
            redactionCount++
            appliedRules.add(RedactionRule.ID_CARD)
            "${match.groupValues[1]}$ID_CARD_PLACEHOLDER"
        }
        working = replaceAll(working, CN_ID_CARD_REGEX) {
            redactionCount++
            appliedRules.add(RedactionRule.ID_CARD)
            ID_CARD_PLACEHOLDER
        }

        // 3. Strip order/transaction serial numbers completely (never leave trailing digits).
        working = replaceAll(working, LABELED_ORDER_SERIAL_REGEX) { match ->
            redactionCount++
            appliedRules.add(RedactionRule.ORDER_SERIAL)
            "${match.groupValues[1]}$ORDER_SERIAL_PLACEHOLDER"
        }
        working = replaceAll(working, LONG_NUMERIC_SERIAL_REGEX) {
            redactionCount++
            appliedRules.add(RedactionRule.ORDER_SERIAL)
            ORDER_SERIAL_PLACEHOLDER
        }

        // 4. Irreversibly strip Mainland China (11-digit / +86) and Hong Kong (+852 / labeled 8-digit) phone numbers.
        working = replaceAll(working, CN_PHONE_REGEX) {
            redactionCount++
            appliedRules.add(RedactionRule.PHONE_NUMBER)
            PHONE_PLACEHOLDER
        }
        working = replaceAll(working, HK_PHONE_WITH_CODE_REGEX) {
            redactionCount++
            appliedRules.add(RedactionRule.PHONE_NUMBER)
            PHONE_PLACEHOLDER
        }
        working = replaceAll(working, LABELED_HK_PHONE_REGEX) { match ->
            redactionCount++
            appliedRules.add(RedactionRule.PHONE_NUMBER)
            "${match.groupValues[1]}$PHONE_PLACEHOLDER"
        }

        // 5. Irreversibly strip personal names in salutations and labeled fields.
        working = replaceAll(working, SALUTATION_NAME_REGEX) { match ->
            val candidateName = match.groupValues[2]
            if (isGenericSalutation(candidateName)) {
                match.value
            } else {
                redactionCount++
                appliedRules.add(RedactionRule.PERSON_NAME)
                "${match.groupValues[1]}$NAME_PLACEHOLDER${match.groupValues[3]}"
            }
        }
        working = replaceAll(working, LABELED_NAME_REGEX) { match ->
            redactionCount++
            appliedRules.add(RedactionRule.PERSON_NAME)
            "${match.groupValues[1]}$NAME_PLACEHOLDER"
        }

        // 6. Mask full card/account numbers to last 4 digits (`****XXXX`).
        working = replaceAll(working, LABELED_ACCOUNT_NUMBER_REGEX) { match ->
            val prefix = match.groupValues[1]
            val digits = match.groupValues[2].filter { it.isDigit() }
            if (digits.length < 6) {
                match.value
            } else {
                redactionCount++
                appliedRules.add(RedactionRule.ACCOUNT_NUMBER)
                "$prefix$MASK_PREFIX${digits.takeLast(4)}"
            }
        }
        working = replaceAll(working, CARD_NUMBER_REGEX) { match ->
            val digits = match.value.filter { it.isDigit() }
            if (digits.length !in 12..19) {
                match.value
            } else {
                redactionCount++
                appliedRules.add(RedactionRule.CARD_NUMBER)
                "$MASK_PREFIX${digits.takeLast(4)}"
            }
        }
        working = replaceAll(working, PARTIALLY_MASKED_CARD_REGEX) { match ->
            redactionCount++
            appliedRules.add(RedactionRule.CARD_NUMBER)
            "$MASK_PREFIX${match.groupValues[1]}"
        }
        working = replaceAll(working, ELLIPSIS_MASKED_ACCOUNT_REGEX) { match ->
            redactionCount++
            appliedRules.add(RedactionRule.ACCOUNT_NUMBER)
            "$MASK_PREFIX${match.groupValues[1]}"
        }
        working = replaceAll(working, CARD_TAIL_REGEX) { match ->
            redactionCount++
            appliedRules.add(RedactionRule.CARD_NUMBER)
            "${match.groupValues[1]}$MASK_PREFIX${match.groupValues[2]}"
        }

        return SanitizedCaptureText(
            text = working.trim(),
            redactionCount = redactionCount,
            appliedRules = appliedRules.toSet(),
        )
    }

    private fun isGenericSalutation(candidate: String): Boolean =
        candidate in GENERIC_SALUTATIONS ||
            GENERIC_SALUTATIONS.any { prefix -> candidate.startsWith(prefix) }

    private fun replaceAll(
        input: String,
        regex: Regex,
        transform: (MatchResult) -> String,
    ): String = regex.replace(input, transform)

    companion object {
        const val MASK_PREFIX: String = "****"
        const val BALANCE_PLACEHOLDER: String = "[余额已隐去]"
        const val ID_CARD_PLACEHOLDER: String = "[身份证已脱敏]"
        const val ORDER_SERIAL_PLACEHOLDER: String = "[单号已脱敏]"
        const val PHONE_PLACEHOLDER: String = "[手机号已脱敏]"
        const val NAME_PLACEHOLDER: String = "[姓名已脱敏]"

        private val GENERIC_SALUTATIONS = setOf(
            "客户",
            "用户",
            "持卡人",
            "会员",
            "贵宾",
            "朋友",
            "先生",
            "女士",
            "小姐",
            "您好",
            "您",
        )

        private const val CURRENCY_TOKEN =
            "(?:HK\\$|US\\$|JP¥|HKD|USD|JPY|EUR|RMB|CNY|人民幣|人民币|港幣|港币|港元|美元|美金|日元|日圓|日圆|歐元|欧元|¥|￥|\\$|€)"
        private const val AMOUNT_TOKEN =
            "[+-]?(?:\\d{1,3}(?:,\\d{3})+(?:\\.\\d{1,4})?|\\d+(?:\\.\\d{1,4})?)"
        private const val CURRENCY_SUFFIX =
            "(?:元|人民幣|人民币|港幣|港币|港元|美元|美金|日元|日圓|日圆|歐元|欧元|RMB|CNY|HKD|USD|JPY|EUR)"

        private val BALANCE_REGEX = Regex(
            pattern = "(?:賬戶餘額|當前餘額|可用餘額|活期餘額|儲蓄餘額|餘額|可用額度|信用額度|" +
                "账户余额|当前余额|可用余额|卡内余额|活期余额|储蓄余额|剩余余额|实时余额|余额|" +
                "当前可用额度|可用额度|剩余额度|信用额度|总额度|本期应还|账单余额|" +
                "available\\s+balance|current\\s+balance|avl\\.?\\s*bal\\.?|balance|" +
                "avail\\.?\\s*limit|remaining\\s+limit)" +
                "[：:=\\s为是為]*" +
                "(?:$CURRENCY_TOKEN\\s*)?" +
                AMOUNT_TOKEN +
                "(?:\\s*$CURRENCY_SUFFIX)?",
            option = RegexOption.IGNORE_CASE,
        )

        private val LABELED_ID_CARD_REGEX = Regex(
            pattern = "((?:身份证号?|证件号|ID\\s*(?:No\\.?|Number)?)\\s*[:：]?\\s*)[A-Za-z0-9*]{6,20}",
            option = RegexOption.IGNORE_CASE,
        )

        private val CN_ID_CARD_REGEX = Regex(
            "(?<!\\d)\\d{6}(?:19|20)\\d{2}(?:0[1-9]|1[0-2])(?:0[1-9]|[12]\\d|3[01])\\d{3}[\\dXx](?!\\d)",
        )

        private val LABELED_ORDER_SERIAL_REGEX = Regex(
            pattern = "((?:商户单号|交易单号|交易流水号|订单号|流水号|参考号|单号|授权号|凭证号|回单号|" +
                "order\\s*(?:no\\.?|id|#)|ref(?:erence)?\\s*(?:no\\.?|id|#)?|txn\\s*id|trans(?:action)?\\s*id)" +
                "\\s*[:：#]?\\s*)" +
                "[A-Za-z0-9\\-_]{6,48}",
            option = RegexOption.IGNORE_CASE,
        )

        private val LONG_NUMERIC_SERIAL_REGEX = Regex("(?<![A-Za-z0-9])\\d{20,}(?![A-Za-z0-9])")

        private val CN_PHONE_REGEX = Regex(
            "(?<!\\d)(?:\\+?86[\\s\\-]?)?1[3-9]\\d[\\s\\-]?\\d{4}[\\s\\-]?\\d{4}(?!\\d)",
        )

        private val HK_PHONE_WITH_CODE_REGEX = Regex(
            "(?<!\\d)\\+?852[\\s\\-]?[456789]\\d{3}[\\s\\-]?\\d{4}(?!\\d)",
        )

        private val LABELED_HK_PHONE_REGEX = Regex(
            pattern = "((?:联系电话|手机号码?|电话|致电|tel|phone|mobile)\\s*[:：]?\\s*)\\d{4}[\\s\\-]?\\d{4}(?!\\d)",
            option = RegexOption.IGNORE_CASE,
        )

        private val SALUTATION_NAME_REGEX = Regex(
            "(尊敬的)([\\u4e00-\\u9fa5]{1,4}?)(先生|女士|小姐|客户|用户|持卡人)?(?=[，,。！!\\s：:]|$)",
        )

        private val LABELED_NAME_REGEX = Regex(
            pattern = "((?:账户持有人|真实姓名|户名|姓名|付款人|收款人|转账人|持卡人|开户人|账户名|收货人|联系人)\\s*[:：]\\s*)" +
                "(?:[\\u4e00-\\u9fa5·•]{2,6}|[A-Za-z][A-Za-z\\s.'\\-]{1,30}(?=[，,。；;\\n]|$))",
            option = RegexOption.IGNORE_CASE,
        )

        private val LABELED_ACCOUNT_NUMBER_REGEX = Regex(
            pattern = "((?:银行账号|銀行賬號|賬號|賬戶號|卡號|账号|账户号|卡号|Account\\s*(?:No\\.?|Number)?|Card\\s*(?:No\\.?|Number)?)\\s*[:：]?\\s*)" +
                "((?:\\d[\\s\\-]?){6,19}\\d)",
            option = RegexOption.IGNORE_CASE,
        )

        private val CARD_NUMBER_REGEX = Regex("(?<!\\d)(?:\\d[\\s\\-]?){11,18}\\d(?!\\d)")

        private val PARTIALLY_MASKED_CARD_REGEX = Regex("(?<!\\d)(?:\\d{4,6})?[*xX]{4,}(?:\\s*[*xX]{4,})*[\\s\\-]?(\\d{4})(?!\\d)")

        private val ELLIPSIS_MASKED_ACCOUNT_REGEX = Regex("(?<!\\d)\\d{2,6}(?:[⋯…]{1,3}|\\.{2,4}|[*xX]{2,})(\\d{3,4})(?!\\d)")

        private val CARD_TAIL_REGEX = Regex(
            pattern = "(尾[号號]\\s*(?:为|為)?\\s*|ending\\s+in\\s+|last\\s*4\\s*[:：]?\\s*)(?!\\*{4})(\\d{4})(?!\\d)",
            option = RegexOption.IGNORE_CASE,
        )
    }
}
