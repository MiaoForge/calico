package com.calicoledger.core.model

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TransactionCategoryTest {

    private val json = Json { prettyPrint = false }

    @Test
    fun expenseAndIncomeCategoriesAreDisjointAndMatchExpectedLabels() {
        val expenses = TransactionCategory.categoriesFor(isExpense = true)
        val incomes = TransactionCategory.categoriesFor(isExpense = false)

        assertEquals(
            listOf(
                TransactionCategory.FOOD,
                TransactionCategory.TRANSPORT,
                TransactionCategory.SHOPPING,
                TransactionCategory.DAILY,
                TransactionCategory.ENTERTAINMENT,
                TransactionCategory.HOUSING,
                TransactionCategory.MEDICAL,
                TransactionCategory.EDUCATION,
                TransactionCategory.OTHER,
            ),
            expenses,
        )
        assertEquals(
            listOf("餐饮", "交通", "购物", "日用", "娱乐", "居住", "医疗", "教育", "其他"),
            expenses.map { it.displayNameZh },
        )

        assertEquals(
            listOf(
                TransactionCategory.SALARY,
                TransactionCategory.BONUS,
                TransactionCategory.ALLOWANCE,
                TransactionCategory.SIDE_HUSTLE,
                TransactionCategory.INVESTMENT,
                TransactionCategory.GIFT_INCOME,
                TransactionCategory.OTHER_INCOME,
            ),
            incomes,
        )
        assertEquals(
            listOf("工资", "奖金", "补贴", "兼职", "投资收益", "礼金", "其他收入"),
            incomes.map { it.displayNameZh },
        )

        assertTrue(expenses.intersect(incomes.toSet()).isEmpty())
        assertTrue(expenses.all { !it.isIncomeCategory })
        assertTrue(incomes.all { it.isIncomeCategory })
        assertTrue(TransactionCategory.INCOME.isIncomeCategory)
        assertFalse(TransactionCategory.INCOME in expenses)
        assertFalse(TransactionCategory.INCOME in incomes)
    }

    @Test
    fun resolveForDirectionPreservesValidSwitchesOppositeAndNormalizesLegacyIncome() {
        assertEquals(TransactionCategory.FOOD, TransactionCategory.defaultFor(isExpense = true))
        assertEquals(TransactionCategory.SALARY, TransactionCategory.defaultFor(isExpense = false))

        // Preserves valid same-direction selections.
        assertEquals(
            TransactionCategory.TRANSPORT,
            TransactionCategory.resolveForDirection(TransactionCategory.TRANSPORT, isExpense = true),
        )
        assertEquals(
            TransactionCategory.INVESTMENT,
            TransactionCategory.resolveForDirection(TransactionCategory.INVESTMENT, isExpense = false),
        )

        // Switching direction never leaves an incompatible category.
        assertEquals(
            TransactionCategory.SALARY,
            TransactionCategory.resolveForDirection(TransactionCategory.FOOD, isExpense = false),
        )
        assertEquals(
            TransactionCategory.FOOD,
            TransactionCategory.resolveForDirection(TransactionCategory.BONUS, isExpense = true),
        )

        // Legacy INCOME normalizes cleanly to OTHER_INCOME in income mode, FOOD in expense mode.
        assertEquals(
            TransactionCategory.OTHER_INCOME,
            TransactionCategory.resolveForDirection(TransactionCategory.INCOME, isExpense = false),
        )
        assertEquals(
            TransactionCategory.FOOD,
            TransactionCategory.resolveForDirection(TransactionCategory.INCOME, isExpense = true),
        )
    }

    @Test
    fun normalizeExistingForDirectionFallsBackNeutrallyForRefundsAndMismatchedRows() {
        // Captured refund parsed with an expense category (e.g. SHOPPING) must become OTHER_INCOME, never SALARY.
        assertEquals(
            TransactionCategory.OTHER_INCOME,
            TransactionCategory.normalizeExistingForDirection(TransactionCategory.SHOPPING, isExpense = false),
        )
        assertEquals(
            TransactionCategory.OTHER_INCOME,
            TransactionCategory.normalizeExistingForDirection(TransactionCategory.INCOME, isExpense = false),
        )
        assertEquals(
            TransactionCategory.BONUS,
            TransactionCategory.normalizeExistingForDirection(TransactionCategory.BONUS, isExpense = false),
        )

        // Mismatched income category on an expense row normalizes neutrally to OTHER, never FOOD.
        assertEquals(
            TransactionCategory.OTHER,
            TransactionCategory.normalizeExistingForDirection(TransactionCategory.SALARY, isExpense = true),
        )
        assertEquals(
            TransactionCategory.TRANSPORT,
            TransactionCategory.normalizeExistingForDirection(TransactionCategory.TRANSPORT, isExpense = true),
        )
    }

    @Test
    fun allCategoriesIncludingLegacyIncomeRoundTripThroughKotlinxSerialization() {
        TransactionCategory.entries.forEach { category ->
            val encoded = json.encodeToString(category)
            val decoded = json.decodeFromString<TransactionCategory>(encoded)
            assertEquals(category, decoded)
        }
    }
}
