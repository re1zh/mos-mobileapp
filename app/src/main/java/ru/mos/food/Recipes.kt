package ru.mos.food

import kotlin.math.roundToInt

// Values per 100 g, in the order kcal, protein, fat, carbohydrate.
data class Nutrition(val kcal: Double, val protein: Double, val fat: Double, val carbs: Double) {
    operator fun times(n: Double) = Nutrition(kcal*n, protein*n, fat*n, carbs*n)
    operator fun plus(v: Nutrition) = Nutrition(kcal+v.kcal, protein+v.protein, fat+v.fat, carbs+v.carbs)
    fun summary() = "${kcal.roundToInt()} ккал   ·   Б ${protein.roundToInt()}   Ж ${fat.roundToInt()}   У ${carbs.roundToInt()} г"
    companion object { val zero = Nutrition(0.0, 0.0, 0.0, 0.0) }
}

data class Ingredient(val name: String, val grams: Int, val per100: Nutrition)
data class Recipe(val id: Int, val title: String, val category: String, val minutes: Int,
                  val description: String, val image: Int,
                  val ingredients: List<Ingredient>, val steps: List<String>,
                  val stepTitles: List<String> = emptyList(),
                  val stepIngredients: List<List<Int>> = emptyList(),
                  val defaultPortions: Int = 1) {
    val portion = ingredients.fold(Nutrition.zero) { sum, i -> sum + i.per100 * (i.grams / 100.0) }
}

private val egg = Ingredient("Яйцо", 100, Nutrition(143.0, 12.6, 9.5, 0.7))
private val tomato = Ingredient("Помидор", 100, Nutrition(18.0, 0.9, 0.2, 3.9))
private val milk = Ingredient("Молоко", 150, Nutrition(52.0, 2.8, 2.5, 4.7))
private val oats = Ingredient("Овсяные хлопья", 45, Nutrition(370.0, 13.0, 7.0, 62.0))
private val apple = Ingredient("Яблоко", 80, Nutrition(52.0, 0.3, 0.2, 14.0))
private val cheese = Ingredient("Фета", 45, Nutrition(265.0, 14.0, 21.0, 4.0))
private val cucumber = Ingredient("Огурец", 100, Nutrition(15.0, 0.7, 0.1, 3.6))
val featuredRecipe = Recipe(
    5, "Паста с томатами", "Ужин", 25, "Со свежим базиликом", R.drawable.pasta,
    listOf(
        Ingredient("Спагетти", 90, Nutrition(350.0, 12.0, 1.5, 72.0)),
        tomato.copy(name = "Томаты черри", grams = 125),
        Ingredient("Оливковое масло", 7, Nutrition(884.0, 0.0, 100.0, 0.0)),
        Ingredient("Свежий базилик", 2, Nutrition(23.0, 3.2, 0.6, 2.7))
    ),
    listOf(
        "Промойте черри и базилик. Разрежьте помидоры пополам, крупные — на четвертинки.",
        "Опустите спагетти в кипящую подсоленную воду. Готовьте по инструкции на упаковке. Оставьте полстакана воды перед тем, как слить пасту.",
        "Прогрейте томаты с маслом на сковороде 5 минут. Добавьте пасту и немного воды от варки. Перемешайте и подавайте с базиликом."
    ),
    stepTitles = listOf("Подготовьте томаты", "Сварите спагетти", "Соедините с соусом"),
    stepIngredients = listOf(listOf(1), listOf(0), listOf(2, 3)),
    defaultPortions = 2
)

val recipes = listOf(
    featuredRecipe,
    Recipe(1, "Овсянка с яблоком", "Завтрак", 12,
        "Молочная овсяная каша с кусочками свежего яблока.", R.drawable.oatmeal, listOf(oats, milk, apple),
        listOf("Нагрейте молоко, всыпьте хлопья и варите до мягкости.", "Нарежьте яблоко и добавьте в кашу.")),
    Recipe(2, "Омлет с томатами", "Завтрак", 15,
        "Мягкий омлет на молоке с тёплыми томатами.", R.drawable.omelet, listOf(egg, tomato, milk.copy(grams=30)),
        listOf("Нарежьте помидор и прогрейте на антипригарной сковороде.", "Взбейте яйца с молоком, залейте томаты и готовьте под крышкой до готовности.")),
    Recipe(3, "Салат с фетой", "Салаты", 8,
        "Свежие овощи с солоноватой фетой.", R.drawable.feta, listOf(tomato, cucumber, cheese),
        listOf("Нарежьте овощи крупными кусочками.", "Добавьте раскрошенную фету и перемешайте.")),
    Recipe(4, "Яблочный салат с огурцом", "Салаты", 5,
        "Хрустящие ломтики яблока и огурца для лёгкого перекуса.", R.drawable.apple_salad, listOf(apple, cucumber),
        listOf("Тонко нарежьте яблоко и огурец.", "Перемешайте и сразу подавайте."))
)
