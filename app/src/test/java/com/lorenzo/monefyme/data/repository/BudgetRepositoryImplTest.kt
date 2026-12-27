package com.lorenzo.monefyme.data.repository

import com.lorenzo.monefyme.data.importer.MonefyCsvParser
import com.lorenzo.monefyme.data.local.dao.CategoryDao
import com.lorenzo.monefyme.data.local.dao.TransactionDao
import com.lorenzo.monefyme.data.local.entity.CategoryEntity
import com.lorenzo.monefyme.data.local.entity.TransactionEntity
import com.lorenzo.monefyme.data.model.ExpenseSlice
import com.lorenzo.monefyme.data.model.TransactionListItem
import com.lorenzo.monefyme.domain.TransactionType
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Unit tests for [BudgetRepositoryImpl] business logic, backed by in-memory fake DAOs so no
 * Android/Room infrastructure is required. SQL semantics (unique constraints, joins, ordering,
 * date ranges) are mirrored by the fakes; the real queries are covered by the Room-backed
 * integration test in androidTest.
 */
class BudgetRepositoryImplTest {
    private lateinit var categoryDao: FakeCategoryDao
    private lateinit var transactionDao: FakeTransactionDao
    private lateinit var repository: BudgetRepositoryImpl

    @Before
    fun setUp() {
        categoryDao = FakeCategoryDao()
        transactionDao = FakeTransactionDao(categoryDao)
        repository = BudgetRepositoryImpl(categoryDao, transactionDao)
    }

    private fun seedCategory(
        displayName: String,
        iconName: String? = null,
        colorArgb: Int? = null,
        type: TransactionType = TransactionType.EXPENSE,
    ): Long {
        return runBlocking { categoryDao.insert(CategoryEntity(normalizedName = displayName.lowercase(), displayName = displayName, iconName = iconName, colorArgb = colorArgb, type = type.name)) }
    }

    // --- queries ---------------------------------------------------------------

    @Test
    fun observeCategoryNamesMapsEntitiesToDisplayNames() = runBlocking {
        seedCategory("Food")
        seedCategory("House")

        assertEquals(listOf("Food", "House"), repository.observeCategoryNames().first())
    }

    @Test
    fun observeCategoriesMapsStoredIconAndColorOntoCategoryItems() = runBlocking {
        val id = seedCategory("Food", iconName = "ShoppingCart", colorArgb = 0xFFDE6CA5.toInt())

        val item = repository.observeCategories().first().single()
        assertEquals(id, item.id)
        assertEquals("Food", item.displayName)
        assertEquals("ShoppingCart", item.iconName)
        assertEquals(0xFFDE6CA5.toInt(), item.colorArgb)
        assertEquals(TransactionType.EXPENSE, item.type)
    }

    @Test
    fun observeCategoriesMapsStoredTypeOntoCategoryItems() = runBlocking {
        val expenseId = seedCategory("Food")
        val incomeId = seedCategory("Salary", type = TransactionType.INCOME)

        val items = repository.observeCategories().first().associateBy { it.displayName }
        assertEquals(expenseId, items["Food"]!!.id)
        assertEquals(TransactionType.EXPENSE, items["Food"]!!.type)
        assertEquals(incomeId, items["Salary"]!!.id)
        assertEquals(TransactionType.INCOME, items["Salary"]!!.type)
    }

    @Test
    fun observeMonthTransactionsUsesExactMonthDateRange() = runBlocking {
        val February2026 = YearMonth.of(2026, 2)
        val expectedStart = LocalDate.of(2026, 2, 1).toEpochDay()
        val expectedEnd = LocalDate.of(2026, 2, 28).toEpochDay()

        repository.observeMonthTransactions(February2026).first()

        assertEquals(expectedStart, transactionDao.lastRangeStart)
        assertEquals(expectedEnd, transactionDao.lastRangeEnd)
    }

    @Test
    fun observeMonthExpenseSlicesUsesExactMonthDateRange() = runBlocking {
        val December2025 = YearMonth.of(2025, 12)
        val expectedStart = LocalDate.of(2025, 12, 1).toEpochDay()
        val expectedEnd = LocalDate.of(2025, 12, 31).toEpochDay()

        repository.observeMonthExpenseSlices(December2025).first()

        assertEquals(expectedStart, transactionDao.lastSliceRangeStart)
        assertEquals(expectedEnd, transactionDao.lastSliceRangeEnd)
    }

