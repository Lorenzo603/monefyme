package com.lorenzo.monefyme.data.local

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.lorenzo.monefyme.data.local.entity.CategoryEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Migration tests for [AppDatabase.MIGRATION_2_3]: builds older-version database files by hand
 * (the schema and the data an install of that version would have), opens them with the current
 * version-3 schema plus the registered migrations, and checks every data transformation the
 * migration promises:
 *
 * 1. existing rows are backfilled as EXPENSE,
 * 2. the three income seed categories exist as INCOME (with null appearance, like the other
 *    seeded categories),
 * 3. INCOME transactions pointing at an EXPENSE-typed category are remapped to `Deposits`
 *    (a no-op when no income transaction references an expense category),
 * 4. uniqueness becomes the composite (normalizedName, type).
 *
 * Requires a device/emulator: run with ./gradlew connectedDebugAndroidTest.
 */
@RunWith(AndroidJUnit4::class)
class AppDatabaseMigrationTest {
    private lateinit var context: Context
    private lateinit var dbName: String

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        dbName = "migration-test-${System.nanoTime()}.db"
        deleteDatabaseFiles()
    }

    @After
    fun tearDown() {
        deleteDatabaseFiles()
    }

    private fun deleteDatabaseFiles() {
        context.getDatabasePath(dbName).delete()
        context.getDatabasePath("$dbName-journal").delete()
        context.getDatabasePath("$dbName-wal").delete()
        context.getDatabasePath("$dbName-shm").delete()
    }

    /**
     * Creates a database file with the version-2 schema (as Room generated it back then) and
     * representative v2 data: two expense categories, one EXPENSE and one INCOME transaction,
     * the income one pointing at an expense category (v2 had no category types). The schema
     * version lives in the SQLite file header's user version, which is what the framework
     * SQLiteOpenHelper compares against the current version to pick onUpgrade.
     */
    private fun createVersion2Database(withIncomeTransaction: Boolean = true) {
        val file = context.getDatabasePath(dbName)
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `categories` " +
                    "(`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `normalizedName` TEXT NOT NULL, " +
                    "`displayName` TEXT NOT NULL, `iconName` TEXT, `colorArgb` INTEGER)",
            )
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_categories_normalizedName` " +
                    "ON `categories` (`normalizedName`)",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `transactions` " +
                    "(`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `dateEpochDay` INTEGER NOT NULL, " +
                    "`categoryId` INTEGER NOT NULL, `amountCents` INTEGER NOT NULL, `type` TEXT NOT NULL, " +
                    "`description` TEXT NOT NULL, `account` TEXT NOT NULL, `currency` TEXT NOT NULL, " +
                    "FOREIGN KEY(`categoryId`) REFERENCES `categories`(`id`) ON UPDATE CASCADE ON DELETE RESTRICT )",
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_categoryId` ON `transactions` (`categoryId`)")
            db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY, identity_hash TEXT)")
            // The identity hash the version-2 schema produced.
            db.execSQL(
                "INSERT OR REPLACE INTO room_master_table (id, identity_hash) VALUES(42, 'e41de7ec5427b31cf9d8bef28ba7e73d')",
            )

            db.execSQL("INSERT INTO categories (id, normalizedName, displayName) VALUES (1, 'food', 'Food')")
            db.execSQL("INSERT INTO categories (id, normalizedName, displayName) VALUES (2, 'transport', 'Transport')")
            db.execSQL(
                "INSERT INTO transactions (id, dateEpochDay, categoryId, amountCents, type, description, account, currency) " +
                    "VALUES (1, 19723, 1, 1250, 'EXPENSE', 'lunch', 'Cash', 'EUR')",
            )
            if (withIncomeTransaction) {
                db.execSQL(
                    "INSERT INTO transactions (id, dateEpochDay, categoryId, amountCents, type, description, account, currency) " +
                        "VALUES (2, 19724, 2, 250000, 'INCOME', 'salary', 'Bank', 'EUR')",
                )
            }
            db.version = 2
        }
    }

    /** Creates a database file with the version-1 schema (no iconName/colorArgb yet). */
    private fun createVersion1Database() {
        val file = context.getDatabasePath(dbName)
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `categories` " +
                    "(`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `normalizedName` TEXT NOT NULL, " +
                    "`displayName` TEXT NOT NULL)",
            )
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_categories_normalizedName` " +
                    "ON `categories` (`normalizedName`)",
            )
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS `transactions` " +
                    "(`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `dateEpochDay` INTEGER NOT NULL, " +
                    "`categoryId` INTEGER NOT NULL, `amountCents` INTEGER NOT NULL, `type` TEXT NOT NULL, " +
                    "`description` TEXT NOT NULL, `account` TEXT NOT NULL, `currency` TEXT NOT NULL, " +
                    "FOREIGN KEY(`categoryId`) REFERENCES `categories`(`id`) ON UPDATE CASCADE ON DELETE RESTRICT )",
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_categoryId` ON `transactions` (`categoryId`)")
            db.execSQL("INSERT INTO categories (id, normalizedName, displayName) VALUES (1, 'food', 'Food')")
            db.execSQL(
                "INSERT INTO transactions (id, dateEpochDay, categoryId, amountCents, type, description, account, currency) " +
                    "VALUES (1, 19723, 1, 1250, 'EXPENSE', 'lunch', 'Cash', 'EUR')",
            )
            db.version = 1
        }
    }

    private fun openWithMigrations(vararg migrations: Migration): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(*migrations)
            .build()

    @Test
    fun migration2To3BackfillsTypesSeedsIncomeCategoriesAndRemapsIncomeTransactions() = runBlocking {
        createVersion2Database()

        val database = openWithMigrations(AppDatabase.MIGRATION_2_3)
        val categoryDao = database.categoryDao()
        val transactionDao = database.transactionDao()

        // 1. Every pre-existing row is backfilled as EXPENSE.
        assertEquals("EXPENSE", categoryDao.findById(1L)!!.type)
        assertEquals("EXPENSE", categoryDao.findById(2L)!!.type)

        // 2. The three income seed categories exist as INCOME, appearance resolved by the UI.
        val incomeCategories = categoryDao.observeAll().first()
            .filter { it.type == "INCOME" }
            .associateBy { it.displayName }
        assertEquals(setOf("Deposits", "Salary", "Savings"), incomeCategories.keys)
        incomeCategories.values.forEach { seeded ->
            assertNull(seeded.iconName)
            assertNull(seeded.colorArgb)
        }

        // 3. The INCOME transaction that pointed at an expense category now points at Deposits.
        val depositsId = incomeCategories.getValue("Deposits").id
        val incomeTransaction = transactionDao.findById(2L)!!
        assertEquals("INCOME", incomeTransaction.type)
        assertEquals(depositsId, incomeTransaction.categoryId)

        // 4. The EXPENSE transaction is untouched.
        val expenseTransaction = transactionDao.findById(1L)!!
        assertEquals("EXPENSE", expenseTransaction.type)
        assertEquals(1L, expenseTransaction.categoryId)

        // 5. Uniqueness is the composite (normalizedName, type): the same name may exist once
        //    per type, but not twice within one type.
        val incomeFoodId = categoryDao.insert(
            CategoryEntity(normalizedName = "food", displayName = "Food", type = "INCOME"),
        )
        assertNotEquals(-1L, incomeFoodId)
        assertNotNull(categoryDao.findByNormalizedNameAndType("food", "INCOME"))
        assertEquals(
            -1L,
            categoryDao.insert(CategoryEntity(normalizedName = "food", displayName = "Food", type = "EXPENSE")),
        )

        database.close()
    }

    @Test
    fun migration2To3RemapIsANoOpWhenNoIncomeTransactionReferencesAnExpenseCategory() = runBlocking {
        // Well-formed v2 data without income transactions: the defensive remap finds nothing.
        createVersion2Database(withIncomeTransaction = false)

        val database = openWithMigrations(AppDatabase.MIGRATION_2_3)

        val expenseTransaction = database.transactionDao().findById(1L)!!
        assertEquals("EXPENSE", expenseTransaction.type)
        assertEquals(1L, expenseTransaction.categoryId)
        assertEquals(1, database.transactionDao().count())
        // The income seeds are still inserted.
        assertEquals(3, database.categoryDao().observeAll().first().count { it.type == "INCOME" })

        database.close()
    }

    @Test
    fun migrationChain1To2To3LeavesTheDatabaseConsistent() = runBlocking {
        createVersion1Database()

        val database = openWithMigrations(AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3)
        val categoryDao = database.categoryDao()

        // MIGRATION_1_2 added the appearance columns, MIGRATION_2_3 the type column.
        val food = categoryDao.findById(1L)!!
        assertEquals("EXPENSE", food.type)
        assertNull(food.iconName)
        assertNull(food.colorArgb)
        assertEquals(3, categoryDao.observeAll().first().count { it.type == "INCOME" })

        database.close()
    }
}
