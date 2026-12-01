package ru.mos.food

import android.app.DatePickerDialog
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.format.DateTimeFormatter

class MainActivity : ComponentActivity() {
    private val db by lazy { DiaryDb(this) }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF246449),
                surface = Color(0xFFFFFBF4), background = Color(0xFFFFFBF4),
                secondaryContainer = Color(0xFFDCECD8))) { FoodApp(db) }
        }
    }
    override fun onDestroy() { db.close(); super.onDestroy() }
}

@Composable
private fun FoodApp(db: DiaryDb) {
    var page by rememberSaveable { mutableStateOf("Каталог") }
    var selected by rememberSaveable { mutableStateOf<Int?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf("Все") }
    var day by rememberSaveable { mutableStateOf(LocalDate.now().toString()) }
    var favorites by remember { mutableStateOf(db.favorites()) }
    var revision by remember { mutableIntStateOf(0) }
    val recipe = recipes.find { it.id == selected }
    BackHandler(recipe != null || page != "Каталог") {
        if (selected != null) selected = null else page = "Каталог"
    }
    Scaffold(bottomBar = {
        if (recipe == null) Row(Modifier.fillMaxWidth().navigationBarsPadding(),
            horizontalArrangement = Arrangement.SpaceEvenly) {
            for (name in listOf("Каталог", "Избранное", "Дневник")) {
                if (page == name) FilledTonalButton(onClick = {}) { Text(name) }
                else TextButton(onClick = { page = name }) { Text(name) }
            }
        }
    }) { inset ->
        Column(Modifier.fillMaxSize().padding(inset).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (recipe != null) {
                TextButton(onClick = { selected = null }) { Text("‹  Назад") }
                Detail(recipe, recipe.id in favorites, onFavorite = {
                    db.setFavorite(recipe.id, recipe.id !in favorites)
                    favorites = db.favorites()
                }, onAdd = { date, entry ->
                    db.add(date, entry)
                    day = date
                    revision++
                    selected = null
                    page = "Дневник"
                })
            } else {
                Heading(if (page == "Каталог") "Книга рецептов" else page)
                if (page == "Дневник") {
                    DateButton(day) { day = it }
                    val entries = remember(day, revision) { db.entries(day) }
                    val total = entries.fold(Nutrition.zero) { sum, e ->
                        sum + recipes.first { it.id == e.recipe }.portion * e.portions.toDouble()
                    }
                    Text("Итого за день", style = MaterialTheme.typography.titleMedium)
                    Text(total.summary())
                    if (entries.isEmpty()) Text("За этот день пока нет записей.")
                    LazyColumn { items(entries) { e ->
                        val dish = recipes.first { it.id == e.recipe }
                        ListItem(headlineContent = { Text(dish.title) }, supportingContent = {
                            Text("${e.meal} · ${e.portions} порц. · ${(dish.portion * e.portions.toDouble()).summary()}")
                        })
                    } }
                } else {
                    val catalog = page == "Каталог"
                    if (catalog) {
                        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(),
                            label = { Text("Блюдо или ингредиент") }, singleLine = true)
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (c in listOf("Все") + recipes.map { it.category }.distinct()) {
                                FilterChip(category == c, { category = c }, { Text(c) })
                            }
                        }
                    }
                    val visible = recipes.filter { r ->
                        if (!catalog) r.id in favorites else
                            (category == "Все" || category == r.category) &&
                            (r.title.contains(query.trim(), true) || r.ingredients.any { it.name.contains(query.trim(), true) })
                    }
                    if (visible.isEmpty()) Text(if (catalog) "Подходящих рецептов нет." else "Сохраните рецепт из его карточки.")
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(visible, key = { it.id }) { r ->
                            OutlinedCard(onClick = { selected = r.id }, modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(r.category, color = MaterialTheme.colorScheme.primary)
                                    Text(r.title, style = MaterialTheme.typography.titleLarge)
                                    Text("${r.minutes} мин · ${Math.round(r.portion.kcal)} ккал / порция")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Heading(title: String) {
    Text(title, modifier = Modifier.padding(top = 12.dp), style = MaterialTheme.typography.headlineLarge,
        fontFamily = FontFamily.Serif)
}

@Composable
private fun Detail(r: Recipe, favorite: Boolean, onFavorite: () -> Unit, onAdd: (String, Entry) -> Unit) {
    var count by rememberSaveable(r.id) { mutableIntStateOf(1) }
    var meal by rememberSaveable(r.id) { mutableStateOf("Завтрак") }
    var date by rememberSaveable(r.id) { mutableStateOf(LocalDate.now().toString()) }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Heading(r.title)
        Text("${r.category} · ${r.minutes} минут")
        OutlinedButton(onClick = onFavorite) { Text(if (favorite) "Удалить из избранного" else "В избранное") }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Порции")
            TextButton({ count-- }, enabled = count > 1) { Text("−") }
            Text(count.toString())
            TextButton({ count++ }, enabled = count < 99) { Text("+") }
        }
        Text("Ингредиенты", style = MaterialTheme.typography.titleMedium)
        r.ingredients.forEach { Text("${it.name} — ${it.grams * count} г") }
        Text((r.portion * count.toDouble()).summary(), color = MaterialTheme.colorScheme.primary)
        Text("Приготовление", style = MaterialTheme.typography.titleMedium)
        r.steps.forEachIndexed { index, step -> Text("${index + 1}. $step") }
        Text("Запись в дневник", style = MaterialTheme.typography.titleMedium)
        DateButton(date) { date = it }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (m in listOf("Завтрак", "Обед", "Ужин", "Перекус")) {
                FilterChip(meal == m, { meal = m }, { Text(m) })
            }
        }
        Button({ onAdd(date, Entry(r.id, count, meal)) }, Modifier.fillMaxWidth()) { Text("Добавить в дневник") }
    }
}

@Composable
private fun DateButton(day: String, onChange: (String) -> Unit) {
    val context = LocalContext.current
    val date = LocalDate.parse(day)
    OutlinedButton(onClick = {
        DatePickerDialog(context, { _, y, m, d -> onChange(LocalDate.of(y, m + 1, d).toString()) },
            date.year, date.monthValue - 1, date.dayOfMonth).show()
    }) { Text(date.format(DateTimeFormatter.ofPattern("dd.MM.yyyy"))) }
}
