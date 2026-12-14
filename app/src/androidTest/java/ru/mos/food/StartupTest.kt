package ru.mos.food

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.WorkManager
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StartupTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val root = File(context.cacheDir, "diary-test-${System.nanoTime()}").apply { mkdirs() }
    private val app = object : Application() {
        init { attachBaseContext(context) }
        override fun getDatabasePath(name: String): File = File(root, name)
    }
    private val store = DiaryStore(app)

    @After fun cleanup() { root.deleteRecursively() }

    @Test fun noDatabaseBeforeFirstRequest() = runBlocking {
        assertFalse(app.getDatabasePath("diary.db").exists())
        assertTrue(store.access { favorites() }.isEmpty())
        assertTrue(app.getDatabasePath("diary.db").exists())
    }

    @Test fun accessRunsOffMainAndClosesHelper() = runBlocking {
        val database = store.access {
            assertNotSame(Looper.getMainLooper().thread, Thread.currentThread())
            readableDatabase
        }
        assertFalse(database.isOpen)
    }

    @Test fun concurrentTogglesAreSerialized() = runBlocking {
        List(5) { async { store.toggle(1) } }.awaitAll()
        assertEquals(setOf(1), DiaryStore(app).access { favorites() })
        assertTrue(store.toggle(1).isEmpty())
    }

    @Test fun entriesRemainSeparatedByDateAfterReopening() = runBlocking {
        val breakfast = Entry(1, 2, "Завтрак")
        store.access { add("2026-12-14", breakfast) }
        val reopened = DiaryStore(app)
        assertEquals(listOf(breakfast), reopened.access { entries("2026-12-14") })
        assertTrue(reopened.access { entries("2026-12-15") }.isEmpty())
    }

    @Test fun recreationKeepsOnePeriodicRequest() {
        val wm = WorkManager.getInstance(context)
        fun active() = wm.getWorkInfosForUniqueWork("catalog-sync")
            .get(5, TimeUnit.SECONDS).filterNot { it.state.isFinished }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
            while (active().isEmpty() && System.nanoTime() < deadline) Thread.sleep(100)
            val id = active().single().id
            scenario.recreate()
            assertEquals(id, active().single().id)
        }
    }
}
