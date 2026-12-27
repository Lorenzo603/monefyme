package com.lorenzo.monefyme.ui.category

import com.lorenzo.monefyme.data.model.CategoryItem
import com.lorenzo.monefyme.domain.TransactionType

/**
 * Display order used by the category pickers: the seeded categories of the requested [type]
 * first, in the order they are defined in [DefaultCategories], and then the stored categories
 * of that type (imports and manually added categories), oldest first. Categories of the other
 * type are filtered out, and the name-based de-duplication (a stored row replaces the seeded
 * placeholder of the same name) happens within the type, so an expense and an income category
 * may share a display name.
 */
object CategoryOrder {
    fun seededFirst(categories: List<CategoryItem>, type: TransactionType): List<CategoryItem> {
        val pending = LinkedHashMap<String, CategoryItem>()
        categories.filter { it.type == type }
            .forEach { pending.putIfAbsent(normalize(it.displayName), it) }

        val seeded = DefaultCategories.all.filter { it.type == type }
        val ordered = ArrayList<CategoryItem>(seeded.size + categories.size)
        seeded.forEach { definition ->
            val stored = pending.remove(definition.normalizedName)
            ordered += stored
                ?: CategoryItem(
                    id = 0L,
                    displayName = definition.displayName,
                    iconName = null,
                    colorArgb = null,
                    type = definition.type,
                )
        }
        ordered += pending.values.sortedBy { it.id }
        return ordered
    }

    private fun normalize(value: String): String = value.trim().lowercase()
}
