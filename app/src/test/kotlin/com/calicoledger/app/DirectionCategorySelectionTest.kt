package com.calicoledger.app

import com.calicoledger.app.ui.components.categoryVisualStyle
import com.calicoledger.app.ui.ledger.DirectionCategorySelection
import com.calicoledger.app.ui.theme.DarkCalicoColors
import com.calicoledger.app.ui.theme.LightCalicoColors
import com.calicoledger.core.model.TransactionCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectionCategorySelectionTest {

    @Test
    fun switchingExpenseToIncomeRefreshesCategoriesAndRemembersLastChoicePerDirection() {
        var state = DirectionCategorySelection.initial(isExpense = true)
        assertTrue(state.isExpense)
        assertEquals(TransactionCategory.FOOD, state.selectedCategory)
        assertEquals(TransactionCategory.expenseCategories, state.availableCategories)

        // Choose an expense category, then switch to income.
        state = state.selectCategory(TransactionCategory.TRANSPORT)
        assertEquals(TransactionCategory.TRANSPORT, state.selectedCategory)

        state = state.switchDirection(newIsExpense = false)
        assertFalse(state.isExpense)
        assertEquals(TransactionCategory.incomeCategories, state.availableCategories)
        assertEquals(TransactionCategory.SALARY, state.selectedCategory)
        assertTrue(state.selectedCategory in state.availableCategories)

        // Choose a dedicated income category, then switch back to expense.
        state = state.selectCategory(TransactionCategory.INVESTMENT)
        assertEquals(TransactionCategory.INVESTMENT, state.selectedCategory)

        state = state.switchDirection(newIsExpense = true)
        assertTrue(state.isExpense)
        assertEquals(TransactionCategory.expenseCategories, state.availableCategories)
        assertEquals(TransactionCategory.TRANSPORT, state.selectedCategory)

        // Switching back to income restores INVESTMENT instead of resetting or leaking TRANSPORT.
        state = state.switchDirection(newIsExpense = false)
        assertFalse(state.isExpense)
        assertEquals(TransactionCategory.INVESTMENT, state.selectedCategory)
    }

    @Test
    fun editingLegacyIncomeTransactionNormalizesToOtherIncomeWithoutShowingExpenseChips() {
        val state = DirectionCategorySelection.fromExisting(
            isExpense = false,
            existingCategory = TransactionCategory.INCOME,
        )
        assertFalse(state.isExpense)
        assertEquals(TransactionCategory.OTHER_INCOME, state.selectedCategory)
        assertEquals(TransactionCategory.incomeCategories, state.availableCategories)
        assertTrue(state.availableCategories.all { it.isIncomeCategory })

        // Switching to expense switches cleanly to FOOD, and switching back restores OTHER_INCOME.
        val asExpense = state.switchDirection(newIsExpense = true)
        assertEquals(TransactionCategory.FOOD, asExpense.selectedCategory)
        assertEquals(TransactionCategory.expenseCategories, asExpense.availableCategories)

        val backToIncome = asExpense.switchDirection(newIsExpense = false)
        assertEquals(TransactionCategory.OTHER_INCOME, backToIncome.selectedCategory)
    }

    @Test
    fun editingRefundWithExpenseCategoryNormalizesToOtherIncomeInsteadOfSalary() {
        val refundState = DirectionCategorySelection.fromExisting(
            isExpense = false,
            existingCategory = TransactionCategory.SHOPPING,
        )
        assertFalse(refundState.isExpense)
        assertEquals(TransactionCategory.OTHER_INCOME, refundState.selectedCategory)
        assertEquals(TransactionCategory.incomeCategories, refundState.availableCategories)
    }

    @Test
    fun newIncomeCategoriesUseDesignTokenPaletteColorsAcrossLightAndDarkThemes() {
        listOf(LightCalicoColors, DarkCalicoColors).forEach { palette ->
            val allowedTokens = setOf(
                palette.primary,
                palette.primaryAccent,
                palette.textPrimary,
                palette.textSecondary,
                palette.textMuted,
                palette.wechatPay,
                palette.alipay,
                palette.income,
                palette.alert,
            )
            TransactionCategory.incomeCategories.forEach { category ->
                val style = categoryVisualStyle(category, palette)
                assertNotNull(style.icon)
                assertTrue(
                    "Expected ${category.name} tint ${style.tint} to come from CalicoColors tokens",
                    style.tint in allowedTokens,
                )
            }
        }
        TransactionCategory.entries.forEach { category ->
            assertNotNull(categoryVisualStyle(category).icon)
        }
    }
}
