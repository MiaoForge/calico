package com.calicoledger.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class TransactionCategory(
    val displayNameZh: String,
    val iconKey: String,
) {
    FOOD(displayNameZh = "餐饮", iconKey = "restaurant"),
    TRANSPORT(displayNameZh = "交通", iconKey = "directions_transit"),
    SHOPPING(displayNameZh = "购物", iconKey = "shopping_bag"),
    DAILY(displayNameZh = "日用", iconKey = "home"),
    ENTERTAINMENT(displayNameZh = "娱乐", iconKey = "sports_esports"),
    HOUSING(displayNameZh = "居住", iconKey = "apartment"),
    MEDICAL(displayNameZh = "医疗", iconKey = "medical_services"),
    EDUCATION(displayNameZh = "教育", iconKey = "school"),
    INCOME(displayNameZh = "收入", iconKey = "payments"),
    OTHER(displayNameZh = "其他", iconKey = "category"),
}
