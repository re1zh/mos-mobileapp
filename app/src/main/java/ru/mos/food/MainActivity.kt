package ru.mos.food

import android.app.DatePickerDialog
import android.os.Bundle
import android.util.Log
import androidx.lifecycle.ViewModelProvider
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private const val LAB_TAG = "FoodLifecycle"

class MainActivity : ComponentActivity() {
    private val instanceId = Integer.toHexString(System.identityHashCode(this))

    private fun logActivity(event: String) {
        Log.d(LAB_TAG, "MainActivity@$instanceId $event")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Launch the cache subscription and network request before first composition.
        val online = ViewModelProvider(this)[OnlineCatalogModel::class.java]
        CatalogRegistration.ensure(applicationContext)
        logActivity("onCreate restored=${savedInstanceState != null}")
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = Forest, onPrimary = Cream,
                surface = Cream, background = Cream, secondaryContainer = Sage,
                onBackground = Color(0xFF242824), onSurface = Color(0xFF242824),
                onSurfaceVariant = Muted, onSecondaryContainer = Forest)) { FoodApp(online) }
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
        super.onDestroy()
    }
}

@Composable
private fun FoodApp(online: OnlineCatalogModel) {
    val diary: DiaryModel = viewModel()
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


    fun openSection(route: String) {
        nav.navigate(route) {
            popUpTo("catalog")
            launchSingleTop = true
        }
    }

    LaunchedEffect(diary.savedDay) {
        diary.savedDay?.let {
            day = it
            openSection("diary")
            diary.acknowledge()
        }
    }
    Scaffold(bottomBar = {
        if (sections.any { it.first == current?.destination?.route }) {
            Row(Modifier.fillMaxWidth().background(Color.White).navigationBarsPadding().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly) {
                sections.forEach { (route, label) ->
                    val active = route == current?.destination?.route
                    TextButton(onClick = { if (!active) openSection(route) }) {
                        Text(label, color = if (active) Forest else Muted,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Normal, fontSize = 16.sp)
                    }
                }
            }
        }
    }) { inset ->
        val screen = Modifier.fillMaxSize().padding(horizontal = 22.dp)
        NavHost(nav, startDestination = "catalog", modifier = Modifier.padding(inset)) {
            composable("catalog") {
                CatalogScreen(screen, online, { nav.navigate("recipe/$it") }, { nav.navigate("online/$it") })
            }
            composable("online/{id}", arguments = listOf(navArgument("id") { type = NavType.IntType })) { entry ->
                val id = requireNotNull(entry.arguments).getInt("id")
                OnlineDetail(id, online.state.recipes.find { it.id == id }, online) { nav.popBackStack() }
            }
            composable("favorites") {
                Column(screen, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Heading("Избранное")
                    val favorites = LoadedFavorites(diary) ?: return@Column
                    if (favorites.isEmpty()) Text("Сохраните рецепт из его карточки.")
                    RecipeList(recipes.filter { it.id in favorites }) { nav.navigate("recipe/$it") }
                }
            }
            composable("diary") {
                Column(screen, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Heading("Дневник")
                    DateButton(day) { day = it }
                    LaunchedEffect(day) { diary.load(day) }
                    val entries = diary.records?.takeIf { it.first == day }?.second
                    if (entries == null) {
                        DiaryLoading(diary) { diary.load(day) }
                        return@Column
                    }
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
                    val favorites = LoadedFavorites(diary) ?: return@Column
                    diary.error?.let { Text(it, color = Clay) }
                    Detail(recipe, recipe.id in favorites, onBack = { nav.popBackStack() },
                        onFavorite = { diary.toggle(recipe.id) }, onAdd = diary::save, saving = diary.saving)
                }
            }
        }
    }
}

@Composable
private fun DiaryLoading(model: DiaryModel, retry: () -> Unit) {
    val error = model.error
    if (error == null) CircularProgressIndicator() else {
        Text(error, color = Clay)
        TextButton(onClick = retry) { Text("Повторить") }
    }
}

@Composable
private fun LoadedFavorites(model: DiaryModel): Set<Int>? {
    LaunchedEffect(model) { model.loadFavorites() }
    val favorites = model.favorites
    if (favorites == null) DiaryLoading(model, model::loadFavorites)
    return favorites
}

