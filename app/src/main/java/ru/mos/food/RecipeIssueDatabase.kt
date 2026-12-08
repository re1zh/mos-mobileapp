package ru.mos.food

import android.content.Context
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "recipe_issues")
internal data class RecipeIssue(@PrimaryKey val recipeId: Int, val photoPath: String? = null)

@Dao
internal interface RecipeIssueDao {
    @Query("SELECT * FROM recipe_issues")
    fun observeIssues(): Flow<List<RecipeIssue>>

    @Query("SELECT photoPath FROM recipe_issues WHERE recipeId = :recipeId")
    suspend fun photoPath(recipeId: Int): String?

    @Query("UPDATE recipe_issues SET photoPath = :path WHERE recipeId = :recipeId")
    suspend fun attach(recipeId: Int, path: String): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun mark(issue: RecipeIssue)

    @Query("DELETE FROM recipe_issues WHERE recipeId = :recipeId")
    suspend fun unmark(recipeId: Int)
}

@Database(entities = [RecipeIssue::class, CatalogEntry::class], version = 3, exportSchema = false)
internal abstract class RecipeIssueDatabase : RoomDatabase() {
    abstract fun catalog(): CatalogDao
    abstract fun issues(): RecipeIssueDao

    companion object {
        private var instance: RecipeIssueDatabase? = null

        @Synchronized
        fun get(context: Context): RecipeIssueDatabase =
            instance ?: Room.databaseBuilder(
                context.applicationContext, RecipeIssueDatabase::class.java, "recipe-issues.db"
            ).addMigrations(object : Migration(1, 2) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL("ALTER TABLE recipe_issues ADD COLUMN photoPath TEXT")
                }
            }, object : Migration(2, 3) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL("CREATE TABLE catalog_recipes (id INTEGER NOT NULL PRIMARY KEY, position INTEGER NOT NULL, json TEXT NOT NULL)")
                }
            }).build().also { instance = it }
    }
}
