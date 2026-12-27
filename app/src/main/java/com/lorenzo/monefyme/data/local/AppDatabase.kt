package com.lorenzo.monefyme.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.lorenzo.monefyme.data.local.dao.CategoryDao
import com.lorenzo.monefyme.data.local.dao.TransactionDao
import com.lorenzo.monefyme.data.local.entity.CategoryEntity
import com.lorenzo.monefyme.data.local.entity.TransactionEntity
import com.lorenzo.monefyme.domain.TransactionType

/**
 * A category seeded into a freshly created database. [type] decides which category picker
 * (expense or income) the category shows up in.
 */
data class SeedCategory(
    val normalizedName: String,
    val displayName: String,
    val type: TransactionType = TransactionType.EXPENSE,
)

@Database(
    entities = [CategoryEntity::class, TransactionEntity::class],
    version = 3,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun categoryDao(): CategoryDao
    abstract fun transactionDao(): TransactionDao

    companion object {
        private const val DB_NAME = "monefyme.db"
        @Volatile
        private var instance: AppDatabase? = null

        internal val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE categories ADD COLUMN iconName TEXT")
                database.execSQL("ALTER TABLE categories ADD COLUMN colorArgb INTEGER")
            }
        }

        /**
         * v2 -> v3: makes categories type-aware.
         *
         * 1. Adds a NOT NULL `type` column ("EXPENSE"/"INCOME"); existing rows are backfilled
         *    as EXPENSE by the column default.
         * 2. Moves uniqueness from `normalizedName` alone to the composite `(normalizedName,
         *    type)`, so the same display name may exist once per type.
         * 3. Seeds the three income categories ([INCOME_SEED_CATEGORIES]) with a null
         *    iconName/colorArgb so the UI resolves their appearance from DefaultCategories,
         *    like every other seeded category.
         * 4. Defensively remaps INCOME transactions whose categoryId points at an EXPENSE-typed
         *    category to the `Deposits` income category. On well-formed data no income
         *    transaction references an expense category, so this is a no-op; it only exists so
         *    the income picker never shows an expense category.
         */
        internal val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE categories ADD COLUMN type TEXT NOT NULL DEFAULT 'EXPENSE'")
                database.execSQL("DROP INDEX index_categories_normalizedName")
                database.execSQL(
                    "CREATE UNIQUE INDEX index_categories_normalizedName_type ON categories (normalizedName, type)",
                )
                INCOME_SEED_CATEGORIES.forEach { (normalizedName, displayName) ->
                    database.execSQL(
                        "INSERT OR IGNORE INTO categories (normalizedName, displayName, type) VALUES (?, ?, 'INCOME')",
                        arrayOf(normalizedName, displayName),
                    )
                }
                database.execSQL(
                    """
                    UPDATE transactions
                    SET categoryId = (
                        SELECT id FROM categories WHERE normalizedName = 'deposits' AND type = 'INCOME'
                    )
                    WHERE type = 'INCOME'
                      AND categoryId IN (SELECT id FROM categories WHERE type = 'EXPENSE')
                    """.trimIndent(),
                )
            }
        }

        /**
         * The income categories [MIGRATION_2_3] seeds for existing installs. This mirrors the
         * INCOME entries of `DefaultCategories` as of schema v3; a migration is a historical
         * snapshot, so later default changes ship through SeedCallback (fresh installs) or a
         * future migration instead.
         */
        private val INCOME_SEED_CATEGORIES: List<Pair<String, String>> = listOf(
            "deposits" to "Deposits",
            "salary" to "Salary",
            "savings" to "Savings",
        )

        fun getInstance(
            context: Context,
            seedCategories: List<SeedCategory> = emptyList(),
        ): AppDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    DB_NAME,
                ).addMigrations(MIGRATION_1_2, MIGRATION_2_3).addCallback(SeedCallback(seedCategories)).build().also { instance = it }
            }
        }
    }
}

/**
 * Seeds a freshly created database with the default categories ([SeedCategory] list built by
 * `MonefyMeApp` from `DefaultCategories`), each with its type. Existing installs get the income
 * seeds through [AppDatabase.MIGRATION_2_3] instead.
 */
internal class SeedCallback(
    private val categories: List<SeedCategory>,
) : RoomDatabase.Callback() {
    override fun onCreate(db: SupportSQLiteDatabase) {
        super.onCreate(db)
        categories.forEach { category ->
            db.execSQL(
                "INSERT OR IGNORE INTO categories (normalizedName, displayName, type) VALUES (?, ?, ?)",
                arrayOf(category.normalizedName, category.displayName, category.type.name),
            )
        }
    }
}
