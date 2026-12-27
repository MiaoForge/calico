package com.calicoledger.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class TransactionCategory(
    val displayNameZh: String,
    val iconKey: String,
    val isIncomeCategory: Boolean = false,
) {
    FOOD(displayNameZh = "餐饮", iconKey = "restaurant"),
    TRANSPORT(displayNameZh = "交通", iconKey = "directions_transit"),
    SHOPPING(displayNameZh = "购物", iconKey = "shopping_bag"),
    DAILY(displayNameZh = "日用", iconKey = "home"),
    ENTERTAINMENT(displayNameZh = "娱乐", iconKey = "sports_esports"),
    HOUSING(displayNameZh = "居住", iconKey = "apartment"),
    MEDICAL(displayNameZh = "医疗", iconKey = "medical_services"),
    EDUCATION(displayNameZh = "教育", iconKey = "school"),
    INCOME(displayNameZh = "收入", iconKey = "payments", isIncomeCategory = true),
    OTHER(displayNameZh = "其他", iconKey = "category"),
    SALARY(displayNameZh = "工资", iconKey = "account_balance_wallet", isIncomeCategory = true),
    BONUS(displayNameZh = "奖金", iconKey = "emoji_events", isIncomeCategory = true),
    ALLOWANCE(displayNameZh = "补贴", iconKey = "volunteer_activism", isIncomeCategory = true),
    SIDE_HUSTLE(displayNameZh = "兼职", iconKey = "work", isIncomeCategory = true),
    INVESTMENT(displayNameZh = "投资收益", iconKey = "trending_up", isIncomeCategory = true),
    GIFT_INCOME(displayNameZh = "礼金", iconKey = "card_giftcard", isIncomeCategory = true),
    OTHER_INCOME(displayNameZh = "其他收入", iconKey = "payments", isIncomeCategory = true),
    ;

    companion object {
        val expenseCategories: List<TransactionCategory> = listOf(
            FOOD,
            TRANSPORT,
            SHOPPING,
            DAILY,
            ENTERTAINMENT,
            HOUSING,
            MEDICAL,
            EDUCATION,
            OTHER,
        )

        val incomeCategories: List<TransactionCategory> = listOf(
            SALARY,
            BONUS,
            ALLOWANCE,
            SIDE_HUSTLE,
            INVESTMENT,
            GIFT_INCOME,
            OTHER_INCOME,
        )

        fun categoriesFor(isExpense: Boolean): List<TransactionCategory> =
            if (isExpense) expenseCategories else incomeCategories

        fun defaultFor(isExpense: Boolean): TransactionCategory =
            if (isExpense) FOOD else SALARY

        fun resolveForDirection(
            current: TransactionCategory,
            isExpense: Boolean,
        ): TransactionCategory {
            val allowed = categoriesFor(isExpense)
            return when {
                current in allowed -> current
                !isExpense && current == INCOME -> OTHER_INCOME
                else -> defaultFor(isExpense)
            }
        }

        /**
         * Normalizes an already-persisted or auto-captured transaction's category to match its
         * direction without misclassifying non-matching records (such as refunds parsed with an
         * expense category) as a specific category like [SALARY] or [FOOD].
         */
        fun normalizeExistingForDirection(
            current: TransactionCategory,
            isExpense: Boolean,
        ): TransactionCategory {
            val allowed = categoriesFor(isExpense)
            return when {
                current in allowed -> current
                isExpense -> OTHER
                else -> OTHER_INCOME
            }
        }
    }
}
