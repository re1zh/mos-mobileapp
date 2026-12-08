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

    @Test fun duplicateIdRollsBackEntireReplacement() = runBlocking {
        catalog.insert(listOf(first))
        try {
            catalog.replace(listOf(second, second.copy(position = 2)))
            fail("Ожидался конфликт первичного ключа")
        } catch (_: SQLiteConstraintException) {
            assertEquals(listOf(first), catalog.observe().first())
        }
    }
}
