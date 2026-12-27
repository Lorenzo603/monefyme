package com.lorenzo.monefyme.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.lorenzo.monefyme.domain.TransactionType
import com.lorenzo.monefyme.ui.category.DefaultCategories
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Fresh-install seeding test: a database created through [AppDatabase.SeedCallback] (the same
 * callback [AppDatabase.getInstance] registers) must contain every default category with its
 * type — the 17 expense defaults plus the three income categories (Deposits, Salary, Savings).
 *
 * Requires a device/emulator: run with ./gradlew connectedDebugAndroidTest.
 */
@RunWith(AndroidJUnit4::class)
class AppDatabaseSeedTest {
    private lateinit var context: Context
    private lateinit var dbName: String

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        dbName = "seed-test-${System.nanoTime()}.db"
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

    @Test
    fun freshInstallSeedsEveryDefaultCategoryWithItsType() = runBlocking {
        // Exactly what MonefyMeApp hands to AppDatabase.getInstance.
        val seedCategories = DefaultCategories.all.map { SeedCategory(it.normalizedName, it.displayName, it.type) }

        val database = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addCallback(SeedCallback(seedCategories))
            .build()

        val categories = database.categoryDao().observeAll().first()

        assertEquals(DefaultCategories.all.size, categories.size)
        // The three income categories are seeded as INCOME …
        val income = categories.filter { it.type == TransactionType.INCOME.name }
        assertEquals(
            setOf("Deposits", "Salary", "Savings"),
            income.map { it.displayName }.toSet(),
        )
        // … and everything else as EXPENSE.
        assertEquals(categories.size - income.size, categories.count { it.type == TransactionType.EXPENSE.name })
        // Seeded categories carry no stored appearance: the UI resolves icon/color from
        // DefaultCategories.
        categories.forEach { seeded ->
            assertNull(seeded.iconName)
            assertNull(seeded.colorArgb)
        }

        database.close()
    }
}
