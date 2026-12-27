package com.lorenzo.monefyme.ui.category

import androidx.compose.ui.graphics.Color
import com.lorenzo.monefyme.domain.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class DefaultCategoriesTest {
    @Test
    fun everyDefaultCategoryHasALowercaseTrimmedNormalizedName() {
        DefaultCategories.all.forEach { def ->
            assertEquals(def.displayName.trim().lowercase(), def.normalizedName)
        }
    }

    @Test
    fun defaultCategoryNamesAreUnique() {
        val names = DefaultCategories.all.map { it.normalizedName }
        assertEquals(names.size, names.toSet().size)
    }

    @Test
    fun findByNameMatchesCanonicalNamesIgnoringCaseAndPadding() {
        assertNotNull(DefaultCategories.findByName("Transport"))
        assertNotNull(DefaultCategories.findByName(" transport "))
        assertSame(
            DefaultCategories.findByName("Transport"),
            DefaultCategories.findByName("TRANSPORT"),
        )
    }

    @Test
    fun findByNameResolvesAliasesToCanonicalEntries() {
        assertSame(
            DefaultCategories.findByName("Caffè offerti"),
            DefaultCategories.findByName("caffe offerti"),
        )
        assertSame(
            DefaultCategories.findByName("House"),
            DefaultCategories.findByName("Home"),
        )
        assertSame(
            DefaultCategories.findByName("House"),
            DefaultCategories.findByName("Housing"),
        )
    }

    @Test
    fun findByNameReturnsNullForUnknownCategory() {
        assertNull(DefaultCategories.findByName("Yachts"))
        assertNull(DefaultCategories.findByName(""))
    }

    @Test
    fun everyDefaultCategoryHasIconAndColorDifferentFromFallback() {
        DefaultCategories.all.forEach { def ->
            assertNotNull(def.icon)
            assertTrue(def.color != DefaultCategories.fallbackColor)
        }
        assertNotNull(DefaultCategories.fallbackIcon)
    }

    // --- type awareness ---------------------------------------------------------

    @Test
    fun theThreeIncomeCategoriesAreSeededWithTypeAndTheirColors() {
        val deposits = DefaultCategories.findByName("Deposits", TransactionType.INCOME)
        val salary = DefaultCategories.findByName("Salary", TransactionType.INCOME)
        val savings = DefaultCategories.findByName("Savings", TransactionType.INCOME)

        assertNotNull(deposits)
        assertNotNull(salary)
        assertNotNull(savings)
        // Deposits is green, Salary dark green, Savings pink.
        assertEquals(Color(0xFF4CAF50), deposits!!.color)
        assertEquals(Color(0xFF2E7D32), salary!!.color)
        assertEquals(Color(0xFFD81B60), savings!!.color)
        assertEquals(TransactionType.INCOME, deposits.type)
        assertEquals(TransactionType.INCOME, salary.type)
        assertEquals(TransactionType.INCOME, savings.type)
    }

    @Test
    fun incomeDefaultsAreExactlyDepositsSalaryAndSavings() {
        assertEquals(
            listOf("Deposits", "Salary", "Savings"),
            DefaultCategories.all.filter { it.type == TransactionType.INCOME }.map { it.displayName },
        )
    }

    @Test
    fun everyOtherDefaultCategoryStaysAnExpenseCategory() {
        // The 17 originally seeded categories keep the EXPENSE default type; only the three
        // new income categories are INCOME.
        assertEquals(20, DefaultCategories.all.size)
        assertEquals(
            17,
            DefaultCategories.all.count { it.type == TransactionType.EXPENSE },
        )
        assertEquals(
            listOf(
                "Breakfast out", "Caffè offerti", "Transport", "Car", "Clothes", "Eating out",
                "Communications", "Entertainment", "Food", "Gifts", "Health", "House", "Pets",
                "Sports", "Taxi", "Toiletry", "Bills",
            ),
            DefaultCategories.all.filter { it.type == TransactionType.EXPENSE }.map { it.displayName },
        )
    }

    @Test
    fun typedFindByNameOnlyResolvesCategoriesOfTheGivenType() {
        // Existing expense categories resolve for EXPENSE ...
        assertSame(
            DefaultCategories.findByName("Food"),
            DefaultCategories.findByName("Food", TransactionType.EXPENSE),
        )
        // ... and aliases keep working within the type.
        assertSame(
            DefaultCategories.findByName("House"),
            DefaultCategories.findByName("Home", TransactionType.EXPENSE),
        )
        // ... but a name that only exists for the other type resolves to null, not to the
        // wrong-typed default.
        assertNull(DefaultCategories.findByName("Food", TransactionType.INCOME))
        assertNull(DefaultCategories.findByName("Salary", TransactionType.EXPENSE))
        assertNull(DefaultCategories.findByName("Deposits", TransactionType.EXPENSE))
    }

    @Test
    fun typedFindByNameIgnoresCaseAndPadding() {
        assertNotNull(DefaultCategories.findByName(" salary ", TransactionType.INCOME))
        assertNotNull(DefaultCategories.findByName("SALARY", TransactionType.INCOME))
    }
}
