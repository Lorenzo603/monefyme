package com.lorenzo.monefyme.ui.viewmodel

import androidx.activity.result.IntentSenderRequest
import android.content.Intent
import com.lorenzo.monefyme.data.backup.DriveAuthResult
import com.lorenzo.monefyme.data.backup.DriveBackup
import com.lorenzo.monefyme.data.backup.DriveBackupResult
import com.lorenzo.monefyme.data.importer.MonefyCsvExporter
import com.lorenzo.monefyme.data.model.CategoryItem
import com.lorenzo.monefyme.data.model.ExpenseSlice
import com.lorenzo.monefyme.data.model.TransactionListItem
import com.lorenzo.monefyme.data.repository.BudgetRepository
import com.lorenzo.monefyme.domain.CsvImportResult
import com.lorenzo.monefyme.domain.TransactionDraft
import com.lorenzo.monefyme.domain.TransactionType
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.time.YearMonth
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModelTest {
    private val repository = FakeBudgetRepository()
    private val testDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        kotlinx.coroutines.Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        kotlinx.coroutines.Dispatchers.resetMain()
    }

    private fun viewModel(): MainViewModel = MainViewModel(repository)

    private fun viewModelWithDrive(backup: DriveBackup): MainViewModel = MainViewModel(repository, backup)

    // --- Google Drive backup --------------------------------------------------------

    @Test
    fun driveBackupReportsNotConfiguredWhenNoBackupWasInjected() = runTest(testDispatcher) {
        val vm = viewModel()

        vm.backupToGoogleDrive()

        assertEquals("Google Drive backup is not configured on this build.", vm.message.value)
        assertFalse(vm.driveBackupConfigured)
        assertFalse(vm.isBackingUpToDrive.value)
    }

    @Test
    fun driveBackupSuccessIsReportedWithFileNameAndRowCount() = runTest(testDispatcher) {
        val backup = FakeDriveBackup()
        backup.nextResult = DriveBackupResult.Success("Monefy.Backup.2026-02-03.csv", 12, 2_048)
        val vm = viewModelWithDrive(backup)

        vm.backupToGoogleDrive()

        assertEquals(
            "Google Drive backup complete: Monefy.Backup.2026-02-03.csv (12 rows, 2048 bytes).",
            vm.message.value,
        )
        assertEquals(1, backup.backupCalls)
        assertFalse(vm.isBackingUpToDrive.value)
    }

    @Test
    fun driveBackupSignInCancellationIsReportedAsMessage() = runTest(testDispatcher) {
        val backup = FakeDriveBackup()
        backup.nextResult = DriveBackupResult.SignInCancelled
        val vm = viewModelWithDrive(backup)

        vm.backupToGoogleDrive()

        assertEquals("Sign-in cancelled, so nothing was uploaded to Google Drive.", vm.message.value)
        assertFalse(vm.isBackingUpToDrive.value)
    }

    @Test
    fun driveBackupSignInFailureKeepsTheReason() = runTest(testDispatcher) {
        val backup = FakeDriveBackup()
        backup.nextResult = DriveBackupResult.SignInFailed("account removed")
        val vm = viewModelWithDrive(backup)

        vm.backupToGoogleDrive()

        assertEquals("Google sign-in failed: account removed", vm.message.value)
    }

    @Test
    fun driveBackupUploadFailureIsReportedAsMessage() = runTest(testDispatcher) {
        val backup = FakeDriveBackup()
        backup.nextResult = DriveBackupResult.UploadFailed("HTTP 500")
        val vm = viewModelWithDrive(backup)

        vm.backupToGoogleDrive()

        assertEquals("Google Drive upload failed: HTTP 500", vm.message.value)
    }

    @Test
    fun driveBackupEmptyDatasetIsReportedAsMessage() = runTest(testDispatcher) {
        val backup = FakeDriveBackup()
        backup.nextResult = DriveBackupResult.EmptyDataset
        val vm = viewModelWithDrive(backup)

        vm.backupToGoogleDrive()

        assertEquals("No transactions to back up, so nothing was uploaded to Google Drive.", vm.message.value)
    }

    @Test
    fun driveBackupExportFailureReasonIsUsedAsMessage() = runTest(testDispatcher) {
        val backup = FakeDriveBackup()
        backup.nextResult = DriveBackupResult.ExportFailed("Database error while exporting CSV.")
        val vm = viewModelWithDrive(backup)

        vm.backupToGoogleDrive()

        assertEquals("Database error while exporting CSV.", vm.message.value)
    }

    @Test
    fun driveBackupThrowingBackupIsReportedWithoutPropagating() = runTest(testDispatcher) {
        val backup = FakeDriveBackup()
        backup.throwOnBackup = IllegalStateException("boom")
        val vm = viewModelWithDrive(backup)

        vm.backupToGoogleDrive()

        assertEquals("Google Drive backup failed: boom.", vm.message.value)
        assertFalse(vm.isBackingUpToDrive.value)
    }

    @Test
    fun driveBackupIgnoresOverlappingRuns() = runTest(testDispatcher) {
        val backup = FakeDriveBackup()
        val vm = viewModelWithDrive(backup)
        backup.onBackup = { vm.backupToGoogleDrive() }
        backup.nextResult = DriveBackupResult.SignInCancelled

        vm.backupToGoogleDrive()

        assertEquals("Second, overlapping runs must be ignored.", 1, backup.backupCalls)
    }

    @Test
    fun driveAccountFlowsFromTheBackupSessionStore() = runTest(testDispatcher) {
        val backup = FakeDriveBackup()
        backup.accountFlow.value = "user@example.com"
        val vm = viewModelWithDrive(backup)

        assertEquals("user@example.com", vm.driveAccount.first { it != null })
    }

    @Test
    fun resolveDriveConsentIsForwardedToTheBackup() = runTest(testDispatcher) {
        val backup = FakeDriveBackup()
        val vm = viewModelWithDrive(backup)

        vm.resolveDriveConsent(null)

        assertTrue(backup.resolvedWithNull)
    }

    // --- month navigation ------------------------------------------------------

    @Test
    fun initialMonthIsTheCurrentMonth() = runTest(testDispatcher) {
        assertEquals(YearMonth.now(), viewModel().selectedMonth.value)
    }

    @Test
    fun previousMonthAndNextMonthMoveByOneMonth() = runTest(testDispatcher) {
        val vm = viewModel()

        vm.previousMonth()
        assertEquals(YearMonth.now().minusMonths(1), vm.selectedMonth.value)

        vm.nextMonth()
        assertEquals(YearMonth.now(), vm.selectedMonth.value)
    }

    @Test
    fun futureMonthsCannotBeSelected() = runTest(testDispatcher) {
        val vm = viewModel()
        val current = vm.selectedMonth.value

        vm.selectMonth(current.plusMonths(1))
        assertEquals(current, vm.selectedMonth.value)

        vm.nextMonth()
        assertEquals(current, vm.selectedMonth.value)
    }

    @Test
    fun pastMonthsCanBeSelectedDirectly() = runTest(testDispatcher) {
        val vm = viewModel()
        backgroundScope.launch { vm.transactions.collect {} }
        val january2020 = YearMonth.of(2020, 1)

        vm.selectMonth(january2020)

        assertEquals(january2020, vm.selectedMonth.value)
        assertTrue(repository.requestedTransactionMonths.contains(january2020))
    }

    @Test
    fun monthFlowsFollowTheSelectedMonth() = runTest(testDispatcher) {
        val vm = viewModel()
        backgroundScope.launch { vm.transactions.collect {} }
        backgroundScope.launch { vm.expenseSlices.collect {} }
        val january2020 = YearMonth.of(2020, 1)
        repository.transactionsFlow(january2020).value = listOf(transactionItem())
        repository.slicesFlow(january2020).value = listOf(ExpenseSlice("Food", 1_250L))

        vm.selectMonth(january2020)

        assertEquals(1, vm.transactions.value.size)
        assertEquals("Groceries", vm.transactions.value.single().description)
        assertEquals(1_250L, vm.expenseSlices.value.single().totalCents)
    }

    @Test
    fun categoryFlowsReflectRepository() = runTest(testDispatcher) {
        val vm = viewModel()
        backgroundScope.launch { vm.categories.collect {} }
        backgroundScope.launch { vm.allCategories.collect {} }
        backgroundScope.launch { vm.expensePickerCategories.collect {} }
        backgroundScope.launch { vm.incomePickerCategories.collect {} }
        repository.categoryNamesFlow.value = listOf("Food", "House")
        repository.categoriesFlow.value = listOf(
            CategoryItem(id = 1L, displayName = "Food", iconName = null, colorArgb = null),
            CategoryItem(id = 2L, displayName = "Salary", iconName = null, colorArgb = null, type = TransactionType.INCOME),
        )

        assertEquals(listOf("Food", "House"), vm.categories.value)
        assertEquals(setOf("Food", "Salary"), vm.allCategories.value.map { it.displayName }.toSet())
        // The pickers always show every seeded category of their type even with an empty
        // database, and never show categories of the other type.
        val expensePicker = vm.expensePickerCategories.value
        assertTrue(expensePicker.any { it.displayName == "Breakfast out" })
        assertTrue(expensePicker.none { it.displayName in setOf("Deposits", "Salary", "Savings") })
        // "Food" is seeded as an expense, so the stored row replaces the seeded placeholder.
        assertEquals(1L, expensePicker.single { it.displayName == "Food" }.id)

        val incomePicker = vm.incomePickerCategories.value
        assertEquals(listOf("Deposits", "Salary", "Savings"), incomePicker.map { it.displayName })
        assertEquals(2L, incomePicker.single { it.displayName == "Salary" }.id) // the stored row wins
    }

    // --- saving transactions ---------------------------------------------------

    @Test
    fun saveTransactionRejectsInvalidDateWithoutTouchingRepository() = runTest(testDispatcher) {
        val vm = viewModel()

        val saved = vm.saveTransaction(null, "31/02/2026", "12.50", TransactionType.EXPENSE, "Food", "d", "Cash")

        assertFalse(saved)
        assertEquals("Invalid date. Expected format dd/MM/yyyy.", vm.message.value)
        assertTrue(repository.savedDrafts.isEmpty())
    }

    @Test
    fun saveTransactionRejectsInvalidAmount() = runTest(testDispatcher) {
        val vm = viewModel()

        val saved = vm.saveTransaction(null, "01/02/2026", "-3", TransactionType.EXPENSE, "Food", "d", "Cash")

        assertFalse(saved)
        assertEquals("Invalid amount. Enter a positive numeric value.", vm.message.value)
        assertTrue(repository.savedDrafts.isEmpty())
    }

    @Test
    fun saveTransactionRequiresACategory() = runTest(testDispatcher) {
        val vm = viewModel()

        val saved = vm.saveTransaction(null, "01/02/2026", "3", TransactionType.EXPENSE, "  ", "d", "Cash")

        assertFalse(saved)
        assertEquals("Category is required.", vm.message.value)
    }

    @Test
    fun saveTransactionSuccessBuildsDraftAndReportsAdded() = runTest(testDispatcher) {
        val vm = viewModel()

        val saved = vm.saveTransaction(null, "01/02/2026", "12,50", TransactionType.INCOME, "Salary", "bonus", "Bank")

        assertTrue(saved)
        assertEquals("Transaction added.", vm.message.value)

        val (id, draft) = repository.savedDrafts.single()
        assertNull(id)
        assertEquals(YearMonth.from(draft.date).atDay(1).toString(), "2026-02-01")
        assertEquals(TransactionType.INCOME, draft.type)
        assertEquals(1_250L, draft.amountCents)
        assertEquals("Salary", draft.categoryName)
    }

    @Test
    fun saveTransactionUpdateReportsUpdated() = runTest(testDispatcher) {
        val vm = viewModel()

        val saved = vm.saveTransaction(7L, "01/02/2026", "10", TransactionType.EXPENSE, "Food", "d", "Cash")

        assertTrue(saved)
        assertEquals("Transaction updated.", vm.message.value)
        assertEquals(7L, repository.savedDrafts.single().first)
    }

    @Test
    fun saveTransactionRepositoryRejectionIsReported() = runTest(testDispatcher) {
        val vm = viewModel()
        repository.saveTransactionResult = false

        assertFalse(vm.saveTransaction(null, "01/02/2026", "10", TransactionType.EXPENSE, "Food", "d", "Cash"))
        assertEquals("Could not save transaction.", vm.message.value)
    }

    @Test
    fun saveTransactionReportsIllegalArgumentFromRepository() = runTest(testDispatcher) {
        val vm = viewModel()
        repository.saveTransactionError = IllegalArgumentException("Amount must be greater than zero.")

        assertFalse(vm.saveTransaction(null, "01/02/2026", "10", TransactionType.EXPENSE, "Food", "d", "Cash"))
        assertEquals("Amount must be greater than zero.", vm.message.value)
    }

    @Test
    fun saveTransactionReportsDatabaseError() = runTest(testDispatcher) {
        val vm = viewModel()
        repository.saveTransactionError = android.database.SQLException("db boom")

        assertFalse(vm.saveTransaction(null, "01/02/2026", "10", TransactionType.EXPENSE, "Food", "d", "Cash"))
        assertEquals("Database error while saving transaction.", vm.message.value)
    }

    // --- deleting transactions -------------------------------------------------

    @Test
    fun deleteTransactionDelegatesAndConfirms() = runTest(testDispatcher) {
        val vm = viewModel()

        vm.deleteTransaction(42L)

        assertEquals(listOf(42L), repository.deletedIds)
        assertEquals("Transaction deleted.", vm.message.value)
    }

    // --- categories ------------------------------------------------------------

    @Test
    fun saveCategoryRejectsBlankName() = runTest(testDispatcher) {
        val vm = viewModel()

        assertFalse(vm.saveCategory("  ", "Star", 0))
        assertEquals("Category name cannot be blank.", vm.message.value)
        assertTrue(repository.savedCategories.isEmpty())
    }

    @Test
    fun saveCategorySuccessAndDuplicateProduceDistinctMessages() = runTest(testDispatcher) {
        val vm = viewModel()

        assertTrue(vm.saveCategory("Food", "ShoppingCart", 1))
        assertEquals("Category \"Food\" saved.", vm.message.value)
        // Without an explicit type the category is an expense category.
        assertEquals(TransactionType.EXPENSE, repository.savedCategories.single().type)

        repository.saveCategoryResult = false
        assertFalse(vm.saveCategory("Food", "ShoppingCart", 1))
        assertEquals("Category \"Food\" already exists.", vm.message.value)
    }

    @Test
    fun saveCategoryPassesTheTypeToTheRepository() = runTest(testDispatcher) {
        val vm = viewModel()

        assertTrue(vm.saveCategory("Salary", "Work", 0xFF2E7D32.toInt(), TransactionType.INCOME))

        val saved = repository.savedCategories.single()
        assertEquals("Salary", saved.displayName)
        assertEquals("Work", saved.iconName)
        assertEquals(0xFF2E7D32.toInt(), saved.colorArgb)
        assertEquals(TransactionType.INCOME, saved.type)
    }

    @Test
    fun saveCategoryReportsUnexpectedFailure() = runTest(testDispatcher) {
        val vm = viewModel()
        repository.saveCategoryError = IllegalStateException("boom")

        assertFalse(vm.saveCategory("Food", "ShoppingCart", 1))
        assertEquals("Error saving category.", vm.message.value)
    }

    // --- update category -------------------------------------------------------

    @Test
    fun updateCategoryRejectsBlankName() = runTest(testDispatcher) {
        val vm = viewModel()
        assertFalse(vm.updateCategory(1L, "  ", "Star", 0))
        assertEquals("Category name cannot be blank.", vm.message.value)
    }

    @Test
    fun updateCategorySuccessProducesMessage() = runTest(testDispatcher) {
        val vm = viewModel()
        assertTrue(vm.updateCategory(1L, "Groceries", "ShoppingCart", 1))
        assertEquals("Category updated.", vm.message.value)
        assertEquals(1, repository.updatedCategories.single().categoryId)
    }

    @Test
    fun updateCategoryReportsUnexpectedFailure() = runTest(testDispatcher) {
        val vm = viewModel()
        repository.updateCategoryError = IllegalStateException("boom")

        assertFalse(vm.updateCategory(1L, "Food", "ShoppingCart", 1))
        assertEquals("Error updating category.", vm.message.value)
    }

    // --- delete category -------------------------------------------------------

    @Test
    fun deleteCategorySuccessProducesMessage() = runTest(testDispatcher) {
        val vm = viewModel()
        assertTrue(vm.deleteCategory(42L))
        assertEquals("Category deleted.", vm.message.value)
        assertEquals(listOf(42L), repository.deletedCategoryIds)
    }

    @Test
    fun deleteCategoryReportsUnexpectedFailure() = runTest(testDispatcher) {
        val vm = viewModel()
        repository.deleteCategoryError = IllegalStateException("boom")

        assertFalse(vm.deleteCategory(42L))
        assertEquals("Error deleting category.", vm.message.value)
    }

    // --- CSV import ------------------------------------------------------------

    @Test
    fun importCsvExposesResultAndMessage() = runTest(testDispatcher) {
        val vm = viewModel()
        repository.csvImportResult = CsvImportResult(processedRows = 5, insertedRows = 3, duplicateRows = 1, invalidRows = 1)

        vm.importCsv("whatever".toByteArray())

        assertEquals(repository.csvImportResult, vm.lastImportResult.value)
        assertEquals("Import complete: 3 inserted, 1 duplicates, 1 invalid.", vm.message.value)
        assertFalse(vm.isImporting.value)
        assertNotNull(repository.importedContent.single())
    }

    @Test
    fun importCsvReportsDatabaseError() = runTest(testDispatcher) {
        val vm = viewModel()
        repository.csvImportError = android.database.SQLException("db boom")

        vm.importCsv("whatever".toByteArray())

        assertNull(vm.lastImportResult.value)
        assertEquals("Database error while importing CSV.", vm.message.value)
        assertFalse(vm.isImporting.value)
    }

    // --- CSV export ------------------------------------------------------------

    @Test
    fun exportCsvReturnsContentAndReportsRowCount() = runTest(testDispatcher) {
        val vm = viewModel()
        repository.exportedCsv = "header\nrow1\nrow2\n".toByteArray()

        val content = vm.exportCsv()

        assertNotNull(content)
        assertEquals(2, vm.lastExportRowCount.value)
        assertEquals("Export complete: 2 rows.", vm.message.value)
    }

    @Test
    fun exportCsvOfEmptyDatasetReportsZeroRows() = runTest(testDispatcher) {
        val vm = viewModel()
        repository.exportedCsv = "header\n".toByteArray()

        assertNotNull(vm.exportCsv())

        assertEquals(0, vm.lastExportRowCount.value)
        assertEquals("Export complete: 0 rows.", vm.message.value)
    }

    @Test
    fun exportCsvFailureIsSurfacedAsMessageWithoutThrowing() = runTest(testDispatcher) {
        val vm = viewModel()
        repository.exportCsvError = java.io.IOException("db unreadable")

        assertNull(vm.exportCsv())

        assertNull(vm.lastExportRowCount.value)
        assertEquals("Could not export CSV: db unreadable.", vm.message.value)
        assertEquals("Could not export CSV: db unreadable.", vm.lastExportError.value)
    }

    @Test
    fun exportCsvReportsDatabaseError() = runTest(testDispatcher) {
        val vm = viewModel()
        repository.exportCsvError = android.database.SQLException("db boom")

        assertNull(vm.exportCsv())

        assertNull(vm.lastExportRowCount.value)
        assertEquals("Database error while exporting CSV.", vm.message.value)
        assertEquals("Database error while exporting CSV.", vm.lastExportError.value)
    }

    @Test
    fun successfulExportClearsThePreviousExportError() = runTest(testDispatcher) {
        val vm = viewModel()
        repository.exportCsvError = java.io.IOException("boom")
        vm.exportCsv()

        repository.exportCsvError = null
        repository.exportedCsv = "header\nrow1\n".toByteArray()
        vm.exportCsv()

        assertNull(vm.lastExportError.value)
        assertEquals(1, vm.lastExportRowCount.value)
    }

    // --- messages --------------------------------------------------------------

    @Test
    fun postAndClearMessage() = runTest(testDispatcher) {
        val vm = viewModel()

        vm.postMessage("hello")
        assertEquals("hello", vm.message.value)

        vm.clearMessage()
        assertNull(vm.message.value)
    }

    @Test
    fun directMonthObservationDelegatesToRepository() = runTest(testDispatcher) {
        val vm = viewModel()
        backgroundScope.launch { vm.transactions.collect {} }
        backgroundScope.launch { vm.expenseSlices.collect {} }
        val january2020 = YearMonth.of(2020, 1)
        repository.transactionsFlow(january2020).value = listOf(transactionItem())

        val items = vm.observeMonthTransactions(january2020).first()

        assertEquals("Groceries", items.single().description)
    }

    // --- a pie chart section click says which category the history must expand -------------

    @Test
    fun noCategoryExpansionIsRequestedByDefault() = runTest(testDispatcher) {
        val vm = viewModel()

        assertNull(vm.categoryExpansionRequest.value)
        assertNull(vm.consumeCategoryExpansionRequest())
    }

    @Test
    fun requestingCategoryExpansionIsVisibleToTheTransactionHistory() = runTest(testDispatcher) {
        val vm = viewModel()

        vm.requestCategoryExpansion("Food")

        assertEquals("Food", vm.categoryExpansionRequest.value)
    }

    @Test
    fun consumingTheExpansionRequestAppliesItExactlyOnce() = runTest(testDispatcher) {
        val vm = viewModel()
        vm.requestCategoryExpansion("Transport")

        assertEquals("Transport", vm.consumeCategoryExpansionRequest())
        assertNull(
            "A consumed request must not force the accordion open again on the next recomposition.",
            vm.consumeCategoryExpansionRequest(),
        )
        assertNull(vm.categoryExpansionRequest.value)
    }

    @Test
    fun latestClickedCategoryIsTheOneToExpand() = runTest(testDispatcher) {
        val vm = viewModel()

        vm.requestCategoryExpansion("Food")
        vm.requestCategoryExpansion("Utilities")

        assertEquals("Utilities", vm.consumeCategoryExpansionRequest())
    }

    @Test
    fun blankCategoryRequestsNothing() = runTest(testDispatcher) {
        val vm = viewModel()

        vm.requestCategoryExpansion("   ")

        assertNull(vm.categoryExpansionRequest.value)
        assertNull(vm.consumeCategoryExpansionRequest())
    }

    // --- a pie chart icon slot click says which category add-expense must preselect ---------

    @Test
    fun noAddExpenseCategoryIsPreselectedByDefault() = runTest(testDispatcher) {
        val vm = viewModel()

        assertNull(vm.addExpenseCategoryRequest.value)
        assertNull(vm.consumeAddExpenseCategoryRequest())
    }

    @Test
    fun requestingAddExpenseIsVisibleToAddExpenseScreen() = runTest(testDispatcher) {
        val vm = viewModel()

        vm.requestAddExpense("Food")

        assertEquals("Food", vm.addExpenseCategoryRequest.value)
    }

    @Test
    fun consumingTheAddExpenseCategoryAppliesItExactlyOnce() = runTest(testDispatcher) {
        val vm = viewModel()

        vm.requestAddExpense("Transport")

        assertEquals("Transport", vm.consumeAddExpenseCategoryRequest())
        assertNull(
            "A second read must not preselect the category on the next open of the add-expense screen.",
            vm.consumeAddExpenseCategoryRequest(),
        )
        assertNull(vm.addExpenseCategoryRequest.value)
    }

    @Test
    fun laterAddExpenseRequestsReplaceEarlierOnes() = runTest(testDispatcher) {
        val vm = viewModel()

        vm.requestAddExpense("Food")
        vm.requestAddExpense("Utilities")

        assertEquals("Utilities", vm.consumeAddExpenseCategoryRequest())
    }

    @Test
    fun blankAddExpenseCategoryRequestsNothing() = runTest(testDispatcher) {
        val vm = viewModel()

        vm.requestAddExpense("   ")

        assertNull(vm.addExpenseCategoryRequest.value)
        assertNull(vm.consumeAddExpenseCategoryRequest())
    }

    @Test
    fun addExpenseCategoryRequestIsTrimmed() = runTest(testDispatcher) {
        val vm = viewModel()

        vm.requestAddExpense("  Food  ")

        assertEquals("Food", vm.consumeAddExpenseCategoryRequest())
    }

    // --- group by category preference ------------------------------------------------

    @Test
    fun groupByCategoryDefaultsToTrue() = runTest(testDispatcher) {
        val vm = viewModel()

        assertTrue(vm.groupByCategory.value)
    }

    @Test
    fun toggleGroupByCategoryFlipsTheValueAndPersistsIt() = runTest(testDispatcher) {
        val vm = viewModel()
        assertTrue(vm.groupByCategory.value)

        vm.toggleGroupByCategory()

        // The state should flip after the coroutine completes
        assertFalse(vm.groupByCategory.value)
    }

    private fun transactionItem() = TransactionListItem(
        id = 1L,
        dateEpochDay = YearMonth.of(2020, 1).atDay(5).toEpochDay(),
        categoryId = 1L,
        categoryName = "Food",
        amountCents = 1_250L,
        type = "EXPENSE",
        description = "Groceries",
        account = "Cash",
        currency = "EUR",
    )

    private class FakeDriveBackup : DriveBackup {
        var nextResult: DriveBackupResult = DriveBackupResult.SignInCancelled
        var throwOnBackup: Throwable? = null
        var onBackup: (suspend () -> Unit)? = null
        var backupCalls = 0
        var resolvedWithNull = false
        val accountFlow = MutableStateFlow<String?>(null)
        override val signedInAccount: Flow<String?> = accountFlow
        override val pendingConsent = MutableStateFlow<IntentSenderRequest?>(null)

        override suspend fun backup(): DriveBackupResult {
            backupCalls += 1
            onBackup?.let { action ->
                onBackup = null
                action()
            }
            throwOnBackup?.let { throw it }
            return nextResult
        }

        override fun resolveConsent(data: Intent?) {
            resolvedWithNull = data == null
        }
    }

    private class FakeBudgetRepository : BudgetRepository {
        val categoryNamesFlow = MutableStateFlow<List<String>>(emptyList())
        val categoriesFlow = MutableStateFlow<List<CategoryItem>>(emptyList())
        private val transactionsFlows = mutableMapOf<YearMonth, MutableStateFlow<List<TransactionListItem>>>()
        private val slicesFlows = mutableMapOf<YearMonth, MutableStateFlow<List<ExpenseSlice>>>()

        val requestedTransactionMonths = mutableListOf<YearMonth>()
        val savedDrafts = mutableListOf<Pair<Long?, TransactionDraft>>()
        val deletedIds = mutableListOf<Long>()
        data class SavedCategory(val displayName: String, val iconName: String, val colorArgb: Int, val type: TransactionType)
        val savedCategories = mutableListOf<SavedCategory>()
        data class CategoryUpdate(val categoryId: Long, val displayName: String, val iconName: String, val colorArgb: Int)
        val updatedCategories = mutableListOf<CategoryUpdate>()
        val deletedCategoryIds = mutableListOf<Long>()
        val importedContent = mutableListOf<ByteArray>()

        var saveTransactionResult: Boolean? = null
        var saveTransactionError: Throwable? = null
        var saveCategoryResult: Boolean? = null
        var saveCategoryError: Throwable? = null
        var updateCategoryResult: Boolean? = null
        var updateCategoryError: Throwable? = null
        var deleteCategoryResult: Boolean? = null
        var deleteCategoryError: Throwable? = null
        var csvImportResult: CsvImportResult? = null
        var csvImportError: Throwable? = null
        var exportedCsv: ByteArray? = null
        var exportCsvError: Throwable? = null


        fun transactionsFlow(month: YearMonth) = transactionsFlows.getOrPut(month) { MutableStateFlow(emptyList()) }

        fun slicesFlow(month: YearMonth) = slicesFlows.getOrPut(month) { MutableStateFlow(emptyList()) }

        override fun observeCategoryNames(): Flow<List<String>> = categoryNamesFlow

        override fun observeCategories(): Flow<List<CategoryItem>> = categoriesFlow

        override fun observeMonthTransactions(month: YearMonth): Flow<List<TransactionListItem>> {
            requestedTransactionMonths += month
            return transactionsFlow(month)
        }

        override fun observeMonthExpenseSlices(month: YearMonth): Flow<List<ExpenseSlice>> = slicesFlow(month)

        override suspend fun saveCategory(displayName: String, iconName: String, colorArgb: Int, type: TransactionType): Boolean {
            saveCategoryError?.let { throw it }
            savedCategories += SavedCategory(displayName, iconName, colorArgb, type)
            return saveCategoryResult ?: true
        }

        override suspend fun updateCategory(categoryId: Long, displayName: String, iconName: String, colorArgb: Int): Boolean {
            updateCategoryError?.let { throw it }
            updatedCategories += CategoryUpdate(categoryId, displayName, iconName, colorArgb)
            return updateCategoryResult ?: true
        }

        override suspend fun deleteCategory(categoryId: Long): Boolean {
            deleteCategoryError?.let { throw it }
            deletedCategoryIds += categoryId
            return deleteCategoryResult ?: true
        }

        override suspend fun saveTransaction(transactionId: Long?, draft: TransactionDraft): Boolean {
            saveTransactionError?.let { throw it }
            savedDrafts += transactionId to draft
            return saveTransactionResult ?: true
        }

        override suspend fun deleteTransaction(transactionId: Long) {
            deletedIds += transactionId
        }

        override suspend fun importCsv(inputStream: InputStream): CsvImportResult {
            inputStream.use { stream ->
                val buffer = ByteArrayOutputStream()
                stream.copyTo(buffer)
                importedContent += buffer.toByteArray()
            }
            csvImportError?.let { throw it }
            return csvImportResult ?: CsvImportResult(0, 0, 0, 0)
        }

        override suspend fun exportCsv(): ByteArray {
            exportCsvError?.let { throw it }
            return exportedCsv ?: MonefyCsvExporter().export(emptyList())
        }
    }
}
