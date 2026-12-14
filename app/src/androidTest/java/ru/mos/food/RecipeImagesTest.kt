package ru.mos.food

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RecipeImagesTest {
    private val dir = File(
        InstrumentationRegistry.getInstrumentation().targetContext.cacheDir,
        "image-test-${System.nanoTime()}"
    )
    private val bytes = ByteArrayOutputStream().apply {
        val image = Bitmap.createBitmap(1000, 1000, Bitmap.Config.ARGB_8888)
        image.eraseColor(Color.BLUE)
        image.compress(Bitmap.CompressFormat.PNG, 100, this)
        image.recycle()
    }.toByteArray()

    @After fun cleanup() { dir.deleteRecursively() }

    @Test fun coalescesRequestsAndKeepsOriginalForDetail() = runBlocking {
        val count = AtomicInteger()
        val images = RecipeImages(dir) { count.incrementAndGet(); bytes }
        val cards = List(4) { async { images.load("a", 480)!! } }.awaitAll()
        assertTrue(cards.all { it === cards.first() })
        assertEquals(500, cards.first().width)
        val large = images.load("a", 964)!!
        assertEquals(1000, large.width)
        assertEquals(578, large.height)
        assertEquals(1, count.get())
    }

    @Test fun canReopenOffline() = runBlocking {
        RecipeImages(dir) { bytes }.load("a", 480)
        val offline = RecipeImages(dir) { throw IOException() }
        assertEquals(Color.BLUE, offline.load("a", 964)!!.getPixel(0, 0))
        assertNull(offline.load("missing", 480))
    }

    @Test fun corruptFileIsReplaced() = runBlocking {
        RecipeImages(dir) { bytes }.load("a", 480)
        val file = dir.listFiles()!!.single()
        file.writeText("broken")
        assertNotNull(RecipeImages(dir) { bytes }.load("a", 480))
        assertArrayEquals(bytes, file.readBytes())
    }

    @Test fun staleFileIsRefetched() = runBlocking {
        RecipeImages(dir) { bytes }.load("a", 480)
        assertTrue(dir.listFiles()!!.single().setLastModified(1000))
        val count = AtomicInteger()
        RecipeImages(dir) { count.incrementAndGet(); bytes }.load("a", 480)
        assertEquals(1, count.get())
    }

    @Test fun enforcesDiskBudget() = runBlocking {
        val images = RecipeImages(dir, bytes.size.toLong()) { bytes }
        images.load("a", 480)
        images.load("b", 480)
        assertEquals(1, dir.listFiles()!!.size)
    }
}
