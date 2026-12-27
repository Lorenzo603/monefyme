package com.lorenzo.monefyme.ui.category

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.lorenzo.monefyme.domain.TransactionType

/**
 * A category the app ships with. [type] decides whether the category belongs to the expense or
 * the income picker; existing (expense) entries keep the EXPENSE default.
 */
data class CategoryDef(
    val displayName: String,
    val icon: ImageVector,
    val color: Color,
    val type: TransactionType = TransactionType.EXPENSE,
) {
    val normalizedName: String = displayName.trim().lowercase()
}
