package com.lorenzo.monefyme.data.model

import com.lorenzo.monefyme.domain.TransactionType

/**
 * A category as the UI sees it: either stored in the database or a seeded default that has not
 * been stored yet (id 0). [type] decides which picker (expense or income) lists the category.
 */
data class CategoryItem(
    val id: Long,
    val displayName: String,
    val iconName: String?,
    val colorArgb: Int?,
    val type: TransactionType = TransactionType.EXPENSE,
)
