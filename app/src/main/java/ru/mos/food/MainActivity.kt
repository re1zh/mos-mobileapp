package ru.mos.food

import android.app.DatePickerDialog
import android.os.Bundle
import android.util.Log
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import androidx.activity.ComponentActivity
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import androidx.compose.foundation.Image
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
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

private const val LAB_TAG = "FoodLifecycle"

class MainActivity : ComponentActivity() {
    private val db by lazy { DiaryDb(this) }
    private val instanceId = Integer.toHexString(System.identityHashCode(this))

    private fun logActivity(event: String) {
        Log.d(LAB_TAG, "MainActivity@$instanceId $event")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CatalogSyncWorker.schedule(applicationContext)
        logActivity("onCreate restored=${savedInstanceState != null}")
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF246449),
                surface = Color(0xFFFFFBF4), background = Color(0xFFFFFBF4),
                secondaryContainer = Color(0xFFDCECD8))) { FoodApp(db) }
        }
    }

    override fun onStart() {
        super.onStart()
        logActivity("onStart")
    }

    override fun onResume() {
        super.onResume()
        logActivity("onResume")
    }

    override fun onPause() {
        super.onPause()
        logActivity("onPause")
    }

    override fun onStop() {
        super.onStop()
        logActivity("onStop")
    }

    override fun onRestart() {
        super.onRestart()
        logActivity("onRestart")
    }

    override fun onDestroy() {
        logActivity("onDestroy changingConfig=$isChangingConfigurations")
        db.close()
        super.onDestroy()
    }
}

@Composable
private fun FoodApp(db: DiaryDb) {
    val online: OnlineCatalogModel = viewModel()
    val nav = rememberNavController()
    DisposableEffect(nav) {
        val listener = NavController.OnDestinationChangedListener { _, destination, args ->
            val route = when (destination.route) {
                "recipe/{id}" -> "recipe/${args?.getInt("id")}"
                else -> destination.route
            }
            Log.d(LAB_TAG, "Destination $route")
        }
        nav.addOnDestinationChangedListener(listener)
        onDispose { nav.removeOnDestinationChangedListener(listener) }
    }
    val current by nav.currentBackStackEntryAsState()
    val sections = listOf("catalog" to "Каталог", "favorites" to "Избранное", "diary" to "Дневник")
    var day by rememberSaveable { mutableStateOf(LocalDate.now().toString()) }
    var favorites by remember { mutableStateOf(db.favorites()) }
    var revision by remember { mutableIntStateOf(0) }

    fun openSection(route: String) {
        nav.navigate(route) {
            popUpTo("catalog")
            launchSingleTop = true
        }
    }

    Scaffold(bottomBar = {
        if (sections.any { it.first == current?.destination?.route }) {
            Row(Modifier.fillMaxWidth().navigationBarsPadding(), horizontalArrangement = Arrangement.SpaceEvenly) {
                sections.forEach { (route, label) ->
                    if (route == current?.destination?.route) FilledTonalButton(onClick = {}) { Text(label) }
                    else TextButton(onClick = { openSection(route) }) { Text(label) }
                }
            }
        }
    }) { inset ->
        val screen = Modifier.fillMaxSize().padding(horizontal = 16.dp)
        NavHost(nav, startDestination = "catalog", modifier = Modifier.padding(inset)) {
            composable("catalog") {
                var local by rememberSaveable { mutableStateOf(false) }
                Column(screen, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Heading(stringResource(R.string.app_name))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(!local, { local = false }, { Text("Онлайн") })
                        FilterChip(local, { local = true }, { Text("На устройстве") })
                    }
                    if (local) CatalogScreen(Modifier.fillMaxWidth()) { nav.navigate("recipe/$it") }
                    else OnlineCatalog(online) { nav.navigate("online/$it") }
                }
            }
            composable("online/{id}", arguments = listOf(navArgument("id") { type = NavType.IntType })) { entry ->
                val id = requireNotNull(entry.arguments).getInt("id")
                OnlineDetail(id, online.state.recipes.find { it.id == id }, online) { nav.popBackStack() }
            }
            composable("favorites") {
                Column(screen, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Heading("Избранное")
                    if (favorites.isEmpty()) Text("Сохраните рецепт из его карточки.")
                    RecipeList(recipes.filter { it.id in favorites }) { nav.navigate("recipe/$it") }
                }
            }
            composable("diary") {
                Column(screen, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Heading("Дневник")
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
                }
            }
            composable("recipe/{id}", arguments = listOf(navArgument("id") { type = NavType.IntType })) { entry ->
                val recipe = recipes.first { it.id == entry.arguments?.getInt("id") }
                Column(screen) {
                    TextButton(onClick = { nav.popBackStack() }) { Text("‹  Назад") }
                    Detail(recipe, recipe.id in favorites, onFavorite = {
                        db.setFavorite(recipe.id, recipe.id !in favorites)
                        favorites = db.favorites()
                    }, onAdd = { date, record ->
                        db.add(date, record)
                        day = date
                        revision++
                        openSection("diary")
                    })
                }
            }
        }
    }
}

@Composable
private fun CatalogScreen(modifier: Modifier, onOpen: (Int) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf("Все") }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(),
            label = { Text("Блюдо или ингредиент") }, singleLine = true)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (c in listOf("Все") + recipes.map { it.category }.distinct()) {
                FilterChip(category == c, { category = c }, { Text(c) })
            }
        }
        val visible = recipes.filter { r ->
            (category == "Все" || category == r.category) &&
                (r.title.contains(query.trim(), true) || r.ingredients.any { it.name.contains(query.trim(), true) })
        }
        if (visible.isEmpty()) Text("Подходящих рецептов нет.")
        RecipeList(visible, onOpen)
    }
}

@Composable
private fun RecipeImage(recipe: Recipe) {
    Image(painterResource(recipe.image), contentDescription = null,
        modifier = Modifier.fillMaxWidth().aspectRatio(2f), contentScale = ContentScale.Crop)
}

@Composable
private fun RecipeList(items: List<Recipe>, onOpen: (Int) -> Unit) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
        items(items, key = { it.id }) { recipe ->
            OutlinedCard(onClick = { onOpen(recipe.id) }, modifier = Modifier.fillMaxWidth()) {
                RecipeImage(recipe)
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(recipe.category, color = MaterialTheme.colorScheme.primary)
                    Text(recipe.title, style = MaterialTheme.typography.titleLarge)
                    Text(recipe.description)
                    Text("${recipe.minutes} мин · ${Math.round(recipe.portion.kcal)} ккал / порция")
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
    val portionsShown = count
    SideEffect {
        Log.d(LAB_TAG, "Compose Detail id=${r.id} portions=$portionsShown")
    }
    var meal by rememberSaveable(r.id) { mutableStateOf("Завтрак") }
    var date by rememberSaveable(r.id) { mutableStateOf(LocalDate.now().toString()) }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        RecipeImage(r)
        Heading(r.title)
        Text(r.description)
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
