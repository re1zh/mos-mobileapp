package ru.mos.food

import android.content.Context
import android.util.Log
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject

@Entity(tableName = "catalog_recipes")
internal data class CatalogEntry(
    @PrimaryKey val id: Int,
    val position: Int,
    val json: String
) {
    fun recipe() = JSONObject(json).toRecipe()
}

@Dao
internal abstract class CatalogDao {
    @Query("SELECT * FROM catalog_recipes ORDER BY position")
    abstract fun observe(): Flow<List<CatalogEntry>>

    @Query("SELECT * FROM catalog_recipes WHERE id = :id")
    abstract suspend fun find(id: Int): CatalogEntry?

    @Query("DELETE FROM catalog_recipes")
    abstract suspend fun clear()

    @Insert
    abstract suspend fun insert(rows: List<CatalogEntry>)

    @Transaction
    open suspend fun replace(rows: List<CatalogEntry>) {
        clear()
        insert(rows)
    }
}

private val syncLock = Mutex()

internal suspend fun syncCatalog(context: Context): Int = withContext(Dispatchers.IO) {
    syncLock.withLock {
        val entries = mutableListOf<CatalogEntry>()
        val seen = mutableSetOf<Int>()
        do {
            val page = request("?limit=10&skip=${entries.size}")
            val rows = page.getJSONArray("recipes")
            val total = page.getInt("total")
            if (total < 0 || (rows.length() == 0 && entries.size < total)) {
                throw IOException("Incomplete catalog")
            }
            for (index in 0 until rows.length()) {
                val json = rows.getJSONObject(index)
                val recipe = json.toRecipe()
                if (!seen.add(recipe.id)) throw IOException("Duplicate recipe in catalog")
                entries.add(CatalogEntry(recipe.id, entries.size, json.toString()))
            }
        } while (entries.size < total)
        RecipeIssueDatabase.get(context).catalog().replace(entries)
        entries.size
    }
}

class CatalogSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        Log.i(TAG, "Started catalog sync, attempt=${runAttemptCount + 1}")
        return try {
            val count = syncCatalog(applicationContext)
            Log.i(TAG, "Saved $count recipes")
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            Log.w(TAG, "Catalog sync failed", e)
            if (e is HttpStatusException && e.status in 400..499 && e.status !in listOf(408, 429)) {
                Result.failure()
            } else Result.retry()
        } catch (e: JSONException) {
            Log.e(TAG, "Invalid catalog response", e)
            Result.failure()
        }
    }

    companion object {
        private const val TAG = "CatalogSync"
        fun schedule(context: Context) {
            val work = PeriodicWorkRequestBuilder<CatalogSyncWorker>(15, TimeUnit.MINUTES)
                .setInitialDelay(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "catalog-sync", ExistingPeriodicWorkPolicy.KEEP, work
            )
        }
    }
}
