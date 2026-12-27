package com.lorenzo.monefyme.ui.category

import com.lorenzo.monefyme.data.model.CategoryItem
import com.lorenzo.monefyme.domain.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Test

class CategoryOrderTest {
    private val seededExpenseNames = DefaultCategories.all
        .filter { it.type == TransactionType.EXPENSE }
        .map { it.displayName }
    private val seededIncomeNames = DefaultCategories.all
        .filter { it.type == TransactionType.INCOME }
        .map { it.displayName }

    private fun item(
        id: Long,
        displayName: String,
        type: TransactionType = TransactionType.EXPENSE,
        iconName: String? = null,
        colorArgb: Int? = null,
    ) = CategoryItem(id = id, displayName = displayName, iconName = iconName, colorArgb = colorArgb, type = type)

    @Test
    fun emptyDatabaseStillShowsEverySeededCategoryOfTheTypeInDeclaredOrder() {
        assertEquals(
            seededExpenseNames,
            CategoryOrder.seededFirst(emptyList(), TransactionType.EXPENSE).map { it.displayName },
        )
        assertEquals(
            seededIncomeNames,
            CategoryOrder.seededFirst(emptyList(), TransactionType.INCOME).map { it.displayName },
        )
    }

    @Test
    fun seededPlaceholdersCarryTheTypeOfTheirDefinition() {
        val ordered = CategoryOrder.seededFirst(emptyList(), TransactionType.INCOME)

        assertEquals(listOf(0L, 0L, 0L), ordered.map { it.id })
        assertEquals(List(ordered.size) { TransactionType.INCOME }, ordered.map { it.type })
    }

    @Test
    fun categoriesStoredAfterTheSeedAreAppendedLast() {
        val seededRows = seededExpenseNames.mapIndexed { index, name ->
            item(id = (index + 1).toLong(), displayName = name)
        }
        val stored = seededRows + listOf(
            item(id = 101L, displayName = "Uni", iconName = "backpack", colorArgb = 0),
            item(id = 102L, displayName = "Books"),
        )

        // The DAO lists categories alphabetically, so the incoming order cannot be trusted.
        val orderedNames = CategoryOrder.seededFirst(stored.shuffled(), TransactionType.EXPENSE).map { it.displayName }

        assertEquals(seededExpenseNames + listOf("Uni", "Books"), orderedNames)
    }

    @Test
    fun categoriesOfTheOtherTypeAreFilteredOut() {
        val stored = listOf(
            item(id = 10L, displayName = "Food"),
            item(id = 11L, displayName = "Salary", type = TransactionType.INCOME),
            item(id = 12L, displayName = "Deposits", type = TransactionType.INCOME),
        )

        val expenseOrdered = CategoryOrder.seededFirst(stored, TransactionType.EXPENSE)
        assertEquals(seededExpenseNames, expenseOrdered.map { it.displayName })

        val incomeOrdered = CategoryOrder.seededFirst(stored, TransactionType.INCOME)
        // The stored income rows replace the seeded placeholders of the same name (Deposits
        // -> id 12, Salary -> id 11); Savings stays a seeded placeholder, and the expense
        // "Food" row never leaks in.
        assertEquals(
            listOf(12L, 11L, 0L),
            incomeOrdered.map { it.id },
        )
        assertEquals(seededIncomeNames, incomeOrdered.map { it.displayName })
    }

    @Test
    fun storedRowMatchingASeededCategoryIsTheOneDisplayed() {
        val stored = listOf(item(id = 7L, displayName = "Transport", iconName = "train"))
        val ordered = CategoryOrder.seededFirst(stored, TransactionType.EXPENSE)

        assertEquals(seededExpenseNames, ordered.map { it.displayName })

        val transport = ordered.single { it.displayName == "Transport" }
        assertEquals(7L, transport.id)
        assertEquals("train", transport.iconName)
    }

    @Test
    fun deDuplicationRespectsTheTypeSoTheSameNameCanExistPerType() {
        // An expense "Salary" is not a seeded expense category, but "Salary" is seeded as income.
        val stored = listOf(
            item(id = 9L, displayName = "Salary", type = TransactionType.INCOME),
            item(id = 10L, displayName = "Salary"),
        )

        val expenseOrdered = CategoryOrder.seededFirst(stored, TransactionType.EXPENSE)
        assertEquals(seededExpenseNames + listOf("Salary"), expenseOrdered.map { it.displayName })
        assertEquals(10L, expenseOrdered.single { it.displayName == "Salary" }.id)

        val incomeOrdered = CategoryOrder.seededFirst(stored, TransactionType.INCOME)
        assertEquals(seededIncomeNames, incomeOrdered.map { it.displayName })
        // The income picker keeps the stored income row, not the expense one with the same name.
        assertEquals(9L, incomeOrdered.single { it.displayName == "Salary" }.id)
    }

    @Test
    fun seededNamesAreMatchedIgnoringCaseAndPadding() {
        val stored = listOf(
            item(id = 5L, displayName = " Transport "),
            item(id = 6L, displayName = "Uni"),
        )
        val ordered = CategoryOrder.seededFirst(stored, TransactionType.EXPENSE)

        assertEquals(seededExpenseNames.size + 1, ordered.size)
        assertEquals(5L, ordered.single { it.displayName == " Transport " }.id)
        assertEquals(0L, ordered.first { it.displayName == "House" }.id)
        assertEquals("Uni", ordered.last().displayName)
    }
}