    // --- categories ------------------------------------------------------------

    @Test
    fun saveCategoryNormalizesDisplayAndLookupName() = runBlocking {
        assertTrue(repository.saveCategory("  Fast   food  ", "Fastfood", 0xFF112233.toInt()))

        val stored = categoryDao.findByNormalizedName("fast food")
        assertNotNull(stored)
        assertEquals("Fast food", stored!!.displayName)
        assertEquals("fast food", stored.normalizedName)
        assertEquals("Fastfood", stored.iconName)
        assertEquals(0xFF112233.toInt(), stored.colorArgb)
    }

    @Test
    fun saveCategoryRejectsDuplicatesRegardlessOfCaseAndPadding() = runBlocking {
        seedCategory("Food")

        assertFalse(repository.saveCategory("  FOOD ", "ShoppingCart", 0))
    }

    @Test
    fun saveCategoryStoresTheGivenType() = runBlocking {
        assertTrue(repository.saveCategory("Salary", "Work", 0xFF2E7D32.toInt(), TransactionType.INCOME))

        val stored = categoryDao.findByNormalizedNameAndType("salary", "INCOME")
        assertNotNull(stored)
        assertEquals("Salary", stored!!.displayName)
        assertEquals("INCOME", stored.type)
    }

    @Test
    fun saveCategoryAllowsTheSameNameOncePerType() = runBlocking {
        assertTrue(repository.saveCategory("Salary", "Work", 0, TransactionType.INCOME))
        assertTrue(repository.saveCategory("Salary", "Work", 0, TransactionType.EXPENSE))

        assertEquals(2, categoryDao.stored.size)
        // A duplicate within the same type is still rejected.
        assertFalse(repository.saveCategory("  SALARY ", "Work", 0, TransactionType.INCOME))
        assertEquals(2, categoryDao.stored.size)
    }

    // --- update category -------------------------------------------------------

    @Test
    fun updateCategoryUpdatesExistingCategory() = runBlocking {
        val id = seedCategory("Food", iconName = "ShoppingCart", colorArgb = 0xFFDE6CA5.toInt())

        assertTrue(repository.updateCategory(id, "Groceries", "ShoppingCart", 0xFFA5A5A5.toInt()))

        val updated = categoryDao.findById(id)
        assertNotNull(updated)
        assertEquals("Groceries", updated!!.displayName)
        assertEquals("groceries", updated.normalizedName)
        assertEquals("ShoppingCart", updated.iconName)
        assertEquals(0xFFA5A5A5.toInt(), updated.colorArgb)
    }

    @Test
    fun updateCategoryReturnsFalseForUnknownId() = runBlocking {
        assertFalse(repository.updateCategory(999L, "New Name", "ShoppingCart", 0xFF112233.toInt()))
    }

    @Test
    fun updateCategoryNormalizesName() = runBlocking {
        val id = seedCategory("Food")

        assertTrue(repository.updateCategory(id, "  Fast   Food  ", "ShoppingCart", 0))

        val updated = categoryDao.findById(id)
        assertNotNull(updated)
        assertEquals("Fast Food", updated!!.displayName)
        assertEquals("fast food", updated.normalizedName)
    }

    // --- delete category -------------------------------------------------------

    @Test
    fun deleteCategoryRemovesExistingCategory() = runBlocking {
        val id = seedCategory("Food")

        assertTrue(repository.deleteCategory(id))

        assertNull(categoryDao.findById(id))
    }

    @Test
    fun deleteCategoryReturnsFalseForUnknownId() = runBlocking {
        assertFalse(repository.deleteCategory(999L))
    }

    // --- transactions ----------------------------------------------------------

