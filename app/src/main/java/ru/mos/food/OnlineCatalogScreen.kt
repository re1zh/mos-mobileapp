package ru.mos.food

import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.layout.onSizeChanged
import java.io.File
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException

private var imageCache: RecipeImages? = null

@Composable
private fun FoodPhoto(url: String) {
    val context = LocalContext.current.applicationContext
    val images = remember(context) {
        imageCache ?: RecipeImages(File(context.cacheDir, "recipe-images")).also { imageCache = it }
    }
    var width by remember { mutableIntStateOf(0) }
    Box(Modifier.fillMaxWidth().aspectRatio(PHOTO_RATIO).clip(PhotoShape)
        .onSizeChanged { width = it.width }) {
        if (width > 0) key(url, width) {
            val target = width
            val bitmap by produceState(images.cached(url, target)) {
                value = images.load(url, target)
            }
            bitmap?.let {
                Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
        }
    }
}

@Composable
internal fun OnlineCard(dish: OnlineRecipe, model: OnlineCatalogModel, onOpen: () -> Unit) {
    val status = if (model.withLocalStatus(dish)?.hasIssue == true) " · В рецепте ошибка" else ""
    DishCard(dish.title, "${dish.minutes} мин   ·   ${dish.cuisine}",
        "${dish.calories} ккал / порция$status", onOpen) { FoodPhoto(dish.imageUrl) }
}

@Composable
internal fun OnlineDetail(id: Int, cached: OnlineRecipe?, model: OnlineCatalogModel, onBack: () -> Unit) {
    var recipe by remember(id) { mutableStateOf(cached) }
    var error by remember(id) { mutableStateOf<String?>(null) }
    var attempt by remember(id) { mutableIntStateOf(0) }
    LaunchedEffect(id, attempt) {
        if (recipe == null) {
            error = null
            try { recipe = model.detail(id) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = requestError(e) }
        }
    }
    val dish = cached ?: recipe
    Column(Modifier.fillMaxSize().padding(horizontal = 22.dp)) {
        if (dish == null) {
            TextButton(onClick = onBack) { Text("‹   Назад") }
            if (error != null) {
                Text(error.orEmpty())
                OutlinedButton(onClick = { attempt++ }) { Text("Повторить") }
            } else CircularProgressIndicator()
            return@Column
        }
        CookingFlow(dish.title, dish.steps, onBack) {
            TextButton(onClick = onBack) { Text("‹   Назад") }
            FoodPhoto(dish.imageUrl)
            Heading(dish.title)
            Text("${dish.cuisine} · ${dish.minutes} мин · ${dish.calories} ккал / порция", color = Clay)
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
            Column { dish.ingredients.forEach { IngredientRow(it) } }
            Text("Приготовление", style = MaterialTheme.typography.titleMedium)
            dish.steps.forEachIndexed { index, step -> Text("${index + 1}. $step") }
        }
    }
}
