package ru.mos.food

import android.database.sqlite.SQLiteConstraintException
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RecipeDaoTest {
    private lateinit var db: RecipeIssueDatabase
    private lateinit var issues: RecipeIssueDao
    private lateinit var catalog: CatalogDao
    private val first = CatalogEntry(7, 0, """{"name":"А"}""")
    private val second = CatalogEntry(3, 1, """{"name":"Б"}""")

    @Before fun openDatabase() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        db = Room.inMemoryDatabaseBuilder(context, RecipeIssueDatabase::class.java).build()
        issues = db.issues()
        catalog = db.catalog()
    }

    @After fun closeDatabase() = db.close()

    @Test fun markCreatesIssueWithoutPhoto() = runBlocking {
        issues.mark(RecipeIssue(7))
        assertEquals(listOf(RecipeIssue(7, null)), issues.observeIssues().first())
    }

    @Test fun attachUpdatesMarkedRecipe() = runBlocking {
        issues.mark(RecipeIssue(7))
        assertEquals(1, issues.attach(7, "a.img"))
        assertEquals("a.img", issues.photoPath(7))
    }

    @Test fun attachingToUnknownRecipeCreatesNothing() = runBlocking {
        assertEquals(0, issues.attach(99, "a.img"))
        assertTrue(issues.observeIssues().first().isEmpty())
    }

    @Test fun repeatedMarkPreservesPhoto() = runBlocking {
        issues.mark(RecipeIssue(7, "a.img"))
        issues.mark(RecipeIssue(7))
        assertEquals(listOf(RecipeIssue(7, "a.img")), issues.observeIssues().first())
    }

    @Test fun replacingPhotoChangesOnlySelectedRecipe() = runBlocking {
        issues.mark(RecipeIssue(7, "a.img"))
        issues.mark(RecipeIssue(3, "b.img"))
        issues.attach(7, "new.img")
        assertEquals("new.img", issues.photoPath(7))
        assertEquals("b.img", issues.photoPath(3))
    }

    @Test fun unmarkRemovesOnlySelectedIssue() = runBlocking {
        issues.mark(RecipeIssue(7, "a.img"))
        issues.mark(RecipeIssue(3))
        issues.unmark(7)
        assertEquals(listOf(RecipeIssue(3)), issues.observeIssues().first())
    }

    @Test fun findReturnsStoredEntry() = runBlocking {
        catalog.insert(listOf(first))
        assertEquals(first, catalog.find(7))
    }

    @Test fun unknownCatalogIdReturnsNull() = runBlocking {
        catalog.insert(listOf(first))
        assertNull(catalog.find(99))
    }

    @Test fun observedCatalogUsesServerOrder() = runBlocking {
        catalog.insert(listOf(second, first))
        assertEquals(listOf(first, second), catalog.observe().first())
    }

    @Test fun replaceRemovesStaleRowsAndUpdatesExistingRow() = runBlocking {
        catalog.insert(listOf(first, second))
        val updated = first.copy(json = """{"name":"В"}""")
        catalog.replace(listOf(updated))
        assertEquals(listOf(updated), catalog.observe().first())
    }

    @Test fun emptyCatalogPreservesLocalIssue() = runBlocking {
        catalog.insert(listOf(first))
        issues.mark(RecipeIssue(7, "a.img"))
        catalog.replace(emptyList())
        assertTrue(catalog.observe().first().isEmpty())
        assertEquals("a.img", issues.photoPath(7))
    }

    @Test fun duplicateIdIsRejectedBeforeWriting() = runBlocking {
        catalog.insert(listOf(first))
        try {
            catalog.replace(listOf(second, second.copy(position = 2)))
            fail("Ожидался отказ из-за повторяющегося идентификатора")
        } catch (_: IllegalArgumentException) {
            assertEquals(listOf(first), catalog.observe().first())
        }
    }

    private fun forbid(operation: String) {
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER forbid_$operation BEFORE $operation ON catalog_recipes " +
                "BEGIN SELECT RAISE(ABORT, 'unexpected $operation'); END"
        )
    }

    @Test fun identicalSnapshotPerformsNoWrites() = runBlocking {
        val rows = List(50) { first.copy(id = it + 1, position = it) }
        assertEquals(CatalogChanges(50, 0, 0), catalog.replace(rows))
        listOf("INSERT", "UPDATE", "DELETE").forEach(::forbid)
        assertEquals(CatalogChanges(0, 0, 0), catalog.replace(rows))
        assertEquals(rows, catalog.observe().first())
    }

    @Test fun mixedChangesPreserveLocalDataAndUnmodifiedRows() = runBlocking {
        val third = first.copy(id = 9, position = 2)
        catalog.insert(listOf(first, second, third))
        issues.mark(RecipeIssue(first.id, "first.img"))
        issues.mark(RecipeIssue(second.id, "second.img"))
        val next = listOf(first.copy(json = """{"name":"В"}"""), second.copy(id = 12), third)
        assertEquals(CatalogChanges(1, 1, 1), catalog.replace(next))
        assertEquals(next, catalog.observe().first())
        assertNull(catalog.find(second.id))
        assertEquals("first.img", issues.photoPath(first.id))
        assertEquals("second.img", issues.photoPath(second.id))
    }

    @Test fun reorderUpdatesOnlyMovedRows() = runBlocking {
        catalog.insert(listOf(first, second))
        val next = listOf(second.copy(position = 0), first.copy(position = 1))
        assertEquals(CatalogChanges(0, 2, 0), catalog.replace(next))
        assertEquals(next, catalog.observe().first())
    }

    @Test fun emptySnapshotDeletesOnce() = runBlocking {
        catalog.insert(listOf(first, second))
        assertEquals(CatalogChanges(0, 0, 2), catalog.replace(emptyList()))
        assertEquals(CatalogChanges(0, 0, 0), catalog.replace(emptyList()))
    }

    @Test fun failedInsertRollsBackEarlierDeleteAndUpdate() = runBlocking {
        val original = listOf(first, second)
        catalog.insert(original)
        forbid("INSERT")
        try {
            catalog.replace(listOf(first.copy(json = "{}"), second.copy(id = 99)))
            fail("Ожидалась ошибка вставки")
        } catch (_: SQLiteConstraintException) {
            assertEquals(original, catalog.observe().first())
        }
    }
}