@Composable
private fun CatalogScreen(
    modifier: Modifier, model: OnlineCatalogModel, openLocal: (Int) -> Unit, openOnline: (Int) -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf("Все") }
    var source by rememberSaveable { mutableStateOf("Все") }
    val state = model.state
    val term = query.trim()
    val list = rememberLazyListState()
    val filtered = term.isNotEmpty()
    val local = remember(source, category, term) {
        if (source == "Онлайн") emptyList() else recipes.filter { r ->
            (category == "Все" || category == r.category) &&
                (r.title.contains(term, true) || r.ingredients.any { it.name.contains(term, true) })
        }
    }
    val online = when {
        source == "На устройстве" -> emptyList()
        !filtered -> state.recipes
        else -> remember(model.cachedRecipes, term) {
            model.cachedRecipes.filter { r ->
                r.title.contains(term, true) || r.ingredients.any { it.contains(term, true) }
            }
        }
    }
    LazyColumn(modifier, state = list, verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 22.dp)) {
        item {
            Text(stringResource(R.string.app_name), fontWeight = FontWeight.Bold, color = Forest, fontSize = 21.sp)
            Heading("Что приготовить?")
        }
        item {
            TextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                placeholder = { Text("Поиск по названию или продукту") }, shape = PhotoShape,
                colors = TextFieldDefaults.colors(focusedContainerColor = Color.White,
                    unfocusedContainerColor = Color.White, focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (option in listOf("Онлайн", "На устройстве")) {
                    FilterChip(source == option, {
                        source = if (source == option) "Все" else option
                        category = "Все"
                    }, { Text(option) }, shape = PhotoShape)
                }
            }
            if (source == "На устройстве") {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (c in listOf("Все") + recipes.map { it.category }.distinct()) {
                        FilterChip(category == c, { category = c }, { Text(c) })
                    }
                }
            }
        }
        val featured = source == "Все" && !filtered
        if (featured) {
            item { Text("Рецепт дня", fontSize = 24.sp) }
            item(contentType = "local") { LocalCard(featuredRecipe, openLocal) }
        }
        if (source != "На устройстве") {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Онлайн", Modifier.weight(1f), fontSize = 22.sp)
                    if (state.loading) CircularProgressIndicator(Modifier.size(24.dp))
                    else TextButton(onClick = model::refresh) {
                        Text(if (state.error == null) "Обновить" else "Повторить")
                    }
                }
                model.issueError?.let { Text(it) }
                state.error?.let { Text(it, color = Clay) }
                if (!state.loading && state.error == null && online.isEmpty()) {
                    Text(if (filtered) "Совпадений в сети нет." else "Сервер вернул пустой каталог.")
                }
            }
            items(online, key = { "online-${it.id}" }, contentType = { "online" }) { dish ->
                OnlineCard(dish, model) { openOnline(dish.id) }
            }
            if (!filtered && state.next != null) {
                item { LaunchedEffect(state.next) { model.nextPage() } }
            }
        }
        val remaining = if (featured) local - featuredRecipe else local
        if (remaining.isNotEmpty()) {
            item { Text("На устройстве", fontSize = 22.sp) }
            items(remaining, key = { it.id }, contentType = { "local" }) { LocalCard(it, openLocal) }
        } else if (source == "На устройстве") {
            item { Text("Подходящих рецептов нет.") }
        }
    }
}

@Composable
private fun LocalCard(recipe: Recipe, onOpen: (Int) -> Unit) {
    DishCard(recipe.title, "${recipe.minutes} мин   ·   Просто   ·   ${recipe.category}",
        recipe.description, { onOpen(recipe.id) }) { RecipeImage(recipe) }
}

@Composable
private fun RecipeImage(recipe: Recipe) {
    Image(painterResource(recipe.image), contentDescription = null,
        modifier = Modifier.fillMaxWidth().aspectRatio(1.73f).clip(PhotoShape), contentScale = ContentScale.Crop)
}

@Composable
private fun RecipeList(items: List<Recipe>, onOpen: (Int) -> Unit) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
        items(items, key = { it.id }) { recipe ->
            LocalCard(recipe, onOpen)
        }
    }
}

@Composable
internal fun Heading(title: String) {
    Text(title, modifier = Modifier.padding(top = 12.dp), style = MaterialTheme.typography.headlineLarge,
        fontSize = 34.sp, lineHeight = 40.sp)
}

@Composable
private fun Detail(r: Recipe, favorite: Boolean, onBack: () -> Unit, onFavorite: () -> Unit, onAdd: (String, Entry) -> Unit, saving: Boolean) {
    var count by rememberSaveable(r.id) { mutableIntStateOf(r.defaultPortions) }
    val portionsShown = count
    SideEffect {
        Log.d(LAB_TAG, "Compose Detail id=${r.id} portions=$portionsShown")
    }
    var meal by rememberSaveable(r.id) { mutableStateOf("Завтрак") }
    var date by rememberSaveable(r.id) { mutableStateOf(LocalDate.now().toString()) }
    val hints = r.stepIngredients.map { indices ->
        indices.joinToString(" · ") { index ->
            val ingredient = r.ingredients[index]
            "${ingredient.name} ${ingredient.grams * count} г"
        }
    }
    CookingFlow(r.title, r.steps, onBack, r.stepTitles, hints) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = onBack) { Text("‹   Назад") }
            TextButton(onClick = onFavorite) { Text(if (favorite) "Убрать из избранного" else "В избранное") }
        }
        RecipeImage(r)
        Heading(r.title)
        Text("${r.minutes} мин    ·    Просто    ·    ${r.category}", color = Clay, fontWeight = FontWeight.Bold)
        Text(r.description, color = Muted)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Порции")
            TextButton({ count-- }, enabled = count > 1) { Text("−") }
            Text(count.toString())
            TextButton({ count++ }, enabled = count < 99) { Text("+") }
        }
        Text("Ингредиенты", style = MaterialTheme.typography.titleMedium)
        Column { r.ingredients.forEach { IngredientRow(it.name, "${it.grams * count} г") } }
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
