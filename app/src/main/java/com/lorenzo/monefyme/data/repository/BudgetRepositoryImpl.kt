package com.lorenzo.monefyme.data.repository

import android.database.SQLException
import com.lorenzo.monefyme.data.importer.MonefyCsvExporter
import com.lorenzo.monefyme.data.importer.MonefyCsvParser
import com.lorenzo.monefyme.data.local.dao.CategoryDao
import com.lorenzo.monefyme.data.local.dao.TransactionDao
import com.lorenzo.monefyme.data.local.entity.CategoryEntity
import com.lorenzo.monefyme.data.local.entity.TransactionEntity
import com.lorenzo.monefyme.data.model.CategoryItem
import com.lorenzo.monefyme.data.model.ExpenseSlice
import com.lorenzo.monefyme.data.model.TransactionListItem
import com.lorenzo.monefyme.domain.CsvImportResult
import com.lorenzo.monefyme.domain.TransactionDraft
import com.lorenzo.monefyme.domain.TransactionType
import java.io.InputStream
import java.math.RoundingMode
import java.time.YearMonth
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

class BudgetRepositoryImpl(
    private val categoryDao: CategoryDao,
    private val transactionDao: TransactionDao,
    private val csvParser: MonefyCsvParser = MonefyCsvParser(),
    private val csvExporter: MonefyCsvExporter = MonefyCsvExporter(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : BudgetRepository {

    override fun observeCategoryNames(): Flow<List<String>> {
        return categoryDao.observeAll().map { categories ->
            categories.map { it.displayName }
        }
    }

    override fun observeCategories(): Flow<List<CategoryItem>> {
        return categoryDao.observeAll().map { entities ->
            entities.map { entity ->
                CategoryItem(
                    id = entity.id,
                    displayName = entity.displayName,
                    iconName = entity.iconName,
                    colorArgb = entity.colorArgb,
                    type = TransactionType.fromStorage(entity.type),
                )
            }
        }
    }

    override fun observeMonthTransactions(month: YearMonth): Flow<List<TransactionListItem>> {
        val (start, end) = month.toEpochRange()
        return transactionDao.observeByDateRange(start, end)
    }

    override fun observeMonthExpenseSlices(month: YearMonth): Flow<List<ExpenseSlice>> {
        val (start, end) = month.toEpochRange()
        return transactionDao.observeExpenseSlicesByDateRange(start, end)
    }

    override suspend fun saveCategory(displayName: String, iconName: String, colorArgb: Int, type: TransactionType): Boolean {
        return withContext(ioDispatcher) {
            val insertedId = categoryDao.insert(
                CategoryEntity(
                    normalizedName = normalizeCategoryLookupName(displayName),
                    displayName = normalizeCategoryDisplayName(displayName),
                    iconName = iconName,
                    colorArgb = colorArgb,
                    type = type.name,
                ),
            )
            insertedId != -1L
        }
    }

    override suspend fun updateCategory(categoryId: Long, displayName: String, iconName: String, colorArgb: Int): Boolean {
        return withContext(ioDispatcher) {
            val updated = categoryDao.update(
                categoryId = categoryId,
                normalizedName = normalizeCategoryLookupName(displayName),
                displayName = normalizeCategoryDisplayName(displayName),
                iconName = iconName,
                colorArgb = colorArgb,
            )
            updated > 0
        }
    }

    override suspend fun deleteCategory(categoryId: Long): Boolean {
        return withContext(ioDispatcher) {
            val deleted = categoryDao.deleteById(categoryId)
            deleted > 0
        }
    }

    override suspend fun saveTransaction(transactionId: Long?, draft: TransactionDraft): Boolean {
        if (draft.amountCents <= 0) {
            throw IllegalArgumentException("Amount must be greater than zero.")
        }
        if (draft.categoryName.isBlank()) {
            throw IllegalArgumentException("Category cannot be blank.")
        }

        return withContext(ioDispatcher) {
            val categoryId = resolveCategoryId(draft.categoryName, draft.type)
            val entity = TransactionEntity(
                id = transactionId ?: 0L,
                dateEpochDay = draft.date.toEpochDay(),
                categoryId = categoryId,
                amountCents = draft.amountCents,
                type = draft.type.name,
                description = draft.description.trim(),
                account = draft.account.trim(),
                currency = draft.currency.trim().ifBlank { "EUR" },
            )

            if (transactionId == null) {
                transactionDao.insert(entity) != -1L
            } else {
                val existing = transactionDao.findById(transactionId) ?: return@withContext false
                transactionDao.update(entity.copy(id = existing.id))
                true
            }
        }
    }

    override suspend fun deleteTransaction(transactionId: Long) {
        withContext(ioDispatcher) {
            val existing = transactionDao.findById(transactionId) ?: return@withContext
            transactionDao.delete(existing)
        }
    }

    override suspend fun importCsv(inputStream: InputStream): CsvImportResult {
        return withContext(ioDispatcher) {
            val parseResult = csvParser.parse(inputStream)
            val categoryCache = mutableMapOf<Pair<String, TransactionType>, Long>()
            var insertedRows = 0
            var duplicateRows = 0
            var invalidRows = parseResult.invalidRows

            parseResult.rows.forEach { row ->
                val sign = row.amount.signum()
                if (sign == 0) {
                    invalidRows += 1
                    return@forEach
                }

                val amountCents = runCatching {
                    row.amount
                        .abs()
                        .movePointRight(2)
                        .setScale(0, RoundingMode.HALF_UP)
                        .longValueExact()
                }.getOrElse {
                    invalidRows += 1
                    return@forEach
                }

                val transactionType = if (sign < 0) TransactionType.EXPENSE else TransactionType.INCOME
                // The type derived from the amount sign decides which category is resolved or
                // created: a positive row never reuses an EXPENSE-typed category of the name.
                val categoryId = resolveCategoryId(row.category, transactionType, categoryCache)
                val insertedId = transactionDao.insert(
                    TransactionEntity(
                        dateEpochDay = row.date.toEpochDay(),
                        categoryId = categoryId,
                        amountCents = amountCents,
                        type = transactionType.name,
                        description = row.description.trim(),
                        account = row.account.trim(),
                        currency = row.currency.trim().ifBlank { "EUR" },
                    ),
                )

                if (insertedId == -1L) {
                    duplicateRows += 1
                } else {
                    insertedRows += 1
                }
            }

            CsvImportResult(
                processedRows = parseResult.rows.size + parseResult.invalidRows,
                insertedRows = insertedRows,
                duplicateRows = duplicateRows,
                invalidRows = invalidRows,
            )
        }
    }

    override suspend fun exportCsv(): ByteArray {
        return withContext(ioDispatcher) {
            csvExporter.export(transactionDao.getAllWithCategoryNames())
        }
    }

    /**
     * Resolves [rawCategoryName] to the id of the stored category with that normalized name and
     * [type], inserting the category when it does not exist yet. Uniqueness (and therefore the
     * cache key) is the pair (normalized name, type), so the same name may exist once per type.
     */
    private suspend fun resolveCategoryId(
        rawCategoryName: String,
        type: TransactionType,
        cache: MutableMap<Pair<String, TransactionType>, Long>? = null,
    ): Long {
        val displayName = normalizeCategoryDisplayName(rawCategoryName)
        val normalizedName = normalizeCategoryLookupName(displayName)
        val cacheKey = normalizedName to type

        cache?.get(cacheKey)?.let { return it }

        val existing = categoryDao.findByNormalizedNameAndType(normalizedName, type.name)
        if (existing != null) {
            cache?.set(cacheKey, existing.id)
            return existing.id
        }

        val insertedId = categoryDao.insert(
            CategoryEntity(
                normalizedName = normalizedName,
                displayName = displayName,
                type = type.name,
            ),
        )
        val resolvedId = if (insertedId == -1L) {
            categoryDao.findByNormalizedNameAndType(normalizedName, type.name)?.id
                ?: throw SQLException("Could not resolve category after insert conflict.")
        } else {
            insertedId
        }

        cache?.set(cacheKey, resolvedId)
        return resolvedId
    }

    private fun normalizeCategoryDisplayName(value: String): String {
        return value.trim().replace(Regex("\\s+"), " ")
    }

    private fun normalizeCategoryLookupName(value: String): String {
        return normalizeCategoryDisplayName(value).lowercase()
    }

    private fun YearMonth.toEpochRange(): Pair<Long, Long> {
        val start = atDay(1).toEpochDay()
        val end = atEndOfMonth().toEpochDay()
        return start to end
    }
}
