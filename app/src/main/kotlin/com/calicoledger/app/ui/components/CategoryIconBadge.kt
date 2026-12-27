package com.calicoledger.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.CardGiftcard
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.DirectionsSubway
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LocalGroceryStore
import androidx.compose.material.icons.rounded.LocalHospital
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.VolunteerActivism
import androidx.compose.material.icons.rounded.Work
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.calicoledger.app.ui.theme.CalicoColors
import com.calicoledger.app.ui.theme.CalicoTheme
import com.calicoledger.app.ui.theme.LightCalicoColors
import com.calicoledger.core.model.TransactionCategory

data class CategoryVisualStyle(
    val icon: ImageVector,
    val tint: Color,
)

fun categoryVisualStyle(
    category: TransactionCategory,
    colors: CalicoColors = LightCalicoColors,
): CategoryVisualStyle = when (category) {
    TransactionCategory.FOOD -> CategoryVisualStyle(Icons.Rounded.Restaurant, Color(0xFFE87A3E))
    TransactionCategory.TRANSPORT -> CategoryVisualStyle(Icons.Rounded.DirectionsSubway, Color(0xFF0EA5E9))
    TransactionCategory.SHOPPING -> CategoryVisualStyle(Icons.Rounded.ShoppingBag, Color(0xFFEC4899))
    TransactionCategory.DAILY -> CategoryVisualStyle(Icons.Rounded.LocalGroceryStore, Color(0xFF10B981))
    TransactionCategory.ENTERTAINMENT -> CategoryVisualStyle(Icons.Rounded.Movie, Color(0xFF8B5CF6))
    TransactionCategory.HOUSING -> CategoryVisualStyle(Icons.Rounded.Home, Color(0xFFF59E0B))
    TransactionCategory.MEDICAL -> CategoryVisualStyle(Icons.Rounded.LocalHospital, Color(0xFFF43F5E))
    TransactionCategory.EDUCATION -> CategoryVisualStyle(Icons.Rounded.School, Color(0xFF6366F1))
    TransactionCategory.INCOME -> CategoryVisualStyle(Icons.Rounded.Savings, Color(0xFF059669))
    TransactionCategory.OTHER -> CategoryVisualStyle(Icons.Rounded.Category, Color(0xFF8C7A6C))
    TransactionCategory.SALARY -> CategoryVisualStyle(Icons.Rounded.AccountBalanceWallet, colors.income)
    TransactionCategory.BONUS -> CategoryVisualStyle(Icons.Rounded.EmojiEvents, colors.primary)
    TransactionCategory.ALLOWANCE -> CategoryVisualStyle(Icons.Rounded.VolunteerActivism, colors.primaryAccent)
    TransactionCategory.SIDE_HUSTLE -> CategoryVisualStyle(Icons.Rounded.Work, colors.alipay)
    TransactionCategory.INVESTMENT -> CategoryVisualStyle(Icons.AutoMirrored.Rounded.TrendingUp, colors.wechatPay)
    TransactionCategory.GIFT_INCOME -> CategoryVisualStyle(Icons.Rounded.CardGiftcard, colors.alert)
    TransactionCategory.OTHER_INCOME -> CategoryVisualStyle(Icons.Rounded.Payments, colors.textSecondary)
}

@Composable
fun CategoryIconBadge(
    category: TransactionCategory,
    modifier: Modifier = Modifier,
    size: Dp = 38.dp,
    iconSize: Dp = 19.dp,
    cornerRadius: Dp = 13.dp,
) {
    val colors = CalicoTheme.colors
    val visual = categoryVisualStyle(category, colors)
    val bgAlpha = if (colors.isDark) 0.18f else 0.12f
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(cornerRadius))
            .background(visual.tint.copy(alpha = bgAlpha)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = visual.icon,
            contentDescription = category.displayNameZh,
            tint = visual.tint,
            modifier = Modifier.size(iconSize),
        )
    }
}
