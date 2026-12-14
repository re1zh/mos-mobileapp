package ru.mos.food

import android.app.Application
import android.database.sqlite.SQLiteException
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

// The helper belongs to one serialized operation, never to a rotating Activity.
internal class DiaryStore(private val app: Application) {
    private val lock = Mutex()

    suspend fun <T> access(block: DiaryDb.() -> T): T = lock.withLock {
        withContext(Dispatchers.IO) { DiaryDb(app).use(block) }
    }

    suspend fun toggle(id: Int) = access {
        val current = favorites()
        setFavorite(id, id !in current)
        if (id in current) current - id else current + id
    }
}

internal class DiaryModel(app: Application) : AndroidViewModel(app) {
    private val store = DiaryStore(app)
    var favorites by mutableStateOf<Set<Int>?>(null)
        private set
    var records by mutableStateOf<Pair<String, List<Entry>>?>(null)
        private set
    var savedDay by mutableStateOf<String?>(null)
        private set
    var saving by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    private fun perform(action: suspend () -> Unit) {
        viewModelScope.launch {
            error = null
            try {
                action()
            } catch (_: SQLiteException) {
                error = "Не удалось выполнить операцию с дневником."
            }
        }
    }

    fun loadFavorites() {
        if (favorites == null) perform { favorites = store.access { favorites() } }
    }

    fun toggle(id: Int) = perform { favorites = store.toggle(id) }

    fun load(day: String) {
        perform { records = day to store.access { entries(day) } }
    }

    fun save(day: String, entry: Entry) {
        if (saving) return
        saving = true
        perform {
            try {
                store.access { add(day, entry) }
                records = null
                savedDay = day
            } finally {
                saving = false
            }
        }
    }

    fun acknowledge() { savedDay = null }
}