    @Test(expected = IllegalArgumentException::class)
    fun saveTransactionRejectsNonPositiveAmount() {
        runBlocking {
            repository.saveTransaction(
                transactionId = null,
                draft = draft(amountCents = 0L),
            )
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun saveTransactionRejectsBlankCategory() {
        runBlocking {
            repository.saveTransaction(
                transactionId = null,
                draft = draft(categoryName = "   "),
            )
        }
    }

    @Test
    fun saveTransactionNewInsertsEntityAndResolvesCategoryCaseInsensitively() = runBlocking {
        val categoryId = seedCategory("Food")

        assertTrue(
            repository.saveTransaction(
                transactionId = null,
                draft = draft(categoryName = " food ", description = "  Lunch ", account = " Cash ", currency = "  "),
            ),
        )

        val stored = transactionDao.queries.single()
        assertEquals(categoryId, stored.categoryId)
        assertEquals(2025, LocalDate.ofEpochDay(stored.dateEpochDay).year)
        assertEquals(1_250L, stored.amountCents)
        assertEquals("EXPENSE", stored.type)
        assertEquals("Lunch", stored.description)
        assertEquals("Cash", stored.account)
        assertEquals("EUR", stored.currency) // blank currency defaults to EUR
    }

    @Test
    fun saveTransactionCreatesMissingCategoryOnTheFly() = runBlocking {
        assertTrue(repository.saveTransaction(null, draft(categoryName = "Yachts")))

        assertNotNull(categoryDao.findByNormalizedName("yachts"))
        assertEquals(1, categoryDao.stored.size)
    }

    @Test
    fun saveTransactionIncomeResolvesAnIncomeCategoryAndNeverReusesAnExpenseOneOfTheSameName() = runBlocking {
        val expenseSalaryId = seedCategory("Salary") // an expense category named Salary

        assertTrue(
            repository.saveTransaction(
                null,
                draft(categoryName = "Salary", type = TransactionType.INCOME, amountCents = 250_000L),
            ),
        )

        val stored = transactionDao.queries.single()
        assertEquals("INCOME", stored.type)
        val category = categoryDao.findById(stored.categoryId)
        assertNotNull(category)
        assertEquals("Salary", category!!.displayName)
        assertEquals("INCOME", category.type)
        // The expense "Salary" stays untouched; a separate income one was created.
        assertEquals(2, categoryDao.stored.size)
        assertNotNull(categoryDao.findById(expenseSalaryId))
    }

    @Test
    fun saveTransactionExpenseDoesNotReuseAnIncomeCategoryOfTheSameName() = runBlocking {
        seedCategory("Salary", type = TransactionType.INCOME)

        assertTrue(repository.saveTransaction(null, draft(categoryName = "Salary")))

        val stored = transactionDao.queries.single()
        assertEquals("EXPENSE", stored.type)
        assertEquals("EXPENSE", categoryDao.findById(stored.categoryId)!!.type)
        assertEquals(2, categoryDao.stored.size)
    }

    @Test
    fun saveTransactionIncomeReusesAnExistingIncomeCategoryIgnoringCase() = runBlocking {
        val incomeSalaryId = seedCategory("Salary", type = TransactionType.INCOME)

        assertTrue(
            repository.saveTransaction(
                null,
                draft(categoryName = "  salary ", type = TransactionType.INCOME),
            ),
        )

        assertEquals(incomeSalaryId, transactionDao.queries.single().categoryId)
        assertEquals(1, categoryDao.stored.size)
    }

    @Test
    fun saveTransactionUpdateAppliesToExistingRowOnly() = runBlocking {
        seedCategory("Food")
        assertTrue(repository.saveTransaction(null, draft(description = "before")))

        val id = transactionDao.queries.single().id
        assertTrue(repository.saveTransaction(id, draft(description = "after", amountCents = 990L)))

        val updated = requireNotNull(transactionDao.findById(id))
        assertEquals("after", updated.description)
        assertEquals(990L, updated.amountCents)
        assertEquals(1, transactionDao.queries.size)
    }

    @Test
    fun saveTransactionUpdateOfUnknownIdReturnsFalse() = runBlocking {
        seedCategory("Food")

        assertFalse(repository.saveTransaction(999L, draft()))
        assertTrue(transactionDao.queries.isEmpty())
    }

    @Test
    fun saveTransactionAllowsMultipleTransactionsWithSameAmountSameCategorySameDay() = runBlocking {
        val categoryId = seedCategory("Food")

        // First transaction with amount 1000 cents
        assertTrue(
            repository.saveTransaction(
                transactionId = null,
                draft(categoryName = "food", amountCents = 1_000L, description = "first"),
            ),
        )

        // Second transaction with same amount, same category, same day - should succeed
        assertTrue(
            repository.saveTransaction(
                transactionId = null,
                draft(categoryName = "food", amountCents = 1_000L, description = "second"),
            ),
        )

        // Third transaction with same parameters but different description - should also succeed
        assertTrue(
            repository.saveTransaction(
                transactionId = null,
                draft(categoryName = "food", amountCents = 1_000L, description = "third"),
            ),
        )

        assertEquals(3, transactionDao.queries.size)
        val transactions = transactionDao.queries.sortedBy { it.id }
        assertEquals("first", transactions[0].description)
        assertEquals("second", transactions[1].description)
        assertEquals("third", transactions[2].description)
        assertTrue(transactions.all { it.amountCents == 1_000L })
        assertTrue(transactions.all { it.categoryId == categoryId })
    }

    @Test
    fun deleteTransactionRemovesExistingRowAndIgnoresUnknownId() = runBlocking {
        seedCategory("Food")
        repository.saveTransaction(null, draft())
        val id = transactionDao.queries.single().id

        repository.deleteTransaction(id)
        assertEquals(0, transactionDao.count())

        repository.deleteTransaction(404L) // must not throw
        assertEquals(0, transactionDao.count())
    }

    // --- CSV import ------------------------------------------------------------

    @Test
    fun importCsvMapsSignToTransactionTypeAndRoundsAmounts() = runBlocking {
        val csv = """
            date,account,category,amount,currency,converted amount,currency,description
            01/02/2026,Cash,Food,-10.005,EUR,-10.005,EUR,lunch rounds half up
            02/02/2026,Bank,Salary,2500,EUR,2500,EUR,monthly salary
            03/02/2026,Cash,Food,0,EUR,0,EUR,zero amount is invalid
            broken
        """.trimIndent()

        val result = repository.importCsv(csv.byteInputStream())

        assertEquals(4, result.processedRows)
        assertEquals(2, result.insertedRows)
        assertEquals(0, result.duplicateRows)
        assertEquals(2, result.invalidRows)

        val expense = transactionDao.queries.first { it.type == "EXPENSE" }
        assertEquals(1_001L, expense.amountCents) // 10.005 -> 1000.5 cents -> 1001 (HALF_UP)
        val income = transactionDao.queries.first { it.type == "INCOME" }
        assertEquals(250_000L, income.amountCents)
    }

    @Test
    fun importCsvReusesOneCategoryForRepeatedNames() = runBlocking {
        val csv = """
            date,account,category,amount,currency,converted amount,currency,description
            01/02/2026,Cash,Food,-1,EUR,-1,EUR,one
            02/02/2026,Cash, food ,-2,EUR,-2,EUR,two
            03/02/2026,Cash,FOOD,-3,EUR,-3,EUR,three
        """.trimIndent()

        repository.importCsv(csv.byteInputStream())

        assertEquals(1, categoryDao.stored.size)
        assertEquals("Food", categoryDao.stored.single().displayName)
        assertEquals(3, transactionDao.queries.size)
    }

    @Test
    fun importCsvResolvesCategoriesByAmountSign() = runBlocking {
        val csv = """
            date,account,category,amount,currency,converted amount,currency,description
            01/02/2026,Cash,Food,-10,EUR,-10,EUR,groceries
            02/02/2026,Bank,Salary,2500,EUR,2500,EUR,payday
            03/02/2026,Bank,Deposits,100,EUR,100,EUR,refund
        """.trimIndent()

        val result = repository.importCsv(csv.byteInputStream())

        assertEquals(3, result.insertedRows)
        val groceries = transactionDao.queries.single { it.description == "groceries" }
        val payday = transactionDao.queries.single { it.description == "payday" }
        val refund = transactionDao.queries.single { it.description == "refund" }
        assertEquals("EXPENSE", groceries.type)
        assertEquals("INCOME", payday.type)
        assertEquals("INCOME", refund.type)
        assertEquals("EXPENSE", categoryDao.findById(groceries.categoryId)!!.type)
        assertEquals("INCOME", categoryDao.findById(payday.categoryId)!!.type)
        assertEquals("INCOME", categoryDao.findById(refund.categoryId)!!.type)
    }

    @Test
    fun importCsvPositiveAmountDoesNotReuseAnExpenseCategoryOfTheSameName() = runBlocking {
        seedCategory("Salary") // expense only

        val csv = """
            date,account,category,amount,currency,converted amount,currency,description
            02/02/2026,Bank,Salary,2500,EUR,2500,EUR,payday
        """.trimIndent()
        repository.importCsv(csv.byteInputStream())

        val income = transactionDao.queries.single()
        assertEquals("INCOME", income.type)
        val category = categoryDao.findById(income.categoryId)!!
        assertEquals("Salary", category.displayName)
        assertEquals("INCOME", category.type)
        // The expense "Salary" stays; an income "Salary" was created instead of reusing it.
        assertEquals(2, categoryDao.stored.size)
    }

    @Test
    fun importCsvReusesOneCategoryPerNameAndType() = runBlocking {
        val csv = """
            date,account,category,amount,currency,converted amount,currency,description
            01/02/2026,Cash,Salary,-10,EUR,-10,EUR,expense one
            02/02/2026,Cash,SALARY,-20,EUR,-20,EUR,expense two
            03/02/2026,Bank,salary,30,EUR,30,EUR,income one
            04/02/2026,Bank,Salary,40,EUR,40,EUR,income two
        """.trimIndent()

        val result = repository.importCsv(csv.byteInputStream())

        assertEquals(4, result.insertedRows)
        // One EXPENSE and one INCOME "salary" category, each reused by its rows.
        assertEquals(2, categoryDao.stored.size)
        assertEquals(1, categoryDao.stored.count { it.type == "EXPENSE" })
        assertEquals(1, categoryDao.stored.count { it.type == "INCOME" })
        val expenseCategoryIds = transactionDao.queries.filter { it.type == "EXPENSE" }.map { it.categoryId }
        val incomeCategoryIds = transactionDao.queries.filter { it.type == "INCOME" }.map { it.categoryId }
        assertEquals(1, expenseCategoryIds.distinct().size)
        assertEquals(1, incomeCategoryIds.distinct().size)
    }

    @Test
    fun importCsvAllowsDuplicateRowsWithSameContent() = runBlocking {
        val csv = """
            date,account,category,amount,currency,converted amount,currency,description
            01/02/2026,Cash,Food,-10,EUR,-10,EUR,same row
            01/02/2026,Cash,Food,-10,EUR,-10,EUR,same row
        """.trimIndent()

        val first = repository.importCsv(csv.byteInputStream())
        assertEquals(2, first.insertedRows)
        assertEquals(0, first.duplicateRows)

        val secondRun = repository.importCsv(csv.byteInputStream())
        assertEquals(2, secondRun.insertedRows)
        assertEquals(0, secondRun.duplicateRows)
        assertEquals(4, transactionDao.count())
    }

    private fun draft(
        amountCents: Long = 1_250L,
        categoryName: String = "Food",
        description: String = "note",
        account: String = "Cash",
        currency: String = "EUR",
        type: TransactionType = TransactionType.EXPENSE,
    ) = com.lorenzo.monefyme.domain.TransactionDraft(
        date = LocalDate.of(2025, 10, 29),
        type = type,
        amountCents = amountCents,
        categoryName = categoryName,
        description = description,
        account = account,
        currency = currency,
    )

    // --- CSV export ------------------------------------------------------------

    @Test
    fun exportCsvWritesHeaderAndEveryTransactionAcrossAllMonths() = runBlocking {
        seedCategory("Food")
        seedCategory("Salary", type = TransactionType.INCOME)
        transactionDao.queries += TransactionEntity(
            id = 1L,
            dateEpochDay = LocalDate.of(2026, 11, 3).toEpochDay(),
            categoryId = 1L,
            amountCents = 5_000L,
            type = "EXPENSE",
            description = "Lunch",
            account = "Cash",
            currency = "EUR",
        )
        transactionDao.queries += TransactionEntity(
            id = 2L,
            dateEpochDay = LocalDate.of(2016, 2, 1).toEpochDay(),
            categoryId = 2L,
            amountCents = 100_000L,
            type = "INCOME",
            description = "",
            account = "Bank",
            currency = "",
        )

        val csv = repository.exportCsv().toString(Charsets.UTF_8)

        assertEquals(
            "date,account,category,amount,currency,converted amount,currency,description\n" +
                "01/02/2016,Bank,Salary,1000,EUR,1000,EUR,\n" +
                "03/11/2026,Cash,Food,-50,EUR,-50,EUR,Lunch\n",
            csv,
        )
    }

    @Test
    fun exportCsvOfEmptyDatabaseIsAHeaderOnlyFile() = runBlocking {
        assertEquals(
            "date,account,category,amount,currency,converted amount,currency,description\n",
            repository.exportCsv().toString(Charsets.UTF_8),
        )
    }

    @Test
    fun exportCsvRoundTripsThroughTheRealParser() = runBlocking {
        val csv = listOf(
            "date,account,category,amount,currency,converted amount,currency,description",
            "01/02/2016,Cash,Eating out,-50,EUR,-50,EUR,Cumulative",
            "05/02/2016,Cash,Food,-36,EUR,-36,EUR,\"Lunch, with friends\"",
            "09/02/2016,Bank,Salary,1200.75,USD,1200.75,USD,\"He said \"\"hi\"\"\"",
        ).joinToString("\n")
        repository.importCsv(csv.byteInputStream())

        val exported = repository.exportCsv().toString(Charsets.UTF_8)
        val reParsed = MonefyCsvParser().parse(exported.byteInputStream())
        val original = MonefyCsvParser().parse(csv.byteInputStream())

        assertEquals(0, reParsed.invalidRows)
        assertEquals(original.rows.size, reParsed.rows.size)
        original.rows.forEachIndexed { index, expected ->
            val actual = reParsed.rows[index]
            assertEquals(expected.date, actual.date)
            assertEquals(expected.account, actual.account)
            assertEquals(expected.category, actual.category)
            assertEquals(0, expected.amount.compareTo(actual.amount))
            assertEquals(expected.currency, actual.currency)
            assertEquals(expected.description, actual.description)
        }
    }

    @Test
    fun exportCsvRoundTripsIncomeRowsAndSeededIncomeCategories() = runBlocking {
        val csv = """
            date,account,category,amount,currency,converted amount,currency,description
            01/02/2026,Cash,Food,-10,EUR,-10,EUR,groceries
            02/02/2026,Bank,Salary,2500,EUR,2500,EUR,payday
            03/02/2026,Bank,Savings,75.5,EUR,75.5,EUR,transfer
        """.trimIndent()

        val first = repository.importCsv(csv.byteInputStream())
        assertEquals(3, first.insertedRows)

        val exported = repository.exportCsv().toString(Charsets.UTF_8)
        // Income rows export as positive amounts, expenses as negative.
        val rows = exported.trim().lines().drop(1)
        assertTrue(rows.any { it.contains(",Salary,2500,") })
        assertTrue(rows.any { it.contains(",Savings,75.5,") })
        assertTrue(rows.any { it.contains(",Food,-10,") })

        // Re-importing the export into a fresh database preserves types and categories.
        val freshCategoryDao = FakeCategoryDao()
        val freshTransactionDao = FakeTransactionDao(freshCategoryDao)
        val freshRepository = BudgetRepositoryImpl(freshCategoryDao, freshTransactionDao)
        val second = freshRepository.importCsv(exported.byteInputStream())

        assertEquals(first.insertedRows, second.insertedRows)
        assertEquals(3, freshTransactionDao.queries.size)
        assertEquals(2, freshTransactionDao.queries.count { it.type == "INCOME" })
        assertEquals(1, freshTransactionDao.queries.count { it.type == "EXPENSE" })
        assertEquals(1, freshCategoryDao.stored.count { it.type == "INCOME" && it.normalizedName == "salary" })
        assertEquals(1, freshCategoryDao.stored.count { it.type == "INCOME" && it.normalizedName == "savings" })
        assertEquals(1, freshCategoryDao.stored.count { it.type == "EXPENSE" && it.normalizedName == "food" })
    }

    // --- fakes -----------------------------------------------------------------

    private class FakeCategoryDao : CategoryDao {
        val stored = mutableListOf<CategoryEntity>()
        private var nextId = 1L

        override fun observeAll(): Flow<List<CategoryEntity>> = flowOf(stored.sortedBy { it.displayName.lowercase() })

        override suspend fun findByNormalizedName(normalizedName: String): CategoryEntity? =
            stored.firstOrNull { it.normalizedName == normalizedName }

        override suspend fun findByNormalizedNameAndType(normalizedName: String, type: String): CategoryEntity? =
            stored.firstOrNull { it.normalizedName == normalizedName && it.type == type }

        override suspend fun findById(categoryId: Long): CategoryEntity? =
            stored.firstOrNull { it.id == categoryId }

        override suspend fun insert(category: CategoryEntity): Long {
            // Mirrors the composite unique index (normalizedName, type).
            if (stored.any { it.normalizedName == category.normalizedName && it.type == category.type }) return -1L
            val entity = category.copy(id = nextId++)
            stored += entity
            return entity.id
        }

        override suspend fun update(categoryId: Long, normalizedName: String, displayName: String, iconName: String?, colorArgb: Int?): Int {
            val index = stored.indexOfFirst { it.id == categoryId }
            if (index < 0) return 0
            stored[index] = stored[index].copy(
                normalizedName = normalizedName,
                displayName = displayName,
                iconName = iconName,
                colorArgb = colorArgb,
            )
            return 1
        }

        override suspend fun deleteById(categoryId: Long): Int {
            val index = stored.indexOfFirst { it.id == categoryId }
            if (index < 0) return 0
            stored.removeAt(index)
            return 1
        }
    }

    private class FakeTransactionDao(
        private val categoryDao: FakeCategoryDao,
    ) : TransactionDao {
        val queries = mutableListOf<TransactionEntity>()
        private var nextId = 1L
        var lastRangeStart: Long? = null
        var lastRangeEnd: Long? = null
        var lastSliceRangeStart: Long? = null
        var lastSliceRangeEnd: Long? = null

        override fun observeByDateRange(startEpochDay: Long, endEpochDay: Long): Flow<List<TransactionListItem>> {
            lastRangeStart = startEpochDay
            lastRangeEnd = endEpochDay
            val items = queries
                .filter { it.dateEpochDay in startEpochDay..endEpochDay }
                .sortedWith(compareByDescending<TransactionEntity> { it.dateEpochDay }.thenByDescending { it.id })
                .mapNotNull { transaction ->
                    val category = categoryDao.stored.firstOrNull { it.id == transaction.categoryId } ?: return@mapNotNull null
                    TransactionListItem(
                        id = transaction.id,
                        dateEpochDay = transaction.dateEpochDay,
                        categoryId = transaction.categoryId,
                        categoryName = category.displayName,
                        amountCents = transaction.amountCents,
                        type = transaction.type,
                        description = transaction.description,
                        account = transaction.account,
                        currency = transaction.currency,
                    )
                }
            return flowOf(items)
        }

        override fun observeExpenseSlicesByDateRange(startEpochDay: Long, endEpochDay: Long): Flow<List<ExpenseSlice>> {
            lastSliceRangeStart = startEpochDay
            lastSliceRangeEnd = endEpochDay
            val slices = queries
                .filter { it.type == "EXPENSE" && it.dateEpochDay in startEpochDay..endEpochDay }
                .groupBy { it.categoryId }
                .mapNotNull { (categoryId, rows) ->
                    val category = categoryDao.stored.firstOrNull { it.id == categoryId } ?: return@mapNotNull null
                    ExpenseSlice(categoryName = category.displayName, totalCents = rows.sumOf { it.amountCents })
                }
                .sortedByDescending { it.totalCents }
            return flowOf(slices)
        }

        override suspend fun insert(transaction: TransactionEntity): Long {
            val entity = transaction.copy(id = nextId++)
            queries += entity
            return entity.id
        }

        override suspend fun update(transaction: TransactionEntity) {
            val index = queries.indexOfFirst { it.id == transaction.id }
            if (index >= 0) queries[index] = transaction
        }

        override suspend fun delete(transaction: TransactionEntity) {
            queries.removeAll { it.id == transaction.id }
        }

        override suspend fun findById(id: Long): TransactionEntity? = queries.firstOrNull { it.id == id }

        override suspend fun count(): Int = queries.size

        override suspend fun getAllWithCategoryNames(): List<TransactionListItem> =
            queries
                .sortedWith(compareBy<TransactionEntity> { it.dateEpochDay }.thenBy { it.id })
                .mapNotNull { transaction ->
                    val category = categoryDao.stored.firstOrNull { it.id == transaction.categoryId } ?: return@mapNotNull null
                    TransactionListItem(
                        id = transaction.id,
                        dateEpochDay = transaction.dateEpochDay,
                        categoryId = transaction.categoryId,
                        categoryName = category.displayName,
                        amountCents = transaction.amountCents,
                        type = transaction.type,
                        description = transaction.description,
                        account = transaction.account,
                        currency = transaction.currency,
                    )
                }
    }
}
