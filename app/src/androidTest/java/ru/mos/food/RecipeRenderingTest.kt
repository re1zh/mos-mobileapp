package ru.mos.food

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RecipeRenderingTest {
    private fun render(source: Bitmap): Bitmap {
        val target = Bitmap.createBitmap(120, 60, Bitmap.Config.ARGB_8888)
        Canvas(target).drawRoundRect(0f, 0f, 120f, 60f, 12f, 12f, photoPaint(source, 120f, 60f))
        return target
    }

    @Test fun widePhotoCropsBothSidesEqually() {
        val image = Bitmap.createBitmap(100, 20, Bitmap.Config.ARGB_8888)
        for (x in 0 until 100) for (y in 0 until 20) {
            image.setPixel(x, y, when (x) {
                in 30..49 -> Color.RED
                in 50..69 -> Color.BLUE
                else -> Color.GREEN
            })
        }
        val result = render(image)
        assertEquals(Color.RED, result.getPixel(2, 30))
        assertEquals(Color.BLUE, result.getPixel(117, 30))
    }

    @Test fun tallPhotoCropsTopAndBottom() {
        val image = Bitmap.createBitmap(40, 100, Bitmap.Config.ARGB_8888)
        image.eraseColor(Color.RED)
        for (y in 40..59) for (x in 0 until 40) image.setPixel(x, y, Color.BLUE)
        val result = render(image)
        assertEquals(Color.BLUE, result.getPixel(60, 2))
        assertEquals(Color.BLUE, result.getPixel(60, 57))
    }

    @Test fun roundedCornersLeaveBackgroundVisible() {
        val image = Bitmap.createBitmap(240, 120, Bitmap.Config.ARGB_8888)
        image.eraseColor(Color.BLUE)
        val result = render(image)
        for (x in listOf(0, 119)) for (y in listOf(0, 59)) {
            assertEquals(Color.TRANSPARENT, result.getPixel(x, y))
        }
        assertEquals(Color.BLUE, result.getPixel(60, 30))
    }
}
