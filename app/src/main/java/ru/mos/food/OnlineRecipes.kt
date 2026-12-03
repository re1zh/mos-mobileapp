package ru.mos.food

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

internal data class OnlineRecipe(
    val id: Int, val title: String, val cuisine: String, val minutes: Int, val calories: Int,
    val imageUrl: String, val ingredients: List<String>, val steps: List<String>
)

internal fun <T> readUrl(url: String, read: (java.io.InputStream) -> T): T {
    val connection = URL(url).openConnection() as HttpURLConnection
    try {
        connection.connectTimeout = 8000
        connection.readTimeout = 10000
        val status = connection.responseCode
        if (status !in 200..299) throw IOException("HTTP $status")
        return connection.inputStream.use(read)
    } finally {
        connection.disconnect()
    }
}

private fun JSONArray.strings() = List(length()) { getString(it) }

private fun JSONObject.toRecipe() = OnlineRecipe(
    getInt("id"), getString("name"), getString("cuisine"),
    getInt("prepTimeMinutes") + getInt("cookTimeMinutes"), getInt("caloriesPerServing"),
    getString("image"), getJSONArray("ingredients").strings(), getJSONArray("instructions").strings()
)

private suspend fun request(path: String) = withContext(Dispatchers.IO) {
    readUrl("https://dummyjson.com/recipes$path") {
        JSONObject(it.bufferedReader().readText())
    }
}

internal suspend fun fetchRecipe(id: Int) = request("/$id").toRecipe()

internal data class RecipePageState(
    val recipes: List<OnlineRecipe> = emptyList(),
    val next: Int? = 0,
    val loading: Boolean = false,
    val error: String? = null,
    val failedOffset: Int = 0
)

internal class OnlineCatalogModel : ViewModel() {
    var state by mutableStateOf(RecipePageState())
        private set
    private var job: Job? = null

    init { refresh() }

    fun refresh() {
        job?.cancel()
        load(0)
    }

    fun retry() {
        if (!state.loading) load(state.failedOffset)
    }

    fun nextPage() {
        if (!state.loading && state.error == null) state.next?.let(::load)
    }

    private fun load(offset: Int) {
        state = state.copy(loading = true, error = null)
        job = viewModelScope.launch {
            try {
                val json = request("?limit=10&skip=$offset")
                val rows = json.getJSONArray("recipes")
                val page = List(rows.length()) {
                    rows.getJSONObject(it).toRecipe()
                }
                val end = offset + page.size
                val combined = if (offset == 0) page else state.recipes + page
                state = RecipePageState(
                    combined.distinctBy { it.id },
                    end.takeIf { page.isNotEmpty() && end < json.getInt("total") }
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                state = state.copy(loading = false, failedOffset = offset, error = requestError(e))
            }
        }
    }
}

internal fun requestError(e: Exception) = when {
    e is java.net.SocketTimeoutException -> "Сервер долго не отвечает."
    e is IOException && e.message?.startsWith("HTTP ") == true -> "Ошибка сервера: ${e.message}."
    e is IOException -> "Не удалось подключиться. Проверьте интернет."
    else -> "Не удалось прочитать ответ сервера."
}
