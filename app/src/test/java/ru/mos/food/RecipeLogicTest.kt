package ru.mos.food

import java.io.IOException
import java.net.SocketTimeoutException
import org.junit.Assert.assertEquals
import org.junit.Test

class RecipeLogicTest {
    private val per100 = Nutrition(120.0, 8.0, 4.0, 12.0)

    private fun portion(vararg ingredients: Ingredient) =
        Recipe(1, "Тест", "", 0, "", 0, ingredients.toList(), emptyList()).portion

    @Test fun halfPortionScalesAllNutrients() {
        assertEquals(Nutrition(60.0, 4.0, 2.0, 6.0), per100 * 0.5)
    }

    @Test fun twoPortionsDoubleAllNutrients() {
        assertEquals(Nutrition(240.0, 16.0, 8.0, 24.0), per100 * 2.0)
    }

    @Test fun emptyRecipeHasZeroNutrition() {
        assertEquals(Nutrition.zero, portion())
    }

    @Test fun zeroWeightAddsNoNutrition() {
        assertEquals(per100, portion(Ingredient("А", 100, per100), Ingredient("Б", 0, per100)))
    }

    @Test fun portionCombinesDifferentWeightsAndIngredients() {
        val result = portion(
            Ingredient("А", 25, per100),
            Ingredient("Б", 150, Nutrition(80.0, 4.0, 2.0, 10.0))
        )
        assertEquals(Nutrition(150.0, 8.0, 4.0, 18.0), result)
    }

    @Test fun summaryRoundsAndLabelsNutrients() {
        assertEquals("101 ккал   ·   Б 3   Ж 2   У 7 г", Nutrition(100.5, 3.4, 1.6, 7.0).summary())
    }

    @Test fun timeoutShowsTimeoutMessage() {
        assertEquals("Сервер долго не отвечает.", requestError(SocketTimeoutException()))
    }

    @Test fun httpErrorIncludesStatusCode() {
        assertEquals("Ошибка сервера: HTTP 503.", requestError(HttpStatusException(503)))
    }

    @Test fun connectionErrorSuggestsCheckingInternet() {
        assertEquals("Не удалось подключиться. Проверьте интернет.", requestError(IOException("offline")))
    }

    @Test fun unexpectedErrorShowsResponseMessage() {
        assertEquals("Не удалось прочитать ответ сервера.", requestError(IllegalArgumentException()))
    }
}
