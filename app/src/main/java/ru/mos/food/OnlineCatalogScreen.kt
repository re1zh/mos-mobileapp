package ru.mos.food

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

private val pictures = object : LruCache<String, Bitmap>(8 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Bitmap) = value.byteCount
}

@Composable
private fun FoodPhoto(url: String) {
    val bitmap by produceState<Bitmap?>(pictures.get(url), url) {
        value = pictures.get(url) ?: withContext(Dispatchers.IO) {
            try {
                readUrl(url) { BitmapFactory.decodeStream(it) }?.also { pictures.put(url, it) }
            } catch (_: IOException) { null }
        }
    }
    bitmap?.let {
        Image(it.asImageBitmap(), null, Modifier.fillMaxWidth().height(150.dp), contentScale = ContentScale.Crop)
    }
}

@Composable
internal fun OnlineCatalog(model: OnlineCatalogModel, onOpen: (Int) -> Unit) {
    val state = model.state
    val list = rememberLazyListState()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween) {
        Text("Рецепты DummyJSON", style = MaterialTheme.typography.titleMedium)
        TextButton(onClick = model::refresh, enabled = !state.loading) { Text("Обновить") }
    }
    model.issueError?.let { Text(it) }
    if (state.loading)
        LinearProgressIndicator(Modifier.fillMaxWidth())
    if (state.error != null) {
        Text(state.error)
        OutlinedButton(onClick = model::retry) {
            Text("Повторить")
        }
    } else if (!state.loading && state.recipes.isEmpty()) {
        Text("Сервер вернул пустой каталог.")
    }
    LazyColumn(state = list, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(state.recipes, key = { it.id }) { recipe ->
            OutlinedCard(onClick = { onOpen(recipe.id) }, modifier = Modifier.fillMaxWidth()) {
                FoodPhoto(recipe.imageUrl)
                Column(Modifier.padding(14.dp)) {
                    model.withLocalStatus(recipe)?.let { local ->
                        if (local.hasIssue) Text("В рецепте ошибка", color = MaterialTheme.colorScheme.error)
                    }
                    Text(recipe.title, style = MaterialTheme.typography.titleLarge)
                    Text("${recipe.cuisine} · ${recipe.minutes} мин · ${recipe.calories} ккал / порция")
                }
            }
        }
    }
    LaunchedEffect(list, state) {
        if (state.recipes.isNotEmpty() && state.next != null && !state.loading && state.error == null) {
            snapshotFlow { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }.collect { last ->
                if (last >= state.recipes.lastIndex - 1) model.nextPage()
            }
        }
    }
}

@Composable
internal fun OnlineDetail(id: Int, cached: OnlineRecipe?, model: OnlineCatalogModel, onBack: () -> Unit) {
    var recipe by remember(id) { mutableStateOf(cached) }
    var error by remember(id) { mutableStateOf<String?>(null) }
    var attempt by remember(id) { mutableIntStateOf(0) }
    LaunchedEffect(id, attempt) {
        if (recipe == null) {
            error = null
            try { recipe = fetchRecipe(id) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = requestError(e) }
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = onBack) { Text("‹  Назад") }
        val dish = recipe
        if (dish != null) {
            FoodPhoto(dish.imageUrl)
            Text(dish.title, style = MaterialTheme.typography.headlineMedium)
            Text("${dish.cuisine} · ${dish.minutes} мин · ${dish.calories} ккал / порция")
            val local = model.withLocalStatus(dish)
            if (local != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = local.hasIssue,
                        onCheckedChange = { model.setIssue(local.id, it) }
                    )
                    Text("В рецепте ошибка")
                }
                if (local.hasIssue) {
                    key(local.id) {
                        IssuePhotoSection(local.photoPath) { uri -> model.attachPhoto(local.id, uri) }
                    }
                }
            }
            model.issueError?.let { Text(it) }
            Text("Ингредиенты", style = MaterialTheme.typography.titleMedium)
            dish.ingredients.forEach { Text(it) }
            Text("Приготовление", style = MaterialTheme.typography.titleMedium)
            dish.steps.forEachIndexed { index, step -> Text("${index + 1}. $step") }
        } else if (error != null) {
            Text(error.orEmpty())
            OutlinedButton(onClick = { attempt++ }) { Text("Повторить") }
        } else CircularProgressIndicator()
    }
}
