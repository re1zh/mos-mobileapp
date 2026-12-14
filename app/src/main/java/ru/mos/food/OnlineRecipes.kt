package ru.mos.food

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import android.net.Uri
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import android.app.Application
import android.database.sqlite.SQLiteException
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

internal data class OnlineRecipe(
    val id: Int, val title: String, val cuisine: String, val minutes: Int, val calories: Int,
    val imageUrl: String, val ingredients: List<String>, val steps: List<String>,
    val hasIssue: Boolean = false, val photoPath: String? = null
)

internal class HttpStatusException(val status: Int) : IOException("HTTP $status")

internal fun <T> readUrl(url: String, read: (java.io.InputStream) -> T): T {
    val connection = URL(url).openConnection() as HttpURLConnection
    try {
        connection.connectTimeout = 8000
        connection.readTimeout = 10000
        val status = connection.responseCode
        if (status !in 200..299) throw HttpStatusException(status)
        return connection.inputStream.use(read)
    } finally {
        connection.disconnect()
    }
}

private fun JSONArray.strings() = List(length()) { getString(it) }

internal fun JSONObject.toRecipe() = OnlineRecipe(
    getInt("id"), getString("name"), getString("cuisine"),
    getInt("prepTimeMinutes") + getInt("cookTimeMinutes"), getInt("caloriesPerServing"),
    getString("image"), getJSONArray("ingredients").strings(), getJSONArray("instructions").strings()
)

internal suspend fun request(path: String) = withContext(Dispatchers.IO) {
    readUrl("https://dummyjson.com/recipes$path") {
        JSONObject(it.bufferedReader().readText())
    }
}

internal suspend fun fetchRecipe(id: Int) = request("/$id").toRecipe()

internal data class RecipePageState(
    val recipes: List<OnlineRecipe> = emptyList(),
    val next: Int? = null,
    val loading: Boolean = false,
    val error: String? = null,
)

internal class OnlineCatalogModel(application: Application) : AndroidViewModel(application) {
    private val database = RecipeIssueDatabase.get(application)
    private val issues = database.issues()
    private val photos by lazy { IssuePhotos(application) }
    private val issueWrites = Mutex()
    private var localIssues by mutableStateOf<Map<Int, RecipeIssue>?>(null)
    var issueError by mutableStateOf<String?>(null)
        private set

    fun withLocalStatus(recipe: OnlineRecipe): OnlineRecipe? =
        localIssues?.let { recipe.copy(hasIssue = recipe.id in it, photoPath = it[recipe.id]?.photoPath) }

    fun setIssue(recipeId: Int, marked: Boolean) {
        viewModelScope.launch {
            try {
                issueWrites.withLock {
                    if (marked) issues.mark(RecipeIssue(recipeId)) else {
                        val previous = issues.photoPath(recipeId)
                        issues.unmark(recipeId)
                        withContext(Dispatchers.IO) { photos.remove(previous) }
                    }
                }
                issueError = null
            } catch (e: SQLiteException) {
                issueError = "Не удалось сохранить отметку."
            }
        }
    }

    fun attachPhoto(recipeId: Int, uri: Uri) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    issueWrites.withLock {
                        val previous = issues.photoPath(recipeId)
                        val path = photos.copyFrom(uri)
                        try {
                            if (issues.attach(recipeId, path) == 0) throw IOException()
                        } catch (e: Exception) {
                            photos.remove(path)
                            throw e
                        }
                        photos.remove(previous)
                    }
                }
                issueError = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                issueError = "Не удалось прикрепить фотографию. Выберите изображение ещё раз."
            }
        }
    }

    var state by mutableStateOf(RecipePageState(loading = true))
        private set
    private var job: Job? = null
    private val catalog = database.catalog()
    var cachedRecipes by mutableStateOf(emptyList<OnlineRecipe>())
        private set
    private var visibleCount = 10

    suspend fun detail(id: Int): OnlineRecipe = catalog.find(id)?.recipe() ?: fetchRecipe(id)

    private fun showPage() {
        state = state.copy(
            recipes = cachedRecipes.take(visibleCount),
            next = visibleCount.takeIf { it < cachedRecipes.size }
        )
    }

    init {
        viewModelScope.launch {
            try {
                issues.observeIssues().collect { rows -> localIssues = rows.associateBy { it.recipeId } }
            } catch (e: SQLiteException) {
                issueError = "Не удалось прочитать локальные отметки."
            }
        }
        viewModelScope.launch {
            catalog.observe().map { rows -> rows.map { it.recipe() } }
                .flowOn(Dispatchers.Default).collect { recipes ->
                    cachedRecipes = recipes
                    showPage()
                }
        }
        // A fresh install has no rows. Waiting for the first emission delays its request.
        refresh()
    }

    fun refresh() {
        if (job?.isActive == true) return
        state = state.copy(loading = true, error = null)
        job = viewModelScope.launch {
            try {
                syncCatalog(getApplication())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                state = state.copy(error = requestError(e))
            } finally {
                state = state.copy(loading = false)
            }
        }
    }

    fun retry() = refresh()

    fun nextPage() {
        if (visibleCount < cachedRecipes.size) {
            visibleCount += 10
            showPage()
        }
    }

}

internal fun requestError(e: Exception) = when {
    e is java.net.SocketTimeoutException -> "Сервер долго не отвечает."
    e is IOException && e.message?.startsWith("HTTP ") == true -> "Ошибка сервера: ${e.message}."
    e is IOException -> "Не удалось подключиться. Проверьте интернет."
    else -> "Не удалось прочитать ответ сервера."
}
