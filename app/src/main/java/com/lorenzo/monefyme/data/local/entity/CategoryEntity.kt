package com.lorenzo.monefyme.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.lorenzo.monefyme.domain.TransactionType

@Entity(
    tableName = "categories",
    indices = [
        // The same display name may exist once per transaction type (e.g. an expense "Salary"
        // and an income "Salary"), so uniqueness is the composite (normalizedName, type).
        Index(value = ["normalizedName", "type"], unique = true),
    ],
)
data class CategoryEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val normalizedName: String,
    val displayName: String,
    val iconName: String? = null,
    val colorArgb: Int? = null,
    /**
     * [TransactionType.name] this category belongs to ("EXPENSE" or "INCOME"), stored as text
     * like `transactions.type`. Defaults to EXPENSE so rows created before the type column
     * existed (and plain expense categories) keep working.
     */
    val type: String = TransactionType.EXPENSE.name,
)
